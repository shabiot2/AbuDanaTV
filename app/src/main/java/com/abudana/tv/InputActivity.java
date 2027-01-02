package com.abudana.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.media.tv.TvView;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * A device on HDMI (the Xbox, the satellite receiver) shown inside the app. The remote's Back comes home, and the
 * home screen comes back by itself a few seconds after the device is switched off. If the TV will not show the
 * input here, it hands over to the TV's own player as before, and the auto-launch service watches the input instead.
 */
public class InputActivity extends Activity {
    private static WeakReference<InputActivity> current = new WeakReference<>(null);
    private final Handler h = new Handler(Looper.getMainLooper());
    private TvView tv;
    private TextView note;
    private String id, name;
    private boolean seen, handedOver;

    /** The adhan needs the screen. */
    static void closeIfOpen() {
        InputActivity a = current.get();
        if (a != null && !a.isFinishing()) a.finish();
    }

    static boolean isPassthrough(Context c, String id) {
        try {
            TvInputManager tim = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
            TvInputInfo info = tim != null ? tim.getTvInputInfo(id) : null;
            if (info != null) return info.isPassthroughInput();
        } catch (Exception ignored) { }
        return true;
    }

    /** CONNECTED, CONNECTED_STANDBY or DISCONNECTED; an input the TV no longer lists counts as disconnected. */
    static int stateOf(Context c, String id) {
        if (Build.VERSION.SDK_INT < 24) return TvInputManager.INPUT_STATE_CONNECTED;
        try {
            TvInputManager tim = (TvInputManager) c.getSystemService(Context.TV_INPUT_SERVICE);
            if (tim == null) return TvInputManager.INPUT_STATE_CONNECTED;
            return tim.getInputState(id);
        } catch (Exception e) {
            return TvInputManager.INPUT_STATE_CONNECTED;
        }
    }

    /** The TV's own player for an input (the tuner through its channels, HDMI directly), else its live-TV app. */
    static void openTvPlayer(Activity a, String id, boolean pass) {
        List<Uri> tries = new ArrayList<>();
        if (!pass) tries.add(TvContract.buildChannelsUriForInput(id));
        tries.add(TvContract.buildChannelUriForPassthroughInput(id));
        for (Uri u : tries) {
            try {
                a.startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                if (pass) HomeWatchService.watchInput(a, id);
                return;
            } catch (Exception ignored) { }
        }
        openTvApp(a);
    }

    /** The TV's own live-TV app (MediaTek/TCL TV center, Google Live Channels…). */
    static void openTvApp(Activity a) {
        PackageManager pm = a.getPackageManager();
        for (String p : HomeWatchService.TV_APPS) {
            try {
                Intent i = pm.getLeanbackLaunchIntentForPackage(p);
                if (i == null) i = pm.getLaunchIntentForPackage(p);
                if (i != null) {
                    a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                }
            } catch (Exception ignored) { }
        }
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        id = getIntent().getStringExtra("id");
        name = getIntent().getStringExtra("name");
        if (id == null || id.isEmpty()) {
            finish();
            return;
        }
        if (name == null || name.isEmpty()) name = label();
        current = new WeakReference<>(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        tv = new TvView(this);
        root.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        note = new TextView(this);
        note.setTextColor(Color.WHITE);
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        note.setTextDirection(View.TEXT_DIRECTION_RTL);
        note.setGravity(Gravity.CENTER);
        note.setPadding(dp(30), dp(14), dp(30), dp(14));
        try { note.setTypeface(Typeface.createFromAsset(getAssets(), "fonts/ReadexPro.ttf")); } catch (Exception ignored) { }
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xD9120D08);
        bg.setCornerRadius(dp(30));
        bg.setStroke(dp(1), 0x33FFFFFF);
        note.setBackground(bg);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(48);
        root.addView(note, lp);
        setContentView(root);

        show("جارٍ التحويل إلى " + name + "…");
        tv.setCallback(new TvView.TvInputCallback() {
            @Override
            public void onConnectionFailed(String inputId) {
                handOver();
            }

            @Override
            public void onDisconnected(String inputId) {
                if (seen) leaveSoon(); else handOver();
            }

            @Override
            public void onVideoAvailable(String inputId) {
                seen = true;
                h.removeCallbacks(leave);
                h.removeCallbacks(giveUp);
                hide();
            }

            @Override
            public void onVideoUnavailable(String inputId, int reason) {
                if (reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING
                        || reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_BUFFERING) return;
                if (seen) leaveSoon();
                else show(name + " مطفي؟ شغّله وتطلع الصورة هنا\nأو اضغط رجوع للرئيسية");
            }
        });
        tv.setFocusable(true);
        tv.setFocusableInTouchMode(true);
        tv.requestFocus();
        try {
            tv.tune(id, TvContract.buildChannelUriForPassthroughInput(id));
        } catch (Exception e) {
            handOver();
            return;
        }
        h.postDelayed(check, 9000);
        h.postDelayed(giveUp, 120_000);
    }

    private String label() {
        try {
            TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
            TvInputInfo info = tim != null ? tim.getTvInputInfo(id) : null;
            if (info != null) {
                CharSequence c = info.loadCustomLabel(this), l = info.loadLabel(this);
                if (c != null && c.length() > 0) return c.toString();
                if (l != null && l.length() > 0) return l.toString();
            }
        } catch (Exception ignored) { }
        return "الجهاز";
    }

    private void show(String t) {
        if (note == null) return;
        note.setText(t);
        note.setVisibility(View.VISIBLE);
    }

    private void hide() {
        if (note != null) note.setVisibility(View.GONE);
    }

    /** The picture went: give it a few seconds (a game loading, a resolution change), then home. */
    private void leaveSoon() {
        show("انقطعت الإشارة من " + name + "… نرجع للرئيسية");
        h.removeCallbacks(leave);
        h.postDelayed(leave, 5000);
    }

    private final Runnable leave = () -> {
        if (!isFinishing()) finish();
    };

    /** Nothing on screen 9 s after switching: if the device is on, the TV is refusing to show it here. */
    private final Runnable check = () -> {
        if (seen || handedOver || isFinishing()) return;
        if (stateOf(this, id) == TvInputManager.INPUT_STATE_CONNECTED) handOver();
        else show(name + " مطفي؟ شغّله وتطلع الصورة هنا\nأو اضغط رجوع للرئيسية");
    };

    /** Two minutes and the device never came on: home. */
    private final Runnable giveUp = () -> {
        if (!seen && !isFinishing()) finish();
    };

    /** This TV only shows the input in its own player: open that, and let the service bring us back when it goes off. */
    private void handOver() {
        if (handedOver || isFinishing()) return;
        handedOver = true;
        h.removeCallbacksAndMessages(null);
        try { tv.reset(); } catch (Exception ignored) { }
        openTvPlayer(this, id, true);
        finish();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_ESCAPE) {
            if (e.getAction() == KeyEvent.ACTION_UP) finish();
            return true;
        }
        return super.dispatchKeyEvent(e); // the rest goes to the device (HDMI-CEC) or the TV (volume)
    }

    @Override
    protected void onResume() {
        super.onResume();
        Front.set(this);
    }

    @Override
    protected void onPause() {
        Front.clear(this);
        super.onPause();
    }

    /** Left for another app or the TV's home: no input session left running behind it. */
    @Override
    protected void onStop() {
        super.onStop();
        if (!isFinishing()) finish();
    }

    @Override
    protected void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (tv != null) {
            try { tv.reset(); } catch (Exception ignored) { }
        }
        if (current.get() == this) current = new WeakReference<>(null);
        super.onDestroy();
    }
}
