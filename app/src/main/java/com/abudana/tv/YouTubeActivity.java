package com.abudana.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

/**
 * Plays a recipe video inside the app: the YouTube embedded player in a full-screen WebView.
 * The page is served from the app's assets under https://com.abudana.tv/ so YouTube receives the
 * app's identity as the referrer (embeds without one are refused). The remote drives the player:
 * OK play/pause (or tap "Skip" on an advert), left/right seek 10 s, Back closes.
 */
public class YouTubeActivity extends Activity {
    static final String HOST = "com.abudana.tv";
    private static WeakReference<YouTubeActivity> current = new WeakReference<>(null);

    private WebView web;
    private String vid;
    private boolean live;
    private long lastSeek;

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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        vid = getIntent().getStringExtra("v");
        live = getIntent().getBooleanExtra("live", false);
        String title = getIntent().getStringExtra("t");
        if (vid == null || !vid.matches("[A-Za-z0-9_-]{11}")) {
            finish();
            return;
        }
        current = new WeakReference<>(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(false);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setTextZoom(100);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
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

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                // stay on the player: links out of the video (the logo, an advert) are ignored
                return req.isForMainFrame() && !HOST.equals(req.getUrl().getHost());
            }
        });
        web.addJavascriptInterface(new Host(), "Host");
        web.setFocusable(false);
        // the player sits in an iframe from youtube.com; let it keep its own cookies like a normal embed
        try { CookieManager.getInstance().setAcceptThirdPartyCookies(web, true); } catch (Exception ignored) { }
        setContentView(web);
        load(title);
    }

    private void load(String title) {
        web.loadUrl("https://" + HOST + "/player.html?v=" + vid + "&t=" + Uri.encode(title == null ? "" : title) + (live ? "&live=1" : ""));
    }

    /** Another video while this one is open (a second press on "watch"): play that one here. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String v = intent.getStringExtra("v");
        if (web == null || v == null || !v.matches("[A-Za-z0-9_-]{11}") || v.equals(vid)) return;
        setIntent(intent);
        vid = v;
        live = intent.getBooleanExtra("live", false);
        load(intent.getStringExtra("t"));
    }

    private static WebResourceResponse missing() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap<>(),
                new ByteArrayInputStream(new byte[0]));
    }

    private void js(String key) {
        if (web != null) web.evaluateJavascript("window.K&&window.K('" + key + "')", null);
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
                if (down && e.getRepeatCount() == 0) js("ok");
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                if (down) js("play");
                return true;
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_STOP:
                if (down) js("pause");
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
                if (down) js("info");
                return true;
            default:
                return super.dispatchKeyEvent(e); // volume and the rest stay with the TV
        }
    }

    private void seek(String dir) {
        long t = SystemClock.uptimeMillis();
        if (t - lastSeek < 220) return; // holding the key seeks steadily, not in a flood
        lastSeek = t;
        js(dir);
    }

    private void openInYouTubeApp() {
        Uri uri = Uri.parse("https://www.youtube.com/watch?v=" + vid);
        String[] pkgs = {"com.google.android.youtube.tv", "com.google.android.youtube"};
        for (String p : pkgs) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, uri).setPackage(p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return;
            } catch (ActivityNotFoundException ignored) { }
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { }
    }

    class Host {
        /** A touch at a point of the player (fractions of its size): the advert "Skip" button. */
        @JavascriptInterface
        public void tap(final double fx, final double fy) {
            runOnUiThread(() -> {
                if (web == null) return;
                float x = (float) (web.getWidth() * fx), y = (float) (web.getHeight() * fy);
                long t = SystemClock.uptimeMillis();
                MotionEvent d = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0);
                MotionEvent u = MotionEvent.obtain(t, t + 60, MotionEvent.ACTION_UP, x, y, 0);
                d.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                u.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                web.dispatchTouchEvent(d);
                web.dispatchTouchEvent(u);
                d.recycle();
                u.recycle();
            });
        }

        /** The video cannot play here: gone (2, 100), no connection (-1), or not allowed in apps (101, 150, 15x). */
        @JavascriptInterface
        public void failed(final int code) {
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (code == 2 || code == 100) {
                    Toast.makeText(YouTubeActivity.this, "هذا الفيديو غير متاح الحين", Toast.LENGTH_LONG).show();
                } else if (code < 0) {
                    Toast.makeText(YouTubeActivity.this, "تعذّر الاتصال بيوتيوب — تأكد من الإنترنت", Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(YouTubeActivity.this, "يفتح الفيديو في تطبيق يوتيوب", Toast.LENGTH_SHORT).show();
                    openInYouTubeApp();
                }
                finish();
            });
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
        js("pause");
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (current.get() == this) current = new WeakReference<>(null);
        if (web != null) {
            web.stopLoading();
            web.loadUrl("about:blank");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
