package com.thecreativeshadow.talk;

import android.util.Log;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * One WebSocket to the internet relay that keeps itself connected: when the internet drops or
 * the server closes it, it tries again after 1, 2, 4 ... up to 30 seconds. Used by the CloudLinks.
 */
final class RelaySocket {
    private static final String TAG = "ShadowTalkNet";
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .build();

    interface Handler {
        /** Connected: send any join message now. */
        void onOpen(RelaySocket socket);

        void onText(String text);

        void onBinary(byte[] data);

        /** Lost (it will retry by itself unless `stop` was called). */
        void onDown(String reason);
    }

    interface UrlSource {
        /** The address to connect to now (it may carry a fresh sign-in token). */
        String url();
    }

    private final UrlSource url;
    private final Map<String, String> headers;
    private final Handler handler;
    private final ScheduledExecutorService timer;
    private volatile WebSocket ws;
    private volatile boolean running;
    private volatile boolean open;
    private int attempt;
    /** Each connection attempt gets a number; events from older attempts are ignored. */
    private volatile int generation;
    private ScheduledFuture<?> retry;

    RelaySocket(UrlSource url, Map<String, String> headers, Handler handler, ScheduledExecutorService timer) {
        this.url = url;
        this.headers = headers;
        this.handler = handler;
        this.timer = timer;
    }

    synchronized void start() {
        if (running) return;
        running = true;
        attempt = 0;
        connect();
    }

    synchronized void stop() {
        running = false;
        if (retry != null) retry.cancel(false);
        retry = null;
        generation++;
        WebSocket w = ws;
        ws = null;
        open = false;
        if (w != null) w.close(1000, "left");
    }

    boolean isOpen() {
        return open;
    }

    boolean sendText(String text) {
        WebSocket w = ws;
        return open && w != null && w.send(text);
    }

    boolean sendBinary(byte[] data) {
        WebSocket w = ws;
        return open && w != null && w.send(ByteString.of(data));
    }

    /** Close and connect again straight away (for example with a new sign-in token). */
    synchronized void reconnect() {
        if (!running) return;
        generation++;
        WebSocket w = ws;
        ws = null;
        open = false;
        if (w != null) w.cancel();
        attempt = 0;
        connect();
    }

    private synchronized void connect() {
        if (!running) return;
        retry = null;
        Request.Builder rb = new Request.Builder().url(url.url());
        if (headers != null) for (Map.Entry<String, String> h : headers.entrySet()) rb.header(h.getKey(), h.getValue());
        final int gen = ++generation;
        ws = CLIENT.newWebSocket(rb.build(), new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                if (gen != generation) return;
                ws = webSocket;
                open = true;
                synchronized (RelaySocket.this) {
                    attempt = 0;
                }
                handler.onOpen(RelaySocket.this);
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                if (gen == generation) handler.onText(text);
            }

            @Override
            public void onMessage(WebSocket webSocket, ByteString bytes) {
                if (gen == generation) handler.onBinary(bytes.toByteArray());
            }

            @Override
            public void onClosed(WebSocket webSocket, int code, String reason) {
                lost(gen, "closed " + code + " " + reason);
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                lost(gen, t == null ? "failed" : String.valueOf(t.getMessage()));
            }
        });
    }

    private void lost(int gen, String reason) {
        synchronized (this) {
            if (gen != generation) return;
            generation++;
            ws = null;
            open = false;
        }
        Log.i(TAG, "relay down: " + reason);
        if (!running) return;
        handler.onDown(reason);
        synchronized (this) {
            if (!running || retry != null) return;
            long delay = Math.min(30_000L, 1000L << Math.min(attempt, 5));
            attempt++;
            try {
                retry = timer.schedule(this::connect, delay, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                // shutting down
            }
        }
    }
}
