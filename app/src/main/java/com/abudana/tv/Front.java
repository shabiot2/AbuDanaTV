package com.abudana.tv;

import android.app.Activity;

import java.lang.ref.WeakReference;

/** Which of this app's screens is in front right now (so the phone remote and the alerts know where to go). */
final class Front {
    private static WeakReference<Activity> ref = new WeakReference<>(null);

    private Front() { }

    static void set(Activity a) {
        ref = new WeakReference<>(a);
    }

    static void clear(Activity a) {
        if (ref.get() == a) ref = new WeakReference<>(null);
    }

    static Activity get() {
        Activity a = ref.get();
        return a == null || a.isFinishing() ? null : a;
    }
}
