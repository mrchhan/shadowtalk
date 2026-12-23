package com.thecreativeshadow.talk.core;

/** G.711 mu-law: 16-bit voice samples squeezed into 8 bits each (telephone quality, 64 kbit/s at 8 kHz). */
public final class MuLaw {
    private static final int BIAS = 0x84;
    private static final int CLIP = 32635;
    private static final short[] DECODE = new short[256];

    static {
        for (int i = 0; i < 256; i++) {
            int u = ~i & 0xFF;
            int sign = u & 0x80;
            int exponent = (u >> 4) & 0x07;
            int mantissa = u & 0x0F;
            int sample = ((mantissa << 3) + BIAS) << exponent;
            sample -= BIAS;
            DECODE[i] = (short) (sign != 0 ? -sample : sample);
        }
    }

    private MuLaw() {}

    public static byte encode(short pcm) {
        int sample = pcm;
        int sign = (sample >> 8) & 0x80;
        if (sign != 0) sample = -sample;
        if (sample > CLIP) sample = CLIP;
        sample += BIAS;
        int exponent = 7;
        for (int mask = 0x4000; (sample & mask) == 0 && exponent > 0; mask >>= 1) exponent--;
        int mantissa = (sample >> (exponent + 3)) & 0x0F;
        return (byte) ~(sign | (exponent << 4) | mantissa);
    }

    public static short decode(byte ulaw) {
        return DECODE[ulaw & 0xFF];
    }

    public static byte[] encode(short[] pcm, int offset, int length) {
        byte[] out = new byte[length];
        for (int i = 0; i < length; i++) out[i] = encode(pcm[offset + i]);
        return out;
    }

    public static short[] decode(byte[] data, int offset, int length) {
        short[] out = new short[length];
        for (int i = 0; i < length; i++) out[i] = decode(data[offset + i]);
        return out;
    }
}
