package com.abudana.tv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.ExifInterface;
import android.os.Build;
import android.util.Base64;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * A small web server on the home network. The phone opens the link from the QR code,
 * picks a photo, and the photo lands on the TV as a 1920×1080 wallpaper.
 * It only answers on a random path, and only while the "send from phone" screen is open.
 */
final class UploadServer {
    interface Listener { void onPhoto(File file); }

    private static final int MAX_BYTES = 30 * 1024 * 1024;
    private static final int KEEP = 12;

    private final File dir;
    private final Listener listener;
    private final String token;
    private volatile ServerSocket server;
    private volatile boolean running;
    private String url;

    UploadServer(File dir, Listener listener) {
        this.dir = dir;
        this.listener = listener;
        String abc = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) sb.append(abc.charAt(r.nextInt(abc.length())));
        token = sb.toString();
    }

    /** Starts listening and returns the address for the phone, or null when the TV has no network address. */
    synchronized String start() throws IOException {
        if (running && server != null) return url;
        String ip = lanIp();
        if (ip == null) return null;
        ServerSocket s = null;
        IOException last = null;
        for (int port : new int[]{8765, 8766, 8767, 0}) {
            try {
                s = new ServerSocket(port);
                break;
            } catch (IOException e) {
                last = e;
            }
        }
        if (s == null) throw last != null ? last : new IOException("no port");
        server = s;
        url = "http://" + ip + ":" + s.getLocalPort() + "/u/" + token;
        running = true;
        Thread t = new Thread(this::loop, "abudana-upload");
        t.setDaemon(true);
        t.start();
        return url;
    }

    synchronized void stop() {
        running = false;
        try {
            if (server != null) server.close();
        } catch (IOException ignored) { }
        server = null;
    }

    private void loop() {
        ServerSocket s = server;
        while (running && s != null) {
            try {
                final Socket c = s.accept();
                Thread h = new Thread(() -> handle(c), "abudana-upload-conn");
                h.setDaemon(true);
                h.start();
            } catch (IOException e) {
                if (!running) break;
            }
        }
    }

    private void handle(Socket socket) {
        try (Socket sock = socket) {
            sock.setSoTimeout(30000);
            InputStream in = new BufferedInputStream(sock.getInputStream());
            OutputStream out = sock.getOutputStream();
            String request = readLine(in);
            if (request == null) return;
            String[] parts = request.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String path = parts[1];
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            Map<String, String> headers = new HashMap<>();
            String line;
            int size = 0;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                size += line.length();
                if (size > 32768) return;
                int c = line.indexOf(':');
                if (c > 0) headers.put(line.substring(0, c).trim().toLowerCase(Locale.ROOT), line.substring(c + 1).trim());
            }
            String base = "/u/" + token;
            if ("GET".equals(method) && (path.equals(base) || path.equals(base + "/"))) {
                send(out, 200, "text/html; charset=utf-8", PAGE.getBytes(StandardCharsets.UTF_8));
            } else if ("POST".equals(method) && path.equals(base + "/img")) {
                long len = -1;
                try {
                    String cl = headers.get("content-length");
                    if (cl != null) len = Long.parseLong(cl);
                } catch (NumberFormatException ignored) { }
                if (len <= 0 || len > MAX_BYTES) {
                    send(out, 413, "application/json", "{\"ok\":false}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                byte[] body = new byte[(int) len];
                int off = 0;
                while (off < len) {
                    int n = in.read(body, off, (int) len - off);
                    if (n < 0) break;
                    off += n;
                }
                if (off < len) return;
                File f = save(body);
                if (f == null) {
                    send(out, 415, "application/json", "{\"ok\":false}".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                send(out, 200, "application/json", "{\"ok\":true}".getBytes(StandardCharsets.UTF_8));
                listener.onPhoto(f);
            } else {
                send(out, 404, "text/plain; charset=utf-8", "Not found".getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) { }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int c;
        boolean any = false;
        while ((c = in.read()) != -1) {
            any = true;
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 8192) break;
        }
        if (!any) return null;
        return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static void send(OutputStream out, int code, String type, byte[] body) throws IOException {
        String status = code == 200 ? "OK" : code == 404 ? "Not Found" : code == 413 ? "Payload Too Large" : "Unsupported Media Type";
        String head = "HTTP/1.1 " + code + " " + status + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    /** Decodes the photo, turns it upright, fits it to 1920×1080 and keeps the newest twelve. */
    private File save(byte[] data) {
        Bitmap src = null;
        Bitmap out = null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 2400) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            src = BitmapFactory.decodeByteArray(data, 0, data.length, o2);
            if (src == null) return null;
            src = upright(src, data);
            out = compose(src);
            if (!dir.exists() && !dir.mkdirs()) return null;
            File f = new File(dir, "p_" + System.currentTimeMillis() + ".jpg");
            try (FileOutputStream fo = new FileOutputStream(f)) {
                out.compress(Bitmap.CompressFormat.JPEG, 88, fo);
            }
            prune();
            return f;
        } catch (Throwable t) {
            return null;
        } finally {
            if (out != null && out != src) out.recycle();
            if (src != null) src.recycle();
        }
    }

    private static Bitmap upright(Bitmap b, byte[] data) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return b;
        int deg = 0;
        try {
            ExifInterface exif = new ExifInterface(new ByteArrayInputStream(data));
            int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (o == ExifInterface.ORIENTATION_ROTATE_90) deg = 90;
            else if (o == ExifInterface.ORIENTATION_ROTATE_180) deg = 180;
            else if (o == ExifInterface.ORIENTATION_ROTATE_270) deg = 270;
        } catch (Exception ignored) { }
        if (deg == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(deg);
        Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        if (r != b) b.recycle();
        return r;
    }

    private static Bitmap compose(Bitmap src) {
        final int W = 1920, H = 1080;
        Bitmap out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
        int sw = src.getWidth(), sh = src.getHeight();
        float ar = sw / (float) sh;
        Rect full = new Rect(0, 0, W, H);
        if (ar >= 1.45f) {
            c.drawBitmap(src, cover(sw, sh, W, H), full, p);
        } else {
            // A tall or square photo: a soft, darkened copy fills the screen and the whole photo sits in the middle.
            int tw = 24, th = Math.max(1, Math.round(tw / ar));
            Bitmap tiny = Bitmap.createScaledBitmap(src, tw, th, true);
            Bitmap soft = Bitmap.createScaledBitmap(tiny, tw * 8, th * 8, true);
            c.drawBitmap(soft, cover(soft.getWidth(), soft.getHeight(), W, H), full, p);
            if (soft != tiny) soft.recycle();
            tiny.recycle();
            c.drawColor(0x73000000);
            int h = H - 120, w = Math.round(h * ar);
            if (w > W - 160) {
                w = W - 160;
                h = Math.round(w / ar);
            }
            int x = (W - w) / 2, y = (H - h) / 2;
            Paint shadow = new Paint(Paint.ANTI_ALIAS_FLAG);
            shadow.setColor(0x59000000);
            c.drawRect(x + 10, y + 14, x + w + 10, y + h + 14, shadow);
            c.drawBitmap(src, null, new Rect(x, y, x + w, y + h), p);
        }
        return out;
    }

    private static Rect cover(int sw, int sh, int W, int H) {
        float s = Math.max(W / (float) sw, H / (float) sh);
        int cw = Math.min(sw, Math.round(W / s)), ch = Math.min(sh, Math.round(H / s));
        int x = (sw - cw) / 2, y = (sh - ch) / 2;
        return new Rect(x, y, x + cw, y + ch);
    }

    private void prune() {
        File[] fs = dir.listFiles();
        if (fs == null || fs.length <= KEEP) return;
        Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        for (int i = KEEP; i < fs.length; i++) //noinspection ResultOfMethodCallIgnored
            fs[i].delete();
    }

    /** The TV's address on the home network, preferring Ethernet and Wi-Fi. */
    static String lanIp() {
        try {
            String any = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String name = ni.getName() == null ? "" : ni.getName().toLowerCase(Locale.ROOT);
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()) continue;
                    if (a.isSiteLocalAddress() && (name.startsWith("eth") || name.startsWith("wlan"))) return a.getHostAddress();
                    if (a.isSiteLocalAddress() && any == null) any = a.getHostAddress();
                }
            }
            return any;
        } catch (Exception e) {
            return null;
        }
    }

    /** A QR code for the address, as a base64 PNG. */
    static String qrPng(String text) {
        try {
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 0);
            hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints);
            int n = m.getWidth(), k = 12;
            Bitmap b = Bitmap.createBitmap(n * k, n * k, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            Canvas c = new Canvas(b);
            Paint p = new Paint();
            p.setColor(0xFF0B0F1C);
            for (int y = 0; y < n; y++)
                for (int x = 0; x < n; x++)
                    if (m.get(x, y)) c.drawRect(x * k, y * k, (x + 1) * k, (y + 1) * k, p);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, bos);
            b.recycle();
            return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    /** The page the phone sees. It shrinks the photo on the phone before sending it. */
    private static final String PAGE = """
<!doctype html><html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Othio TV</title>
<style>
:root{color-scheme:dark}
body{margin:0;font-family:system-ui,-apple-system,"Segoe UI",Tahoma,sans-serif;background:#06201f;color:#f2fbf9;min-height:100vh;display:grid;place-items:center;padding:24px;box-sizing:border-box}
.c{width:100%;max-width:440px;text-align:center}
.b{font-size:17px;font-weight:700;letter-spacing:.08em;color:#56d8c6;margin-bottom:10px}
h1{font-size:26px;margin:0 0 8px}
p{color:#a9c9c3;margin:0 0 22px;line-height:1.6}
label{display:block;border:2px dashed #2f7f77;border-radius:26px;padding:18px;cursor:pointer;background:#0b302e;font-size:18px}
#pv{display:none;width:100%;border-radius:16px;margin-bottom:12px}
button{display:block;width:100%;margin-top:16px;padding:16px;border:0;border-radius:99px;background:linear-gradient(135deg,#1fae9f,#5fe0cc);color:#04282a;font-size:19px;font-weight:700;font-family:inherit}
button:disabled{opacity:.45}
#st{margin-top:16px;min-height:1.6em;font-size:17px;line-height:1.6}
.ok{color:#4fd18b}.err{color:#ff9a8f}
.cr{margin-top:28px;font-size:14px;color:#7fa9a2}
</style></head><body><div class="c">
<div class="b">Othio TV</div>
<h1>أرسل صورة للتلفزيون</h1>
<p>اختر صورة من جوالك، وتصير خلفية الشاشة على طول.</p>
<label><img id="pv" alt=""><span id="lb">اضغط هنا لاختيار صورة</span><input id="f" type="file" accept="image/*" hidden></label>
<button id="go" disabled>أرسل للتلفزيون</button>
<div id="st"></div>
<div class="cr"><span dir="ltr">© Othio</span> · جميع الحقوق محفوظة</div>
</div>
<script>
var f=document.getElementById('f'),go=document.getElementById('go'),st=document.getElementById('st'),pv=document.getElementById('pv'),lb=document.getElementById('lb'),file=null;
function say(t,c){st.textContent=t;st.className=c||'';}
f.onchange=function(){file=f.files[0]||null;go.disabled=!file;say('');if(file){pv.src=URL.createObjectURL(file);pv.style.display='block';lb.textContent='اضغط لتغيير الصورة';}};
function shrink(fl){return new Promise(function(res,rej){var img=new Image();img.onload=function(){var k=Math.min(1,2560/Math.max(img.naturalWidth,img.naturalHeight));var cv=document.createElement('canvas');cv.width=Math.round(img.naturalWidth*k);cv.height=Math.round(img.naturalHeight*k);cv.getContext('2d').drawImage(img,0,0,cv.width,cv.height);cv.toBlob(function(b){b?res(b):rej(new Error('blob'));},'image/jpeg',0.9);};img.onerror=function(){rej(new Error('img'));};img.src=URL.createObjectURL(fl);});}
go.onclick=function(){if(!file)return;go.disabled=true;say('جاري الإرسال…');
var p=location.pathname;while(p.length>1&&p.charAt(p.length-1)==='/')p=p.slice(0,-1);
shrink(file).catch(function(){return file;}).then(function(body){return fetch(p+'/img',{method:'POST',headers:{'Content-Type':'application/octet-stream'},body:body});})
.then(function(r){if(!r.ok)throw new Error(r.status);say('وصلت ✓ شوف التلفزيون. تقدر ترسل صورة ثانية.','ok');})
.catch(function(){say('ما وصلت. تأكد إن الجوال والتلفزيون على نفس الواي فاي وجرّب مرة ثانية.','err');})
.then(function(){go.disabled=!file;});};
</script></body></html>
""";
}
