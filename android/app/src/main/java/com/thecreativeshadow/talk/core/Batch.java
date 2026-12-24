package com.thecreativeshadow.talk.core;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Several packets in one internet message. Voice comes in 40 ms packets; over the internet they are
 * sent four at a time (160 ms) so a minute of talk costs a quarter of the messages on the server.
 *
 * Layout: 'S' 'B' | count | (length (2, big-endian) | packet bytes) x count
 */
public final class Batch {
    /** The most packets one internet message carries. */
    public static final int MAX = 8;

    private Batch() {}

    public static byte[] pack(List<byte[]> packets) {
        int count = Math.min(packets.size(), MAX);
        int size = 3;
        for (int i = 0; i < count; i++) size += 2 + packets.get(i).length;
        ByteBuffer b = ByteBuffer.allocate(size);
        b.put((byte) 'S').put((byte) 'B').put((byte) count);
        for (int i = 0; i < count; i++) {
            byte[] p = packets.get(i);
            b.putShort((short) p.length).put(p);
        }
        return b.array();
    }

    /** The packets inside, or the message itself if it is a single packet. Empty for junk. */
    public static List<byte[]> unpack(byte[] data) {
        List<byte[]> out = new ArrayList<>();
        if (data == null || data.length < 3) return out;
        if (data[0] != 'S' || data[1] != 'B') {
            if (data[0] == 'S' && data[1] == 'T') out.add(data);
            return out;
        }
        int count = data[2] & 0xFF;
        if (count > MAX) return out;
        ByteBuffer b = ByteBuffer.wrap(data);
        b.position(3);
        for (int i = 0; i < count; i++) {
            if (b.remaining() < 2) return new ArrayList<>();
            int len = b.getShort() & 0xFFFF;
            if (len > b.remaining()) return new ArrayList<>();
            byte[] p = new byte[len];
            b.get(p);
            out.add(p);
        }
        return out;
    }
}
