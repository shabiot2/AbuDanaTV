package com.abudana.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import android.widget.Toast;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.ViewGroup;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

public class MainActivity extends Activity {
    /** YouTube, kooora and ESPN serve their plain web pages to a desktop browser. */
    static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static java.lang.ref.WeakReference<MainActivity> me = new java.lang.ref.WeakReference<>(null);
    private WebView web;
    private UploadServer upload;
    private long asleepAt = 0;
    private static final int REQ_VOICE = 4242;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        me = new java.lang.ref.WeakReference<>(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#05191c"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setAllowUniversalAccessFromFileURLs(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        // The page declares a fixed 1920px-wide viewport; the WebView fits that canvas to the
        // real screen, whatever resolution or density the TV reports.
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url.startsWith("file:")) return false;
                openExternal(url);
                return true;
            }

            /** Short of memory, the system closed the page: start the page again. Without this the whole app goes down with it. */
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                if (view != web) return true;
                web = null;
                if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
                view.destroy();
                if (!isFinishing()) recreate();
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setFocusable(true);
        web.requestFocus();
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    /** The phone page's server: the same address every time (kept in prefs), so the phone's bookmark keeps working. */
    private synchronized UploadServer ensureUpload() {
        if (upload != null) return upload;
        SharedPreferences rp = getSharedPreferences("remote", MODE_PRIVATE);
        String token = rp.getString("token", null);
        if (token == null || token.length() < 8) {
            token = UploadServer.newToken(8);
            rp.edit().putString("token", token).apply();
        }
        upload = new UploadServer(new File(getFilesDir(), "bg"), new File(getFilesDir(), "media"), token, new UploadServer.Listener() {
            @Override
            public void onPhoto(File f) {
                js("window.abuDanaPhoto&&window.abuDanaPhoto(" + JSONObject.quote(Uri.fromFile(f).toString()) + ")");
            }

            @Override
            public void onMedia(File f) {
                js("window.abuDanaMedia&&window.abuDanaMedia(" + JSONObject.quote(UploadServer.describe(f)) + ")");
            }

            @Override
            public void onCommand(String c) {
                if (c.startsWith("key:")) remoteKey(c.substring(4));
                else if (c.startsWith("vol:")) remoteVolume(c.substring(4));
                else js("window.abuDanaCmd&&window.abuDanaCmd(" + JSONObject.quote(c) + ")");
            }
        });
        return upload;
    }

    /** Once the phone page has been used, it answers whenever the launcher runs. */
    private void autoStartRemote() {
        if (!getSharedPreferences("remote", MODE_PRIVATE).getBoolean("used", false)) return;
        new Thread(() -> {
            try {
                UploadServer u = ensureUpload();
                if (!u.isRunning()) u.start();
            } catch (Exception ignored) { }
        }, "abudana-remote-start").start();
    }

    private void js(final String code) {
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(code, null); });
    }

    /** A key from the phone: to whichever screen of this app is in front, else to the TV through the accessibility service. */
    private void remoteKey(final String k) {
        runOnUiThread(() -> {
            if ("home".equals(k)) {
                HomeWatchService.openLauncher(this, "remote");
                return;
            }
            int code;
            switch (k) {
                case "up": code = KeyEvent.KEYCODE_DPAD_UP; break;
                case "down": code = KeyEvent.KEYCODE_DPAD_DOWN; break;
                case "left": code = KeyEvent.KEYCODE_DPAD_LEFT; break;
                case "right": code = KeyEvent.KEYCODE_DPAD_RIGHT; break;
                case "ok": code = KeyEvent.KEYCODE_DPAD_CENTER; break;
                case "back": code = KeyEvent.KEYCODE_BACK; break;
                case "playpause": code = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE; break;
                default: return;
            }
            Activity a = Front.get();
            if (a != null) {
                long t = SystemClock.uptimeMillis();
                a.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
                a.dispatchKeyEvent(new KeyEvent(t, t + 30, KeyEvent.ACTION_UP, code, 0));
                return;
            }
            HomeWatchService.global(k);
        });
    }

    private void remoteVolume(String v) {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            int dir = "up".equals(v) ? AudioManager.ADJUST_RAISE : "down".equals(v) ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_TOGGLE_MUTE;
            if (am != null) am.adjustSuggestedStreamVolume(dir, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI);
        } catch (Exception ignored) { }
    }

    /** Google's voice input in Arabic; the words go to the page, which turns them into an action. */
    private void startVoice() {
        runOnUiThread(() -> {
            // the Quran radio goes quiet while the voice search listens
            if (web != null) web.evaluateJavascript("window.othioDuck&&window.othioDuck()", null);
            try {
                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA")
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-SA")
                        .putExtra(RecognizerIntent.EXTRA_PROMPT, "قل اللي تبيه")
                        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
                startActivityForResult(i, REQ_VOICE);
            } catch (Exception e) {
                js("window.abuDanaVoiceFail&&window.abuDanaVoiceFail()");
            }
        });
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_VOICE) return;
        ArrayList<String> r = data == null ? null : data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (res == RESULT_OK && r != null && !r.isEmpty()) js("window.abuDanaVoice&&window.abuDanaVoice(" + JSONObject.quote(r.get(0)) + ")");
    }

    private static ArrayList<String[]> parseList(JSONArray arr) {
        ArrayList<String[]> list = new ArrayList<>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            JSONArray a = o.optJSONArray("a");
            StringBuilder more = new StringBuilder();
            for (int k = 0; a != null && k < a.length(); k++) if (!a.optString(k).isEmpty()) more.append(more.length() > 0 ? "\n" : "").append(a.optString(k));
            list.add(new String[]{o.optString("t"), o.optString("u"), o.optString("l"), more.toString()});
        }
        return list;
    }

    private void openExternal(String url) {
        Uri uri = Uri.parse(url);
        // Prefer the YouTube app on Android TV / Google TV
        String[] pkgs = {"com.google.android.youtube.tv", "com.google.android.youtube"};
        for (String p : pkgs) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, uri);
                i.setPackage(p);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            } catch (ActivityNotFoundException ignored) { }
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, uri);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (ActivityNotFoundException ignored) { }
    }

    /** A timer went off (see Timers): the page shows what it is for. */
    static void timer(String name) {
        MainActivity m = me.get();
        if (m == null || m.web == null) return; // a new page finds it over by the time it kept
        m.web.evaluateJavascript("window.othioTimer&&window.othioTimer(" + JSONObject.quote(name) + ")", null);
    }

    /** Everything stops, the screen goes dark, and the TV goes to standby where the accessibility service may ask for it. */
    private void goSleep() {
        asleepAt = SystemClock.elapsedRealtime();
        Timers.closePlayers();
        try { // another app's video or music pauses when it loses the sound
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.requestAudioFocus(f -> { }, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        } catch (Exception ignored) { }
        if (Front.get() != this) HomeWatchService.openLauncher(this, "cmd");
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        dim(0f);
        iconUi.postDelayed(() -> { if (asleepAt > 0) HomeWatchService.standby(); }, 2500);
    }

    private void wakeUp() {
        if (asleepAt == 0) return;
        asleepAt = 0;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        dim(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
    }

    private void dim(float b) {
        WindowManager.LayoutParams p = getWindow().getAttributes();
        p.screenBrightness = b;
        getWindow().setAttributes(p);
    }

    public class Bridge {
        /** The page's timers that must go off over a player or another app: "sleep" and "kids" (milliseconds; 0 takes it off). */
        @JavascriptInterface
        public void timer(String name, String ms) {
            if (!"sleep".equals(name) && !"kids".equals(name)) return;
            try { Timers.set(MainActivity.this, name, Long.parseLong(ms)); } catch (NumberFormatException ignored) { }
        }

        @JavascriptInterface
        public void sleepNow() { runOnUiThread(MainActivity.this::goSleep); }

        @JavascriptInterface
        public void awake() { runOnUiThread(MainActivity.this::wakeUp); }

        /** A number that stays the same for this app on this TV, for tying an activation code to one screen. */
        @JavascriptInterface
        public String deviceId() {
            try { return android.provider.Settings.Secure.getString(getContentResolver(), android.provider.Settings.Secure.ANDROID_ID); }
            catch (Exception e) { return ""; }
        }

        /** What the TV has: its memory in MB and whether Android counts it as a low-memory device. */
        @JavascriptInterface
        public String device() {
            JSONObject o = new JSONObject();
            try {
                android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
                android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                o.put("ram", mi.totalMem / 1048576L);
                o.put("low", am.isLowRamDevice());
                o.put("sdk", android.os.Build.VERSION.SDK_INT);
            } catch (Exception ignored) { }
            return o.toString();
        }

        /** The TV's inputs (HDMI ports, the devices on them, the built-in tuner) as [{id,label,type,pass,parent}]. */
        @JavascriptInterface
        public String getInputs() {
            JSONArray out = new JSONArray();
            try {
                TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
                if (tim == null) return "[]";
                for (TvInputInfo info : tim.getTvInputList()) {
                    try {
                        if (info.isHidden(MainActivity.this)) continue;
                        CharSequence custom = info.loadCustomLabel(MainActivity.this);
                        CharSequence label = info.loadLabel(MainActivity.this);
                        String name = custom != null && custom.length() > 0 ? custom.toString() : (label != null ? label.toString() : "");
                        JSONObject o = new JSONObject();
                        o.put("id", info.getId());
                        o.put("label", name);
                        o.put("type", info.getType());
                        o.put("pass", info.isPassthroughInput());
                        o.put("parent", info.getParentId() == null ? "" : info.getParentId());
                        out.put(o);
                    } catch (Exception ignored) { }
                }
            } catch (Exception ignored) { }
            return out.toString();
        }

        /** Shows one of the TV's inputs through the TV's own player (as before 1.0.31: the in-app view stayed black on
         *  TCL); the watch brings the launcher back when the device is switched off. */
        @JavascriptInterface
        public void openInput(final String id) {
            openInputNamed(id, "");
        }

        @JavascriptInterface
        public void openInputNamed(final String id, final String name) {
            if (id == null || id.isEmpty()) return;
            runOnUiThread(() -> {
                boolean pass = InputActivity.isPassthrough(MainActivity.this, id);
                ReturnService.start(MainActivity.this);
                InputActivity.openTvPlayer(MainActivity.this, id, pass);
            });
        }

        @JavascriptInterface
        public void openUrl(final String url) {
            runOnUiThread(() -> openExternal(url));
        }

        @JavascriptInterface
        public String getApps() {
            PackageManager pm = getPackageManager();
            Map<String, JSONObject> out = new LinkedHashMap<>();
            String[] cats = {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER};
            for (String cat : cats) {
                Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
                List<ResolveInfo> list = pm.queryIntentActivities(q, 0);
                for (ResolveInfo ri : list) {
                    String pkg = ri.activityInfo.packageName;
                    if (pkg.equals(getPackageName()) || out.containsKey(pkg)) continue;
                    try {
                        long upd = 0;
                        try { upd = pm.getPackageInfo(pkg, 0).lastUpdateTime; } catch (Exception ignored) { }
                        File webIcon = new File(iconDir(), pkg + ".png");
                        String ck = pkg + "@" + upd + "@" + ri.activityInfo.name + "@" + (webIcon.exists() ? webIcon.lastModified() : 0);
                        JSONObject o = APP_CACHE.get(ck);
                        if (o == null) {
                            o = describeApp(pm, ri, pkg, webIcon);
                            APP_CACHE.put(ck, o);
                        }
                        out.put(pkg, o);
                    } catch (Exception ignored) { }
                }
            }
            JSONArray arr = new JSONArray();
            for (JSONObject o : out.values()) arr.put(o);
            fetchWebIcons(new java.util.ArrayList<>(out.keySet()));
            return arr.toString();
        }

        @JavascriptInterface
        public void launchApp(final String pkg) {
            runOnUiThread(() -> {
                PackageManager pm = getPackageManager();
                Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
                if (i == null) i = pm.getLaunchIntentForPackage(pkg);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try { startActivity(i); } catch (Exception ignored) { }
                }
            });
        }

        /** Opens the native player with a list of {t: title, u: url, l: logo, a: [other addresses of the same thing]}. */
        @JavascriptInterface
        public void playList(String json, int index, boolean live) {
            try {
                ArrayList<String[]> list = parseList(new JSONArray(json));
                if (list.isEmpty()) return;
                PlayerActivity.items = list;
                PlayerActivity.startIndex = Math.max(0, Math.min(index, list.size() - 1));
                PlayerActivity.live = live;
                runOnUiThread(() -> startActivity(new Intent(MainActivity.this, PlayerActivity.class)));
            } catch (Exception ignored) { }
        }

        /** Voice input (the mic button on screen, or the remote's search key). */
        @JavascriptInterface
        public void voice() {
            startVoice();
        }

        /** A followed team's goal or kick-off. Shown over the player when it is in front ("player"), as a toast over
         *  other apps ("toast"), or left to the page when the launcher itself is in front ("web"). */
        @JavascriptInterface
        public String notify(String json) {
            try {
                JSONObject o = new JSONObject(json);
                final String title = o.optString("title"), sub = o.optString("sub");
                final ArrayList<String[]> offer = parseList(o.optJSONArray("fam"));
                final int idx = o.optInt("idx", 0);
                final Activity a = Front.get();
                if (a instanceof PlayerActivity) {
                    runOnUiThread(() -> ((PlayerActivity) a).showAlert(title, sub, offer, idx));
                    return "player";
                }
                if (a instanceof MultiActivity) {
                    runOnUiThread(() -> ((MultiActivity) a).showAlert(title, sub));
                    return "multi";
                }
                if (a == MainActivity.this) return "web";
                runOnUiThread(() -> Toast.makeText(getApplicationContext(), sub.isEmpty() ? title : title + "\n" + sub, Toast.LENGTH_LONG).show());
                return "toast";
            } catch (Exception e) {
                return "web";
            }
        }

        /** Two channels at once: [{fam:[{t,u,l}], idx}, {fam, idx}]. */
        @JavascriptInterface
        public void playMulti(String json) {
            try {
                JSONArray arr = new JSONArray(json);
                ArrayList<MultiActivity.Pane> ps = new ArrayList<>();
                for (int i = 0; i < arr.length() && ps.size() < 2; i++) {
                    JSONObject o = arr.getJSONObject(i);
                    MultiActivity.Pane p = new MultiActivity.Pane();
                    p.fam = parseList(o.optJSONArray("fam"));
                    p.idx = Math.max(0, Math.min(o.optInt("idx", 0), Math.max(0, p.fam.size() - 1)));
                    if (!p.fam.isEmpty()) ps.add(p);
                }
                if (ps.size() < 2) return;
                MultiActivity.panes = ps;
                runOnUiThread(() -> {
                    PlayerActivity.closeIfOpen();
                    startActivity(new Intent(MainActivity.this, MultiActivity.class));
                });
            } catch (Exception ignored) { }
        }

        /** A request from the phone that opens something on the home screen: bring it in front (keeping what the page opens). */
        @JavascriptInterface
        public void front() {
            runOnUiThread(() -> {
                if (Front.get() == MainActivity.this) return;
                HomeWatchService.openLauncher(MainActivity.this, "cmd");
            });
        }

        /** Brings this screen back in front of the player so the adhan alert is seen (the Haram's live stream stays). */
        @JavascriptInterface
        public void adhanFront() {
            runOnUiThread(() -> {
                PlayerActivity.closeIfOpen();
                InputActivity.closeIfOpen();
                if (!YouTubeActivity.liveOpen()) YouTubeActivity.closeIfOpen();
            });
        }

        /** Plays a YouTube video (a recipe's method) inside the app. */
        @JavascriptInterface
        public void playYouTube(final String id, final String title) {
            if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) return;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(MainActivity.this, YouTubeActivity.class)
                            .putExtra("v", id).putExtra("t", title == null ? "" : title));
                } catch (Exception e) {
                    openExternal("https://www.youtube.com/watch?v=" + id);
                }
            });
        }

        /** A finished match's recap: the videos found for it [{v, e: may be embedded}] or a YouTube page [{u}]; the first that plays, plays here. */
        @JavascriptInterface
        public void playClips(final String json, final String title, final String kind) {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(MainActivity.this, YouTubeActivity.class).putExtra("list", json)
                            .putExtra("t", title == null ? "" : title).putExtra("k", kind == null ? "" : kind).putExtra("live", "live".equals(kind)));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "تعذّر تشغيل الفيديو", Toast.LENGTH_LONG).show();
                }
            });
        }

        /** The Haram's live stream inside the app: YouTube's embedded player, or its own page when that is not allowed. */
        @JavascriptInterface
        public void playLive(final String id, final String title) {
            if (id == null || !id.matches("[A-Za-z0-9_-]{11}")) return;
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(MainActivity.this, YouTubeActivity.class)
                            .putExtra("v", id).putExtra("t", title == null ? "" : title).putExtra("live", true));
                } catch (Exception e) {
                    openExternal("https://www.youtube.com/watch?v=" + id);
                }
            });
        }

        /** Auto-launch state for the settings screen: {on, boot, home, input, ver}. */
        @JavascriptInterface
        public String getAutoStatus() {
            JSONObject o = new JSONObject();
            try {
                SharedPreferences p = HomeWatchService.prefs(MainActivity.this);
                o.put("on", HomeWatchService.isEnabled(MainActivity.this));
                o.put("overlay", ReturnService.canReturn(MainActivity.this));
                o.put("usage", ReturnService.hasUsage(MainActivity.this));
                o.put("boot", p.getBoolean("on_boot", true));
                o.put("home", p.getBoolean("on_home", true));
                o.put("input", p.getBoolean("on_input", true));
                o.put("ver", getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
            } catch (Exception ignored) { }
            return o.toString();
        }

        @JavascriptInterface
        public void setPref(String key, boolean value) {
            if (!"on_boot".equals(key) && !"on_home".equals(key) && !"on_input".equals(key)) return;
            HomeWatchService.prefs(MainActivity.this).edit().putBoolean(key, value).apply();
        }

        /** The TV's accessibility settings, where the auto-launch service is switched on or off. */
        @JavascriptInterface
        public void openAccessibility(boolean enabling) {
            SharedPreferences.Editor e = HomeWatchService.prefs(MainActivity.this).edit();
            if (enabling) e.putLong("await_enable", System.currentTimeMillis()); else e.remove("await_enable");
            e.apply();
            runOnUiThread(() -> {
                String[] actions = {Settings.ACTION_ACCESSIBILITY_SETTINGS, Settings.ACTION_SETTINGS};
                for (String a : actions) {
                    try {
                        startActivity(new Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return;
                    } catch (Exception ignored) { }
                }
            });
        }

        /** "Display over other apps" for this app (lets it come back by itself on TVs that block the accessibility
         *  service); falls back to the list of special app access, then this app's page. */
        @JavascriptInterface
        public void openOverlaySettings() {
            HomeWatchService.prefs(MainActivity.this).edit().putLong("await_overlay", System.currentTimeMillis()).apply();
            runOnUiThread(() -> {
                Uri me = Uri.parse("package:" + getPackageName());
                Intent[] tries = {
                        new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, me),
                        new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
                        new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me),
                        new Intent(Settings.ACTION_SETTINGS)};
                for (Intent i : tries) {
                    try {
                        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return;
                    } catch (Exception ignored) { }
                }
            });
        }

        /** "Usage access" (lets it see that the TV's home screen came up after another app). */
        @JavascriptInterface
        public void openUsageSettings() {
            runOnUiThread(() -> {
                Intent[] tries = {
                        new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:" + getPackageName())),
                        new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
                        new Intent(Settings.ACTION_SETTINGS)};
                for (Intent i : tries) {
                    try {
                        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return;
                    } catch (Exception ignored) { }
                }
            });
        }

        /** This app's page in the TV settings (where restricted settings can be allowed). */
        @JavascriptInterface
        public void openAppInfo() {
            runOnUiThread(() -> {
                try {
                    startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    try { startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                    catch (Exception ignored) { }
                }
            });
        }

        /** The TV's original home screen; the auto-launch leaves it alone for three minutes. */
        @JavascriptInterface
        public void openStockHome() {
            HomeWatchService.prefs(MainActivity.this).edit()
                    .putLong("pause_until", System.currentTimeMillis() + 3 * 60_000L).apply();
            runOnUiThread(() -> {
                ComponentName c = HomeWatchService.stockHome(MainActivity.this);
                if (c == null) return;
                try {
                    startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            .setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception ignored) { }
            });
        }

        /** Fetches a URL natively (no browser CORS limits) and hands the text back to the page. */
        @JavascriptInterface
        public void httpGet(final String id, final String url) {
            new Thread(() -> {
                int code = 0;
                String body = null;
                try {
                    String target = url;
                    for (int hop = 0; hop < 6; hop++) {
                        HttpURLConnection c = (HttpURLConnection) new URL(target).openConnection();
                        c.setInstanceFollowRedirects(false);
                        c.setConnectTimeout(15000);
                        c.setReadTimeout(30000);
                        String host = Uri.parse(target).getHost();
                        boolean desk = host != null && (host.equals("youtube.com") || host.endsWith(".youtube.com")
                                || host.endsWith("kooora.com") || host.endsWith("espn.com"));
                        c.setRequestProperty("User-Agent", desk ? DESKTOP_UA : PlayerActivity.UA);
                        c.setRequestProperty("Accept", "*/*");
                        if (desk) c.setRequestProperty("Accept-Language", "ar,en;q=0.8");
                        code = c.getResponseCode();
                        if (code >= 300 && code < 400) {
                            String loc = c.getHeaderField("Location");
                            c.disconnect();
                            if (loc == null) break;
                            target = new URL(new URL(target), loc).toString();
                            continue;
                        }
                        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                        if (in != null) {
                            ByteArrayOutputStream bos = new ByteArrayOutputStream();
                            byte[] buf = new byte[16384];
                            int n;
                            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                            in.close();
                            body = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                        }
                        c.disconnect();
                        break;
                    }
                } catch (Exception e) {
                    code = 0;
                    body = null;
                }
                final String js = "window.__abuHttp&&window.__abuHttp(" + JSONObject.quote(id) + "," + code + ","
                        + (body == null ? "null" : JSONObject.quote(body)) + ")";
                runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
            }).start();
        }

        /** Any request (method, headers as JSON, body); answers window.__abuHttpX(id, status, body), the body of
         *  an error included, so the page can say what went wrong. */
        @JavascriptInterface
        public void http(final String id, final String method, final String url, final String headers, final String body) {
            new Thread(() -> {
                int code = 0;
                String text = null;
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                    String m = method == null || method.isEmpty() ? "GET" : method.toUpperCase(java.util.Locale.ROOT);
                    c.setRequestMethod(m);
                    c.setInstanceFollowRedirects(true);
                    c.setConnectTimeout(15000);
                    c.setReadTimeout(90000);
                    c.setRequestProperty("User-Agent", PlayerActivity.UA);
                    c.setRequestProperty("Accept", "*/*");
                    if (headers != null && !headers.isEmpty()) {
                        JSONObject h = new JSONObject(headers);
                        java.util.Iterator<String> it = h.keys();
                        while (it.hasNext()) {
                            String k = it.next();
                            c.setRequestProperty(k, h.optString(k));
                        }
                    }
                    if (body != null && !body.isEmpty() && !"GET".equals(m)) {
                        byte[] b = body.getBytes(StandardCharsets.UTF_8);
                        c.setDoOutput(true);
                        c.setFixedLengthStreamingMode(b.length);
                        java.io.OutputStream os = c.getOutputStream();
                        os.write(b);
                        os.close();
                    }
                    code = c.getResponseCode();
                    InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                    if (in != null) {
                        ByteArrayOutputStream bos = new ByteArrayOutputStream();
                        byte[] buf = new byte[16384];
                        int n;
                        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                        in.close();
                        text = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                    }
                    c.disconnect();
                } catch (Exception e) {
                    code = 0;
                    text = null;
                }
                final String js = "window.__abuHttpX&&window.__abuHttpX(" + JSONObject.quote(id) + "," + code + ","
                        + (text == null ? "null" : JSONObject.quote(text)) + ")";
                runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
            }).start();
        }

        /** The TV browser: a page, a site name or words to look up (empty: its start page). */
        @JavascriptInterface
        public void openBrowser(final String url) {
            runOnUiThread(() -> {
                Intent i = new Intent(MainActivity.this, BrowserActivity.class);
                i.putExtra("url", url == null ? "" : url);
                try { startActivity(i); } catch (Exception ignored) { }
            });
        }

        /** Starts the "send a photo from your phone" receiver and returns its address and QR code. */
        @JavascriptInterface
        public String startUpload() {
            try {
                getSharedPreferences("remote", MODE_PRIVATE).edit().putBoolean("used", true).apply();
                ensureUpload();
                String url = upload.start();
                JSONObject o = new JSONObject();
                if (url == null) {
                    o.put("ok", false);
                    o.put("err", "noip");
                } else {
                    o.put("ok", true);
                    o.put("url", url);
                    o.put("qr", UploadServer.qrPng(url));
                }
                return o.toString();
            } catch (Exception e) {
                return "{\"ok\":false,\"err\":\"port\"}";
            }
        }

        /** Kept for older pages: the phone page's server stays on, since it is the phone remote too. */
        @JavascriptInterface
        public void stopUpload() { }

        /** The photos sent from the phone, newest first. */
        @JavascriptInterface
        public String listPhotos() {
            JSONArray arr = new JSONArray();
            File[] fs = new File(getFilesDir(), "bg").listFiles();
            if (fs != null) {
                Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
                for (File f : fs) {
                    if (!f.getName().endsWith(".jpg")) continue;
                    try {
                        JSONObject o = new JSONObject();
                        o.put("name", f.getName());
                        o.put("url", Uri.fromFile(f).toString());
                        arr.put(o);
                    } catch (Exception ignored) { }
                }
            }
            return arr.toString();
        }

        /** The photos and videos shared from the phone, newest first. */
        @JavascriptInterface
        public String listMedia() {
            return UploadServer.listMedia(new File(getFilesDir(), "media"));
        }

        @JavascriptInterface
        public void deleteMedia(String name) {
            UploadServer.deleteMedia(new File(getFilesDir(), "media"), name);
        }

        @JavascriptInterface
        public void clearMedia() {
            UploadServer.clearMedia(new File(getFilesDir(), "media"));
        }

        @JavascriptInterface
        public void deletePhoto(String name) {
            if (name == null || name.contains("/") || name.contains("..")) return;
            File f = new File(new File(getFilesDir(), "bg"), name);
            if (f.exists()) //noinspection ResultOfMethodCallIgnored
                f.delete();
        }

        /** Connection type (wifi / ethernet / none), Wi-Fi signal level 0–4, and whether the internet is reachable. */
        @JavascriptInterface
        public String getNetwork() {
            JSONObject o = new JSONObject();
            try {
                String type = "none";
                int level = -1;
                boolean ok = false;
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                Network n = cm != null ? cm.getActiveNetwork() : null;
                NetworkCapabilities nc = n != null ? cm.getNetworkCapabilities(n) : null;
                if (nc != null) {
                    ok = nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                    if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                        type = "ethernet";
                    } else if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                        type = "wifi";
                        try {
                            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                            if (wm != null) level = WifiManager.calculateSignalLevel(wm.getConnectionInfo().getRssi(), 5);
                        } catch (Exception ignored) { }
                    } else {
                        type = "other";
                    }
                }
                o.put("type", type);
                o.put("level", level);
                o.put("ok", ok);
            } catch (Exception ignored) { }
            return o.toString();
        }

        @JavascriptInterface
        public void openNetSettings() {
            runOnUiThread(() -> {
                String[] actions = {Settings.ACTION_WIFI_SETTINGS, Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS};
                for (String a : actions) {
                    try {
                        startActivity(new Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return;
                    } catch (Exception ignored) { }
                }
            });
        }

        @JavascriptInterface
        public void openSettings() {
            runOnUiThread(() -> {
                try { startActivity(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
                catch (Exception ignored) { }
            });
        }
    }

    private static final Map<String, JSONObject> APP_CACHE = new java.util.HashMap<>();

    /** An app for the home screen, in this order: its Google Play icon when one was found (kept on the TV);
     *  else its own original icon from its resources, read with its own theme so nothing is left out (the TV's
     *  launcher would hand back a themed circle with the logo shrunk inside); else its TV banner; else the icon
     *  the system gives. Icons come in one rounded shape, on two tones of their own colour. */
    private static JSONObject describeApp(PackageManager pm, ResolveInfo ri, String pkg, File webIcon) throws Exception {
        JSONObject o = new JSONObject();
        o.put("pkg", pkg);
        o.put("label", String.valueOf(ri.loadLabel(pm)));
        android.content.pm.ActivityInfo info = ri.activityInfo;
        Bitmap ib = null;
        if (webIcon != null && webIcon.exists()) {
            ib = BitmapFactory.decodeFile(webIcon.getAbsolutePath());
            if (ib != null) o.put("web", true);
        }
        if (ib == null) {
            Drawable d = original(pm, info, ri.getIconResource());
            if (d != null) {
                Bitmap b = iconBitmap(d);
                if (drawn(b)) ib = b;
            }
        }
        if (ib == null) {
            int bres = info.banner != 0 ? info.banner : (info.applicationInfo != null ? info.applicationInfo.banner : 0);
            Drawable banner = original(pm, info, bres);
            if (banner == null) {
                try { banner = info.loadBanner(pm); } catch (Exception ignored) { }
            }
            if (banner != null) {
                o.put("banner", true);
                o.put("bu", "data:image/webp;base64," + encode(render(banner, 480, 270), true));
            }
            Drawable icon = ri.loadIcon(pm);
            if (icon != null) ib = iconBitmap(icon);
        }
        if (ib != null) {
            o.put("iu", "data:image/png;base64," + encode(ib, false));
            int[] t = tones(ib);
            o.put("c1", String.format("#%06X", 0xFFFFFF & t[0]));
            o.put("c2", String.format("#%06X", 0xFFFFFF & t[1]));
        }
        return o;
    }

    /** A drawable straight from the app's own resources at the sharpest density, with the app's theme. */
    private static Drawable original(PackageManager pm, android.content.pm.ActivityInfo info, int res) {
        if (res == 0 || info == null || info.applicationInfo == null) return null;
        try {
            android.content.res.Resources r = pm.getResourcesForApplication(info.applicationInfo);
            android.content.res.Resources.Theme th = r.newTheme();
            int t = info.getThemeResource();
            if (t != 0) th.applyStyle(t, true);
            return r.getDrawableForDensity(res, android.util.DisplayMetrics.DENSITY_XXXHIGH, th);
        } catch (Throwable e) {
            return null;
        }
    }

    /** 192 px; an adaptive icon is cut to the same rounded square as the web icons (its layers are 108 dp with
     *  the visible 72 dp in the middle, so they are drawn half as large again, centred). */
    private static Bitmap iconBitmap(Drawable d) {
        final int S = 192;
        if (android.os.Build.VERSION.SDK_INT >= 26 && d instanceof android.graphics.drawable.AdaptiveIconDrawable) {
            android.graphics.drawable.AdaptiveIconDrawable a = (android.graphics.drawable.AdaptiveIconDrawable) d;
            Bitmap b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            android.graphics.Path p = new android.graphics.Path();
            p.addRoundRect(new android.graphics.RectF(0, 0, S, S), S * 0.22f, S * 0.22f, android.graphics.Path.Direction.CW);
            c.clipPath(p);
            int pad = S / 4;
            Drawable bg = a.getBackground(), fg = a.getForeground();
            if (bg != null) { bg.setBounds(-pad, -pad, S + pad, S + pad); bg.draw(c); }
            if (fg != null) { fg.setBounds(-pad, -pad, S + pad, S + pad); fg.draw(c); }
            return b;
        }
        return render(d, S, S);
    }

    /** enough of it is drawn: a blank or half-missing icon is not used */
    private static boolean drawn(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 32, 32, true);
        int on = 0;
        for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) if (Color.alpha(s.getPixel(x, y)) > 40) on++;
        return on > 32 * 32 / 5;
    }

    // ---------- icons looked up on the web ----------
    private static final java.util.concurrent.ExecutorService ICON_POOL = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final java.util.Set<String> ICON_ASKED = java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    private static final java.util.regex.Pattern[] ICON_RX = {
            java.util.regex.Pattern.compile("<meta[^>]*?property=\"og:image\"[^>]*?content=\"(https://play-lh\\.googleusercontent\\.com/[^\"=\\s]+)"),
            java.util.regex.Pattern.compile("<meta[^>]*?content=\"(https://play-lh\\.googleusercontent\\.com/[^\"=\\s]+)[^\"]*\"[^>]*?property=\"og:image\""),
            java.util.regex.Pattern.compile("<img[^>]*?src=\"(https://play-lh\\.googleusercontent\\.com/[^\"=\\s]+)[^\"]*\"[^>]*?alt=\"Icon image\""),
            java.util.regex.Pattern.compile("<img[^>]*?alt=\"Icon image\"[^>]*?src=\"(https://play-lh\\.googleusercontent\\.com/[^\"=\\s]+)")};
    private final android.os.Handler iconUi = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable appsPing = () -> { if (web != null) web.evaluateJavascript("window.abuDanaAppsChanged&&window.abuDanaAppsChanged()", null); };

    private File iconDir() {
        File d = new File(getFilesDir(), "icons");
        if (!d.exists()) d.mkdirs();
        File v = new File(d, "look2");
        if (!v.exists()) { // a new way of looking: earlier "not on Play" notes are forgotten
            File[] old = d.listFiles();
            if (old != null) for (File f : old) if (f.getName().endsWith(".none")) f.delete();
            try { new java.io.FileOutputStream(v).close(); } catch (Exception ignored) { }
        }
        return d;
    }

    /** For each app without a kept icon, one at a time in the background: its Google Play page gives the icon;
     *  apps Play does not know are asked again after a week. */
    private void fetchWebIcons(java.util.List<String> pkgs) {
        final File dir = iconDir();
        for (final String pkg : pkgs) {
            final File png = new File(dir, pkg + ".png"), none = new File(dir, pkg + ".none");
            if (png.exists() || ICON_ASKED.contains(pkg)) continue;
            if (none.exists() && System.currentTimeMillis() - none.lastModified() < 3L * 86400000L) continue;
            ICON_ASKED.add(pkg);
            ICON_POOL.execute(() -> {
                int got = -1;
                try { got = playIcon(pkg, png); } catch (Throwable ignored) { }
                if (got == 1) {
                    none.delete();
                    iconUi.post(() -> { iconUi.removeCallbacks(appsPing); iconUi.postDelayed(appsPing, 1500); });
                } else if (got == 0) { // Play answered and has no icon for it: ask again in a few days
                    try { new java.io.FileOutputStream(none).close(); } catch (Exception ignored) { }
                }
            });
        }
    }

    /** 1: found and kept; 0: Play has nothing for this app; -1: could not ask (no network…) */
    private static int playIcon(String pkg, File out) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("https://play.google.com/store/apps/details?id=" + android.net.Uri.encode(pkg) + "&hl=en&gl=US").openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(20000);
        c.setRequestProperty("User-Agent", DESKTOP_UA);
        c.setRequestProperty("Accept-Language", "en-US,en;q=0.8");
        int code = c.getResponseCode();
        if (code == 404) { c.disconnect(); return 0; }
        if (code != 200) { c.disconnect(); return -1; }
        String found = null;
        InputStream in = c.getInputStream();
        byte[] buf = new byte[16384];
        StringBuilder win = new StringBuilder();
        int n, total = 0;
        while (found == null && (n = in.read(buf)) > 0 && total < 2500000) {
            total += n;
            win.append(new String(buf, 0, n, StandardCharsets.ISO_8859_1));
            for (java.util.regex.Pattern p : ICON_RX) {
                java.util.regex.Matcher m = p.matcher(win);
                if (m.find()) { found = m.group(1); break; }
            }
            if (win.length() > 12288) win.delete(0, win.length() - 12288);
        }
        in.close();
        c.disconnect();
        if (found == null) return 0;
        HttpURLConnection ic = (HttpURLConnection) new URL(found + "=s256").openConnection();
        ic.setConnectTimeout(12000);
        ic.setReadTimeout(20000);
        ic.setRequestProperty("User-Agent", DESKTOP_UA);
        if (ic.getResponseCode() != 200) { ic.disconnect(); return -1; }
        InputStream is = ic.getInputStream();
        Bitmap b = BitmapFactory.decodeStream(is);
        is.close();
        ic.disconnect();
        if (b == null || b.getWidth() < 48) return 0;
        Bitmap sc = Bitmap.createScaledBitmap(b, 192, 192, true);
        File tmp = new File(out.getPath() + ".tmp");
        java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp);
        sc.compress(Bitmap.CompressFormat.PNG, 100, fo);
        fo.close();
        return tmp.renameTo(out) ? 1 : -1;
    }

    private static Bitmap render(Drawable d, int w, int h) {
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        d.setBounds(0, 0, w, h);
        d.draw(c);
        return bmp;
    }

    @SuppressWarnings("deprecation")
    private static String encode(Bitmap bmp, boolean webp) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        if (webp) {
            Bitmap.CompressFormat f = android.os.Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
            bmp.compress(f, 90, bos);
        } else {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, bos);
        }
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
    }

    /** the icon's main colour (saturated, opaque pixels count most), as a lighter and a deeper tone */
    private static int[] tones(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 24, 24, true);
        float[] hsv = new float[3];
        double r = 0, g = 0, bl = 0, w = 0;
        for (int y = 0; y < 24; y++) {
            for (int x = 0; x < 24; x++) {
                int p = s.getPixel(x, y);
                if (Color.alpha(p) < 200) continue;
                Color.colorToHSV(p, hsv);
                double k = 0.04 + hsv[1] * hsv[2];
                if (hsv[2] < 0.12f) k *= 0.2;
                r += Color.red(p) * k;
                g += Color.green(p) * k;
                bl += Color.blue(p) * k;
                w += k;
            }
        }
        int base = w > 0 ? Color.rgb((int) (r / w), (int) (g / w), (int) (bl / w)) : 0xFF34424A;
        Color.colorToHSV(base, hsv);
        float h = hsv[0], sat = Math.min(hsv[1], 0.85f), v = hsv[2];
        int c1 = Color.HSVToColor(new float[]{h, sat * 0.72f, Math.max(0.30f, Math.min(0.50f, v * 0.75f))});
        int c2 = Color.HSVToColor(new float[]{h, Math.min(1f, sat * 0.9f), Math.max(0.08f, Math.min(0.16f, v * 0.3f))});
        return new int[]{c1, c2};
    }

    private static String toBase64(Drawable d, boolean banner) {
        int w = banner ? 320 : 144, h = banner ? 180 : 144;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        d.setBounds(0, 0, w, h);
        d.draw(c);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.PNG, 100, bos);
        return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
    }

    // refresh the apps row when something is installed or removed
    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            if (web != null) web.evaluateJavascript("window.abuDanaAppsChanged && window.abuDanaAppsChanged()", null);
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addDataScheme("package");
        registerReceiver(pkgReceiver, f);
    }

    @Override
    protected void onStop() {
        super.onStop();
        try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) { }
        // another app or the TV's own player is in front, or the TV went to standby: the Quran radio stops
        if (web != null) web.evaluateJavascript("window.othioAway&&window.othioAway()", null);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int kc = event.getKeyCode();
        if (kc == KeyEvent.KEYCODE_SEARCH || kc == KeyEvent.KEYCODE_VOICE_ASSIST || kc == KeyEvent.KEYCODE_ASSIST) {
            if (event.getAction() == KeyEvent.ACTION_UP) startVoice();
            return true;
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            // Back closes the open panel inside the page; on the home screen it does nothing (launcher behaviour)
            if (event.getAction() == KeyEvent.ACTION_UP && web != null) {
                web.evaluateJavascript("window.abuDanaBack && window.abuDanaBack()", null);
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onResume() {
        super.onResume();
        Front.set(this);
        if (asleepAt > 0 && SystemClock.elapsedRealtime() - asleepAt > 15_000L) wakeUp();
        HomeWatchService.clearWatch(this);
        ReturnService.start(this);
        autoStartRemote();
        if (web == null) return;
        web.onResume();
        web.evaluateJavascript("document.dispatchEvent(new Event('visibilitychange'));window.abuDanaAppsChanged&&window.abuDanaAppsChanged();"
                + "window.abuDanaSettingsRefresh&&window.abuDanaSettingsRefresh()", null);
    }

    /** Home key / auto-launch / launcher icon while already running: back to the home screen. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // right after the auto-launch is switched on, stay on the settings screen to show it worked;
        // a request from the phone ("cmd") keeps what the page has just opened
        String why = intent.getStringExtra("why");
        if (web != null && !"enabled".equals(why) && !"cmd".equals(why)) {
            web.evaluateJavascript("window.abuDanaHome&&window.abuDanaHome()", null);
        }
    }

    @Override
    protected void onDestroy() {
        if (upload != null) upload.stop();
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        // keep timers alive so the adhan alert (and goal alerts over the player) still fire
        Front.clear(this);
        super.onPause();
    }
}
