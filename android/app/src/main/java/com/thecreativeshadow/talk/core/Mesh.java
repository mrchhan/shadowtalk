package com.thecreativeshadow.talk.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Knows which phones hear each other directly, so a phone only passes a message on to someone
 * who couldn't have heard it from the sender. In a home where everyone hears everyone, nothing is relayed.
 */
public final class Mesh {
    /** A phone not heard from for this long is treated as gone. */
    public static final long TIMEOUT_MS = 7000;

    private static final class Info {
        Set<Long> neighbours = new HashSet<>();
        long updated;
    }

    private final Map<Long, Info> others = new HashMap<>();

    /** A HELLO from `id` listing the phones it hears directly. */
    public synchronized void hello(long id, Collection<Long> neighbours, long now) {
        Info info = others.get(id);
        if (info == null) {
            info = new Info();
            others.put(id, info);
        }
        info.neighbours = new HashSet<>(neighbours);
        info.updated = now;
    }

    public synchronized void forget(long id) {
        others.remove(id);
    }

    /** Should a message that started at `origin` be passed on to `to`? */
    public synchronized boolean shouldForward(long origin, long to, long now) {
        if (to == origin) return false;
        Info info = others.get(to);
        if (info == null || now - info.updated > TIMEOUT_MS) return true; // don't know what it hears: pass it on
        return !info.neighbours.contains(origin);
    }

    /** Ids whose last HELLO is older than the timeout. */
    public synchronized List<Long> expired(long now) {
        List<Long> out = new ArrayList<>();
        for (Map.Entry<Long, Info> e : others.entrySet()) if (now - e.getValue().updated > TIMEOUT_MS) out.add(e.getKey());
        return out;
    }

    public synchronized void clear() {
        others.clear();
    }
}
