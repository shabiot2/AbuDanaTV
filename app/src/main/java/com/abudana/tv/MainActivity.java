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
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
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
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

public class MainActivity extends Activity {
    /** YouTube, kooora and ESPN serve their plain web pages to a desktop browser. */
    static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private WebView web;
    private UploadServer upload;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#04060c"));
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
        });
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setFocusable(true);
        web.requestFocus();
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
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

    /** The TV's own live-TV app (MediaTek/TCL TV center, Google Live Channels…), for when an input can't be opened directly. */
    private void openTvApp() {
        PackageManager pm = getPackageManager();
        String[] pkgs = {"com.mediatek.wwtv.tvcenter", "com.tcl.tv", "com.tcl.livetv", "com.google.android.tv", "com.android.tv", "com.droidlogic.tvinput"};
        for (String p : pkgs) {
            try {
                Intent i = pm.getLeanbackLaunchIntentForPackage(p);
                if (i == null) i = pm.getLaunchIntentForPackage(p);
                if (i != null) {
                    startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                }
            } catch (Exception ignored) { }
        }
    }

    public class Bridge {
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

        /** Switches the TV to one of its inputs with the TV's own player (HDMI directly, the tuner through its
         *  channels); if the TV refuses both, opens its live-TV app. */
        @JavascriptInterface
        public void openInput(final String id) {
            if (id == null || id.isEmpty()) return;
            runOnUiThread(() -> {
                boolean pass = true;
                try {
                    TvInputManager tim = (TvInputManager) getSystemService(Context.TV_INPUT_SERVICE);
                    TvInputInfo info = tim != null ? tim.getTvInputInfo(id) : null;
                    if (info != null) pass = info.isPassthroughInput();
                } catch (Exception ignored) { }
                List<Uri> tries = new ArrayList<>();
                if (!pass) tries.add(TvContract.buildChannelsUriForInput(id));
                tries.add(TvContract.buildChannelUriForPassthroughInput(id));
                for (Uri u : tries) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        return;
                    } catch (Exception ignored) { }
                }
                openTvApp();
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
                        JSONObject o = new JSONObject();
                        o.put("pkg", pkg);
                        o.put("label", String.valueOf(ri.loadLabel(pm)));
                        Drawable banner = null;
                        try { banner = pm.getApplicationBanner(pkg); } catch (Exception ignored) { }
                        if (banner == null) banner = ri.activityInfo.loadBanner(pm);
                        o.put("banner", banner != null);
                        o.put("icon", toBase64(banner != null ? banner : ri.loadIcon(pm), banner != null));
                        out.put(pkg, o);
                    } catch (Exception ignored) { }
                }
            }
            JSONArray arr = new JSONArray();
            for (JSONObject o : out.values()) arr.put(o);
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

        /** Opens the native player with a list of {t: title, u: url, l: logo}. */
        @JavascriptInterface
        public void playList(String json, int index, boolean live) {
            try {
                JSONArray arr = new JSONArray(json);
                ArrayList<String[]> list = new ArrayList<>();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    list.add(new String[]{o.optString("t"), o.optString("u"), o.optString("l")});
                }
                if (list.isEmpty()) return;
                PlayerActivity.items = list;
                PlayerActivity.startIndex = Math.max(0, Math.min(index, list.size() - 1));
                PlayerActivity.live = live;
                runOnUiThread(() -> startActivity(new Intent(MainActivity.this, PlayerActivity.class)));
            } catch (Exception ignored) { }
        }

        /** Brings this screen back in front of the player so the adhan alert is seen. */
        @JavascriptInterface
        public void adhanFront() {
            runOnUiThread(() -> {
                PlayerActivity.closeIfOpen();
                YouTubeActivity.closeIfOpen();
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

        /** Auto-launch state for the settings screen: {on, boot, home, ver}. */
        @JavascriptInterface
        public String getAutoStatus() {
            JSONObject o = new JSONObject();
            try {
                SharedPreferences p = HomeWatchService.prefs(MainActivity.this);
                o.put("on", HomeWatchService.isEnabled(MainActivity.this));
                o.put("boot", p.getBoolean("on_boot", true));
                o.put("home", p.getBoolean("on_home", true));
                o.put("ver", getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
            } catch (Exception ignored) { }
            return o.toString();
        }

        @JavascriptInterface
        public void setPref(String key, boolean value) {
            if (!"on_boot".equals(key) && !"on_home".equals(key)) return;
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

        /** Starts the "send a photo from your phone" receiver and returns its address and QR code. */
        @JavascriptInterface
        public String startUpload() {
            try {
                if (upload == null) {
                    upload = new UploadServer(new File(getFilesDir(), "bg"), new File(getFilesDir(), "media"), new UploadServer.Listener() {
                        @Override
                        public void onPhoto(File f) {
                            final String u = Uri.fromFile(f).toString();
                            runOnUiThread(() -> {
                                if (web != null) web.evaluateJavascript("window.abuDanaPhoto&&window.abuDanaPhoto(" + JSONObject.quote(u) + ")", null);
                            });
                        }

                        @Override
                        public void onMedia(File f) {
                            final String j = UploadServer.describe(f);
                            runOnUiThread(() -> {
                                if (web != null) web.evaluateJavascript("window.abuDanaMedia&&window.abuDanaMedia(" + JSONObject.quote(j) + ")", null);
                            });
                        }

                        @Override
                        public void onCommand(String c) {
                            runOnUiThread(() -> {
                                if (web != null) web.evaluateJavascript("window.abuDanaCmd&&window.abuDanaCmd(" + JSONObject.quote(c) + ")", null);
                            });
                        }
                    });
                }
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

        @JavascriptInterface
        public void stopUpload() {
            if (upload != null) upload.stop();
        }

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
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
            // Back closes the open panel inside the page; on the home screen it does nothing (launcher behaviour)
            if (event.getAction() == KeyEvent.ACTION_UP) {
                web.evaluateJavascript("window.abuDanaBack && window.abuDanaBack()", null);
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        web.evaluateJavascript("document.dispatchEvent(new Event('visibilitychange'));window.abuDanaAppsChanged&&window.abuDanaAppsChanged();"
                + "window.abuDanaSettingsRefresh&&window.abuDanaSettingsRefresh()", null);
    }

    /** Home key / auto-launch / launcher icon while already running: back to the home screen. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // right after the auto-launch is switched on, stay on the settings screen to show it worked
        if (web != null && !"enabled".equals(intent.getStringExtra("why"))) {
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
        // keep timers alive so the adhan alert still fires
        super.onPause();
    }
}
