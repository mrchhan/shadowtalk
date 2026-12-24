package com.thecreativeshadow.talk.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** Remembers recent (sender, seq) pairs so a message that arrives twice (Bluetooth and Wi-Fi, or relayed) is used once. */
public final class Dedupe {
    private final int capacity;
    private final LinkedHashMap<Long, Boolean> seen;

    public Dedupe(int capacity) {
        this.capacity = capacity;
        this.seen = new LinkedHashMap<Long, Boolean>(capacity * 2, 0.75f, false) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, Boolean> eldest) {
                return size() > Dedupe.this.capacity;
            }
        };
    }

    static long key(long sender, int seq) {
        return sender * 0x9E3779B97F4A7C15L ^ (seq & 0xFFFFFFFFL) * 0xC2B2AE3D27D4EB4FL;
    }

    /** True the first time this (sender, seq) is seen, false for repeats. */
    public synchronized boolean firstTime(long sender, int seq) {
        return seen.put(key(sender, seq), Boolean.TRUE) == null;
    }

    public synchronized void clear() {
        seen.clear();
    }
}
