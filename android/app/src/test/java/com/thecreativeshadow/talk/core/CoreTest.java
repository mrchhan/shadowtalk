package com.thecreativeshadow.talk.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class CoreTest {

    @Test
    public void muLawRoundTripStaysClose() {
        for (int s = -32768; s <= 32767; s += 97) {
            short back = MuLaw.decode(MuLaw.encode((short) s));
            int err = Math.abs(back - Math.max(-32635, Math.min(32635, s)));
            // mu-law error grows with loudness: about 3% of the level, plus a little at the bottom.
            assertTrue("sample " + s + " came back as " + back, err <= Math.abs(s) / 16 + 16);
        }
        assertEquals(0, Math.abs(MuLaw.decode(MuLaw.encode((short) 0))) / 8);
    }

    @Test
    public void packetRoundTrip() {
        byte[] body = {1, 2, 3, 4, 5};
        Packet p = new Packet(Packet.AUDIO, Packet.START_TTL, 0xCAFEBABE, 0x8000000000000001L, 42, 7, body);
        Packet q = Packet.decode(p.encode());
        assertEquals(Packet.AUDIO, q.type);
        assertEquals(Packet.START_TTL, q.ttl);
        assertEquals(0xCAFEBABE, q.channel);
        assertEquals(0x8000000000000001L, q.sender);
        assertEquals(42, q.seq);
        assertEquals(7, q.burst);
        assertArrayEquals(body, q.body);
    }

    @Test
    public void junkIsNotAPacket() {
        assertNull(Packet.decode(new byte[10]));
        assertNull(Packet.decode("hello world, this is not a packet".getBytes()));
        byte[] bad = new Packet(Packet.HELLO, (byte) 1, 1, 1, 1, 1, null).encode();
        bad[3] = 99;
        assertNull(Packet.decode(bad));
    }

    @Test
    public void helloCarriesNameAndNeighbours() {
        List<Long> n = Arrays.asList(5L, -3L, 77L);
        Packet p = Packet.decode(new Packet(Packet.HELLO, (byte) 1, 9, 1, 1, 0, Packet.helloBody("Ammi jaan ✓", n)).encode());
        assertEquals("Ammi jaan ✓", p.name());
        assertEquals(n, p.neighbours());
    }

    @Test
    public void longNamesAreCutWithoutBreakingLetters() {
        String urdu = "بہت لمبا نام جو اڑتالیس بائٹ سے زیادہ ہے";
        Packet p = Packet.decode(new Packet(Packet.TALK_START, (byte) 1, 9, 1, 1, 0, Packet.nameBody(urdu)).encode());
        assertTrue(urdu.startsWith(p.name()));
        assertTrue(p.name().length() > 10);
    }

    @Test
    public void forwardingLowersTtlAndCountsHops() {
        byte[] enc = new Packet(Packet.AUDIO, (byte) 1, 9, 1, 1, 0, new byte[] {7, 8, 9}).encode();
        Packet fwd = Packet.decode(Packet.forwarded(enc, 55));
        assertEquals(0, fwd.ttl);
        assertEquals(1, fwd.hops);
        assertEquals(55, fwd.relay);
        assertEquals(1, fwd.sender);
        assertArrayEquals(new byte[] {7, 8, 9}, fwd.body);
        Packet orig = Packet.decode(enc); // original untouched
        assertEquals(1, orig.ttl);
        assertEquals(0, orig.hops);
        assertEquals(1, orig.relay);
    }

    @Test
    public void freshPacketStartsWithFullHops() {
        Packet p = Packet.decode(new Packet(Packet.AUDIO, Packet.START_TTL, 9, 3, 1, 0, null).encode());
        assertEquals(Packet.MAX_HOPS, p.ttl);
        assertEquals(0, p.hops);
        assertEquals(3, p.relay);
    }

    @Test
    public void oldVersionAndSillyHopsAreIgnored() {
        byte[] enc = new Packet(Packet.AUDIO, Packet.START_TTL, 9, 3, 1, 0, null).encode();
        byte[] old = enc.clone();
        old[2] = 1;
        assertNull(Packet.decode(old));
        byte[] silly = enc.clone();
        silly[4] = 100;
        assertNull(Packet.decode(silly));
    }

    @Test
    public void channelHashIgnoresCaseAndDashes() {
        assertEquals(Channel.hash("home-42"), Channel.hash("HOME42"));
        assertNotEquals(Channel.hash("HOME42"), Channel.hash("HOME43"));
        assertEquals("HOME42", Channel.normalize(" home 42 "));
        long id = 0xF00DCAFE12345678L;
        assertEquals(id, Channel.hexToId(Channel.idToHex(id)));
    }

    @Test
    public void endpointNameRoundTrip() {
        EndpointName e = new EndpointName(Channel.hash("HOME42"), 0xF00DCAFE12345678L, "Ali|Kitchen");
        EndpointName back = EndpointName.parse(e.encode());
        assertEquals(e.channel, back.channel);
        assertEquals(e.id, back.id);
        assertEquals("Ali Kitchen", back.name);
        assertNull(EndpointName.parse("SomeOtherApp"));
        assertNull(EndpointName.parse("ST1|zz|12|x"));
        assertTrue(EndpointName.iShouldDial(1, 2));
        assertFalse(EndpointName.iShouldDial(2, 1));
        assertTrue(EndpointName.iShouldDial(5, -1)); // ids compare unsigned
    }

    @Test
    public void dedupeDropsRepeats() {
        Dedupe d = new Dedupe(100);
        assertTrue(d.firstTime(1, 1));
        assertFalse(d.firstTime(1, 1));
        assertTrue(d.firstTime(1, 2));
        assertTrue(d.firstTime(2, 1));
        for (int i = 0; i < 200; i++) d.firstTime(9, i);
        assertTrue(d.firstTime(1, 1)); // forgotten after capacity
    }

    @Test
    public void floorOnePersonAtATime() {
        Floor f = new Floor(10);
        assertEquals(Floor.Result.OK, f.remote(20, 0));
        assertEquals(Floor.Result.BUSY, f.tryTalk(100));
        assertEquals(Floor.Result.IGNORE, f.remote(30, 200));
        assertTrue(f.remoteEnd(20));
        assertEquals(Floor.Result.OK, f.tryTalk(300));
        f.stopTalking();
        // Silence frees the channel even if the end message was lost.
        f.remote(20, 1000);
        assertEquals(Floor.Result.OK, f.tryTalk(1000 + Floor.HOLD_MS + 1));
    }

    @Test
    public void floorTieGoesToLowerId() {
        Floor me = new Floor(10);
        assertEquals(Floor.Result.OK, me.tryTalk(0));
        assertEquals(Floor.Result.BUSY, me.remote(20, 5)); // higher id: I keep talking
        assertTrue(me.meTalking());
        assertEquals(Floor.Result.YIELD, me.remote(5, 6)); // lower id: I stop
        assertFalse(me.meTalking());
        assertEquals(5, me.speaker(7));
    }

    @Test
    public void meshOnlyRelaysToPhonesThatCannotHear() {
        Mesh m = new Mesh();
        m.hello(2, Arrays.asList(1L, 3L), 0); // B hears A and C
        m.hello(3, Collections.singletonList(2L), 0); // C hears only B
        assertFalse(m.shouldForward(1, 2, 10)); // B heard A itself
        assertTrue(m.shouldForward(1, 3, 10));  // C can't hear A
        assertFalse(m.shouldForward(1, 1, 10)); // never back to the sender
        assertTrue(m.shouldForward(1, 99, 10)); // unknown phone: pass it on
        assertTrue(m.shouldForward(1, 2, Mesh.TIMEOUT_MS + 1)); // stale info: pass it on
        assertEquals(2, m.expired(Mesh.TIMEOUT_MS + 1).size());
    }

    @Test
    public void meshSkipsPhonesThatHeardTheLastRelay() {
        Mesh m = new Mesh();
        m.hello(2, Arrays.asList(1L, 3L), 0); // B hears A and C
        m.hello(4, Arrays.asList(3L, 5L), 0); // D hears C and E
        m.hello(6, Arrays.asList(2L, 3L), 0); // F hears B and C
        // I am C. A message from A (1) reached me from B (2).
        assertTrue(m.shouldForward(1, 2, 4, 10));  // D hears neither A nor B: pass it on
        assertFalse(m.shouldForward(1, 2, 2, 10)); // never back to the phone it came from
        assertFalse(m.shouldForward(1, 2, 1, 10)); // never back to the speaker
        assertFalse(m.shouldForward(1, 2, 6, 10)); // F hears B, so B already sent F a copy
    }

    // ---------- mesh relay simulation: phones joined only by short-range links ----------

    /** A pretend phone running the same relay rules as the app (core.Relay, Mesh, Dedupe). */
    private static final class Phone {
        final long id;
        final java.util.Set<Long> links = new java.util.HashSet<>();
        final Mesh mesh = new Mesh();
        final Dedupe dedupe = new Dedupe(1000);
        int played;
        int ownEchoes;
        int hopsHeard = -1;

        Phone(long id) {
            this.id = id;
        }
    }

    private static final class Net {
        final java.util.Map<Long, Phone> phones = new java.util.LinkedHashMap<>();
        int sends;

        Net(int count) {
            for (long i = 1; i <= count; i++) phones.put(i, new Phone(i));
        }

        Net link(long a, long b) {
            phones.get(a).links.add(b);
            phones.get(b).links.add(a);
            return this;
        }

        void unlink(long a, long b) {
            phones.get(a).links.remove(b);
            phones.get(b).links.remove(a);
        }

        void leave(long id) {
            for (Long other : new java.util.ArrayList<>(phones.get(id).links)) unlink(id, other);
            phones.remove(id);
        }

        /** Everyone's HELLO reaches everyone (they are passed on through the mesh too). */
        Net hellos(long now) {
            for (Phone p : phones.values()) for (Phone q : phones.values()) if (p != q) p.mesh.hello(q.id, q.links, now);
            return this;
        }

        /** Phone `from` speaks one packet; returns after every copy has been delivered or dropped. */
        void speak(long from, int seq, long now) {
            byte[] bytes = new Packet(Packet.AUDIO, Packet.START_TTL, 9, from, seq, 1, new byte[] {1}).encode();
            java.util.ArrayDeque<Object[]> air = new java.util.ArrayDeque<>();
            for (Long to : phones.get(from).links) air.add(new Object[] {to, bytes, from});
            sends += phones.get(from).links.size();
            int guard = 0;
            while (!air.isEmpty()) {
                assertTrue("message is going round in circles", ++guard < 10000);
                Object[] m = air.poll();
                Phone me = phones.get((Long) m[0]);
                if (me == null) continue; // that phone left
                long fromId = (Long) m[2];
                Packet p = Packet.decode((byte[]) m[1]);
                if (p.sender == me.id) {
                    me.ownEchoes++;
                    continue;
                }
                if (!me.dedupe.firstTime(p.sender, p.seq)) continue;
                me.played++;
                if (me.hopsHeard < 0 || p.hops < me.hopsHeard) me.hopsHeard = p.hops;
                byte[] fwd = Packet.forwarded((byte[]) m[1], me.id);
                for (Long to : Relay.targets(p, me.id, me.links, me.mesh, now)) {
                    if (to == fromId) continue;
                    air.add(new Object[] {to, fwd, me.id});
                    sends++;
                }
            }
        }

        int played(long id) {
            return phones.get(id).played;
        }
    }

    @Test
    public void relayCarriesVoiceDownALineOfPhones() {
        Net net = new Net(6).link(1, 2).link(2, 3).link(3, 4).link(4, 5).link(5, 6).hellos(0);
        net.speak(1, 1, 10);
        for (long i = 2; i <= 6; i++) assertEquals("phone " + i, 1, net.played(i));
        assertEquals(0, net.played(1));
        assertEquals(4, net.phones.get(6L).hopsHeard); // passed on by 4 phones
        assertEquals(5, net.sends); // one send per link, nothing wasted
    }

    @Test
    public void relayStopsAfterMaxHops() {
        Net net = new Net(7).link(1, 2).link(2, 3).link(3, 4).link(4, 5).link(5, 6).link(6, 7).hellos(0);
        net.speak(1, 1, 10);
        assertEquals(1, net.played(6));
        assertEquals(0, net.played(7)); // a 5th relay is not allowed
    }

    @Test
    public void noRelayWhenEveryoneHearsEveryone() {
        Net net = new Net(5);
        for (long a = 1; a <= 5; a++) for (long b = a + 1; b <= 5; b++) net.link(a, b);
        net.hellos(0).speak(3, 1, 10);
        assertEquals(4, net.sends); // only the speaker's own sends
        for (long i = 1; i <= 5; i++) assertEquals(i == 3 ? 0 : 1, net.played(i));
    }

    @Test
    public void ringOfPhonesHasNoLoopsEchoOrDoublePlay() {
        Net net = new Net(6).link(1, 2).link(2, 3).link(3, 4).link(4, 5).link(5, 6).link(6, 1).hellos(0);
        for (int seq = 1; seq <= 20; seq++) net.speak(1, seq, 10);
        for (long i = 2; i <= 6; i++) assertEquals("phone " + i, 20, net.played(i));
        assertEquals(0, net.played(1)); // the speaker never hears themselves
    }

    @Test
    public void relayWorksBeforeAnyHellosArrive() {
        // Just joined, nobody knows the group yet: copies may be wasted but everyone still hears once.
        Net net = new Net(4).link(1, 2).link(2, 3).link(3, 4).link(4, 1).link(2, 4);
        net.speak(2, 1, 10);
        for (long i = 1; i <= 4; i++) assertEquals(i == 2 ? 0 : 1, net.played(i));
    }

    @Test
    public void voiceFindsAnotherRouteWhenARelayLeaves() {
        // Kitchen (1) reaches the roof (4) through the hall (2) or the stairs (3).
        Net net = new Net(4).link(1, 2).link(2, 4).link(1, 3).link(3, 4).hellos(0);
        net.speak(1, 1, 10);
        assertEquals(1, net.played(4));
        net.leave(2); // the hall phone goes away; others still hold its old hello
        net.speak(1, 2, 20);
        assertEquals(2, net.played(4));
        net.hellos(2000).speak(1, 3, 2010); // and after fresh hellos
        assertEquals(3, net.played(4));
    }

    @Test
    public void voiceStillArrivesWhenALinkDropsBeforeHellosCatchUp() {
        Net net = new Net(3);
        net.link(1, 2).link(2, 3).link(1, 3).hellos(0); // everyone hears everyone
        net.unlink(1, 3); // kitchen and roof lose each other; their old hellos still say they're linked
        net.speak(1, 1, 10);
        // Stale info: hall thinks the roof hears the kitchen. The app sends a fresh hello the moment a link
        // drops, so this gap lasts only until it arrives; after that the hall passes it on.
        net.hellos(100).speak(1, 2, 110);
        assertTrue(net.played(3) >= 1);
    }

    @Test
    public void audioHelpers() {
        short[] in = {10, 20, 30, 40, -10, -30};
        assertArrayEquals(new short[] {15, 35, -20}, Audio.downsample(in, 6, 2));
        assertEquals(Audio.RATE / 10, Audio.tone(1000, 100, 0.5).length);
        byte[] h = Audio.wavHeader(1000, 8000);
        assertEquals(44, h.length);
        assertEquals('R', h[0]);
        assertEquals(320, Audio.FRAME_SAMPLES);
    }
}
