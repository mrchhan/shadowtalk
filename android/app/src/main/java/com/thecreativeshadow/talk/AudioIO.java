package com.thecreativeshadow.talk;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.util.Log;
import com.thecreativeshadow.talk.core.Audio;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Microphone in, loudspeaker out. Voice is handled as 8 kHz mono, 40 ms frames (see core.Audio). */
final class AudioIO {
    private static final String TAG = "ShadowTalkAudio";
    /** A frame holding nothing: tells the player a burst has started, so it waits for a little buffer. */
    private static final short[] BURST_MARK = new short[0];

    interface FrameSink {
        /** One 40 ms frame of microphone sound at 8 kHz. Called on the recording thread. */
        void onFrame(short[] pcm8k);
    }

    // ---------- recording ----------

    private volatile boolean recording;
    private Thread recordThread;

    /** Start the microphone. Returns false if no microphone setting worked. */
    @SuppressLint("MissingPermission") // checked before join; the screen asks for it.
    synchronized boolean startRecording(FrameSink sink) {
        if (recording) return true;
        int[] rates = {8000, 16000, 48000};
        AudioRecord rec = null;
        int factor = 1;
        for (int rate : rates) {
            int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) continue;
            try {
                AudioRecord r = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, Math.max(min, rate / 5 * 2));
                if (r.getState() == AudioRecord.STATE_INITIALIZED) {
                    rec = r;
                    factor = rate / Audio.RATE;
                    break;
                }
                r.release();
            } catch (Exception e) {
                Log.w(TAG, "rate " + rate, e);
            }
        }
        if (rec == null) return false;
        final AudioRecord r = rec;
        final int f = factor;
        try {
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor ns = NoiseSuppressor.create(r.getAudioSessionId());
                if (ns != null) ns.setEnabled(true);
            }
            if (AutomaticGainControl.isAvailable()) {
                AutomaticGainControl agc = AutomaticGainControl.create(r.getAudioSessionId());
                if (agc != null) agc.setEnabled(true);
            }
        } catch (Exception e) {
            Log.w(TAG, "effects", e);
        }
        recording = true;
        recordThread = new Thread(() -> {
            short[] buf = new short[Audio.FRAME_SAMPLES * f];
            try {
                r.startRecording();
                while (recording) {
                    int got = 0;
                    while (recording && got < buf.length) {
                        int n = r.read(buf, got, buf.length - got);
                        if (n < 0) throw new IllegalStateException("microphone read failed: " + n);
                        if (n == 0) {
                            Thread.sleep(5);
                            continue;
                        }
                        got += n;
                    }
                    if (got < buf.length) break; // stopped mid-frame
                    sink.onFrame(Audio.downsample(buf, got, f));
                }
            } catch (Exception e) {
                Log.w(TAG, "record", e);
            } finally {
                try { r.stop(); } catch (Exception ignored) { }
                r.release();
            }
        }, "shadowtalk-mic");
        recordThread.setPriority(Thread.MAX_PRIORITY);
        recordThread.start();
        return true;
    }

    synchronized void stopRecording() {
        recording = false;
        Thread t = recordThread;
        recordThread = null;
        if (t != null) {
            try { t.join(300); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
    }

    // ---------- playback ----------

    private final LinkedBlockingQueue<short[]> queue = new LinkedBlockingQueue<>();
    private volatile boolean playing;
    private Thread playThread;

    synchronized void startPlayer() {
        if (playing) return;
        playing = true;
        playThread = new Thread(this::playLoop, "shadowtalk-speaker");
        playThread.setPriority(Thread.MAX_PRIORITY);
        playThread.start();
    }

    synchronized void stopPlayer() {
        playing = false;
        queue.clear();
        Thread t = playThread;
        playThread = null;
        if (t != null) {
            t.interrupt();
            try { t.join(300); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
    }

    /** Frames to collect before a burst starts playing (set by beginBurst). */
    private volatile int burstFrames = 2;

    /**
     * Someone started talking: buffer a little before playing to ride out Wi-Fi and Bluetooth jitter.
     * `hops` is how many phones the sound passed through; each one adds a frame (40 ms) of buffer, up to 3.
     */
    void beginBurst(int hops) {
        beginBurst(hops, false);
    }

    /**
     * Same, for sound that may have come over the internet: it arrives four frames (160 ms) at a time,
     * with more jitter, so wait for 8 frames (320 ms) first.
     */
    void beginBurst(int hops, boolean internet) {
        int frames = 2 + Math.max(0, Math.min(hops, 3));
        burstFrames = internet ? Math.max(frames, INTERNET_FRAMES) : frames;
        queue.offer(BURST_MARK);
    }

    static final int INTERNET_FRAMES = 8;

    void play(short[] pcm8k) {
        // Don't let a backlog build up (more than ~1.2 s): drop the oldest sound instead of falling behind.
        while (queue.size() > 30) queue.poll();
        queue.offer(pcm8k);
    }

    void clearPlayback() {
        queue.clear();
    }

    private void playLoop() {
        int min = AudioTrack.getMinBufferSize(Audio.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack track = new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder()
                // Media usage plays on the loudspeaker, like a walkie-talkie, not the earpiece.
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build())
            .setAudioFormat(new AudioFormat.Builder()
                .setSampleRate(Audio.RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build())
            .setBufferSizeInBytes(Math.max(min, Audio.RATE / 5 * 2))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build();
        try {
            track.play();
            while (playing) {
                short[] frame = queue.poll(500, TimeUnit.MILLISECONDS);
                if (frame == null) continue;
                if (frame == BURST_MARK) {
                    // Wait for a couple of frames (80 ms, more for relayed sound), or a little longer at most.
                    int frames = burstFrames;
                    long until = System.currentTimeMillis() + frames * 40L + 70;
                    while (playing && queue.size() < frames && System.currentTimeMillis() < until) Thread.sleep(10);
                    continue;
                }
                track.write(frame, 0, frame.length);
            }
        } catch (InterruptedException ignored) {
            // stopping
        } catch (Exception e) {
            Log.w(TAG, "play", e);
        } finally {
            try { track.stop(); } catch (Exception ignored) { }
            track.release();
        }
    }
}
