package com.thecreativeshadow.talk;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import com.thecreativeshadow.talk.core.Audio;
import com.thecreativeshadow.talk.core.Bridge;
import com.thecreativeshadow.talk.core.Channel;
import com.thecreativeshadow.talk.core.Dedupe;
import com.thecreativeshadow.talk.core.EndpointName;
import com.thecreativeshadow.talk.core.Floor;
import com.thecreativeshadow.talk.core.Mesh;
import com.thecreativeshadow.talk.core.MuLaw;
import com.thecreativeshadow.talk.core.Packet;
import com.thecreativeshadow.talk.core.Relay;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The walkie-talkie itself: one channel, push to talk, over Bluetooth (Nearby) and local Wi-Fi at once,
 * and on team channels over the internet too (see InternetTransport and core.Bridge).
 * All state changes happen on one engine thread, so there is no locking to get wrong.
 */
final class TalkEngine implements Transport.Listener {
    private static final String TAG = "ShadowTalk";
    private static final long HELLO_MS = 2000;
    private static final long TICK_MS = 200;
    private static final long PEER_TIMEOUT_MS = Mesh.TIMEOUT_MS;

    interface Observer {
        void onState(JSONObject state);

        void onError(String message);
    }

    /** Someone else on the channel, as this phone sees them. */
    private static final class Peer {
        final long id;
        String name = "";
        final Set<String> nearbyLinks = new HashSet<>();
        long lastWifi = -PEER_TIMEOUT_MS;
        long lastRelay = -PEER_TIMEOUT_MS;
        long lastInternet = -PEER_TIMEOUT_MS;
        /** The server says they are online on this team channel. */
        boolean online;
        /** Fewest phones a recent relayed message from them passed through. */
        int relayHops = 1;

        Peer(long id) {
            this.id = id;
        }

        boolean direct(long now) {
            return !nearbyLinks.isEmpty() || now - lastWifi < PEER_TIMEOUT_MS || internet(now);
        }

        boolean internet(long now) {
            return online || now - lastInternet < PEER_TIMEOUT_MS;
        }

        boolean alive(long now) {
            return direct(now) || now - lastRelay < PEER_TIMEOUT_MS;
        }
    }

    enum TalkResult { OK, BUSY, NO_MIC, NOT_JOINED }

    final String channel;
    final String name;
    final long myId;
    private final int chanHash;
    private final Observer observer;

    private final ScheduledThreadPoolExecutor exec;
    private final ScheduledThreadPoolExecutor radioTimer;
    private final NearbyTransport nearby;
    private final WifiTransport wifi;
    /** Null on a plain channel code (nearby only); set on a team channel. */
    private final InternetTransport internet;
    private final AudioIO audio = new AudioIO();
    private final ClipStore clips;
    private final Floor floor;
    private final Mesh mesh = new Mesh();
    private final Dedupe dedupe = new Dedupe(4096);
    private final AtomicInteger seq = new AtomicInteger();

    private final Map<Long, Peer> peers = new HashMap<>();
    private final Map<String, Long> linkPeer = new HashMap<>();
    private volatile boolean running;
    private boolean talking;
    private int myBurst;
    private ClipStore.Recording outgoing;
    private long speakerId;
    private int speakerBurst;
    private ClipStore.Recording incoming;
    private String nearbyStatus = "starting";
    private String wifiStatus = "starting";
    private String internetStatus = "starting";
    private int clipsVersion;
    private boolean emitScheduled;

    TalkEngine(Context context, String channel, String name, Observer observer) {
        this(context, channel, name, observer, null);
    }

    /**
     * `cloud` makes a link to the internet relay for this phone id, or is null for nearby only.
     * The phone id is made here, so the link is built through this factory.
     */
    interface CloudFactory {
        CloudLink create(long myId, String name);
    }

    TalkEngine(Context context, String channel, String name, Observer observer, CloudFactory cloud) {
        this.channel = Channel.normalize(channel);
        this.name = name;
        this.observer = observer;
        this.chanHash = Channel.hash(this.channel);
        long id = 0;
        SecureRandom rnd = new SecureRandom();
        while (id == 0) id = rnd.nextLong();
        this.myId = id;
        this.floor = new Floor(id);
        this.myBurst = rnd.nextInt();
        exec = new ScheduledThreadPoolExecutor(1, r -> new Thread(r, "shadowtalk-engine"));
        exec.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        radioTimer = new ScheduledThreadPoolExecutor(1, r -> new Thread(r, "shadowtalk-radio"));
        radioTimer.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        nearby = new NearbyTransport(context, this, radioTimer, new EndpointName(chanHash, id, name));
        wifi = new WifiTransport(context, this, radioTimer);
        CloudLink link = cloud == null ? null : cloud.create(id, name);
        internet = link == null ? null : new InternetTransport(link, this, this::onMembers, radioTimer);
        clips = ClipStore.get(context);
        clips.setListener(playingId -> post(this::changed));
    }

    // ---------------- lifecycle ----------------

    void start() {
        running = true;
        post(() -> {
            audio.startPlayer();
            wifi.start();
            nearby.start();
            if (internet != null) internet.start();
            changed();
        });
        exec.scheduleWithFixedDelay(this::sendHello, 300, HELLO_MS, TimeUnit.MILLISECONDS);
        exec.scheduleWithFixedDelay(this::tick, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
    }

    void stop() {
        if (!running) return;
        post(() -> {
            if (talking) stopTalkingNow();
            finishIncoming(false);
            send(Packet.BYE, null, 0);
            running = false;
            nearby.stop();
            wifi.stop();
            if (internet != null) internet.stop();
            audio.stopPlayer();
            clips.stop();
            peers.clear();
            changed();
            emitNow();
        });
        exec.shutdown();
        radioTimer.shutdownNow();
        try {
            exec.awaitTermination(1500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    boolean isRunning() {
        return running;
    }

    // ---------------- talking ----------------

    TalkResult talkStart() {
        return call(() -> {
            if (!running) return TalkResult.NOT_JOINED;
            if (talking) return TalkResult.OK;
            long now = SystemClock.elapsedRealtime();
            if (floor.tryTalk(now) == Floor.Result.BUSY) return TalkResult.BUSY;
            clips.stop();
            audio.clearPlayback();
            final int burst = ++myBurst;
            outgoing = new ClipStore.Recording(name, true, System.currentTimeMillis());
            send(Packet.TALK_START, Packet.nameBody(name), burst);
            final ClipStore.Recording rec = outgoing;
            boolean ok = audio.startRecording(frame -> {
                send(Packet.AUDIO, MuLaw.encode(frame, 0, frame.length), burst);
                post(() -> rec.add(frame));
            });
            if (!ok) {
                floor.stopTalking();
                outgoing = null;
                return TalkResult.NO_MIC;
            }
            talking = true;
            changed();
            return TalkResult.OK;
        }, TalkResult.NOT_JOINED);
    }

    void talkStop() {
        post(() -> {
            if (talking) stopTalkingNow();
        });
    }

    private void stopTalkingNow() {
        audio.stopRecording();
        floor.stopTalking();
        talking = false;
        // Sent twice: if one copy is lost, the others still hear "over".
        send(Packet.TALK_END, null, myBurst);
        send(Packet.TALK_END, null, myBurst);
        final ClipStore.Recording rec = outgoing;
        outgoing = null;
        // The last few frames are still on their way from the mic thread; save just after them.
        exec.schedule(() -> {
            String id = clips.save(rec);
            if (id != null) {
                clipsVersion++;
                // Team channels keep each message on the server for 24 hours. Only the speaker uploads it.
                if (internet != null) internet.uploadClip(clips.wavFile(id), clips.meta(id));
            }
            changed();
        }, 100, TimeUnit.MILLISECONDS);
        changed();
    }

    // ---------------- clips ----------------

    List<JSONObject> listClips() {
        return clips.list();
    }

    void playClip(String id) {
        post(() -> {
            if (!talking && speakerId == 0) clips.play(id);
        });
    }

    void stopClip() {
        clips.stop();
    }

    // ---------------- sending ----------------

    /** Build and send a packet from this phone on every link. Safe from any thread. */
    private void send(byte type, byte[] body, int burst) {
        Packet p = new Packet(type, Packet.START_TTL, chanHash, myId, seq.incrementAndGet(), burst, body);
        byte[] bytes = p.encode();
        wifi.send(bytes);
        nearby.send(bytes, nearby.links());
        // Hellos stay nearby: the server tells who is online, which saves its message allowance.
        if (internet != null && type != Packet.HELLO) internet.send(bytes, type == Packet.AUDIO);
    }

    /** A fresh sign-in token for the internet link. */
    void setToken(String token) {
        if (internet != null) internet.setToken(token);
    }

    boolean hasInternet() {
        return internet != null;
    }

    private void sendHello() {
        if (!running) return;
        long now = SystemClock.elapsedRealtime();
        List<Long> direct = new ArrayList<>();
        for (Peer p : peers.values()) if (p.direct(now)) direct.add(p.id);
        send(Packet.HELLO, Packet.helloBody(name, direct), 0);
    }

    // ---------------- receiving ----------------

    @Override
    public void onBytes(String transport, String link, byte[] data, int length) {
        post(() -> handle(transport, link, data, length));
    }

    @Override
    public void onLink(String transport, String link, long peerId, String peerName, boolean up) {
        post(() -> {
            if (up) {
                linkPeer.put(link, peerId);
                Peer p = peer(peerId);
                p.nearbyLinks.add(link);
                if (p.name.isEmpty()) p.name = peerName;
            } else {
                linkPeer.remove(link);
                Peer p = peers.get(peerId);
                if (p != null) p.nearbyLinks.remove(link);
            }
            // Tell everyone straight away, so the others stop counting on a link that is gone
            // (or start using a new one) without waiting for the next regular hello.
            sendHello();
            changed();
        });
    }

    @Override
    public void onStatus(String transport, String status) {
        post(() -> {
            if (Transport.NEARBY.equals(transport)) nearbyStatus = status;
            else if (Transport.INTERNET.equals(transport)) internetStatus = status;
            else wifiStatus = status;
            changed();
        });
    }

    private void handle(String transport, String link, byte[] data, int length) {
        if (!running) return;
        Packet p = Packet.decode(data, length);
        // My own message coming back through the mesh: never play or pass it on (no echo).
        if (p == null || p.channel != chanHash || p.sender == myId) return;
        long now = SystemClock.elapsedRealtime();
        boolean wifiDirect = p.hops == 0 && Transport.WIFI.equals(transport);
        // Heard straight from them over Wi-Fi, even if a relayed copy got here first.
        boolean internetDirect = p.hops == 0 && Transport.INTERNET.equals(transport);
        if (wifiDirect && p.type != Packet.BYE) {
            Peer known = peers.get(p.sender);
            if (known != null) known.lastWifi = now;
        }
        if (internetDirect && p.type != Packet.BYE) {
            Peer known = peers.get(p.sender);
            if (known != null) known.lastInternet = now;
        }
        // Each message is used and passed on once, however many routes bring it (no loops, no double playback).
        if (!dedupe.firstTime(p.sender, p.seq)) return;
        Peer peer = peer(p.sender);
        if (wifiDirect) {
            peer.lastWifi = now;
        } else if (internetDirect) {
            peer.lastInternet = now;
        } else if (p.hops > 0) {
            if (now - peer.lastRelay >= PEER_TIMEOUT_MS || p.hops < peer.relayHops) peer.relayHops = p.hops;
            peer.lastRelay = now;
        }
        if (p.ttl > 0) forward(p, Arrays.copyOf(data, length), transport, link, now);

        switch (p.type) {
            case Packet.HELLO:
                String n = p.name();
                if (!n.isEmpty()) peer.name = n;
                mesh.hello(p.sender, p.neighbours(), now);
                break;
            case Packet.TALK_START:
                String sn = p.name();
                if (!sn.isEmpty()) peer.name = sn;
                voice(p, peer, null, transport, now);
                break;
            case Packet.AUDIO:
                voice(p, peer, MuLaw.decode(p.body, 0, p.body.length), transport, now);
                break;
            case Packet.TALK_END:
                if (speakerId == p.sender && floor.remoteEnd(p.sender)) finishIncoming(true);
                break;
            case Packet.BYE:
                if (speakerId == p.sender) finishIncoming(false);
                // On a team channel they may still be online; the server's list says when they really go.
                if (!peer.online) {
                    peers.remove(p.sender);
                    mesh.forget(p.sender);
                }
                break;
            default:
                break;
        }
        changed();
    }

    /**
     * Mesh relay: pass a message on to phones that couldn't have it yet (see core.Relay and core.Mesh),
     * and on team channels between the nearby phones and the internet (see core.Bridge).
     */
    private void forward(Packet p, byte[] encoded, String transport, String fromLink, long now) {
        boolean fromInternet = Transport.INTERNET.equals(transport);
        Set<Long> online = onlineIds(now);
        Set<Long> direct = new HashSet<>();
        for (Peer other : peers.values()) if (other.direct(now)) direct.add(other.id);
        Set<Long> want = new HashSet<>(Relay.targets(p, myId, direct, mesh, now));
        if (fromInternet) {
            // Only nearby phones without internet need the internet's voice, and only one online phone sends it.
            want.removeIf(to -> !Bridge.fromInternetTo(to, myId, online, mesh, now));
        }
        boolean up = !fromInternet && internet != null && Bridge.toInternet(p, myId, online, mesh, now);
        if (want.isEmpty() && !up) return;
        byte[] fwd = Packet.forwarded(encoded, myId);
        List<String> targets = new ArrayList<>();
        for (String l : nearby.links()) {
            if (l.equals(fromLink)) continue;
            Long to = linkPeer.get(l);
            if (to != null && want.contains(to)) targets.add(l);
        }
        if (!targets.isEmpty()) nearby.send(fwd, targets);
        // A Wi-Fi broadcast already reached everyone on that Wi-Fi, so never send it back there.
        if (!Transport.WIFI.equals(transport)) {
            for (Peer other : peers.values()) {
                if (now - other.lastWifi < PEER_TIMEOUT_MS && want.contains(other.id)) {
                    wifi.send(fwd);
                    break;
                }
            }
        }
        // Voice from a nearby phone with no internet goes up to the team far away.
        if (up) internet.send(fwd, p.type == Packet.AUDIO);
    }

    private Set<Long> onlineIds(long now) {
        Set<Long> out = new HashSet<>();
        for (Peer other : peers.values()) if (other.internet(now)) out.add(other.id);
        return out;
    }

    /** The server's list of who is online on this team channel changed. */
    private void onMembers(Map<Long, String> members) {
        post(() -> {
            if (!running) return;
            for (Peer p : peers.values()) p.online = members.containsKey(p.id);
            for (Map.Entry<Long, String> m : members.entrySet()) {
                if (m.getKey() == null || m.getKey() == myId) continue;
                Peer p = peer(m.getKey());
                p.online = true;
                if (p.name.isEmpty() && m.getValue() != null) p.name = m.getValue();
            }
            sendHello();
            changed();
        });
    }

    private void voice(Packet p, Peer peer, short[] pcm, String transport, long now) {
        Floor.Result r = floor.remote(p.sender, now);
        if (r == Floor.Result.YIELD) {
            // We both pressed at the same moment and they keep the channel.
            stopTalkingNow();
            Observer o = observer;
            if (o != null) o.onError((peer.name.isEmpty() ? "Someone" : peer.name) + " started talking at the same moment, so you were stopped. Try again when they finish.");
        } else if (r != Floor.Result.OK) {
            return;
        }
        if (speakerId != p.sender || speakerBurst != p.burst || incoming == null) {
            finishIncoming(false);
            speakerId = p.sender;
            speakerBurst = p.burst;
            incoming = new ClipStore.Recording(peer.name, false, System.currentTimeMillis());
            clips.stop();
            // Sound that came through other phones arrives less evenly, so wait a little longer before playing.
            // Internet sound comes four packets at a time with more jitter, so it waits longer still.
            audio.beginBurst(p.hops, Transport.INTERNET.equals(transport));
        }
        if (pcm != null) {
            audio.play(pcm);
            incoming.add(pcm);
        }
    }

    private void finishIncoming(boolean roger) {
        if (speakerId == 0 && incoming == null) return;
        if (roger) audio.play(Audio.rogerBeep());
        if (incoming != null && clips.save(incoming) != null) clipsVersion++;
        incoming = null;
        speakerId = 0;
        changed();
    }

    private void tick() {
        if (!running) return;
        long now = SystemClock.elapsedRealtime();
        // Their "over" got lost: the channel frees itself after a short silence.
        if (speakerId != 0 && floor.speaker(now) == 0) finishIncoming(true);
        boolean removed = false;
        for (Iterator<Peer> it = peers.values().iterator(); it.hasNext(); ) {
            Peer p = it.next();
            if (!p.alive(now)) {
                it.remove();
                mesh.forget(p.id);
                removed = true;
            }
        }
        if (removed) changed();
    }

    private Peer peer(long id) {
        Peer p = peers.get(id);
        if (p == null) {
            p = new Peer(id);
            peers.put(id, p);
        }
        return p;
    }

    // ---------------- state for the screen ----------------

    private void changed() {
        if (emitScheduled) return;
        emitScheduled = true;
        try {
            exec.schedule(() -> {
                emitScheduled = false;
                emitNow();
            }, 60, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            emitScheduled = false; // shutting down
        }
    }

    private void emitNow() {
        Observer o = observer;
        if (o != null) o.onState(snapshot());
    }

    JSONObject snapshot() {
        JSONObject s = new JSONObject();
        try {
            long now = SystemClock.elapsedRealtime();
            s.put("joined", running);
            s.put("channel", channel);
            s.put("name", name);
            s.put("internet", internet != null);
            s.put("myId", Channel.idToHex(myId));
            s.put("talking", talking);
            if (speakerId != 0) {
                Peer sp = peers.get(speakerId);
                JSONObject spk = new JSONObject();
                spk.put("id", Channel.idToHex(speakerId));
                spk.put("name", sp == null ? "" : sp.name);
                s.put("speaker", spk);
            } else {
                s.put("speaker", JSONObject.NULL);
            }
            JSONArray list = new JSONArray();
            for (Peer p : peers.values()) {
                if (!p.alive(now)) continue;
                JSONObject o = new JSONObject();
                o.put("id", Channel.idToHex(p.id));
                o.put("name", p.name);
                JSONArray via = new JSONArray();
                if (!p.nearbyLinks.isEmpty()) via.put("nearby");
                if (now - p.lastWifi < PEER_TIMEOUT_MS) via.put("wifi");
                if (p.internet(now)) via.put("internet");
                if (via.length() == 0) via.put("relay");
                o.put("via", via);
                o.put("hops", p.direct(now) ? 0 : p.relayHops);
                list.put(o);
            }
            s.put("peers", list);
            JSONObject t = new JSONObject();
            t.put("nearby", nearbyStatus);
            t.put("wifi", wifiStatus);
            if (internet != null) t.put("internet", internetStatus);
            s.put("transports", t);
            s.put("clipsVersion", clipsVersion);
            String playing = clips.playingId();
            s.put("playingClipId", playing == null ? JSONObject.NULL : playing);
        } catch (Exception e) {
            Log.w(TAG, "snapshot", e);
        }
        return s;
    }

    /** The state, read on the engine thread. */
    JSONObject state() {
        JSONObject s = call(this::snapshot, null);
        if (s != null) return s;
        JSONObject fallback = new JSONObject();
        try {
            fallback.put("joined", running);
            fallback.put("channel", channel);
            fallback.put("name", name);
            fallback.put("talking", false);
            fallback.put("speaker", JSONObject.NULL);
            fallback.put("peers", new JSONArray());
        } catch (Exception ignored) {
            // can't happen with these values
        }
        return fallback;
    }

    // ---------------- engine thread helpers ----------------

    private void post(Runnable r) {
        try {
            exec.execute(() -> {
                try {
                    r.run();
                } catch (Exception e) {
                    Log.w(TAG, "engine", e);
                }
            });
        } catch (Exception e) {
            // shutting down
        }
    }

    private <T> T call(java.util.concurrent.Callable<T> c, T fallback) {
        try {
            return exec.submit(c).get(2, TimeUnit.SECONDS);
        } catch (Exception e) {
            Log.w(TAG, "call", e);
            return fallback;
        }
    }
}
