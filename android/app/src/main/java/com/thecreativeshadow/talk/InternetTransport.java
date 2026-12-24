package com.thecreativeshadow.talk;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import com.thecreativeshadow.talk.core.Batch;

/**
 * Talk to team members far away over the internet, through a relay server (see CloudLink).
 * Voice packets go four at a time (160 ms) to save the server's message allowance; everything
 * else goes at once. Runs next to Bluetooth and Wi-Fi, never instead of them.
 */
final class InternetTransport implements Transport {
    static final String LINK = "i";
    /** Voice packets per internet message. */
    static final int AUDIO_PER_MESSAGE = 4;
    /** Send a part-filled message after this long anyway. */
    static final long FLUSH_MS = 200;

    interface Members {
        void onMembers(Map<Long, String> members);
    }

    private final CloudLink link;
    private final Listener listener;
    private final Members members;
    private final ScheduledExecutorService timer;
    private final List<byte[]> pending = new ArrayList<>();
    private ScheduledFuture<?> flush;
    private volatile boolean running;

    InternetTransport(CloudLink link, Listener listener, Members members, ScheduledExecutorService timer) {
        this.link = link;
        this.listener = listener;
        this.members = members;
        this.timer = timer;
    }

    @Override
    public void start() {
        running = true;
        listener.onStatus(INTERNET, "connecting");
        link.start(new CloudLink.Listener() {
            @Override
            public void onFrame(byte[] data) {
                if (!running) return;
                for (byte[] p : Batch.unpack(data)) listener.onBytes(INTERNET, LINK, p, p.length);
            }

            @Override
            public void onMembers(Map<Long, String> m) {
                if (running) members.onMembers(m);
            }

            @Override
            public void onStatus(String status) {
                if (running) listener.onStatus(INTERNET, status);
            }
        });
    }

    @Override
    public void stop() {
        synchronized (this) {
            flushNow();
            running = false;
        }
        link.stop();
    }

    /** Send one packet to everyone online on the channel. Safe from any thread. */
    synchronized void send(byte[] packet, boolean audio) {
        if (!running) return;
        pending.add(packet);
        if (!audio || pending.size() >= AUDIO_PER_MESSAGE) {
            flushNow();
        } else if (flush == null) {
            try {
                flush = timer.schedule(() -> {
                    synchronized (InternetTransport.this) {
                        flush = null;
                        flushNow();
                    }
                }, FLUSH_MS, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                flushNow(); // timer shutting down
            }
        }
    }

    private void flushNow() {
        if (flush != null) {
            flush.cancel(false);
            flush = null;
        }
        if (pending.isEmpty()) return;
        byte[] frame = pending.size() == 1 ? pending.get(0) : Batch.pack(pending);
        pending.clear();
        link.send(frame);
    }

    void setToken(String token) {
        link.setToken(token);
    }

    void uploadClip(java.io.File wav, org.json.JSONObject meta) {
        link.uploadClip(wav, meta);
    }
}
