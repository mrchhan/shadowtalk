package com.thecreativeshadow.talk;

import java.io.File;
import java.util.Map;
import org.json.JSONObject;

/**
 * One channel's connection to the internet relay server. The voice engine doesn't care which
 * server it is: each server gets its own CloudLink (see CloudLinks.create).
 *
 * A link carries opaque frames (one or more Shadow Talk packets, see core.Batch) to everyone else
 * on the same team channel, and tells the engine who is online on that channel.
 */
interface CloudLink {
    interface Listener {
        /** A frame from someone else on the channel (never an echo of our own). */
        void onFrame(byte[] data);

        /** Everyone online on the channel right now, by phone id, with their names (not including us). */
        void onMembers(Map<Long, String> members);

        /**
         * For the screen: "connecting", "on", "offline" (no internet), "signed_out" (sign-in expired),
         * "no_access" (not a member of this channel), "error".
         */
        void onStatus(String status);
    }

    void start(Listener listener);

    /** Send a frame to everyone else on the channel. Dropped quietly while not connected. */
    void send(byte[] frame);

    void stop();

    /** A fresh sign-in token (they expire after about an hour and the app renews them). */
    default void setToken(String accessToken) {}

    /** Keep a finished message on the server for 24 hours so the team can replay it. */
    default void uploadClip(File wav, JSONObject meta) {}
}
