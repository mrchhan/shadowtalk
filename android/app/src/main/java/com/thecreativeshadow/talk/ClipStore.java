package com.thecreativeshadow.talk;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.util.Log;
import com.thecreativeshadow.talk.core.Audio;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;

/**
 * The last few messages, kept on this phone (app storage), so someone who missed a call can play it
 * again. Each message is a WAV file plus a small JSON file with who said it. On a team channel the
 * engine also uploads your own messages for the team's 24-hour replay; on a channel code nothing leaves the phone.
 */
final class ClipStore {
    static final int KEEP = 10;
    /** Two minutes at most per message. */
    static final int MAX_SAMPLES = Audio.RATE * 120;
    private static final String TAG = "ShadowTalkClips";

    interface PlaybackListener {
        void onPlaybackChanged(String playingId);
    }

    /** Sound gathered while someone talks. */
    static final class Recording {
        final String name;
        final boolean fromMe;
        final long startedAt;
        short[] pcm = new short[Audio.RATE * 4];
        int length;

        Recording(String name, boolean fromMe, long startedAt) {
            this.name = name;
            this.fromMe = fromMe;
            this.startedAt = startedAt;
        }

        void add(short[] frame) {
            if (length + frame.length > MAX_SAMPLES) return;
            if (length + frame.length > pcm.length) pcm = Arrays.copyOf(pcm, Math.min(MAX_SAMPLES, pcm.length * 2 + frame.length));
            System.arraycopy(frame, 0, pcm, length, frame.length);
            length += frame.length;
        }

        long durationMs() {
            return length * 1000L / Audio.RATE;
        }
    }

    private static ClipStore instance;

    /** One store per app, shared by the engine and the screen. */
    static synchronized ClipStore get(Context context) {
        if (instance == null) instance = new ClipStore(context.getApplicationContext());
        return instance;
    }

    private final File dir;
    private volatile PlaybackListener listener;
    private MediaPlayer player;
    private String playingId;

    private ClipStore(Context context) {
        this.dir = new File(context.getFilesDir(), "talk-clips");
        if (!dir.exists() && !dir.mkdirs()) Log.w(TAG, "could not make " + dir);
    }

    void setListener(PlaybackListener l) {
        listener = l;
    }

    private void tell(String id) {
        PlaybackListener l = listener;
        if (l != null) l.onPlaybackChanged(id);
    }

    /** Save a finished message (very short presses are skipped) and keep only the newest ten. Returns its id, or null. */
    synchronized String save(Recording r) {
        if (r == null || r.durationMs() < 300) return null;
        String id = r.startedAt + "-" + (r.fromMe ? "me" : "them");
        try {
            byte[] data = Audio.toLittleEndian(r.pcm, r.length);
            try (FileOutputStream out = new FileOutputStream(new File(dir, id + ".wav"))) {
                out.write(Audio.wavHeader(data.length, Audio.RATE));
                out.write(data);
            }
            JSONObject meta = new JSONObject();
            meta.put("id", id);
            meta.put("name", r.name);
            meta.put("fromMe", r.fromMe);
            meta.put("startedAt", r.startedAt);
            meta.put("durationMs", r.durationMs());
            try (FileOutputStream out = new FileOutputStream(new File(dir, id + ".json"))) {
                out.write(meta.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception e) {
            Log.w(TAG, "save", e);
            return null;
        }
        prune();
        return id;
    }

    File wavFile(String id) {
        return new File(dir, id + ".wav");
    }

    /** The saved details of one message (name, startedAt, durationMs, fromMe), or an empty object. */
    synchronized JSONObject meta(String id) {
        for (JSONObject o : list()) if (id.equals(o.optString("id"))) return o;
        return new JSONObject();
    }

    /** Newest first. */
    synchronized List<JSONObject> list() {
        List<JSONObject> out = new ArrayList<>();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".json"));
        if (files == null) return out;
        Arrays.sort(files, (a, b) -> b.getName().compareTo(a.getName()));
        for (File f : files) {
            try {
                byte[] bytes = new byte[(int) f.length()];
                try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                    int off = 0;
                    while (off < bytes.length) {
                        int n = in.read(bytes, off, bytes.length - off);
                        if (n < 0) break;
                        off += n;
                    }
                }
                out.add(new JSONObject(new String(bytes, StandardCharsets.UTF_8)));
            } catch (Exception e) {
                Log.w(TAG, "read " + f, e);
            }
        }
        return out;
    }

    synchronized void play(String id) {
        stop();
        if (id == null || !id.matches("[0-9]+-(me|them)")) return; // only our own file names
        File f = new File(dir, id + ".wav");
        if (!f.exists()) return;
        try {
            MediaPlayer p = new MediaPlayer();
            p.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build());
            p.setDataSource(f.getAbsolutePath());
            p.setOnCompletionListener(mp -> stop());
            p.prepare();
            p.start();
            player = p;
            playingId = id;
            tell(id);
        } catch (Exception e) {
            Log.w(TAG, "play", e);
            stop();
        }
    }

    synchronized void stop() {
        boolean was = playingId != null;
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) { }
            player.release();
            player = null;
        }
        playingId = null;
        if (was) tell(null);
    }

    synchronized String playingId() {
        return playingId;
    }

    private void prune() {
        File[] files = dir.listFiles((d, n) -> n.endsWith(".json"));
        if (files == null || files.length <= KEEP) return;
        Arrays.sort(files, (a, b) -> b.getName().compareTo(a.getName()));
        for (int i = KEEP; i < files.length; i++) {
            String base = files[i].getName().replace(".json", "");
            if (!files[i].delete()) Log.w(TAG, "delete " + files[i]);
            File wav = new File(dir, base + ".wav");
            if (wav.exists() && !wav.delete()) Log.w(TAG, "delete " + wav);
        }
    }
}
