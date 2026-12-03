package com.abudana.tv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Auto-launch for TVs that do not let you pick another Home app (Google TV and most Android TV builds).
 * Once the user switches it on under Settings > Accessibility it:
 *  - opens the launcher when the TV starts or wakes from standby ("on_boot"), and
 *  - brings the launcher back whenever the TV's own home screen appears, e.g. after the Home key ("on_home").
 * It only listens for "a window came to the front" and never reads what is on the screen.
 */
public class HomeWatchService extends AccessibilityService {
    static final String PREFS = "auto";
    static volatile boolean connected = false;
    static volatile HomeWatchService instance;

    private final Set<String> homePkgs = new HashSet<>();
    private final Set<String> homeClasses = new HashSet<>();
    private long homesAt = 0, lastLaunch = 0;
    private BroadcastReceiver screenOn;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Whether the user has switched the service on. */
    static boolean isEnabled(Context c) {
        try {
            AccessibilityManager am = (AccessibilityManager) c.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am != null) {
                for (AccessibilityServiceInfo i : am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)) {
                    ServiceInfo si = i.getResolveInfo() != null ? i.getResolveInfo().serviceInfo : null;
                    if (si != null && c.getPackageName().equals(si.packageName) && HomeWatchService.class.getName().equals(si.name)) return true;
                }
            }
        } catch (Exception ignored) { }
        try {
            String list = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (list != null) {
                ComponentName me = new ComponentName(c, HomeWatchService.class);
                for (String part : list.split(":")) {
                    if (part.equalsIgnoreCase(me.flattenToString()) || part.equalsIgnoreCase(me.flattenToShortString())) return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    private static boolean notAHome(String pkg) {
        String p = pkg.toLowerCase();
        return p.equals("com.android.settings") || p.equals("com.android.tv.settings") || p.contains("setupwraith")
                || p.contains("setupwizard") || p.contains("provision");
    }

    /** The TV's own launchers (every Home app except this one and the boot-time fallbacks). */
    static List<ResolveInfo> homes(Context c) {
        Intent q = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> out = new ArrayList<>();
        for (ResolveInfo ri : c.getPackageManager().queryIntentActivities(q, PackageManager.MATCH_DEFAULT_ONLY)) {
            if (ri.activityInfo == null || c.getPackageName().equals(ri.activityInfo.packageName)
                    || notAHome(ri.activityInfo.packageName)) continue;
            out.add(ri);
        }
        return out;
    }

    /** The TV's own home screen, for "open the original interface". */
    static ComponentName stockHome(Context c) {
        ResolveInfo best = null;
        for (ResolveInfo ri : homes(c)) if (best == null || ri.priority > best.priority) best = ri;
        return best == null ? null : new ComponentName(best.activityInfo.packageName, best.activityInfo.name);
    }

    private void loadHomes() {
        homePkgs.clear();
        homeClasses.clear();
        try {
            for (ResolveInfo ri : homes(this)) {
                ActivityInfo ai = ri.activityInfo;
                homePkgs.add(ai.packageName);
                homeClasses.add(ai.name);
                if (ai.targetActivity != null) homeClasses.add(ai.targetActivity);
            }
        } catch (Exception ignored) { }
        homesAt = SystemClock.elapsedRealtime();
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        connected = true;
        instance = this;
        loadHomes();
        screenOn = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                if (prefs(c).getBoolean("on_boot", true)) launch("wake");
            }
        };
        try {
            IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenOn, f, Context.RECEIVER_NOT_EXPORTED);
            else registerReceiver(screenOn, f);
        } catch (Exception ignored) { }

        SharedPreferences p = prefs(this);
        long asked = p.getLong("await_enable", 0);
        if (asked > 0 && System.currentTimeMillis() - asked < 10 * 60_000L) {
            // just switched on from the launcher's settings: go back there
            p.edit().remove("await_enable").apply();
            launch("enabled");
        } else if (SystemClock.elapsedRealtime() < 5 * 60_000L && p.getBoolean("on_boot", true)) {
            launch("boot");
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null || e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pk = e.getPackageName(), cl = e.getClassName();
        if (pk == null || cl == null) return;
        if (SystemClock.elapsedRealtime() - homesAt > 10 * 60_000L) loadHomes();
        String pkg = pk.toString(), cls = cl.toString();
        if (!homePkgs.contains(pkg) || !homeClasses.contains(cls)) return;
        SharedPreferences p = prefs(this);
        if (!p.getBoolean("on_home", true)) return;
        if (System.currentTimeMillis() < p.getLong("pause_until", 0)) return; // "open the original interface" was asked for
        launch("home");
    }

    void launch(String why) {
        long t = SystemClock.elapsedRealtime();
        if (t - lastLaunch < 1500) return;
        lastLaunch = t;
        try {
            Intent i = new Intent(this, MainActivity.class)
                    .setAction(Intent.ACTION_MAIN)
                    .putExtra("why", why)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            startActivity(i);
        } catch (Exception ignored) { }
    }

    /** A key from the phone remote while another app is in front (D-pad needs Android 13+). */
    static boolean global(String k) {
        HomeWatchService s = instance;
        if (s == null) return false;
        int a = 0;
        boolean pad = Build.VERSION.SDK_INT >= 33;
        switch (k) {
            case "back": a = GLOBAL_ACTION_BACK; break;
            case "up": if (pad) a = GLOBAL_ACTION_DPAD_UP; break;
            case "down": if (pad) a = GLOBAL_ACTION_DPAD_DOWN; break;
            case "left": if (pad) a = GLOBAL_ACTION_DPAD_LEFT; break;
            case "right": if (pad) a = GLOBAL_ACTION_DPAD_RIGHT; break;
            case "ok": if (pad) a = GLOBAL_ACTION_DPAD_CENTER; break;
            case "playpause": if (Build.VERSION.SDK_INT >= 31) a = GLOBAL_ACTION_KEYCODE_HEADSETHOOK; break;
            default: break;
        }
        try {
            return a != 0 && s.performGlobalAction(a);
        } catch (Exception e) {
            return false;
        }
    }

    /** Brings the launcher to the front (through the service when it is on, which is allowed from the background). */
    static void openLauncher(Context c, String why) {
        HomeWatchService s = instance;
        if (s != null) {
            s.lastLaunch = 0;
            s.launch(why);
            return;
        }
        try {
            c.startActivity(new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN).putExtra("why", why)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } catch (Exception ignored) { }
    }

    @Override
    public void onInterrupt() { }

    @Override
    public void onDestroy() {
        connected = false;
        if (instance == this) instance = null;
        try { if (screenOn != null) unregisterReceiver(screenOn); } catch (Exception ignored) { }
        super.onDestroy();
    }
}
