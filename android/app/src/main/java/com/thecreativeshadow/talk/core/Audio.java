package com.thecreativeshadow.talk.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Small sound helpers: rates, downsampling, tones and WAV files. */
public final class Audio {
    /** Voice goes on the air at 8 kHz mono, 40 ms per packet. */
    public static final int RATE = 8000;
    public static final int FRAME_MS = 40;
    public static final int FRAME_SAMPLES = RATE * FRAME_MS / 1000; // 320

    private Audio() {}

    /** Average every `factor` samples into one (a simple low-pass and downsample, e.g. 16 kHz to 8 kHz). */
    public static short[] downsample(short[] in, int length, int factor) {
        if (factor <= 1) {
            short[] copy = new short[length];
            System.arraycopy(in, 0, copy, 0, length);
            return copy;
        }
        int n = length / factor;
        short[] out = new short[n];
        for (int i = 0; i < n; i++) {
            int sum = 0;
            for (int k = 0; k < factor; k++) sum += in[i * factor + k];
            out[i] = (short) (sum / factor);
        }
        return out;
    }

    /** A soft sine beep, faded in and out so it doesn't click. */
    public static short[] tone(int hz, int ms, double volume) {
        int n = RATE * ms / 1000;
        short[] out = new short[n];
        int fade = Math.max(1, Math.min(n / 4, RATE / 200));
        for (int i = 0; i < n; i++) {
            double env = Math.min(1.0, Math.min(i, n - 1 - i) / (double) fade);
            out[i] = (short) (Math.sin(2 * Math.PI * hz * i / RATE) * 32767 * volume * env);
        }
        return out;
    }

    /** The "roger" beep played when someone lets go of their button. */
    public static short[] rogerBeep() {
        short[] a = tone(1400, 70, 0.25);
        short[] b = tone(1000, 90, 0.25);
        short[] out = new short[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** 44-byte header of a 16-bit mono PCM WAV file. */
    public static byte[] wavHeader(int dataBytes, int rate) {
        ByteBuffer b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[] {'R', 'I', 'F', 'F'}).putInt(36 + dataBytes).put(new byte[] {'W', 'A', 'V', 'E'});
        b.put(new byte[] {'f', 'm', 't', ' '}).putInt(16).putShort((short) 1).putShort((short) 1);
        b.putInt(rate).putInt(rate * 2).putShort((short) 2).putShort((short) 16);
        b.put(new byte[] {'d', 'a', 't', 'a'}).putInt(dataBytes);
        return b.array();
    }

    public static byte[] toLittleEndian(short[] pcm, int length) {
        ByteBuffer b = ByteBuffer.allocate(length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < length; i++) b.putShort(pcm[i]);
        return b.array();
    }
}
