package com.thecreativeshadow.talk.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

/** Internet messages (Batch) and the bridge between nearby phones and the internet (Bridge). */
public class BridgeTest {

    @Test
    public void batchRoundTrip() {
        List<byte[]> in = Arrays.asList(new byte[] {'S', 'T', 1}, new byte[] {'S', 'T', 2, 3}, new byte[0]);
        List<byte[]> out = Batch.unpack(Batch.pack(in));
        assertEquals(3, out.size());
        for (int i = 0; i < 3; i++) assertArrayEquals(in.get(i), out.get(i));
    }

    @Test
    public void batchPassesASinglePacketThroughAndDropsJunk() {
        byte[] one = new Packet(Packet.TALK_END, (byte) 1, 9, 1, 1, 0, null).encode();
        assertEquals(1, Batch.unpack(one).size());
        assertEquals(0, Batch.unpack("hello".getBytes()).size());
        byte[] cut = Batch.pack(Arrays.asList(new byte[] {1, 2, 3, 4}));
        assertEquals(0, Batch.unpack(Arrays.copyOf(cut, cut.length - 1)).size());
        assertEquals(0, Batch.unpack(null).size());
    }

    // ---------------- a small group of phones, some with internet ----------------

    /** Phones 1..n. `link` = they hear each other over Bluetooth or Wi-Fi. `online` = on the team's internet channel. */
    static final class Group {
        final int n;
        final Set<Long>[] links;
        final Set<Long> online = new HashSet<>();
        final Mesh[] mesh;
        final Dedupe[] dedupe;
        final int[] played;
        int uploads;
        int seq;

        @SuppressWarnings("unchecked")
        Group(int n) {
            this.n = n;
            links = new Set[n + 1];
            mesh = new Mesh[n + 1];
            dedupe = new Dedupe[n + 1];
            played = new int[n + 1];
            for (int i = 1; i <= n; i++) {
                links[i] = new HashSet<>();
                mesh[i] = new Mesh();
                dedupe[i] = new Dedupe(1024);
            }
        }

        Group link(long a, long b) {
            links[(int) a].add(b);
            links[(int) b].add(a);
            return this;
        }

        Group online(long... ids) {
            for (long id : ids) online.add(id);
            return this;
        }

        /** What phone `id` hears directly: its nearby links, and everyone online if it is online. */
        Set<Long> direct(long id) {
            Set<Long> d = new HashSet<>(links[(int) id]);
            if (online.contains(id)) for (Long o : online) if (o != id) d.add(o);
            return d;
        }

        /** Every phone's hello spreads over Bluetooth and Wi-Fi only (never over the internet). */
        Group hellos(long now) {
            for (int i = 1; i <= n; i++) {
                long from = i;
                Set<Long> seen = new HashSet<>();
                Deque<Long> q = new ArrayDeque<>(links[i]);
                while (!q.isEmpty()) {
                    long at = q.poll();
                    if (at == from || !seen.add(at)) continue;
                    mesh[(int) at].hello(from, direct(from), now);
                    q.addAll(links[(int) at]);
                }
            }
            return this;
        }

        /** Phone `who` says one word. */
        Group speak(long who, long now) {
            Packet p = new Packet(Packet.AUDIO, Packet.START_TTL, 9, who, ++seq, 1, new byte[] {1});
            byte[] enc = p.encode();
            Deque<Object[]> q = new ArrayDeque<>();
            for (Long to : links[(int) who]) q.add(new Object[] {to, enc, false});
            if (online.contains(who)) {
                uploads++;
                for (Long to : online) if (to != who) q.add(new Object[] {to, enc, true});
            }
            while (!q.isEmpty()) {
                Object[] m = q.poll();
                long me = (Long) m[0];
                byte[] data = (byte[]) m[1];
                boolean viaInternet = (Boolean) m[2];
                Packet got = Packet.decode(data);
                if (got.sender == me || !dedupe[(int) me].firstTime(got.sender, got.seq)) continue;
                played[(int) me]++;
                if (got.ttl <= 0) continue;
                // The same choices TalkEngine.forward makes.
                Set<Long> want = new HashSet<>(Relay.targets(got, me, direct(me), mesh[(int) me], now));
                boolean meOnline = online.contains(me);
                if (viaInternet) want.removeIf(to -> !Bridge.fromInternetTo(to, me, online, mesh[(int) me], now));
                boolean up = !viaInternet && meOnline && Bridge.toInternet(got, me, online, mesh[(int) me], now);
                byte[] fwd = Packet.forwarded(data, me);
                for (Long to : want) if (links[(int) me].contains(to)) q.add(new Object[] {to, fwd, false});
                if (up) {
                    uploads++;
                    for (Long to : online) if (to != me) q.add(new Object[] {to, fwd, true});
                }
            }
            return this;
        }
    }

    @Test
    public void onlinePhonesHearEachOtherFarApart() {
        Group g = new Group(2).online(1, 2).hellos(0);
        g.speak(1, 10);
        assertEquals(1, g.played[2]);
        assertEquals(1, g.uploads);
    }

    @Test
    public void phoneWithInternetCarriesTheFarVoiceToNearbyPhonesWithout() {
        // 1 is far away online. 2 is at home online. 3 is at home with no internet, next to 2.
        Group g = new Group(3).online(1, 2).link(2, 3).hellos(0);
        g.speak(1, 10);
        assertEquals(1, g.played[2]);
        assertEquals(1, g.played[3]);
        g.speak(3, 20); // and back: 2 passes the home phone's voice up to the internet once
        assertEquals(1, g.played[1]);
        assertEquals(2, g.uploads); // 1's own message, and 2 passing 3's up
    }

    @Test
    public void twoPhonesWithInternetAtHomeDoNotBothPassItOn() {
        // 2 and 3 online at home, 4 at home with no internet, hearing both. 1 far away.
        Group g = new Group(4).online(1, 2, 3).link(2, 3).link(2, 4).link(3, 4).hellos(0);
        g.speak(4, 10);
        assertEquals(1, g.played[1]);
        assertEquals(1, g.uploads); // only phone 2 (the lower id) uploads 4's voice
        int before = g.uploads;
        g.speak(1, 20);
        assertEquals(1, g.played[4]);
        assertEquals(before + 1, g.uploads); // nobody sends the internet's voice back up
    }

    @Test
    public void voiceOfAnOnlinePhoneIsNotUploadedAgainByItsNeighbours() {
        Group g = new Group(3).online(1, 2, 3).link(2, 3).hellos(0);
        g.speak(2, 10);
        assertEquals(1, g.uploads);
        assertEquals(1, g.played[1]);
        assertEquals(1, g.played[3]);
    }

    @Test
    public void bridgeWorksBeforeHellosArriveWithoutDoublePlay() {
        Group g = new Group(4).online(1, 2, 3).link(2, 3).link(2, 4).link(3, 4); // no hellos yet
        g.speak(4, 10);
        assertEquals(1, g.played[1]); // may be uploaded twice, but played once
        g.speak(1, 20);
        assertEquals(1, g.played[4]);
    }

    @Test
    public void longChainEndsAtTheInternetAndBack() {
        // 5 offline - 4 offline - 3 online ... internet ... 1 online - 2 offline
        Group g = new Group(5).online(1, 3).link(1, 2).link(3, 4).link(4, 5).hellos(0);
        g.speak(5, 10);
        assertEquals(1, g.played[1]);
        assertEquals(1, g.played[2]);
        g.speak(2, 20);
        assertEquals(1, g.played[5]);
        for (int i = 1; i <= 5; i++) assertTrue(g.played[i] <= 2);
    }

    @Test
    public void helloNeverGoesToTheInternet() {
        Mesh m = new Mesh();
        Set<Long> online = new HashSet<>(Collections.singletonList(7L));
        Packet hello = new Packet(Packet.HELLO, Packet.START_TTL, 9, 3, 1, 0, Packet.helloBody("x", new ArrayList<>()));
        assertTrue(!Bridge.toInternet(hello, 7, online, m, 0));
        Map<Long, String> unused = new HashMap<>();
        assertTrue(unused.isEmpty());
    }
}
