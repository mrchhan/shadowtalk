package com.thecreativeshadow.talk.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Mesh relay: decides who a phone passes a message on to, so voice hops from phone to phone and the
 * range grows with every phone in the group.
 *
 * Safe by design:
 * - No loops: each phone passes a message on only the first time it sees it (see Dedupe), and
 *   every copy carries a ttl that drops by one per hop, so it dies after Packet.MAX_HOPS phones.
 * - No echo: a message never goes back to its sender or to the phone it just came from, and a phone
 *   drops any copy of its own messages.
 * - No double playback: Dedupe also means a message heard twice (two routes, or Bluetooth and Wi-Fi) plays once.
 * - Keeps working when a relaying phone leaves: there is no fixed route. Every phone that hears the
 *   message helps, so if one phone goes, the others still pass it on if they can reach.
 */
public final class Relay {
    private Relay() {}

    /**
     * Which of `direct` (the phones I hear directly) should get a copy of `p`, a message I am seeing
     * for the first time. Empty when the message has used up its hops.
     */
    public static List<Long> targets(Packet p, long me, Collection<Long> direct, Mesh mesh, long now) {
        List<Long> out = new ArrayList<>();
        if (p.ttl <= 0 || p.sender == me) return out;
        for (Long to : direct) {
            if (to == null || to == me) continue;
            if (mesh.shouldForward(p.sender, p.relay, to, now)) out.add(to);
        }
        return out;
    }
}
