package com.thecreativeshadow.talk.core;

/**
 * Who has the channel. One person talks at a time, like a real radio.
 * If two people press at the same moment, the phone with the lower id keeps talking and the other stops.
 */
public final class Floor {
    /** How long after the last sound from someone the channel counts as free again. */
    public static final long HOLD_MS = 1200;

    public enum Result { OK, BUSY, YIELD, IGNORE }

    private final long myId;
    private long speaker;          // 0 = nobody else
    private long lastHeard;
    private boolean meTalking;

    public Floor(long myId) {
        this.myId = myId;
    }

    public synchronized boolean meTalking() {
        return meTalking;
    }

    /** Id of the other person talking right now, or 0. */
    public synchronized long speaker(long now) {
        if (speaker != 0 && now - lastHeard > HOLD_MS) speaker = 0;
        return speaker;
    }

    /** I pressed the button. BUSY if someone else has the channel. */
    public synchronized Result tryTalk(long now) {
        if (speaker(now) != 0) return Result.BUSY;
        meTalking = true;
        return Result.OK;
    }

    public synchronized void stopTalking() {
        meTalking = false;
    }

    /**
     * Someone else sent TALK_START or AUDIO.
     * OK: play it. IGNORE: a third person while another already talks (drop it).
     * YIELD: we both pressed together and they win, so I must stop talking and play them.
     * BUSY: we both pressed together and I win, so drop theirs.
     */
    public synchronized Result remote(long sender, long now) {
        long current = speaker(now);
        if (meTalking) {
            if (Long.compareUnsigned(sender, myId) < 0) {
                meTalking = false;
                speaker = sender;
                lastHeard = now;
                return Result.YIELD;
            }
            return Result.BUSY;
        }
        if (current != 0 && current != sender) return Result.IGNORE;
        speaker = sender;
        lastHeard = now;
        return Result.OK;
    }

    /** Someone else let go of their button. */
    public synchronized boolean remoteEnd(long sender) {
        if (speaker == sender) {
            speaker = 0;
            return true;
        }
        return false;
    }

    public synchronized void reset() {
        speaker = 0;
        meTalking = false;
    }
}
