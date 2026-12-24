package com.thecreativeshadow.talk;

import android.Manifest;
import android.os.Build;
import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.PermissionState;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import com.thecreativeshadow.talk.core.Channel;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/**
 * Capacitor bridge between the talk screens (src/talk) and the native engine.
 * Register it in MainActivity with registerPlugin(ShadowTalkPlugin.class).
 */
@CapacitorPlugin(
    name = "ShadowTalk",
    permissions = {
        @Permission(alias = "microphone", strings = { Manifest.permission.RECORD_AUDIO }),
        @Permission(alias = "location", strings = { Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION }),
        @Permission(
            alias = "bluetooth",
            strings = { Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT }
        ),
        @Permission(alias = "wifi", strings = { Manifest.permission.NEARBY_WIFI_DEVICES }),
        @Permission(alias = "notifications", strings = { Manifest.permission.POST_NOTIFICATIONS })
    }
)
public class ShadowTalkPlugin extends Plugin {

    private final TalkEngine.Observer observer = new TalkEngine.Observer() {
        @Override
        public void onState(JSONObject state) {
            notifyListeners("state", toJs(state));
        }

        @Override
        public void onError(String message) {
            JSObject e = new JSObject();
            e.put("message", message);
            notifyListeners("talkError", e);
        }
    };

    @Override
    public void load() {
        TalkService.observer = observer;
    }

    @Override
    protected void handleOnDestroy() {
        if (TalkService.observer == observer) TalkService.observer = null;
    }

    // ---------- permissions ----------

    /** Which permission groups Nearby needs depends on the Android version. */
    private static List<String> nearbyAliases() {
        List<String> out = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33) {
            out.add("bluetooth");
            out.add("wifi");
        } else if (Build.VERSION.SDK_INT >= 31) {
            out.add("bluetooth");
            out.add("location");
        } else {
            out.add("location");
        }
        return out;
    }

    private String stateOf(List<String> aliases) {
        String result = "granted";
        for (String a : aliases) {
            PermissionState s = getPermissionState(a);
            if (s == PermissionState.DENIED) return "denied";
            if (s != PermissionState.GRANTED) result = "prompt";
        }
        return result;
    }

    private JSObject permissionResult() {
        JSObject r = new JSObject();
        List<String> mic = new ArrayList<>();
        mic.add("microphone");
        r.put("microphone", stateOf(mic));
        r.put("nearby", stateOf(nearbyAliases()));
        if (Build.VERSION.SDK_INT >= 33) {
            List<String> n = new ArrayList<>();
            n.add("notifications");
            r.put("notifications", stateOf(n));
        } else {
            r.put("notifications", "granted");
        }
        return r;
    }

    @Override
    @PluginMethod
    public void checkPermissions(PluginCall call) {
        call.resolve(permissionResult());
    }

    @Override
    @PluginMethod
    public void requestPermissions(PluginCall call) {
        List<String> wanted = new ArrayList<>();
        wanted.add("microphone");
        wanted.addAll(nearbyAliases());
        if (Build.VERSION.SDK_INT >= 33) wanted.add("notifications");
        List<String> missing = new ArrayList<>();
        for (String a : wanted) if (getPermissionState(a) != PermissionState.GRANTED) missing.add(a);
        if (missing.isEmpty()) {
            call.resolve(permissionResult());
        } else {
            requestPermissionForAliases(missing.toArray(new String[0]), call, "permissionsDone");
        }
    }

    @PermissionCallback
    private void permissionsDone(PluginCall call) {
        call.resolve(permissionResult());
    }

    // ---------- channel ----------

    @PluginMethod
    public void join(PluginCall call) {
        String channel = Channel.normalize(call.getString("channel", ""));
        String name = call.getString("name", "").trim();
        if (channel.length() < 4) {
            call.reject("Channel code needs at least 4 letters or numbers.", "bad_channel");
            return;
        }
        if (name.isEmpty()) {
            call.reject("Please type your name.", "bad_name");
            return;
        }
        if (name.length() > 24) name = name.substring(0, 24);
        if (getPermissionState("microphone") != PermissionState.GRANTED) {
            call.reject("The microphone permission is needed to talk.", "no_microphone");
            return;
        }
        // Team channels also talk over the internet; `cloud` holds the server's settings (see CloudLinks).
        JSObject cloud = call.getObject("cloud", null);
        TalkService.observer = observer;
        try {
            TalkService.start(getContext(), channel, name, cloud == null ? null : cloud.toString());
        } catch (Exception e) {
            call.reject("Could not start Shadow Talk: " + e.getMessage(), "start_failed", e);
            return;
        }
        JSObject s = new JSObject();
        s.put("joined", true);
        s.put("channel", channel);
        s.put("name", name);
        s.put("talking", false);
        s.put("internet", cloud != null);
        s.put("speaker", JSONObject.NULL);
        s.put("peers", new JSArray());
        call.resolve(s);
    }

    /** A renewed sign-in token for the internet link (they last about an hour). */
    @PluginMethod
    public void setToken(PluginCall call) {
        TalkEngine e = TalkService.engine;
        String token = call.getString("token", "");
        if (e != null && token.length() > 0) e.setToken(token);
        call.resolve();
    }

    @PluginMethod
    public void leave(PluginCall call) {
        TalkService.stop(getContext());
        call.resolve();
    }

    @PluginMethod
    public void getState(PluginCall call) {
        TalkEngine e = TalkService.engine;
        if (e == null) {
            JSObject s = new JSObject();
            s.put("joined", false);
            call.resolve(s);
            return;
        }
        call.resolve(toJs(e.state()));
    }

    // ---------- talking ----------

    @PluginMethod
    public void talkStart(PluginCall call) {
        TalkEngine e = TalkService.engine;
        JSObject r = new JSObject();
        if (e == null) {
            r.put("ok", false);
            r.put("reason", "not_joined");
            r.put("message", "Join a channel first.");
            call.resolve(r);
            return;
        }
        TalkEngine.TalkResult res = e.talkStart();
        r.put("ok", res == TalkEngine.TalkResult.OK);
        switch (res) {
            case BUSY:
                r.put("reason", "busy");
                break;
            case NO_MIC:
                r.put("reason", "no_mic");
                r.put("message", "The microphone couldn't start. Another app may be using it, for example a call.");
                break;
            case NOT_JOINED:
                r.put("reason", "not_joined");
                r.put("message", "Join a channel first.");
                break;
            default:
                break;
        }
        call.resolve(r);
    }

    @PluginMethod
    public void talkStop(PluginCall call) {
        TalkEngine e = TalkService.engine;
        if (e != null) e.talkStop();
        call.resolve();
    }

    // ---------- recent messages ----------

    @PluginMethod
    public void listClips(PluginCall call) {
        JSArray arr = new JSArray();
        for (JSONObject c : ClipStore.get(getContext()).list()) arr.put(c);
        JSObject r = new JSObject();
        r.put("clips", arr);
        call.resolve(r);
    }

    @PluginMethod
    public void playClip(PluginCall call) {
        String id = call.getString("id");
        TalkEngine e = TalkService.engine;
        if (e != null) e.playClip(id);
        else ClipStore.get(getContext()).play(id);
        call.resolve();
    }

    @PluginMethod
    public void stopClip(PluginCall call) {
        ClipStore.get(getContext()).stop();
        call.resolve();
    }

    private static JSObject toJs(JSONObject o) {
        try {
            return new JSObject(o.toString());
        } catch (Exception e) {
            return new JSObject();
        }
    }
}
