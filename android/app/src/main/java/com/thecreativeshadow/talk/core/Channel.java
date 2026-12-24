package com.thecreativeshadow.talk.core;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Channel codes and phone ids. */
public final class Channel {
    private Channel() {}

    /** Upper case, letters and digits only, at most 12 characters (same rules as the app screen). */
    public static String normalize(String code) {
        if (code == null) return "";
        String s = code.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        return s.length() > 12 ? s.substring(0, 12) : s;
    }

    /** 32-bit FNV-1a hash of the code: tells phones on different channels apart. It is not a password. */
    public static int hash(String code) {
        int h = 0x811C9DC5;
        for (byte b : ("shadowtalk:" + normalize(code)).getBytes(StandardCharsets.UTF_8)) {
            h ^= (b & 0xFF);
            h *= 0x01000193;
        }
        return h;
    }

    public static String idToHex(long id) {
        return String.format(Locale.ROOT, "%016x", id);
    }

    public static long hexToId(String hex) {
        return Long.parseUnsignedLong(hex, 16);
    }

    public static String hashToHex(int hash) {
        return String.format(Locale.ROOT, "%08x", hash);
    }
}
