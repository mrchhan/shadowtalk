package com.thecreativeshadow.talk;

/** One way for phones to reach each other: Bluetooth via Nearby Connections, or Wi-Fi broadcast. */
interface Transport {
    String NEARBY = "nearby";
    String WIFI = "wifi";
    String INTERNET = "internet";

    interface Listener {
        /** Bytes arrived. `link` names where from ("n:<endpoint>" for Nearby, "w" for Wi-Fi, "i" for the internet). */
        void onBytes(String transport, String link, byte[] data, int length);

        /** A direct Nearby connection to phone `peerId` opened or closed. */
        void onLink(String transport, String link, long peerId, String name, boolean up);

        /** The transport's state for the screen: "on", "off", "no_wifi", "no_permission", "unavailable", "error". */
        void onStatus(String transport, String status);
    }

    void start();

    void stop();
}
