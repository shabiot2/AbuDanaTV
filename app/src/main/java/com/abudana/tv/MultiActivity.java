package com.abudana.tv;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Two channels at once (two matches): side by side, or one big with the other small in the corner.
 * ◀ ▶ moves the sound (and in the corner layout swaps big and small), OK switches the layout,
 * ▲ ▼ changes the channel of the one with the sound, Back returns.
 */
public class MultiActivity extends Activity {
    static final class Pane {
        List<String[]> fam = new ArrayList<>(); // {title, url, logo}
        int idx;
    }

    static List<Pane> panes = new ArrayList<>();

    private final ExoPlayer[] players = new ExoPlayer[2];
    private final FrameLayout[] boxes = new FrameLayout[2];
    private final AspectRatioFrameLayout[] frames = new AspectRatioFrameLayout[2];
    private final TextView[] labels = new TextView[2];
    private final int[] idx = new int[2];
    private final int[] retries = new int[2];
    private final boolean[] triedTs = new boolean[2];
    private final String[] urls = {"", ""};
    private int active = 0;
    private boolean pip = false;
    private FrameLayout root;
    private LinearLayout alert;
    private TextView alertTitle, alertSub, hint;
    private Typeface tf;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideLabels = () -> {
        for (TextView l : labels) if (l != null) l.animate().alpha(0f).setDuration(400).start();
        if (hint != null) hint.animate().alpha(0f).setDuration(400).start();
    };
    private final Runnable hideAlert = () -> { if (alert != null) alert.animate().alpha(0f).setDuration(350).start(); };

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (panes == null || panes.size() < 2) { finish(); return; }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        try { tf = Typeface.createFromAsset(getAssets(), "fonts/ReadexPro.ttf"); } catch (Exception ignored) { }

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        for (int i = 0; i < 2; i++) {
            FrameLayout box = new FrameLayout(this);
            AspectRatioFrameLayout frame = new AspectRatioFrameLayout(this);
            frame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FIT);
            frame.setAspectRatio(16f / 9f);
            TextureView tex = new TextureView(this);
            frame.addView(tex, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            box.addView(frame, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
            TextView label = text(17, Color.WHITE, true);
            label.setBackground(round(0xB3000000, 0, 0));
            label.setPadding(dp(14), dp(6), dp(14), dp(6));
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            lp.setMargins(dp(14), dp(14), dp(14), dp(14));
            box.addView(label, lp);
            root.addView(box);
            boxes[i] = box;
            frames[i] = frame;
            labels[i] = label;
            players[i] = makePlayer(i, tex);
        }
        hint = text(15, 0xE6FFFFFF, false);
        hint.setBackground(round(0xB3000000, 0, 0));
        hint.setPadding(dp(18), dp(8), dp(18), dp(8));
        hint.setText("◀ ▶ الصوت · OK شكل العرض · ▲ ▼ القناة · رجوع للخروج");
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hl.bottomMargin = dp(22);
        root.addView(hint, hl);
        root.addView(buildAlert(), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        setContentView(root);
        for (int i = 0; i < 2; i++) play(i, panes.get(i).idx);
        root.post(this::layout);
        showLabels();
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextColor(color);
        t.setTextSize(sp);
        if (tf != null) t.setTypeface(tf, bold ? Typeface.BOLD : Typeface.NORMAL);
        return t;
    }

    private GradientDrawable round(int fill, int stroke, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(12));
        if (stroke > 0) g.setStroke(stroke, strokeColor);
        return g;
    }

    private View buildAlert() {
        alert = new LinearLayout(this);
        alert.setOrientation(LinearLayout.VERTICAL);
        alert.setGravity(Gravity.CENTER_HORIZONTAL);
        alert.setPadding(dp(26), dp(14), dp(26), dp(14));
        alert.setBackground(round(0xE60B0F1C, dp(1), 0x66F6C76E));
        alertTitle = text(20, 0xFFF6C76E, true);
        alertSub = text(15, 0xE6FFFFFF, false);
        alert.addView(alertTitle);
        alert.addView(alertSub);
        alert.setAlpha(0f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alert.setLayoutParams(lp);
        alert.setTranslationY(dp(24));
        return alert;
    }

    /** A goal or kick-off of a followed team, shown over both pictures for a few seconds. */
    void showAlert(String title, String sub) {
        if (alert == null) return;
        alertTitle.setText(title);
        alertSub.setText(sub);
        alertSub.setVisibility(TextUtils.isEmpty(sub) ? View.GONE : View.VISIBLE);
        alert.animate().cancel();
        alert.setAlpha(0f);
        alert.animate().alpha(1f).setDuration(300).start();
        handler.removeCallbacks(hideAlert);
        handler.postDelayed(hideAlert, 7000);
    }

    private ExoPlayer makePlayer(final int i, TextureView tex) {
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent(PlayerActivity.UA)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(30000);
        ExoPlayer p = new ExoPlayer.Builder(this).setMediaSourceFactory(new DefaultMediaSourceFactory(http)).build();
        p.setVideoTextureView(tex);
        p.addListener(new Player.Listener() {
            @Override
            public void onVideoSizeChanged(VideoSize s) {
                if (s.width > 0 && s.height > 0) frames[i].setAspectRatio(s.width * s.pixelWidthHeightRatio / s.height);
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) retries[i] = 0;
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                ExoPlayer pl = players[i];
                if (pl == null) return;
                if (retries[i] < 1) {
                    retries[i]++;
                    handler.postDelayed(() -> { if (players[i] != null) { players[i].prepare(); players[i].play(); } }, 1500);
                    return;
                }
                if (!triedTs[i] && urls[i].toLowerCase(Locale.ROOT).contains(".m3u8")) {
                    triedTs[i] = true;
                    load(i, urls[i].replace(".m3u8", ".ts"));
                    return;
                }
                labels[i].setText("تعذّر تشغيل هذي القناة · ▲ ▼ لقناة ثانية");
                labels[i].animate().cancel();
                labels[i].setAlpha(1f);
            }
        });
        return p;
    }

    private void play(int i, int at) {
        List<String[]> fam = panes.get(i).fam;
        int n = fam.size();
        idx[i] = ((at % n) + n) % n;
        retries[i] = 0;
        triedTs[i] = false;
        String[] it = fam.get(idx[i]);
        labels[i].setText(it[0]);
        load(i, it[1]);
    }

    private void load(int i, String url) {
        ExoPlayer p = players[i];
        if (p == null) return;
        urls[i] = url == null ? "" : url;
        MediaItem.Builder b = new MediaItem.Builder().setUri(urls[i]);
        if (urls[i].toLowerCase(Locale.ROOT).contains(".m3u8")) b.setMimeType(MimeTypes.APPLICATION_M3U8);
        p.setMediaItem(b.build());
        p.prepare();
        p.setPlayWhenReady(true);
    }

    /** Side by side: two halves. Corner: the one with the sound fills the screen, the other sits small in the corner. */
    private void layout() {
        int W = root.getWidth(), H = root.getHeight();
        if (W == 0 || H == 0) { root.post(this::layout); return; }
        int other = 1 - active;
        if (!pip) {
            for (int i = 0; i < 2; i++) {
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(W / 2 - dp(6), H, Gravity.TOP | (i == 0 ? Gravity.RIGHT : Gravity.LEFT));
                boxes[i].setLayoutParams(lp);
                boxes[i].setPadding(dp(4), 0, dp(4), 0);
                boxes[i].setForeground(i == active ? round(0, dp(3), 0xFFF6C76E) : null);
            }
        } else {
            boxes[active].setLayoutParams(new FrameLayout.LayoutParams(W, H, Gravity.TOP | Gravity.LEFT));
            boxes[active].setPadding(0, 0, 0, 0);
            boxes[active].setForeground(null);
            int w = Math.round(W * 0.32f), h = Math.round(w * 9f / 16f);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h, Gravity.BOTTOM | Gravity.LEFT);
            lp.setMargins(dp(36), dp(36), dp(36), dp(36));
            boxes[other].setLayoutParams(lp);
            boxes[other].setPadding(dp(3), dp(3), dp(3), dp(3));
            boxes[other].setBackgroundColor(Color.BLACK);
            boxes[other].setForeground(round(0, dp(3), 0xE6FFFFFF));
            boxes[other].bringToFront();
            if (hint != null) hint.bringToFront();
            if (alert != null) alert.bringToFront();
        }
        for (int i = 0; i < 2; i++) if (players[i] != null) players[i].setVolume(i == active ? 1f : 0f);
    }

    private void showLabels() {
        for (TextView l : labels) { l.animate().cancel(); l.setAlpha(1f); }
        if (hint != null) { hint.animate().cancel(); hint.setAlpha(1f); }
        handler.removeCallbacks(hideLabels);
        handler.postDelayed(hideLabels, 4500);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) finish();
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e);
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                active = 1 - active;
                layout();
                showLabels();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                pip = !pip;
                layout();
                showLabels();
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                play(active, idx[active] - 1);
                showLabels();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                play(active, idx[active] + 1);
                showLabels();
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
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

    private void release() {
        handler.removeCallbacksAndMessages(null);
        for (int i = 0; i < 2; i++) {
            if (players[i] != null) { players[i].release(); players[i] = null; }
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        release();
        if (!isFinishing()) finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        release();
    }
}
