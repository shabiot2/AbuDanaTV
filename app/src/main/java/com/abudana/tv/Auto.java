package com.abudana.tv;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;

import java.util.ArrayList;
import java.util.List;

/**
 * What the screens and ReturnService share about coming back to the launcher by itself: its settings, the TV's own home
 * screens, the HDMI device that is being watched, and opening the launcher.
 */
final class Auto {
    private static final String PREFS = "auto";

    /** The TV's own player for its inputs, on the TVs this app knows (more are found from the system). */
    static final String[] TV_APPS = {"com.mediatek.wwtv.tvcenter", "com.tcl.tv", "com.tcl.livetv", "com.google.android.tv",
            "com.android.tv", "com.droidlogic.tvinput"};

    private Auto() { }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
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

    /** Remember the input the TV's player was just asked to show. */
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

    /** Brings the launcher to the front ("Display over other apps" allows it from the background). */
    static void openLauncher(Context c, String why) {
        try {
            c.startActivity(new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN).putExtra("why", why)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } catch (Exception ignored) { }
    }
}
