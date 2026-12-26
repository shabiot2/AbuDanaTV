package com.abudana.tv;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Plays YouTube videos full screen inside the app, driven by the remote. It never hands over to the YouTube app.
 *
 * A video that may be embedded plays in YouTube's embedded player: player.html, served from the app's assets under
 * https://com.abudana.tv/ so YouTube receives the app's identity as the referrer (embeds without one are refused).
 * A video its owner keeps to YouTube's own pages (most official match recaps) plays on that page, in this same screen,
 * in the page's own full-screen mode. Given several videos of the same thing, the next is tried when one cannot play.
 *
 * OK: play/pause (or "Skip" on an advert), left/right: 10 seconds, Back: closes.
 */
public class YouTubeActivity extends Activity {
    static final String HOST = "com.abudana.tv";
    private static final String ID = "[A-Za-z0-9_-]{11}";
    private static WeakReference<YouTubeActivity> current = new WeakReference<>(null);

    /** One way to play one video: embedded, or on its own page. */
    private static final class Try {
        final String v, url;
        Try(String v, String url) { this.v = v; this.url = url; }
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ArrayList<Try> tries = new ArrayList<>();
    private FrameLayout root;
    private WebView web;
    private View cover, custom;
    private TextView coverText;
    private WebChromeClient.CustomViewCallback customDone;
    private int at;
    private String title = "", kind = "";
    private boolean live;
    private long lastSeek;
    // the page that is open now
    private boolean page, moved, arrived; // its own page; the picture is on; the page's player is there
    private long pageAt, askedFull;
    private int fullTries, errors;
    private float skipX = -1, skipY = -1;

    /** The Haram's live stream is open (the adhan leaves it playing). */
    static boolean liveOpen() {
        YouTubeActivity a = current.get();
        return a != null && !a.isFinishing() && a.live;
    }

    /** Closes the video (the adhan alert needs the screen). */
    static void closeIfOpen() {
        YouTubeActivity a = current.get();
        if (a != null && !a.isFinishing()) a.finish();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!read(getIntent())) {
            finish();
            return;
        }
        current = new WeakReference<>(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        cover = buildCover();
        setContentView(root);
        open();
    }

    /** What to play, as ways to try in order: embedded where that is allowed, then on YouTube's own pages. */
    private boolean read(Intent in) {
        ArrayList<Try> list = new ArrayList<>();
        List<String> own = new ArrayList<>(), rest = new ArrayList<>();
        String json = in.getStringExtra("list"), v = in.getStringExtra("v");
        try {
            JSONArray a = json == null ? new JSONArray().put(new JSONObject().put("v", v == null ? "" : v).put("e", true)) : new JSONArray(json);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String id = o.optString("v"), u = o.optString("u");
                if (u.startsWith("https://www.youtube.com/")) { list.add(new Try("", u)); continue; }
                if (!id.matches(ID)) continue;
                if (o.optBoolean("e", true)) { list.add(new Try(id, null)); rest.add(id); } else own.add(id);
            }
        } catch (Exception ignored) { }
        own.addAll(rest);
        for (int i = 0; i < own.size() && i < 3; i++) list.add(new Try(own.get(i), "https://www.youtube.com/watch?v=" + own.get(i)));
        if (list.isEmpty()) return false;
        tries.clear();
        tries.addAll(list);
        at = 0;
        title = in.getStringExtra("t") == null ? "" : in.getStringExtra("t");
        kind = in.getStringExtra("k") == null ? "" : in.getStringExtra("k");
        live = in.getBooleanExtra("live", false);
        return true;
    }

    /** Another video while this one is open (a second press on "watch"): play that one here. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String was = tries.isEmpty() ? "" : tries.get(at).v;
        ArrayList<Try> before = new ArrayList<>(tries);
        int i = at;
        if (root == null || !read(intent)) return;
        if (!was.isEmpty() && was.equals(tries.get(0).v)) { // the one that is playing: leave it
            tries.clear();
            tries.addAll(before);
            at = i;
            return;
        }
        setIntent(intent);
        open();
    }

    // ---------- opening ----------

    /** A fresh view for each try, so nothing of the last one stays (its sound, its keys, the browser it said it was). */
    @SuppressLint("SetJavaScriptEnabled")
    private void open() {
        Try t = tries.get(at);
        page = t.url != null;
        moved = arrived = false;
        errors = fullTries = 0;
        askedFull = 0;
        skipX = skipY = -1;
        drop();
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setTextZoom(100);
        web.setWebViewClient(client);
        web.setWebChromeClient(chrome);
        try { CookieManager.getInstance().setAcceptThirdPartyCookies(web, true); } catch (Exception ignored) { }
        root.removeAllViews();
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        ui.removeCallbacks(watch);
        if (page) {
            s.setUserAgentString(BrowserActivity.UA);
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
            web.setFocusable(true);
            web.setFocusableInTouchMode(true);
            root.addView(cover, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            coverText.setText(live ? "جاري تشغيل البث…" : "جاري تشغيل " + (title.isEmpty() ? "الفيديو" : title) + "…");
            pageAt = SystemClock.uptimeMillis();
            web.loadUrl(t.url);
            web.requestFocus();
            ui.postDelayed(watch, 1500);
        } else {
            web.setFocusable(false);
            web.addJavascriptInterface(new Host(web), "Host");
            web.loadUrl("https://" + HOST + "/player.html?v=" + t.v + "&t=" + Uri.encode(title) + (live ? "&live=1" : "&k=" + Uri.encode(kind)));
        }
    }

    /** This one cannot play: the next way, or say so and close. code: the player's own (2, 100 gone; 101, 150… not in apps), -1 no connection. */
    private void next(int code) {
        if (isFinishing()) return;
        Log.w("OthioTV", "video " + tries.get(at).v + (page ? " (its page)" : " (embedded)") + " did not play: " + code);
        String gone = code == 2 || code == 100 ? tries.get(at).v : "";
        boolean unreachable = code < 0 && page; // YouTube's own page does not open either: no use trying the others
        at++;
        while (at < tries.size() && (!gone.isEmpty() && gone.equals(tries.get(at).v) || code < 0 && tries.get(at).url == null)) at++;
        if (at < tries.size() && !unreachable) { open(); return; }
        Toast.makeText(this, code < 0 ? "تعذّر الاتصال بيوتيوب — تأكد من الإنترنت" : live ? "البث ما يشتغل الحين، جرّب بعد شوي" : "هذا الفيديو ما يشتغل الحين، جرّب بعد شوي",
                Toast.LENGTH_LONG).show();
        finish();
    }

    private final WebViewClient client = new WebViewClient() {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
            Uri u = req.getUrl();
            if (!HOST.equals(u.getHost())) return null; // YouTube itself goes to the network as usual
            String path = u.getPath() == null ? "" : u.getPath().replaceFirst("^/+", "");
            if (path.isEmpty()) path = "player.html";
            boolean html = path.equals("player.html");
            if (!html && !path.matches("fonts/[A-Za-z0-9_-]+\\.ttf")) return missing();
            try {
                InputStream in = getAssets().open(path);
                Map<String, String> h = new HashMap<>();
                h.put("Cache-Control", "no-cache");
                h.put("Access-Control-Allow-Origin", "*");
                return new WebResourceResponse(html ? "text/html" : "font/ttf", html ? "utf-8" : null, 200, "OK", h, in);
            } catch (Exception e) {
                return missing();
            }
        }

        /** The video took more memory than the TV has: back to the app, which stays. */
        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            if (view == web && !isFinishing()) {
                Toast.makeText(YouTubeActivity.this, "ذاكرة التلفزيون ما كفت الفيديو، جرّبه مرة ثانية", Toast.LENGTH_LONG).show();
                finish();
            }
            return true;
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError error) {
            if (view != web || !page || moved || !req.isForMainFrame()) return;
            Log.w("OthioTV", "page error " + error.getErrorCode() + " " + error.getDescription());
            // no connection: say so soon, not after the long wait. A load that another one replaced reports an error too: then the player turns up
            ui.postDelayed(() -> { if (view == web && page && !arrived) next(-1); }, 3000);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
            // stay on the video: links out of it (the logo, an advert) are ignored
            if (!req.isForMainFrame()) return false;
            String h = String.valueOf(req.getUrl().getHost());
            return !(page ? h.equals("youtube.com") || h.endsWith(".youtube.com") : HOST.equals(h));
        }
    };

    private static WebResourceResponse missing() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap<>(),
                new ByteArrayInputStream(new byte[0]));
    }

    private final WebChromeClient chrome = new WebChromeClient() {
        @Override
        public void onShowCustomView(View view, CustomViewCallback done) {
            if (custom != null || root == null) { done.onCustomViewHidden(); return; }
            custom = view;
            customDone = done;
            root.addView(view, Math.max(0, root.indexOfChild(cover)), // under the cover while the picture has not started
                    new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (root.indexOfChild(cover) < 0) view.bringToFront();
        }

        @Override
        public void onHideCustomView() {
            hideCustom();
        }
    };

    private void hideCustom() {
        if (custom == null) return;
        if (root != null) root.removeView(custom);
        custom = null;
        if (customDone != null) try { customDone.onCustomViewHidden(); } catch (Exception ignored) { }
        customDone = null;
    }

    private View buildCover() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setBackgroundColor(Color.BLACK);
        c.setClickable(true);
        ProgressBar p = new ProgressBar(this);
        p.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xFF56D8C6));
        c.addView(p, new LinearLayout.LayoutParams(dp(56), dp(56)));
        coverText = new TextView(this);
        coverText.setTextColor(0xE6FFFFFF);
        coverText.setTextSize(20);
        coverText.setGravity(Gravity.CENTER);
        coverText.setPadding(dp(40), dp(22), dp(40), 0);
        try { coverText.setTypeface(Typeface.createFromAsset(getAssets(), "fonts/ReadexPro.ttf")); } catch (Exception ignored) { }
        c.addView(coverText);
        return c;
    }

    // ---------- a video on its own YouTube page ----------

    /** player there, playing, time, length, full screen, advert, error, the skip button, the full-screen button, the page's video */
    private static final String PROBE = "(function(){try{var d=document,p=d.getElementById('movie_player'),v=d.querySelector('#movie_player video')||d.querySelector('video'),"
            + "at=function(q){var e=d.querySelector(q),r=e&&e.offsetParent?e.getBoundingClientRect():null;return r&&r.width?((r.left+r.width/2)/innerWidth)+','+((r.top+r.height/2)/innerHeight):'-1,-1'},"
            + "er=d.querySelector('.ytp-error,yt-player-error-message-renderer,yt-playability-error-supported-renderers'),"
            + "no=function(){try{var s=p.getPlayerResponse().playabilityStatus.status;return !!s&&s!='OK'}catch(e){return false}};"
            + "return [p?1:0,v&&!v.paused&&v.readyState>2?1:0,v?v.currentTime:0,v&&isFinite(v.duration)?v.duration:0,d.fullscreenElement?1:0,"
            + "p&&p.classList.contains('ad-showing')?1:0,(er&&er.offsetParent)||no()?1:0,at('.ytp-skip-ad-button,.ytp-ad-skip-button-modern,.ytp-ad-skip-button'),"
            + "at('.ytp-fullscreen-button'),new URLSearchParams(location.search).get('v')||''].join(',')}catch(e){return ''}})()";

    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            if (web == null || !page || isFinishing()) return;
            final WebView w = web;
            w.evaluateJavascript(PROBE, r -> { if (w == web && page && !isFinishing()) seen((r == null ? "" : r.replace("\"", "")).split(",")); });
            ui.postDelayed(this, 700);
        }
    };

    private void seen(String[] x) {
        long now = SystemClock.uptimeMillis();
        if (x.length < 11) { // the page is not there yet
            if (now - pageAt > 35000) next(-1);
            return;
        }
        boolean player = x[0].equals("1"), playing = x[1].equals("1"), full = x[4].equals("1") || custom != null, ad = x[5].equals("1"), bad = x[6].equals("1");
        if (player) arrived = true;
        float time = num(x[2]), length = num(x[3]);
        skipX = ad ? num(x[7]) : -1;
        skipY = ad ? num(x[8]) : -1;
        String id = x.length > 11 ? x[11] : "", mine = tries.get(at).v;
        if (moved && !mine.isEmpty() && !id.isEmpty() && !id.equals(mine)) { finish(); return; }   // it ended and YouTube went on to another one
        if (moved && !ad && !live && length > 5 && time >= length - 0.9f) { finish(); return; }
        if (bad && !playing) { if (++errors >= 3) { next(150); return; } } else errors = 0;
        if (playing && (time > 0.2f || ad)) {
            if (!full && fullTries < 5 && now - askedFull > 1600) {
                askedFull = now;
                fullTries++;
                float fx = num(x[9]), fy = num(x[10]);
                if (fullTries % 2 == 1 || fx < 0) key(KeyEvent.KEYCODE_F); else tap(fx, fy);   // the player's own key for it, or its button
            }
            if ((full || fullTries >= 5) && !moved) {
                moved = true;
                root.removeView(cover);
            }
        } else if (!moved) {
            if (player && now - pageAt > 4000) run("p.playVideo&&p.playVideo()");
            if (now - pageAt > (player ? 45000 : 35000)) next(player ? 150 : -1);
        }
    }

    private static float num(String s) {
        try { return Float.parseFloat(s); } catch (Exception e) { return -1; }
    }

    private void run(String js) {
        if (web != null) web.evaluateJavascript("(function(){try{var p=document.getElementById('movie_player');if(p){" + js + "}}catch(e){}})()", null);
    }

    private void key(int code) {
        if (web == null) return;
        web.requestFocus();
        web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        web.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    /** A touch at a point of the picture (fractions of its size). */
    private void tap(double fx, double fy) {
        View on = custom != null ? custom : web;
        if (on == null) return;
        float x = (float) (on.getWidth() * fx), y = (float) (on.getHeight() * fy);
        long t = SystemClock.uptimeMillis();
        MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent u = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0);
        d.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        u.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        on.dispatchTouchEvent(d);
        on.dispatchTouchEvent(u);
        d.recycle();
        u.recycle();
    }

    // ---------- the remote ----------

    /** ok, play, pause, left, right, info */
    private void send(String k) {
        if (web == null) return;
        if (!page) { web.evaluateJavascript("window.K&&window.K('" + k + "')", null); return; }
        if (!moved) return;
        switch (k) {
            case "ok":
                if (skipX >= 0) tap(skipX, skipY);
                else run("p.getPlayerState()==1?p.pauseVideo():p.playVideo()");
                break;
            case "play": run("p.playVideo()"); break;
            case "pause": run("p.pauseVideo()"); break;
            case "left": run("p.seekTo(Math.max(0,p.getCurrentTime()-10),true)"); break;
            case "right": run("p.seekTo(p.getCurrentTime()+10,true)"); break;
            default: break;
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                if (!down) finish();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_SPACE:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_HEADSETHOOK:
                if (down && e.getRepeatCount() == 0) send("ok");
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                if (down) send("play");
                return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_STOP:
                if (down) send("pause");
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                if (down && !live) seek("left");
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (down && !live) seek("right");
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_INFO:
                if (down) send("info");
                return true;
            default:
                return super.dispatchKeyEvent(e); // volume and the rest stay with the TV
        }
    }

    private void seek(String dir) {
        long t = SystemClock.uptimeMillis();
        if (t - lastSeek < 220) return; // holding the key seeks steadily, not in a flood
        lastSeek = t;
        send(dir);
    }

    /** What player.html may ask of the app; tied to its own view, so a late word from the last video is ignored. */
    class Host {
        private final WebView of;
        Host(WebView of) { this.of = of; }

        /** The advert "Skip" button: a touch at that point of the player. */
        @JavascriptInterface
        public void tap(final double fx, final double fy) {
            runOnUiThread(() -> { if (of == web) YouTubeActivity.this.tap(fx, fy); });
        }

        /** The video cannot play here: gone (2, 100), no connection (-1), or not allowed in apps (101, 150, 15x). */
        @JavascriptInterface
        public void failed(final int code) {
            runOnUiThread(() -> { if (of == web && !page) next(code); });
        }
    }

    // ---------- leaving ----------

    private void drop() {
        hideCustom();
        if (web == null) return;
        WebView w = web;
        web = null;
        if (root != null) root.removeView(w);
        w.stopLoading();
        w.loadUrl("about:blank");
        w.destroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Front.set(this);
    }

    @Override
    protected void onPause() {
        Front.clear(this);
        send("pause");
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (current.get() == this) current = new WeakReference<>(null);
        drop();
        super.onDestroy();
    }
}
