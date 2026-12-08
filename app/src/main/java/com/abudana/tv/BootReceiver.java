package com.abudana.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The TV has started: open the launcher (when "Display over other apps" allows it and the accessibility service,
 *  which does this itself, is not on) and start the watch that brings it back later. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        if (!ReturnService.canReturn(c)) return;
        ReturnService.start(c);
        if (HomeWatchService.connected || HomeWatchService.isEnabled(c)) return;
        if (!HomeWatchService.prefs(c).getBoolean("on_boot", true)) return;
        try {
            c.startActivity(new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN).putExtra("why", "boot")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        } catch (Exception ignored) { }
    }
}
