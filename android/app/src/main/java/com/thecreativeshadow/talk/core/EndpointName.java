package com.thecreativeshadow.talk.core;

/**
 * The name a phone shows over Bluetooth discovery: "ST1|<channel hash>|<phone id>|<name>".
 * Phones only connect to others on the same channel.
 */
public final class EndpointName {
    public final int channel;
    public final long id;
    public final String name;

    public EndpointName(int channel, long id, String name) {
        this.channel = channel;
        this.id = id;
        this.name = name == null ? "" : name;
    }

    public String encode() {
        String n = name.replace('|', ' ');
        if (n.length() > 24) n = n.substring(0, 24);
        return "ST1|" + Channel.hashToHex(channel) + "|" + Channel.idToHex(id) + "|" + n;
    }

    /** Null if it isn't a Shadow Talk name. */
    public static EndpointName parse(String s) {
        if (s == null || !s.startsWith("ST1|")) return null;
        String[] parts = s.split("\\|", 4);
        if (parts.length < 4 || parts[1].length() != 8 || parts[2].length() != 16) return null;
        try {
            int channel = (int) Long.parseLong(parts[1], 16);
            long id = Channel.hexToId(parts[2]);
            return new EndpointName(channel, id, parts[3]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Only one side of each pair asks to connect, so two phones don't both dial at once. */
    public static boolean iShouldDial(long myId, long theirId) {
        return Long.compareUnsigned(myId, theirId) < 0;
    }
}
