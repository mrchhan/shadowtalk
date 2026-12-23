package com.thecreativeshadow.talk.core;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * One Shadow Talk message on the air. The same bytes go over Bluetooth (Nearby Connections)
 * and Wi-Fi (UDP broadcast), so phones can relay between the two.
 *
 * Layout (big-endian): 'S' 'T' | version | type | ttl | channel hash (4) | sender (8) | seq (4) | burst (4) | body
 */
public final class Packet {
    public static final byte VERSION = 1;
    public static final int HEADER = 25;
    /** Hops a message may still be passed on by another phone. 1 = one relay. */
    public static final byte START_TTL = 1;

    public static final byte HELLO = 1;      // body: name, neighbour ids
    public static final byte TALK_START = 2; // body: name
    public static final byte AUDIO = 3;      // body: mu-law samples
    public static final byte TALK_END = 4;   // body: empty
    public static final byte BYE = 5;        // body: empty

    public final byte type;
    public final byte ttl;
    public final int channel;
    public final long sender;
    public final int seq;
    public final int burst;
    public final byte[] body;

    public Packet(byte type, byte ttl, int channel, long sender, int seq, int burst, byte[] body) {
        this.type = type;
        this.ttl = ttl;
        this.channel = channel;
        this.sender = sender;
        this.seq = seq;
        this.burst = burst;
        this.body = body == null ? new byte[0] : body;
    }

    public byte[] encode() {
        ByteBuffer b = ByteBuffer.allocate(HEADER + body.length);
        b.put((byte) 'S').put((byte) 'T').put(VERSION).put(type).put(ttl);
        b.putInt(channel).putLong(sender).putInt(seq).putInt(burst);
        b.put(body);
        return b.array();
    }

    /** Returns null for anything that isn't a Shadow Talk packet of this version. */
    public static Packet decode(byte[] data, int length) {
        if (data == null || length < HEADER || length > data.length) return null;
        if (data[0] != 'S' || data[1] != 'T' || data[2] != VERSION) return null;
        ByteBuffer b = ByteBuffer.wrap(data, 0, length);
        b.position(3);
        byte type = b.get();
        if (type < HELLO || type > BYE) return null;
        byte ttl = b.get();
        int channel = b.getInt();
        long sender = b.getLong();
        int seq = b.getInt();
        int burst = b.getInt();
        byte[] body = new byte[length - HEADER];
        b.get(body);
        return new Packet(type, ttl, channel, sender, seq, burst, body);
    }

    public static Packet decode(byte[] data) {
        return data == null ? null : decode(data, data.length);
    }

    /** A copy of encoded packet bytes with the ttl lowered by one, for passing on. */
    public static byte[] forwarded(byte[] encoded) {
        byte[] copy = encoded.clone();
        copy[4] = (byte) (copy[4] - 1);
        return copy;
    }

    // ----- bodies -----

    public static byte[] nameBody(String name) {
        byte[] n = cut(name);
        ByteBuffer b = ByteBuffer.allocate(1 + n.length);
        b.put((byte) n.length).put(n);
        return b.array();
    }

    public static byte[] helloBody(String name, List<Long> neighbours) {
        byte[] n = cut(name);
        int count = Math.min(neighbours.size(), 32);
        ByteBuffer b = ByteBuffer.allocate(1 + n.length + 1 + count * 8);
        b.put((byte) n.length).put(n).put((byte) count);
        for (int i = 0; i < count; i++) b.putLong(neighbours.get(i));
        return b.array();
    }

    /** Name from a HELLO or TALK_START body, or "" if missing. */
    public String name() {
        if (body.length < 1) return "";
        int len = body[0] & 0xFF;
        if (1 + len > body.length) return "";
        return new String(body, 1, len, StandardCharsets.UTF_8);
    }

    /** Neighbour ids from a HELLO body. */
    public List<Long> neighbours() {
        List<Long> out = new ArrayList<>();
        if (type != HELLO || body.length < 1) return out;
        int len = body[0] & 0xFF;
        int pos = 1 + len;
        if (pos >= body.length) return out;
        int count = body[pos] & 0xFF;
        ByteBuffer b = ByteBuffer.wrap(body);
        b.position(pos + 1);
        for (int i = 0; i < count && b.remaining() >= 8; i++) out.add(b.getLong());
        return out;
    }

    /** Names are cut to 48 bytes so a packet always fits easily. */
    private static byte[] cut(String name) {
        byte[] n = (name == null ? "" : name).getBytes(StandardCharsets.UTF_8);
        if (n.length <= 48) return n;
        // Don't cut a character in half: back off to the start of a UTF-8 character.
        int end = 48;
        while (end > 0 && (n[end] & 0xC0) == 0x80) end--;
        byte[] out = new byte[end];
        System.arraycopy(n, 0, out, 0, end);
        return out;
    }
}
