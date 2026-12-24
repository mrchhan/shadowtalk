package com.thecreativeshadow.talk;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.util.Log;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Talk over the local Wi-Fi with no internet: every packet is broadcast on each Wi-Fi network the
 * phone is on (a home router, or a phone's hotspot) and every Shadow Talk phone on it hears it.
 */
final class WifiTransport implements Transport {
    static final int PORT = 47123;
    private static final String TAG = "ShadowTalkWifi";

    private final Context context;
    private final Listener listener;
    private final ScheduledExecutorService timer;

    private volatile DatagramSocket socket;
    private volatile List<InetAddress> broadcasts = Collections.emptyList();
    private volatile boolean running;
    private Thread receiver;
    private ScheduledFuture<?> refresher;
    private WifiManager.MulticastLock multicastLock;
    private WifiManager.WifiLock wifiLock;
    private String lastStatus = "";

    WifiTransport(Context context, Listener listener, ScheduledExecutorService timer) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.timer = timer;
    }

    @Override
    public synchronized void start() {
        if (running) return;
        running = true;
        WifiManager wifi = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
        if (wifi != null) {
            // Many phones drop broadcast packets to save battery unless an app holds this lock.
            multicastLock = wifi.createMulticastLock("shadowtalk");
            multicastLock.setReferenceCounted(false);
            multicastLock.acquire();
            int mode = Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            wifiLock = wifi.createWifiLock(mode, "shadowtalk");
            wifiLock.setReferenceCounted(false);
            wifiLock.acquire();
        }
        refresher = timer.scheduleWithFixedDelay(this::refresh, 0, 3, TimeUnit.SECONDS);
    }

    @Override
    public synchronized void stop() {
        running = false;
        if (refresher != null) refresher.cancel(false);
        closeSocket();
        if (multicastLock != null && multicastLock.isHeld()) multicastLock.release();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        multicastLock = null;
        wifiLock = null;
        lastStatus = "";
    }

    /** Send to every phone on every Wi-Fi network this phone is on. */
    void send(byte[] data) {
        DatagramSocket s = socket;
        if (s == null) return;
        for (InetAddress addr : broadcasts) {
            try {
                s.send(new DatagramPacket(data, data.length, addr, PORT));
            } catch (Exception e) {
                // A network can go away between refreshes; the next refresh sorts it out.
            }
        }
    }

    boolean hasNetwork() {
        return !broadcasts.isEmpty() && socket != null;
    }

    private void refresh() {
        if (!running) return;
        List<InetAddress> found = findBroadcastAddresses();
        broadcasts = found;
        try {
            if (socket == null || socket.isClosed()) openSocket();
            status(found.isEmpty() ? "no_wifi" : "on");
        } catch (Exception e) {
            Log.w(TAG, "socket", e);
            closeSocket();
            status("error");
        }
    }

    private synchronized void openSocket() throws Exception {
        if (!running) return;
        DatagramSocket s = new DatagramSocket(null);
        s.setReuseAddress(true);
        s.setBroadcast(true);
        s.bind(new InetSocketAddress(PORT));
        socket = s;
        receiver = new Thread(() -> receiveLoop(s), "shadowtalk-wifi");
        receiver.start();
    }

    private void receiveLoop(DatagramSocket s) {
        byte[] buf = new byte[2048];
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        while (running && !s.isClosed()) {
            try {
                p.setLength(buf.length);
                s.receive(p);
                listener.onBytes(WIFI, "w", java.util.Arrays.copyOf(buf, p.getLength()), p.getLength());
            } catch (Exception e) {
                if (running && !s.isClosed()) Log.w(TAG, "receive", e);
            }
        }
    }

    private synchronized void closeSocket() {
        DatagramSocket s = socket;
        socket = null;
        if (s != null) s.close();
    }

    private void status(String s) {
        if (!s.equals(lastStatus)) {
            lastStatus = s;
            listener.onStatus(WIFI, s);
        }
    }

    /** Broadcast addresses of the Wi-Fi and hotspot networks (not mobile data, not loopback). */
    static List<InetAddress> findBroadcastAddresses() {
        List<InetAddress> out = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                String name = ni.getName();
                if (name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("pdp") || name.startsWith("tun")
                        || name.startsWith("dummy") || name.startsWith("v4-") || name.startsWith("ip6tnl")) continue;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress b = ia.getBroadcast();
                    if (b != null && !out.contains(b)) out.add(b);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "interfaces", e);
        }
        return out;
    }
}
