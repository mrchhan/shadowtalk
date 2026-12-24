package com.thecreativeshadow.talk.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Knows which phones hear each other directly (from the HELLO each phone sends every 2 seconds,
 * which is itself passed on through the mesh, so every phone learns the whole group).
 *
 * A phone only passes a message on to someone who couldn't already have it: not the sender, not the
 * phone it just came from, and not anyone who hears either of those two directly (they were sent a copy
 * already). In a home where everyone hears everyone, nothing is relayed; in a line of phones, each one
 * passes it to the next.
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

    /** The phones `id` said it hears directly, or null if its last hello is missing or too old. */
    public synchronized Set<Long> neighbours(long id, long now) {
        Info info = others.get(id);
        if (info == null || now - info.updated > TIMEOUT_MS) return null;
        return new HashSet<>(info.neighbours);
    }

    public synchronized void forget(long id) {
        others.remove(id);
    }

    /** Should a message that started at `origin` be passed on to `to`? (One hop: it came straight from origin.) */
    public synchronized boolean shouldForward(long origin, long to, long now) {
        return shouldForward(origin, origin, to, now);
    }

    /** Should a message that started at `origin`, and reached me from `prev`, be passed on to `to`? */
    public synchronized boolean shouldForward(long origin, long prev, long to, long now) {
        if (to == origin || to == prev) return false;
        Info info = others.get(to);
        if (info == null || now - info.updated > TIMEOUT_MS) return true; // don't know what it hears: pass it on
        return !info.neighbours.contains(origin) && !info.neighbours.contains(prev);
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
