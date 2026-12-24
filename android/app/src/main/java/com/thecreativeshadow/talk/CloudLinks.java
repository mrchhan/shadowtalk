package com.thecreativeshadow.talk;

import android.content.Context;
import org.json.JSONObject;

/**
 * Picks the internet relay for a team channel from what the screens pass to join({ cloud }).
 * `cloud.kind` names the server; everything else in `cloud` is that server's own settings
 * (address, channel id, sign-in token). No `cloud` means nearby only, exactly as in phase 1.
 */
final class CloudLinks {
    private CloudLinks() {}

    static TalkEngine.CloudFactory factory(Context context, JSONObject cloud) {
        if (cloud == null) return null;
        final Context app = context.getApplicationContext();
        final JSONObject cfg = cloud;
        switch (cloud.optString("kind")) {
            default:
                return null;
        }
    }
}
