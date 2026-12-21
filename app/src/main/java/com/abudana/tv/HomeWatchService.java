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
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Auto-launch for TVs that do not let you pick another Home app (Google TV and most Android TV builds).
 * Once the user switches it on under Settings > Accessibility it:
 *  - opens the launcher when the TV starts or wakes from standby ("on_boot"), and
 *  - brings the launcher back whenever the TV's own home screen appears, e.g. after the Home key or after leaving
 *    another app ("on_home"), and
 *  - brings it back when a device on HDMI that the TV's own player is showing is switched off ("on_input").
 * It only listens for "a window came to the front" and the inputs' on/off state, and never reads what is on the screen.
 */
public class HomeWatchService extends AccessibilityService {
    static final String PREFS = "auto";
    static volatile boolean connected = false;
    static volatile HomeWatchService instance;

    /** The TV's own player for its inputs, on the TVs this app knows (more are found from the system). */
    static final String[] TV_APPS = {"com.mediatek.wwtv.tvcenter", "com.tcl.tv", "com.tcl.livetv", "com.google.android.tv",
            "com.android.tv", "com.droidlogic.tvinput"};

    private final Set<String> homePkgs = new HashSet<>();
    private final Set<String> homeClasses = new HashSet<>();
    private final Set<String> tvPkgs = new HashSet<>();
    private final Map<String, Long> onAt = new HashMap<>();
    private final Handler h = new Handler(Looper.getMainLooper());
    private long homesAt = 0, lastLaunch = 0;
    private String fgPkg = "", offId = null;
    private BroadcastReceiver screenOn;
    private TvInputManager tim;
    private final TvInputManager.TvInputCallback inputs = new TvInputManager.TvInputCallback() {
        @Override
        public void onInputStateChanged(String inputId, int state) {
            inputState(inputId, state);
        }

        @Override
        public void onInputAdded(String inputId) {
            inputState(inputId, InputActivity.stateOf(HomeWatchService.this, inputId));
        }

        @Override
        public void onInputRemoved(String inputId) {
            inputState(inputId, TvInputManager.INPUT_STATE_DISCONNECTED);
        }
    };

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
        tvPkgs.clear();
        tvPkgs.addAll(Arrays.asList(TV_APPS));
        try {
            Intent q = new Intent(Intent.ACTION_VIEW, TvContract.buildChannelUriForPassthroughInput("x"));
            for (ResolveInfo ri : getPackageManager().queryIntentActivities(q, 0)) {
                if (ri.activityInfo != null && !homePkgs.contains(ri.activityInfo.packageName)) tvPkgs.add(ri.activityInfo.packageName);
            }
        } catch (Exception ignored) { }
        homesAt = SystemClock.elapsedRealtime();
    }

    // ---- a device on HDMI, shown by the TV's own player: back home when it is switched off ----

    /** Remember the input the TV's player was just asked to show (or that a device switched the TV to). */
    static void watchInput(Context c, String id) {
        String parent = "";
        try {
            TvInputManager t = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
            TvInputInfo info = t != null ? t.getTvInputInfo(id) : null;
            if (info != null && info.getParentId() != null) parent = info.getParentId();
        } catch (Exception ignored) { }
        prefs(c).edit().putString("in_id", id).putString("in_parent", parent).putLong("in_at", System.currentTimeMillis()).apply();
    }

    /** Back in the app: nothing to watch. */
    static void clearWatch(Context c) {
        SharedPreferences p = prefs(c);
        if (p.contains("in_id")) p.edit().remove("in_id").remove("in_parent").remove("in_at").apply();
    }

    private String watched() {
        SharedPreferences p = prefs(this);
        String w = p.getString("in_id", null);
        if (w == null || System.currentTimeMillis() - p.getLong("in_at", 0) > 12 * 3600_000L) return null;
        return w;
    }

    /** The same device: the input itself, the HDMI port it sits on, or the device on that port. */
    private boolean related(String w, String id) {
        if (w.equals(id) || id.equals(prefs(this).getString("in_parent", ""))) return true;
        try {
            TvInputInfo info = tim != null ? tim.getTvInputInfo(id) : null;
            return info != null && w.equals(info.getParentId());
        } catch (Exception e) {
            return false;
        }
    }

    private void inputState(String id, int state) {
        if (id == null) return;
        if (state == TvInputManager.INPUT_STATE_CONNECTED) onAt.put(id, SystemClock.elapsedRealtime());
        String w = watched();
        if (w == null || !related(w, id)) return;
        h.removeCallbacks(offCheck);
        if (state != TvInputManager.INPUT_STATE_CONNECTED) {
            offId = id;
            h.postDelayed(offCheck, 4000);
        }
    }

    /** Still off four seconds later, the TV's player still in front, the launcher not: bring it back. */
    private final Runnable offCheck = () -> {
        String w = watched(), off = offId;
        if (w == null || off == null) return;
        if (InputActivity.stateOf(this, off) == TvInputManager.INPUT_STATE_CONNECTED) return;
        if (Front.get() != null) {
            clearWatch(this);
            return;
        }
        if (!prefs(this).getBoolean("on_input", true) || !tvPkgs.contains(fgPkg)) return;
        clearWatch(this);
        lastLaunch = 0;
        launch("input-off");
    };

    /** The TV's player came up without the app asking (a device that switches the TV to itself when it starts):
     *  watch the input that has just come on. */
    private void maybeWatchNew() {
        if (watched() != null || !prefs(this).getBoolean("on_input", true)) return;
        long now = SystemClock.elapsedRealtime(), best = 0;
        String id = null;
        for (Map.Entry<String, Long> en : onAt.entrySet()) {
            if (now - en.getValue() < 45_000L && en.getValue() > best) {
                best = en.getValue();
                id = en.getKey();
            }
        }
        if (id != null) watchInput(this, id);
    }

    /** Windows that sit over whatever app is in front (the volume bar, the keyboard, toasts). */
    private boolean passing(String pkg) {
        return pkg.equals("com.android.systemui") || pkg.equals("android") || pkg.contains("inputmethod") || pkg.equals(getPackageName());
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        connected = true;
        instance = this;
        loadHomes();
        try {
            tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
            if (tim != null) tim.registerCallback(inputs, h);
        } catch (Exception ignored) { }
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
        String pkg = pk.toString(), cls = cl.toString(), prev = fgPkg;
        if (!passing(pkg)) fgPkg = pkg;
        if (!homePkgs.contains(pkg)) {
            if (tvPkgs.contains(pkg)) maybeWatchNew();
            return;
        }
        // the TV's home screen itself; or, right after leaving another app, a plain view of it (some launchers report
        // their content rather than the activity). Its own pop-ups (dialogs, menus) never count.
        boolean back = !prev.isEmpty() && !homePkgs.contains(prev) && cls.startsWith("android.")
                && !cls.matches(".*(Dialog|Popup|Toast|Menu).*");
        if (!homeClasses.contains(cls) && !back) return;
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

    /** Puts the TV in standby (Android 9 and later, while the service is on). */
    static boolean standby() {
        HomeWatchService s = instance;
        if (s == null || Build.VERSION.SDK_INT < 28) return false;
        try {
            return s.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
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
        h.removeCallbacksAndMessages(null);
        try { if (tim != null) tim.unregisterCallback(inputs); } catch (Exception ignored) { }
        try { if (screenOn != null) unregisterReceiver(screenOn); } catch (Exception ignored) { }
        super.onDestroy();
    }
}
