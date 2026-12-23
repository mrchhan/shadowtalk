package com.thecreativeshadow.talk;

import android.content.Context;
import android.util.Log;
import androidx.annotation.NonNull;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.nearby.Nearby;
import com.google.android.gms.nearby.connection.AdvertisingOptions;
import com.google.android.gms.nearby.connection.ConnectionInfo;
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback;
import com.google.android.gms.nearby.connection.ConnectionResolution;
import com.google.android.gms.nearby.connection.ConnectionsClient;
import com.google.android.gms.nearby.connection.ConnectionsStatusCodes;
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo;
import com.google.android.gms.nearby.connection.DiscoveryOptions;
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback;
import com.google.android.gms.nearby.connection.Payload;
import com.google.android.gms.nearby.connection.PayloadCallback;
import com.google.android.gms.nearby.connection.PayloadTransferUpdate;
import com.google.android.gms.nearby.connection.Strategy;
import com.thecreativeshadow.talk.core.EndpointName;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Phone-to-phone talk with no router and no internet, using Google's Nearby Connections
 * (Bluetooth, Bluetooth LE and Wi-Fi Direct under the hood). Every phone on the channel both
 * advertises and looks for others, and connects to each one it finds (a mesh, P2P_CLUSTER).
 */
final class NearbyTransport implements Transport {
    static final String SERVICE_ID = "com.thecreativeshadow.shadowtalk";
    private static final String TAG = "ShadowTalkNearby";
    /** If the other phone (which should dial) hasn't connected by now, dial it ourselves. */
    private static final long FALLBACK_DIAL_MS = 6000;

    private final Context context;
    private final Listener listener;
    private final ScheduledExecutorService timer;
    private final EndpointName me;
    private ConnectionsClient client;

    /** endpointId -> who it is, for phones found on our channel. */
    private final Map<String, EndpointName> found = new ConcurrentHashMap<>();
    /** endpointId -> who it is, for open connections. */
    private final Map<String, EndpointName> connected = new ConcurrentHashMap<>();
    private final Set<String> dialing = ConcurrentHashMap.newKeySet();
    private volatile boolean running;
    private ScheduledFuture<?> retry;
    private String lastStatus = "";

    NearbyTransport(Context context, Listener listener, ScheduledExecutorService timer, EndpointName me) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.timer = timer;
        this.me = me;
    }

    @Override
    public synchronized void start() {
        if (running) return;
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) != ConnectionResult.SUCCESS) {
            status("unavailable");
            return;
        }
        running = true;
        client = Nearby.getConnectionsClient(context);
        startRadios();
        // If advertising or discovery failed (Bluetooth off, permission missing), try again every 10 s.
        retry = timer.scheduleWithFixedDelay(() -> {
            if (running && !"on".equals(lastStatus)) startRadios();
        }, 10, 10, TimeUnit.SECONDS);
    }

    @Override
    public synchronized void stop() {
        running = false;
        if (retry != null) retry.cancel(false);
        if (client != null) {
            client.stopAdvertising();
            client.stopDiscovery();
            client.stopAllEndpoints();
        }
        for (Map.Entry<String, EndpointName> e : connected.entrySet()) {
            listener.onLink(NEARBY, link(e.getKey()), e.getValue().id, e.getValue().name, false);
        }
        found.clear();
        connected.clear();
        dialing.clear();
        lastStatus = "";
    }

    /** Send to the given Nearby links ("n:<endpointId>"). */
    void send(byte[] data, Collection<String> links) {
        if (!running || client == null || links.isEmpty()) return;
        List<String> ids = new ArrayList<>(links.size());
        for (String l : links) ids.add(l.substring(2));
        client.sendPayload(ids, Payload.fromBytes(data));
    }

    /** All open links, "n:<endpointId>". */
    List<String> links() {
        List<String> out = new ArrayList<>();
        for (String id : connected.keySet()) out.add(link(id));
        return out;
    }

    /** Phone id behind a link, or 0. */
    long peerOf(String link) {
        EndpointName e = connected.get(link.substring(2));
        return e == null ? 0 : e.id;
    }

    static String link(String endpointId) {
        return "n:" + endpointId;
    }

    private void startRadios() {
        if (!running) return;
        client.stopAdvertising();
        client.stopDiscovery();
        String name = me.encode();
        Strategy strategy = Strategy.P2P_CLUSTER;
        client.startAdvertising(name, SERVICE_ID, lifecycle, new AdvertisingOptions.Builder().setStrategy(strategy).build())
            .addOnSuccessListener(v -> client.startDiscovery(SERVICE_ID, discovery, new DiscoveryOptions.Builder().setStrategy(strategy).build())
                .addOnSuccessListener(w -> status("on"))
                .addOnFailureListener(this::failed))
            .addOnFailureListener(this::failed);
    }

    private void failed(Exception e) {
        Log.w(TAG, "start", e);
        if (e instanceof ApiException) {
            int code = ((ApiException) e).getStatusCode();
            if (code == ConnectionsStatusCodes.STATUS_ALREADY_ADVERTISING || code == ConnectionsStatusCodes.STATUS_ALREADY_DISCOVERING) {
                status("on");
                return;
            }
            // e.g. "8034: MISSING_PERMISSION_ACCESS_COARSE_LOCATION"
            if (String.valueOf(e.getMessage()).contains("MISSING_PERMISSION")) {
                status("no_permission");
                return;
            }
        }
        status(isBluetoothOff() ? "off" : "error");
    }

    private boolean isBluetoothOff() {
        try {
            android.bluetooth.BluetoothManager bm = (android.bluetooth.BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
            return bm == null || bm.getAdapter() == null || !bm.getAdapter().isEnabled();
        } catch (SecurityException e) {
            return false;
        }
    }

    private void dial(String endpointId) {
        if (!running || connected.containsKey(endpointId) || !dialing.add(endpointId)) return;
        client.requestConnection(me.encode(), endpointId, lifecycle)
            .addOnFailureListener(e -> {
                dialing.remove(endpointId);
                int code = e instanceof ApiException ? ((ApiException) e).getStatusCode() : -1;
                if (code != ConnectionsStatusCodes.STATUS_ALREADY_CONNECTED_TO_ENDPOINT) redial(endpointId);
            });
    }

    /** Try again later: soon if we are the side that dials, later if the other phone should. */
    private void redial(String endpointId) {
        EndpointName other = found.get(endpointId);
        if (other == null) return;
        scheduleDial(endpointId, EndpointName.iShouldDial(me.id, other.id) ? 2500 : FALLBACK_DIAL_MS);
    }

    private void scheduleDial(String endpointId, long delayMs) {
        if (!running) return;
        try {
            timer.schedule(() -> {
                if (running && found.containsKey(endpointId) && !connected.containsKey(endpointId)) dial(endpointId);
            }, delayMs, TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // leaving the channel
        }
    }

    private final EndpointDiscoveryCallback discovery = new EndpointDiscoveryCallback() {
        @Override
        public void onEndpointFound(@NonNull String endpointId, @NonNull DiscoveredEndpointInfo info) {
            if (!SERVICE_ID.equals(info.getServiceId())) return;
            EndpointName other = EndpointName.parse(info.getEndpointName());
            if (other == null || other.channel != me.channel || other.id == me.id) return;
            found.put(endpointId, other);
            if (EndpointName.iShouldDial(me.id, other.id)) dial(endpointId);
            else scheduleDial(endpointId, FALLBACK_DIAL_MS);
        }

        @Override
        public void onEndpointLost(@NonNull String endpointId) {
            found.remove(endpointId);
        }
    };

    private final ConnectionLifecycleCallback lifecycle = new ConnectionLifecycleCallback() {
        @Override
        public void onConnectionInitiated(@NonNull String endpointId, @NonNull ConnectionInfo info) {
            EndpointName other = EndpointName.parse(info.getEndpointName());
            if (other != null && other.channel == me.channel && other.id != me.id) {
                found.put(endpointId, other);
                client.acceptConnection(endpointId, payloads);
            } else {
                client.rejectConnection(endpointId);
            }
        }

        @Override
        public void onConnectionResult(@NonNull String endpointId, @NonNull ConnectionResolution result) {
            dialing.remove(endpointId);
            EndpointName other = found.get(endpointId);
            if (result.getStatus().isSuccess() && other != null) {
                connected.put(endpointId, other);
                listener.onLink(NEARBY, link(endpointId), other.id, other.name, true);
            } else {
                redial(endpointId);
            }
        }

        @Override
        public void onDisconnected(@NonNull String endpointId) {
            EndpointName other = connected.remove(endpointId);
            if (other != null) listener.onLink(NEARBY, link(endpointId), other.id, other.name, false);
            redial(endpointId);
        }
    };

    private final PayloadCallback payloads = new PayloadCallback() {
        @Override
        public void onPayloadReceived(@NonNull String endpointId, @NonNull Payload payload) {
            if (payload.getType() != Payload.Type.BYTES) return;
            byte[] data = payload.asBytes();
            if (data != null) listener.onBytes(NEARBY, link(endpointId), data, data.length);
        }

        @Override
        public void onPayloadTransferUpdate(@NonNull String endpointId, @NonNull PayloadTransferUpdate update) {
            // Byte payloads arrive whole; nothing to track.
        }
    };

    private void status(String s) {
        if (!s.equals(lastStatus)) {
            lastStatus = s;
            listener.onStatus(NEARBY, s);
        }
    }
}
