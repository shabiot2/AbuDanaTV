package com.abudana.tv;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/**
 * The TV browser. Web pages are made for a mouse, so the remote drives a pointer: the arrows move it (faster
 * while held), OK clicks where it points, and pushing it past an edge scrolls whatever is under it. The bar
 * on top (address, voice, back, forward, reload, start page) is reached by pushing up at the top of a page
 * or with the menu key; Back goes back a page and leaves from the first one.
 */
public class BrowserActivity extends Activity {
    private static final int REQ_VOICE = 47;
    static final String UA = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final int ACCENT = 0xFF56D8C6;

    private FrameLayout root, stage;
    private LinearLayout bar;
    private EditText address;
    private WebView web;
    private ImageView pointer;
    private TextView hint;
    private View custom;
    private WebChromeClient chrome;
    private WebChromeClient.CustomViewCallback customDone;
    private float px = -1, py = -1;
    private long downAt;
    private boolean home;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable hideHint = () -> { if (hint != null) hint.setVisibility(View.GONE); };

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0A1517);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        root.addView(col, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // the bar, laid out right to left: back, forward, reload, start page, the address, voice, close
        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(8), dp(14), dp(8));
        bar.setBackgroundColor(0xFF0F2023);
        address = new EditText(this);
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        address.setHint("ابحث أو اكتب عنوان موقع");
        address.setHintTextColor(0x99FFFFFF);
        address.setTextColor(Color.WHITE);
        address.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        address.setPadding(dp(16), dp(8), dp(16), dp(8));
        StateListDrawable fb = new StateListDrawable();
        GradientDrawable on = chip(0x33FFFFFF);
        on.setStroke(dp(2), ACCENT);
        fb.addState(new int[]{android.R.attr.state_focused}, on);
        fb.addState(new int[]{}, chip(0x26FFFFFF));
        address.setBackground(fb);
        address.setOnEditorActionListener((v, id, ev) -> {
            if (id == EditorInfo.IME_ACTION_GO || id == EditorInfo.IME_ACTION_DONE || id == EditorInfo.IME_ACTION_SEARCH
                    || (ev != null && ev.getKeyCode() == KeyEvent.KEYCODE_ENTER && ev.getAction() == KeyEvent.ACTION_DOWN)) {
                go(address.getText().toString());
                return true;
            }
            return false;
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        alp.setMargins(dp(6), 0, dp(6), 0);
        bar.addView(button("خروج", v -> finish()));
        bar.addView(button("بحث بالصوت", v -> listen()));
        bar.addView(address, alp);
        bar.addView(button("البداية", v -> startPage()));
        bar.addView(button("تحديث", v -> { if (home) startPage(); else web.reload(); toPage(); }));
        bar.addView(button("التالي", v -> { if (web.canGoForward()) web.goForward(); toPage(); }));
        bar.addView(button("رجوع", v -> { back(); toPage(); }));
        col.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        stage = new FrameLayout(this);
        col.addView(stage, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        web = new WebView(this);
        web.setBackgroundColor(Color.WHITE);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setUserAgentString(UA);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return outside(req.getUrl());
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap icon) {
                home = url == null || !url.startsWith("http");
                if (!address.hasFocus()) address.setText(home ? "" : url);
                if (!home) say("جاري التحميل…", 2500);
            }

            /** The page took more memory than the TV has: close the browser, the app stays. */
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                Toast.makeText(BrowserActivity.this, "الصفحة ثقيلة على ذاكرة التلفزيون، وانقفلت", Toast.LENGTH_LONG).show();
                finish();
                return true;
            }
        });
        chrome = new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback done) {
                if (custom != null) { done.onCustomViewHidden(); return; }
                custom = view;
                customDone = done;
                root.addView(view, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                pointer.setVisibility(View.GONE);
            }

            @Override
            public void onHideCustomView() {
                if (custom == null) return;
                root.removeView(custom);
                custom = null;
                if (customDone != null) customDone.onCustomViewHidden();
                customDone = null;
                pointer.setVisibility(View.VISIBLE);
                web.requestFocus();
            }
        };
        web.setWebChromeClient(chrome);
        stage.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        pointer = new ImageView(this);
        pointer.setImageBitmap(arrow(dp(34)));
        stage.addView(pointer, new FrameLayout.LayoutParams(dp(34), dp(34)));

        hint = new TextView(this);
        hint.setTextColor(Color.WHITE);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        hint.setPadding(dp(18), dp(10), dp(18), dp(10));
        hint.setBackground(chip(0xE60B1A1C));
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hlp.bottomMargin = dp(22);
        stage.addView(hint, hlp);

        setContentView(root);
        stage.post(() -> {
            if (px < 0) { px = stage.getWidth() / 2f; py = stage.getHeight() / 2f; }
            place();
        });
        String u = getIntent().getStringExtra("url");
        if (u == null || u.trim().isEmpty()) startPage(); else go(u);
        toPage();
        say("الأسهم تحرّك المؤشر · OK للضغط · رجوع للصفحة السابقة · فوق أعلى الصفحة للشريط", 6000);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String u = intent.getStringExtra("url");
        if (u != null && !u.trim().isEmpty()) go(u);
    }

    // ---------- the bar ----------

    private TextView button(String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_focused}, {}}, new int[]{0xFF06201C, Color.WHITE}));
        t.setPadding(dp(16), dp(9), dp(16), dp(9));
        t.setFocusable(true);
        t.setClickable(true);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, chip(ACCENT));
        bg.addState(new int[]{}, chip(0x1FFFFFFF));
        t.setBackground(bg);
        t.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), 0, dp(4), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private GradientDrawable chip(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(12));
        return g;
    }

    private void toBar() {
        pointer.setVisibility(View.GONE);
        address.requestFocus();
    }

    private void toPage() {
        pointer.setVisibility(custom == null ? View.VISIBLE : View.GONE);
        web.requestFocus();
    }

    private void say(String text, long ms) {
        hint.setText(text);
        hint.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideHint);
        ui.postDelayed(hideHint, ms);
    }

    // ---------- going places ----------

    private void go(String q) {
        q = q == null ? "" : q.trim();
        if (q.isEmpty()) return;
        String u;
        if (q.matches("(?i)^(https?)://.*")) u = q;
        else if (!q.contains(" ") && q.matches("(?i)^[\\w\\u0600-\\u06FF-]+(\\.[\\w\\u0600-\\u06FF-]+)+(:\\d+)?(/.*)?$")) u = "https://" + q;
        else u = "https://www.google.com/search?hl=ar&q=" + Uri.encode(q);
        home = false;
        address.setText(u);
        web.loadUrl(u);
        toPage();
    }

    /** links to other apps (play store, maps, whatsapp…) open those apps; web links stay here */
    private boolean outside(Uri u) {
        String sc = u == null ? "" : String.valueOf(u.getScheme());
        if (sc.equals("http") || sc.equals("https") || sc.equals("about") || sc.equals("data") || sc.equals("blob")) return false;
        if (sc.equals("othio")) { toBar(); return true; }
        try {
            Intent i = sc.equals("intent") ? Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME) : new Intent(Intent.ACTION_VIEW, u);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            say("ما فيه تطبيق يفتح هذا الرابط على التلفزيون", 3000);
        }
        return true;
    }

    private void back() {
        if (web.canGoBack()) web.goBack();
        else if (!home) startPage();
        else finish();
    }

    private static final String[][] SITES = {
            {"جوجل", "https://www.google.com/?hl=ar"}, {"يوتيوب", "https://www.youtube.com"},
            {"ويكيبيديا", "https://ar.wikipedia.org"}, {"خرائط جوجل", "https://www.google.com/maps"},
            {"ترجمة جوجل", "https://translate.google.com/?sl=auto&tl=ar"}, {"سبق", "https://sabq.org"},
            {"العربية", "https://www.alarabiya.net"}, {"الجزيرة", "https://www.aljazeera.net"},
            {"كووورة", "https://www.kooora.com"}, {"الأرصاد", "https://ncm.gov.sa"}};

    private void startPage() {
        home = true;
        address.setText("");
        StringBuilder b = new StringBuilder();
        b.append("<!doctype html><html lang='ar' dir='rtl'><head><meta charset='utf-8'><meta name='viewport' content='width=device-width'>")
                .append("<style>body{margin:0;min-height:100vh;background:radial-gradient(80% 70% at 80% 0%,#0f4a44,#071416 70%);color:#fff;")
                .append("font-family:system-ui,sans-serif;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:34px}")
                .append("h1{margin:0;font-size:46px;font-weight:600}h1 span{color:#56d8c6}a.q{display:block;width:min(820px,80vw);padding:22px 30px;")
                .append("border-radius:22px;background:rgba(255,255,255,.1);border:1px solid rgba(255,255,255,.18);color:rgba(255,255,255,.75);")
                .append("font-size:24px;text-decoration:none}.g{display:grid;grid-template-columns:repeat(5,1fr);gap:18px;width:min(1100px,90vw)}")
                .append(".g a{padding:26px 10px;border-radius:20px;background:rgba(255,255,255,.08);border:1px solid rgba(255,255,255,.14);color:#fff;")
                .append("text-align:center;font-size:24px;text-decoration:none}.g a:hover,.g a:active{background:#56d8c6;color:#06201c}</style></head>")
                .append("<body><h1>متصفح <span>Othio</span></h1><a class='q' href='othio://bar'>ابحث أو اكتب عنوان موقع…</a><div class='g'>");
        for (String[] s : SITES) b.append("<a href='").append(s[1]).append("'>").append(s[0]).append("</a>");
        b.append("</div></body></html>");
        web.loadDataWithBaseURL("about:blank", b.toString(), "text/html", "utf-8", null);
    }

    private void listen() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-SA");
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "قل اسم الموقع أو اللي تبي تبحث عنه");
        try {
            startActivityForResult(i, REQ_VOICE);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "البحث بالصوت ما يشتغل في هذا التلفزيون", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_VOICE || res != RESULT_OK || data == null) return;
        ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r != null && !r.isEmpty()) go(r.get(0));
    }

    // ---------- the pointer ----------

    private Bitmap arrow(int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = size / 34f;
        Path p = new Path();
        p.moveTo(3 * k, 2 * k);
        p.lineTo(3 * k, 27 * k);
        p.lineTo(10 * k, 21 * k);
        p.lineTo(15 * k, 31 * k);
        p.lineTo(20 * k, 29 * k);
        p.lineTo(15.5f * k, 19.5f * k);
        p.lineTo(24 * k, 19.5f * k);
        p.close();
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setStyle(Paint.Style.FILL);
        f.setColor(Color.WHITE);
        f.setShadowLayer(3 * k, 0, 1.5f * k, 0x99000000);
        c.drawPath(p, f);
        Paint o = new Paint(Paint.ANTI_ALIAS_FLAG);
        o.setStyle(Paint.Style.STROKE);
        o.setStrokeWidth(2 * k);
        o.setStrokeJoin(Paint.Join.ROUND);
        o.setColor(0xFF0B3B36);
        c.drawPath(p, o);
        return b;
    }

    private void place() {
        pointer.setTranslationX(px - dp(3));
        pointer.setTranslationY(py - dp(2));
    }

    private void move(int key, int repeat) {
        float step = dp(Math.min(7 + repeat * 3, 42));
        int w = stage.getWidth(), h = stage.getHeight();
        float nx = px, ny = py;
        if (key == KeyEvent.KEYCODE_DPAD_LEFT) nx -= step;
        else if (key == KeyEvent.KEYCODE_DPAD_RIGHT) nx += step;
        else if (key == KeyEvent.KEYCODE_DPAD_UP) ny -= step;
        else ny += step;
        float edge = dp(6);
        if (ny < edge && key == KeyEvent.KEYCODE_DPAD_UP) {
            if (!web.canScrollVertically(-1) && repeat == 0 && py <= edge) { toBar(); return; }
            scroll(0, -step * 3);
            ny = edge;
        } else if (ny > h - edge && key == KeyEvent.KEYCODE_DPAD_DOWN) {
            scroll(0, step * 3);
            ny = h - edge;
        } else if (nx < edge && key == KeyEvent.KEYCODE_DPAD_LEFT) {
            scroll(-step * 3, 0);
            nx = edge;
        } else if (nx > w - edge && key == KeyEvent.KEYCODE_DPAD_RIGHT) {
            scroll(step * 3, 0);
            nx = w - edge;
        }
        px = Math.max(0, Math.min(w - 1, nx));
        py = Math.max(0, Math.min(h - 1, ny));
        place();
    }

    /** scrolls the box under the pointer if it can, else the page */
    private void scroll(float dx, float dy) {
        int w = Math.max(1, web.getWidth()), h = Math.max(1, web.getHeight());
        String js = "(function(fx,fy,dx,dy){var x=fx*innerWidth,y=fy*innerHeight;dx*=innerWidth;dy*=innerHeight;"
                + "var e=document.elementFromPoint(x,y);while(e&&e!==document.body&&e!==document.documentElement){"
                + "var s=getComputedStyle(e);if(dy&&/(auto|scroll)/.test(s.overflowY)&&e.scrollHeight>e.clientHeight+2){var t=e.scrollTop;e.scrollTop+=dy;if(e.scrollTop!==t)return}"
                + "if(dx&&/(auto|scroll)/.test(s.overflowX)&&e.scrollWidth>e.clientWidth+2){var l=e.scrollLeft;e.scrollLeft+=dx;if(e.scrollLeft!==l)return}"
                + "e=e.parentElement}window.scrollBy(dx,dy)})(" + (px / w) + "," + (py / h) + "," + (dx / w) + "," + (dy / h) + ")";
        web.evaluateJavascript(js, null);
    }

    private void touch(int action) {
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) downAt = now;
        MotionEvent ev = MotionEvent.obtain(downAt, now, action, px, py, 0);
        ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        web.dispatchTouchEvent(ev);
        ev.recycle();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, up = e.getAction() == KeyEvent.ACTION_UP;
        if (custom != null) { // a video in full screen: Back leaves it, the rest goes to the player
            if (k == KeyEvent.KEYCODE_BACK) {
                if (up) chrome.onHideCustomView();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        if (bar.hasFocus()) {
            if (k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (k == KeyEvent.KEYCODE_BACK ? up : down) toPage();
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down) move(k, e.getRepeatCount());
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (down && e.getRepeatCount() == 0) touch(MotionEvent.ACTION_DOWN);
                else if (up) touch(MotionEvent.ACTION_UP);
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (up) back();
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_SEARCH:
                if (up) toBar();
                return true;
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_CHANNEL_UP:
                if (down) scroll(0, -web.getHeight() * 0.8f);
                return true;
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if (down) scroll(0, web.getHeight() * 0.8f);
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (web != null) web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (web != null) {
            stage.removeView(web);
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
