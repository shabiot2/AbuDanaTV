package com.abudana.tv;

import android.app.AppOpsManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Brings the launcher back on TVs that block the accessibility service for apps from outside Google Play
 * (Android 13 and 14 "restricted settings": the switch shows "restricted setting" or turns itself off).
 * It needs "Display over other apps", which Android 14 still lets the user grant to any app, and which allows an
 * app to open its screen from the background. While it runs it:
 *  - watches the HDMI device the launcher opened (the Xbox, the receiver) and comes back when it is switched off,
 *  - comes back when the TV wakes from standby, and
 *  - with "Usage access" granted, comes back when the TV's own home screen shows up after another app.
 * When the accessibility service is on it does nothing: that service already does all of this.
 */
public class ReturnService extends Service {
    private static final String CH = "back";
    private static final int ID = 7;
    static volatile boolean running = false;

    private final Handler h = new Handler(Looper.getMainLooper());
    private TvInputManager tim;
    private TvInputManager.TvInputCallback inputs;
    private BroadcastReceiver screenOn;
    private final Set<String> homePkgs = new HashSet<>();
    private final Set<String> tvPkgs = new HashSet<>();
    private final Map<String, Long> onAt = new HashMap<>();
    private String fgPkg = "", offId = null;
    private long lastLaunch = 0, lastQuery = 0;

    /** "Display over other apps" is granted: the app may open its screen from the background. */
    static boolean canReturn(Context c) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
    }

    /** "Usage access" is granted: the app can tell which app is in front. */
    static boolean hasUsage(Context c) {
        try {
            AppOpsManager ao = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            int mode = Build.VERSION.SDK_INT >= 29
                    ? ao.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
                    : ao.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    /** Starts the watch when it can do its job (called from the launcher's screen and at boot). */
    static void start(Context c) {
        if (running || !canReturn(c)) return;
        try {
            Intent i = new Intent(c, ReturnService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Exception ignored) { }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (!goForeground()) {
            stopSelf();
            return;
        }
        running = true;
        loadPkgs();
        try {
            tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
            if (tim != null) {
                inputs = new TvInputManager.TvInputCallback() {
                    @Override
                    public void onInputStateChanged(String inputId, int state) { inputState(inputId, state); }
                };
                tim.registerCallback(inputs, h);
            }
        } catch (Exception ignored) { }
        screenOn = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                h.removeCallbacks(wake);
                h.postDelayed(wake, 4000);
            }
        };
        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOn, f, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(screenOn, f);
        } catch (Exception ignored) { }
        h.postDelayed(poll, 1500);
    }

    private boolean goForeground() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                if (nm != null && nm.getNotificationChannel(CH) == null) {
                    nm.createNotificationChannel(new NotificationChannel(CH, "الرجوع لـ Othio TV", NotificationManager.IMPORTANCE_MIN));
                }
                b = new Notification.Builder(this, CH);
            } else {
                b = new Notification.Builder(this);
            }
            Notification n = b.setSmallIcon(R.drawable.ic_launcher)
                    .setContentTitle("Othio TV")
                    .setContentText("يرجّعك للرئيسية بعد البرامج والأجهزة")
                    .setOngoing(true)
                    .build();
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            else startForeground(ID, n);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void loadPkgs() {
        homePkgs.clear();
        try {
            for (ResolveInfo ri : HomeWatchService.homes(this)) homePkgs.add(ri.activityInfo.packageName);
        } catch (Exception ignored) { }
        tvPkgs.clear();
        tvPkgs.addAll(Arrays.asList(HomeWatchService.TV_APPS));
        try {
            Intent q = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput("x"));
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(q, 0)) {
                if (ri.activityInfo != null && !homePkgs.contains(ri.activityInfo.packageName)) tvPkgs.add(ri.activityInfo.packageName);
            }
        } catch (Exception ignored) { }
    }

    // ---- the HDMI device the launcher opened: back home when it is switched off ----

    private String watched() {
        SharedPreferences p = HomeWatchService.prefs(this);
        String w = p.getString("in_id", null);
        if (w == null || System.currentTimeMillis() - p.getLong("in_at", 0) > 12 * 3600_000L) return null;
        return w;
    }

    private boolean related(String w, String id) {
        if (w.equals(id) || id.equals(HomeWatchService.prefs(this).getString("in_parent", ""))) return true;
        try {
            TvInputInfo info = tim != null ? tim.getTvInputInfo(id) : null;
            return info != null && w.equals(info.getParentId());
        } catch (Exception e) {
            return false;
        }
    }

    /** The TV woke up: open the launcher, unless a device on HDMI woke it (the Xbox switched on): then leave the
     *  device in front and come back when it is switched off. */
    private final Runnable wake = () -> {
        if (HomeWatchService.connected || Front.get() != null) return;
        SharedPreferences p = HomeWatchService.prefs(this);
        if (!p.getBoolean("on_boot", true)) return;
        long now = SystemClock.elapsedRealtime(), best = 0;
        String dev = null;
        for (Map.Entry<String, Long> en : onAt.entrySet()) {
            if (now - en.getValue() < 20_000L && en.getValue() > best && InputActivity.isPassthrough(this, en.getKey())) {
                best = en.getValue();
                dev = en.getKey();
            }
        }
        if (dev != null) {
            if (p.getBoolean("on_input", true)) HomeWatchService.watchInput(this, dev);
            return;
        }
        launch("wake");
    };

    private void inputState(String id, int state) {
        if (id != null && state == TvInputManager.INPUT_STATE_CONNECTED) onAt.put(id, SystemClock.elapsedRealtime());
        if (id == null || HomeWatchService.connected) return;
        String w = watched();
        if (w == null || !related(w, id)) return;
        h.removeCallbacks(offCheck);
        if (state != TvInputManager.INPUT_STATE_CONNECTED) {
            offId = id;
            h.postDelayed(offCheck, 4000);
        }
    }

    /** Still off four seconds later and the launcher not in front: bring it back (unless another app took over). */
    private final Runnable offCheck = () -> {
        String w = watched(), off = offId;
        if (w == null || off == null || HomeWatchService.connected) return;
        if (InputActivity.stateOf(this, off) == TvInputManager.INPUT_STATE_CONNECTED) return;
        if (Front.get() != null) {
            HomeWatchService.clearWatch(this);
            return;
        }
        if (!HomeWatchService.prefs(this).getBoolean("on_input", true)) return;
        if (hasUsage(this)) {
            readForeground();
            if (!fgPkg.isEmpty() && !tvPkgs.contains(fgPkg)) return; // the user already went on to something else
        }
        HomeWatchService.clearWatch(this);
        lastLaunch = 0;
        launch("input-off");
    };

    // ---- with usage access: the TV's home screen after another app ----

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            try {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (!HomeWatchService.connected && hasUsage(ReturnService.this) && (pm == null || pm.isInteractive())) {
                    String prev = fgPkg;
                    readForeground();
                    if (!fgPkg.equals(prev) && homePkgs.contains(fgPkg) && !prev.isEmpty() && Front.get() == null) {
                        SharedPreferences p = HomeWatchService.prefs(ReturnService.this);
                        if (p.getBoolean("on_home", true) && System.currentTimeMillis() >= p.getLong("pause_until", 0)) launch("home");
                    }
                }
            } catch (Exception ignored) { }
            h.postDelayed(this, 1200);
        }
    };

    /** The app most recently brought to the front, from the usage events since the last look. */
    private void readForeground() {
        try {
            UsageStatsManager um = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
            if (um == null) return;
            long now = System.currentTimeMillis();
            UsageEvents ev = um.queryEvents(lastQuery == 0 ? now - 15_000 : lastQuery - 2000, now);
            lastQuery = now;
            UsageEvents.Event e = new UsageEvents.Event();
            String last = null;
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e);
                if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) last = e.getPackageName();
            }
            if (last != null && !passing(last)) fgPkg = last;
        } catch (Exception ignored) { }
    }

    private boolean passing(String pkg) {
        return pkg.equals("com.android.systemui") || pkg.equals("android") || pkg.contains("inputmethod");
    }

    void launch(String why) {
        long t = SystemClock.elapsedRealtime();
        if (t - lastLaunch < 1500) return;
        lastLaunch = t;
        try {
            startActivity(new Intent(this, MainActivity.class)
                    .setAction(Intent.ACTION_MAIN)
                    .putExtra("why", why)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (Exception ignored) { }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        running = false;
        h.removeCallbacksAndMessages(null);
        try { if (tim != null && inputs != null) tim.unregisterCallback(inputs); } catch (Exception ignored) { }
        try { if (screenOn != null) unregisterReceiver(screenOn); } catch (Exception ignored) { }
        super.onDestroy();
    }
}
