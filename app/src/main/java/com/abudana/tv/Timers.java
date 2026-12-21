package com.abudana.tv;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.Map;

/**
 * The sleep timer ("sleep") and the children's time ("kids"). The page sets them and shows them; the app keeps them,
 * so they also go off while a player or another app is in front and the page is asleep behind it.
 */
final class Timers {
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final Map<String, Runnable> SET = new HashMap<>();

    private Timers() { }

    /** Sets one timer again from now, or takes it off (zero). */
    static void set(Context c, final String name, long ms) {
        final Context app = c.getApplicationContext();
        H.post(() -> {
            Runnable old = SET.remove(name);
            if (old != null) H.removeCallbacks(old);
            if (ms <= 0) return;
            Runnable r = () -> {
                SET.remove(name);
                closePlayers();
                HomeWatchService.openLauncher(app, "cmd");
                MainActivity.timer(name);
            };
            SET.put(name, r);
            H.postDelayed(r, ms);
        });
    }

    /** This app's own screens over the launcher (the player, a video, two channels, the browser, a device on HDMI). */
    static void closePlayers() {
        PlayerActivity.closeIfOpen();
        InputActivity.closeIfOpen();
        YouTubeActivity.closeIfOpen();
        Activity a = Front.get();
        if (a != null && !(a instanceof MainActivity)) a.finish();
    }
}
