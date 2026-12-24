package com.thecreativeshadow.talk.core;

import java.util.Collection;
import java.util.Set;

/**
 * A phone with internet joins the nearby group (Bluetooth and Wi-Fi) to the people far away:
 * it passes voice that came over the internet on to nearby phones that have no internet, and
 * voice from nearby phones with no internet up to the internet.
 *
 * Rules, so nothing is sent twice for no reason:
 * - Never send something back to the internet that came from the internet (everyone online has it).
 * - Never send the internet's voice to a nearby phone that is online itself (it has it already).
 * - Never upload the voice of a phone that is online itself (it sent it already).
 * - When several phones with internet could pass the same thing on, only the one with the lowest
 *   id does (every phone works this out the same way from the group's hellos). If they don't know
 *   enough yet, they all pass it on and the far phones drop the extra copies (Dedupe).
 * - Hellos never go over the internet: who is online comes from the server instead, which saves
 *   the free plan's message allowance.
 */
public final class Bridge {
    private Bridge() {}

    /**
     * Should I (`me`, online) pass `p`, which reached me from a nearby phone (not the internet), on to the internet?
     * `online` is everyone the server says is on the channel's internet side.
     */
    public static boolean toInternet(Packet p, long me, Set<Long> online, Mesh mesh, long now) {
        if (p.type == Packet.HELLO || p.ttl <= 0 || p.sender == me) return false;
        if (online.contains(p.sender) || online.contains(p.relay)) return false;
        return lowestOnlineNeighbour(p.relay, me, online, mesh, now);
    }

    /**
     * Should I (`me`, online) pass `p`, which reached me over the internet, to nearby phone `to`?
     * Relay.targets has already said `to` couldn't have it over Bluetooth or Wi-Fi.
     */
    public static boolean fromInternetTo(long to, long me, Set<Long> online, Mesh mesh, long now) {
        if (online.contains(to)) return false;
        return lowestOnlineNeighbour(to, me, online, mesh, now);
    }

    /** Am I the online phone with the lowest id among those that hear `phone` directly? */
    static boolean lowestOnlineNeighbour(long phone, long me, Set<Long> online, Mesh mesh, long now) {
        Collection<Long> heard = mesh.neighbours(phone, now);
        if (heard == null) return true; // don't know yet: better twice than never
        for (Long other : heard) {
            if (other == null || other == me || !online.contains(other)) continue;
            if (Long.compareUnsigned(other, me) < 0) return false;
        }
        return true;
    }
}
