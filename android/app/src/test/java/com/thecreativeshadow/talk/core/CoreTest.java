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
    public void forwardingLowersTtl() {
        byte[] enc = new Packet(Packet.AUDIO, (byte) 1, 9, 1, 1, 0, new byte[3]).encode();
        assertEquals(0, Packet.decode(Packet.forwarded(enc)).ttl);
        assertEquals(1, Packet.decode(enc).ttl); // original untouched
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
