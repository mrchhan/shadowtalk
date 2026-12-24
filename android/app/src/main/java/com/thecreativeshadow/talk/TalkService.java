package com.thecreativeshadow.talk;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;
import org.json.JSONObject;

/**
 * Keeps Shadow Talk listening while the screen is off or another app is open, with a notification
 * that says so and a Leave button. Started when you join a channel, stopped when you leave.
 */
public class TalkService extends Service {
    static final String ACTION_START = "com.thecreativeshadow.talk.START";
    static final String ACTION_STOP = "com.thecreativeshadow.talk.STOP";
    static final String EXTRA_CHANNEL = "channel";
    static final String EXTRA_NAME = "name";
    static final String EXTRA_CLOUD = "cloud";
    private static final String NOTIFY_CHANNEL = "shadowtalk";
    private static final int NOTIFY_ID = 4711;
    private static final String TAG = "ShadowTalkService";

    /** The running engine, or null. Read by the plugin. */
    static volatile TalkEngine engine;
    /** Who hears about state changes (the plugin, while the app is open). */
    static volatile TalkEngine.Observer observer;

    private PowerManager.WakeLock wakeLock;
    private static String engineKey = "";

    static void start(Context context, String channel, String name) {
        start(context, channel, name, null);
    }

    /** `cloud` (JSON text) turns on internet talk for a team channel; null for nearby only. */
    static void start(Context context, String channel, String name, String cloud) {
        Intent i = new Intent(context, TalkService.class)
            .setAction(ACTION_START)
            .putExtra(EXTRA_CHANNEL, channel)
            .putExtra(EXTRA_NAME, name)
            .putExtra(EXTRA_CLOUD, cloud);
        context.startForegroundService(i);
    }

    static void stop(Context context) {
        context.startService(new Intent(context, TalkService.class).setAction(ACTION_STOP));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_START.equals(action)) {
            String channel = intent.getStringExtra(EXTRA_CHANNEL);
            String name = intent.getStringExtra(EXTRA_NAME);
            String cloud = intent.getStringExtra(EXTRA_CLOUD);
            JSONObject cloudCfg = null;
            try {
                if (cloud != null) cloudCfg = new JSONObject(cloud);
            } catch (Exception e) {
                Log.w(TAG, "cloud settings", e);
            }
            String label = cloudCfg != null && cloudCfg.optString("label").length() > 0 ? cloudCfg.optString("label") : "channel " + channel;
            goForeground(label);
            TalkEngine old = engine;
            String key = channel + "|" + name + "|" + (cloudCfg == null ? "" : cloudCfg.optString("channelId"));
            if (old != null && key.equals(engineKey) && old.isRunning()) {
                // Same channel again (for example after the screen reloaded): keep it, but take a newer sign-in.
                if (cloudCfg != null && cloudCfg.optString("token").length() > 0) old.setToken(cloudCfg.optString("token"));
                return START_NOT_STICKY;
            }
            if (old != null) old.stop();
            engineKey = key;
            TalkEngine e = new TalkEngine(this, channel, name, forwarder, CloudLinks.factory(this, cloudCfg));
            engine = e;
            e.start();
            holdWakeLock();
        } else {
            shutDown();
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        TalkEngine e = engine;
        engine = null;
        if (e != null) e.stop();
        releaseWakeLock();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void shutDown() {
        TalkEngine e = engine;
        engine = null;
        if (e != null) e.stop();
        TalkEngine.Observer o = observer;
        if (o != null) {
            JSONObject left = new JSONObject();
            try {
                left.put("joined", false);
            } catch (Exception ignored) {
                // can't happen
            }
            o.onState(left);
        }
        releaseWakeLock();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    /** Passes engine events to whoever is listening now. */
    private final TalkEngine.Observer forwarder = new TalkEngine.Observer() {
        @Override
        public void onState(JSONObject state) {
            TalkEngine.Observer o = observer;
            if (o != null) o.onState(state);
        }

        @Override
        public void onError(String message) {
            TalkEngine.Observer o = observer;
            if (o != null) o.onError(message);
        }
    };

    private void goForeground(String channel) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && nm.getNotificationChannel(NOTIFY_CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(NOTIFY_CHANNEL, "Shadow Talk", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Shows while Shadow Talk is listening on a channel");
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Intent open = getPackageManager().getLaunchIntentForPackage(getPackageName());
        PendingIntent openPi = open == null ? null
            : PendingIntent.getActivity(this, 1, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stopPi = PendingIntent.getService(this, 2,
            new Intent(this, TalkService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(this, NOTIFY_CHANNEL)
            .setSmallIcon(getResources().getIdentifier("ic_stat_talk", "drawable", getPackageName()))
            .setContentTitle("Shadow Talk is on")
            .setContentText("Listening on " + channel)
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(new Notification.Action.Builder(null, "Leave", stopPi).build())
            .build();
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(NOTIFY_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE | ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFY_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(NOTIFY_ID, n);
            }
        } catch (Exception e) {
            Log.w(TAG, "foreground", e);
        }
    }

    private void holdWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) return;
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm == null) return;
        // Keeps the phone able to receive and play calls with the screen off. Released when you leave.
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "shadowtalk:listening");
        wakeLock.setReferenceCounted(false);
        wakeLock.acquire();
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
    }
}
