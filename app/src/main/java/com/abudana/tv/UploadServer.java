package com.abudana.tv;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.ExifInterface;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.util.Base64;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import org.json.JSONArray;
import org.json.JSONObject;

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
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A small web server on the home network. The phone opens the link from the QR code and either
 * shares photos and videos to show on the TV at once, sends one photo as the wallpaper, or steps
 * through what it shared with the remote buttons. Everything lives under a random path.
 */
final class UploadServer {
    interface Listener {
        /** A photo that became the wallpaper (fitted to 1920×1080). */
        void onPhoto(File file);
        /** A photo or video shared to show on the TV. */
        void onMedia(File file);
        /** From the phone page: prev/next/play/close for the slideshow, key:<k>, vol:<v> or say:<text>. */
        void onCommand(String cmd);
    }

    private static final int MAX_BYTES = 30 * 1024 * 1024;
    private static final int MAX_IMAGE = 40 * 1024 * 1024;
    private static final long MAX_VIDEO = 2L * 1024 * 1024 * 1024;
    private static final long KEEP_FREE = 300L * 1024 * 1024;
    private static final long MEDIA_TOTAL = 3L * 1024 * 1024 * 1024;
    private static final int KEEP = 12;
    private static final int KEEP_MEDIA = 40;

    private final File dir;
    private final File mediaDir;
    private final Listener listener;
    private final String token;
    private volatile ServerSocket server;
    private volatile boolean running;
    private String url;

    /** The token is the secret part of the address; it is kept between launches so the phone's bookmark keeps working. */
    UploadServer(File dir, File mediaDir, String token, Listener listener) {
        this.dir = dir;
        this.mediaDir = mediaDir;
        this.listener = listener;
        this.token = token;
    }

    static String newToken(int n) {
        String abc = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(abc.charAt(r.nextInt(abc.length())));
        return sb.toString();
    }

    boolean isRunning() {
        return running && server != null;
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
            String query = "";
            int q = path.indexOf('?');
            if (q >= 0) {
                query = path.substring(q + 1);
                path = path.substring(0, q);
            }
            Map<String, String> headers = new HashMap<>();
            String line;
            int size = 0;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                size += line.length();
                if (size > 32768) return;
                int c = line.indexOf(':');
                if (c > 0) headers.put(line.substring(0, c).trim().toLowerCase(Locale.ROOT), line.substring(c + 1).trim());
            }
            long len = -1;
            try {
                String cl = headers.get("content-length");
                if (cl != null) len = Long.parseLong(cl);
            } catch (NumberFormatException ignored) { }
            String base = "/u/" + token;
            if ("GET".equals(method) && (path.equals(base) || path.equals(base + "/"))) {
                send(out, 200, "text/html; charset=utf-8", PAGE.getBytes(StandardCharsets.UTF_8));
            } else if ("POST".equals(method) && path.equals(base + "/img")) {
                if (len <= 0 || len > MAX_BYTES) {
                    json(out, 413);
                    return;
                }
                byte[] body = readBody(in, (int) len);
                if (body == null) return;
                File f = save(body);
                if (f == null) {
                    json(out, 415);
                    return;
                }
                json(out, 200);
                listener.onPhoto(f);
            } else if ("POST".equals(method) && path.equals(base + "/media")) {
                Map<String, String> qs = parseQuery(query);
                File f = receiveMedia(in, out, len, qs.get("n"), qs.get("t"));
                if (f != null) listener.onMedia(f);
            } else if ("POST".equals(method) && path.equals(base + "/cmd")) {
                Map<String, String> qs = parseQuery(query);
                String c = qs.get("c"), k = qs.get("k"), v = qs.get("v"), t = qs.get("t");
                json(out, 200);
                if (c == null) return;
                if (c.matches("prev|next|play|close")) listener.onCommand(c);
                else if ("key".equals(c) && k != null && k.matches("up|down|left|right|ok|back|home|playpause")) listener.onCommand("key:" + k);
                else if ("vol".equals(c) && v != null && v.matches("up|down|mute")) listener.onCommand("vol:" + v);
                else if ("say".equals(c) && t != null && !t.trim().isEmpty() && t.length() <= 300) listener.onCommand("say:" + t.trim());
            } else {
                send(out, 404, "text/plain; charset=utf-8", "Not found".getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) { }
    }

    private static byte[] readBody(InputStream in, int len) throws IOException {
        byte[] body = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(body, off, len - off);
            if (n < 0) break;
            off += n;
        }
        return off < len ? null : body;
    }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> m = new HashMap<>();
        if (query == null || query.isEmpty()) return m;
        for (String kv : query.split("&")) {
            int e = kv.indexOf('=');
            if (e <= 0) continue;
            try {
                m.put(kv.substring(0, e), URLDecoder.decode(kv.substring(e + 1), "UTF-8"));
            } catch (Exception ignored) { }
        }
        return m;
    }

    // ---------- shared photos and videos ----------

    private static final String[][] VIDEO_TYPES = {
            {"video/mp4", "mp4"}, {"video/quicktime", "mov"}, {"video/x-m4v", "m4v"}, {"video/3gpp", "3gp"},
            {"video/webm", "webm"}, {"video/x-matroska", "mkv"}};

    private static String videoExt(String type, String name) {
        String t = type == null ? "" : type.toLowerCase(Locale.ROOT);
        for (String[] v : VIDEO_TYPES) if (t.startsWith(v[0])) return v[1];
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        for (String[] v : VIDEO_TYPES) if (n.endsWith("." + v[1])) return v[1];
        return null;
    }

    static boolean isVideo(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (String[] v : VIDEO_TYPES) if (n.endsWith("." + v[1])) return true;
        return false;
    }

    /** Takes one shared file off the wire: photos are turned upright and kept at up to 2560 px, videos are kept as sent. */
    private File receiveMedia(InputStream in, OutputStream out, long len, String name, String type) throws IOException {
        if (len <= 0) {
            json(out, 400);
            return null;
        }
        if (!mediaDir.exists() && !mediaDir.mkdirs()) {
            json(out, 507);
            return null;
        }
        String ext = videoExt(type, name);
        String stamp = "m_" + System.currentTimeMillis();
        if (ext == null) {
            if (len > MAX_IMAGE) {
                json(out, 413);
                return null;
            }
            byte[] body = readBody(in, (int) len);
            if (body == null) return null;
            File f = saveShared(body, new File(mediaDir, stamp + ".jpg"));
            json(out, f == null ? 415 : 200);
            if (f != null) pruneMedia();
            return f;
        }
        if (len > MAX_VIDEO) {
            json(out, 413);
            return null;
        }
        if (mediaDir.getUsableSpace() < len + KEEP_FREE) {
            json(out, 507);
            return null;
        }
        File f = new File(mediaDir, stamp + "." + ext);
        File part = new File(mediaDir, stamp + ".part");
        long left = len;
        try (FileOutputStream fo = new FileOutputStream(part)) {
            byte[] buf = new byte[65536];
            while (left > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) break;
                fo.write(buf, 0, n);
                left -= n;
            }
        }
        if (left > 0 || !part.renameTo(f)) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            return null;
        }
        videoThumb(f);
        json(out, 200);
        pruneMedia();
        return f;
    }

    private static File saveShared(byte[] data, File to) {
        Bitmap src = null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= 2560) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            src = BitmapFactory.decodeByteArray(data, 0, data.length, o2);
            if (src == null) return null;
            src = upright(src, data);
            float k = Math.min(1f, 2560f / Math.max(src.getWidth(), src.getHeight()));
            if (k < 1f) {
                Bitmap s = Bitmap.createScaledBitmap(src, Math.round(src.getWidth() * k), Math.round(src.getHeight() * k), true);
                if (s != src) src.recycle();
                src = s;
            }
            try (FileOutputStream fo = new FileOutputStream(to)) {
                src.compress(Bitmap.CompressFormat.JPEG, 90, fo);
            }
            saveThumb(src, thumbOf(to));
            return to;
        } catch (Throwable t) {
            return null;
        } finally {
            if (src != null) src.recycle();
        }
    }

    private static File thumbOf(File f) {
        return new File(f.getParentFile(), f.getName() + ".t.jpg");
    }

    private static void saveThumb(Bitmap b, File to) {
        try {
            int w = 480, h = Math.max(1, Math.round(b.getHeight() * (480f / b.getWidth())));
            Bitmap s = Bitmap.createScaledBitmap(b, w, h, true);
            try (FileOutputStream fo = new FileOutputStream(to)) {
                s.compress(Bitmap.CompressFormat.JPEG, 82, fo);
            }
            if (s != b) s.recycle();
        } catch (Throwable ignored) { }
    }

    private static void videoThumb(File f) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            Bitmap b = r.getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (b == null) b = r.getFrameAtTime();
            if (b != null) {
                saveThumb(b, thumbOf(f));
                b.recycle();
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                r.release();
            } catch (Throwable ignored) { }
        }
    }

    /** Shared files only (no thumbnails or unfinished uploads), newest first. */
    private static List<File> mediaFiles(File d) {
        List<File> l = new ArrayList<>();
        File[] fs = d.listFiles();
        if (fs == null) return l;
        for (File f : fs) {
            String n = f.getName();
            if (!n.startsWith("m_") || n.endsWith(".t.jpg") || n.endsWith(".part")) continue;
            l.add(f);
        }
        Collections.sort(l, (a, b) -> b.getName().compareTo(a.getName()));
        return l;
    }

    /** Keeps the newest forty shared files and no more than 3 GB of them. */
    private void pruneMedia() {
        long total = 0;
        int i = 0;
        for (File f : mediaFiles(mediaDir)) {
            total += f.length();
            if (++i > KEEP_MEDIA || total > MEDIA_TOTAL) deleteShared(f);
        }
    }

    private static void deleteShared(File f) {
        //noinspection ResultOfMethodCallIgnored
        thumbOf(f).delete();
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    static String listMedia(File d) {
        JSONArray arr = new JSONArray();
        for (File f : mediaFiles(d)) {
            try {
                File t = thumbOf(f);
                boolean video = isVideo(f.getName());
                JSONObject o = new JSONObject();
                o.put("name", f.getName());
                o.put("url", Uri.fromFile(f).toString());
                o.put("thumb", t.exists() ? Uri.fromFile(t).toString() : "");
                o.put("type", video ? "video" : "image");
                o.put("time", f.lastModified());
                o.put("size", f.length());
                arr.put(o);
            } catch (Exception ignored) { }
        }
        return arr.toString();
    }

    static String describe(File f) {
        try {
            File t = thumbOf(f);
            JSONObject o = new JSONObject();
            o.put("name", f.getName());
            o.put("url", Uri.fromFile(f).toString());
            o.put("thumb", t.exists() ? Uri.fromFile(t).toString() : "");
            o.put("type", isVideo(f.getName()) ? "video" : "image");
            o.put("time", f.lastModified());
            o.put("size", f.length());
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    static void deleteMedia(File d, String name) {
        if (name == null || !name.startsWith("m_") || name.contains("/") || name.contains("..")) return;
        File f = new File(d, name);
        if (f.exists()) deleteShared(f);
    }

    static void clearMedia(File d) {
        for (File f : mediaFiles(d)) deleteShared(f);
    }

    // ---------- plumbing ----------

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

    private static void json(OutputStream out, int code) throws IOException {
        send(out, code, "application/json", (code == 200 ? "{\"ok\":true}" : "{\"ok\":false}").getBytes(StandardCharsets.UTF_8));
    }

    private static void send(OutputStream out, int code, String type, byte[] body) throws IOException {
        String status;
        switch (code) {
            case 200: status = "OK"; break;
            case 400: status = "Bad Request"; break;
            case 404: status = "Not Found"; break;
            case 413: status = "Payload Too Large"; break;
            case 507: status = "Insufficient Storage"; break;
            default: status = "Unsupported Media Type";
        }
        String head = "HTTP/1.1 " + code + " " + status + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.ISO_8859_1));
        out.write(body);
        out.flush();
    }

    // ---------- one photo as the wallpaper ----------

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

    /** The page the phone sees: a remote for the TV (keys, volume, typing or dictating a request), and sharing photos and videos. */
    private static final String PAGE = """
<!doctype html><html lang="ar" dir="rtl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<meta name="theme-color" content="#06201f">
<title>ريموت Othio TV</title>
<style>
:root{color-scheme:dark}
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
body{margin:0;font-family:system-ui,-apple-system,"Segoe UI",Tahoma,sans-serif;background:#06201f;color:#f2fbf9;min-height:100vh;padding:18px 16px 36px}
.c{max-width:460px;margin:0 auto}
.hd{display:flex;align-items:center;justify-content:space-between;gap:10px;margin-bottom:8px}
.b{font-size:16px;color:#56d8c6;font-weight:700}
.tabs{display:flex;gap:4px;background:#121829;border-radius:14px;padding:4px}
.tabs button{border:0;background:none;color:#a9c9c3;font:inherit;font-size:15px;padding:9px 14px;border-radius:10px}
.tabs button.on{background:#56d8c6;color:#04282a;font-weight:700}
.pad{position:relative;width:min(300px,80vw);aspect-ratio:1;margin:22px auto 24px;border-radius:50%;background:radial-gradient(circle at 50% 38%,#1f2843,#121829);box-shadow:inset 0 0 0 1px #1f5d57,0 18px 40px rgba(0,0,0,.35);user-select:none;-webkit-user-select:none;touch-action:manipulation}
.pad button{position:absolute;width:33%;height:33%;border:0;border-radius:50%;background:none;color:#f2fbf9;font-size:28px;display:grid;place-items:center}
.pad button:active{background:rgba(246,199,110,.2)}
.pad .u{top:1%;left:33.5%}.pad .d{bottom:1%;left:33.5%}.pad .l{left:1%;top:33.5%}.pad .r{right:1%;top:33.5%}
.pad .ok{top:33.5%;left:33.5%;background:#56d8c6;color:#04282a;font-size:20px;font-weight:800;box-shadow:0 8px 20px rgba(0,0,0,.45)}
.pad .ok:active{background:#ffd98f}
.row{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;margin-top:10px;user-select:none;-webkit-user-select:none}
.row button{border:0;border-radius:16px;background:#0b302e;color:#f2fbf9;font:inherit;font-size:16px;padding:16px 4px;touch-action:manipulation}
.row button:active{background:#1f5d57}
.say{display:flex;gap:8px;margin-top:22px}
.say input{flex:1;min-width:0;border:1px solid #1f5d57;border-radius:14px;background:#121829;color:#f2fbf9;font:inherit;font-size:17px;padding:14px}
.say button{border:0;border-radius:14px;background:#56d8c6;color:#04282a;font:inherit;font-size:16px;font-weight:700;padding:0 18px}
.tip{color:#8f8a80;font-size:13.5px;margin-top:8px;line-height:1.7}
.ex{display:flex;flex-wrap:wrap;gap:8px;margin-top:12px}
.ex button{border:1px solid #1f5d57;background:none;color:#cfe9e4;border-radius:99px;padding:8px 12px;font:inherit;font-size:14px}
h1{font-size:26px;margin:14px 0 6px}
p{color:#a9c9c3;margin:0 0 18px;line-height:1.6}
.pick{display:block;text-align:center;border-radius:20px;padding:22px;background:#56d8c6;color:#04282a;font-size:20px;font-weight:700;cursor:pointer}
.it{display:flex;align-items:center;gap:12px;margin-top:12px;padding:10px;border-radius:16px;background:#121829}
.it img,.it video{width:64px;height:64px;object-fit:cover;border-radius:10px;background:#000;flex:none}
.it .m{flex:1;min-width:0}
.it .n{font-size:15px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.bar{height:6px;border-radius:6px;background:#16403c;margin-top:8px;overflow:hidden}
.bar i{display:block;height:100%;width:0;background:#56d8c6;transition:width .2s}
.it .s{font-size:14px;color:#a9c9c3;margin-top:6px}
.ok2 .s{color:#4fd18b}.err .s{color:#ff9a8f}.err .bar i{background:#ff9a8f}
h2{font-size:17px;color:#a9c9c3;font-weight:500;margin:26px 0 10px}
.wl{display:block;padding:16px;border:2px dashed #2f7f77;border-radius:16px;text-align:center;cursor:pointer;color:#cfe9e4}
#ws{margin-top:10px;font-size:15px;min-height:1.4em}
.cr{margin-top:30px;text-align:center;font-size:13px;color:#7fa9a2}
</style></head><body><div class="c">
<div class="hd"><div class="b">Othio TV</div><div class="tabs"><button data-t="rc" class="on">ريموت</button><button data-t="sh">صور وفيديو</button></div></div>
<section id="rc">
<div class="pad"><button class="u" data-k="up" aria-label="فوق">▲</button><button class="l" data-k="left" aria-label="يسار">◀</button><button class="ok" data-k="ok">OK</button><button class="r" data-k="right" aria-label="يمين">▶</button><button class="d" data-k="down" aria-label="تحت">▼</button></div>
<div class="row"><button data-k="back">رجوع</button><button data-k="home">الرئيسية</button><button data-k="playpause">تشغيل / إيقاف</button></div>
<div class="row"><button data-v="down">صوت −</button><button data-v="mute">كتم</button><button data-v="up">صوت +</button></div>
<form class="say" id="say"><input id="q" type="text" enterkeyhint="send" placeholder="اكتب أو تكلّم: شغّل SSC 1 · يا سند وش أطبخ؟" autocomplete="off"><button>أرسل</button></form>
<div class="tip">اضغط زر المايك في كيبورد جوالك وتكلّم، أو اسأل المساعد سند أي سؤال. ولاشتراك IPTV الصق هنا سطر الاشتراك أو رابط M3U أو رابط البورتال مع الماك، ومفتاح الذكاء الاصطناعي (Gemini أو Claude) ينحفظ لحاله. وإذا كانت في التلفزيون خانة كتابة مفتوحة (مثل البحث)، الكلام ينكتب فيها.</div>
<div class="ex"><button>مباريات اليوم</button><button>الحرم المكي</button><button>شغّل SSC 1</button><button>إكس بوكس</button><button>طبخة اليوم</button><button>يا سند اقترح فيلم عائلي</button><button>المتصفح</button></div>
</section>
<section id="sh" hidden>
<h1>شارك مع التلفزيون</h1>
<p>اختر صور أو فيديو من جوالك، وتطلع على شاشة التلفزيون على طول. وبالريموت تقلّب بينها.</p>
<label class="pick">اختر صور أو فيديو<input id="f" type="file" accept="image/*,video/*" multiple hidden></label>
<div id="list"></div>
<h2>خلفية الشاشة</h2>
<label class="wl">اختر صورة تصير خلفية الشاشة<input id="w" type="file" accept="image/*" hidden></label>
<div id="ws"></div>
</section>
<div class="cr"><span dir="ltr">© Othio</span> · جميع الحقوق محفوظة</div>
</div>
<script>
var base=location.pathname;while(base.length>1&&base.charAt(base.length-1)==='/')base=base.slice(0,-1);
function cmd(q){var x=new XMLHttpRequest();x.open('POST',base+'/cmd?'+q);x.send('');}
function vib(){try{if(navigator.vibrate)navigator.vibrate(12);}catch(e){}}
[].forEach.call(document.querySelectorAll('.tabs button'),function(b){b.onclick=function(){var t=b.getAttribute('data-t');
 [].forEach.call(document.querySelectorAll('.tabs button'),function(x){x.className=x===b?'on':'';});
 document.getElementById('rc').hidden=t!=='rc';document.getElementById('sh').hidden=t!=='sh';};});
[].forEach.call(document.querySelectorAll('[data-k]'),function(b){var k=b.getAttribute('data-k'),t1=0,t2=0,arrow=['up','down','left','right'].indexOf(k)>=0;
 function stop(){clearTimeout(t1);clearInterval(t2);}
 b.addEventListener('pointerdown',function(e){e.preventDefault();vib();cmd('c=key&k='+k);if(arrow)t1=setTimeout(function(){t2=setInterval(function(){cmd('c=key&k='+k);},150);},450);});
 ['pointerup','pointercancel','pointerleave'].forEach(function(ev){b.addEventListener(ev,stop);});
 b.addEventListener('contextmenu',function(e){e.preventDefault();});});
[].forEach.call(document.querySelectorAll('[data-v]'),function(b){b.addEventListener('pointerdown',function(e){e.preventDefault();vib();cmd('c=vol&v='+b.getAttribute('data-v'));});});
function say(t){t=(t||'').trim();if(t){vib();cmd('c=say&t='+encodeURIComponent(t));}}
document.getElementById('say').onsubmit=function(e){e.preventDefault();var q=document.getElementById('q');say(q.value);q.value='';};
[].forEach.call(document.querySelectorAll('.ex button'),function(b){b.onclick=function(){say(b.textContent);};});
var queue=[],busy=false;
function el(t,c,x){var e=document.createElement(t);if(c)e.className=c;if(x)e.textContent=x;return e;}
function shrink(fl){return new Promise(function(res,rej){var img=new Image();img.onload=function(){var k=Math.min(1,2560/Math.max(img.naturalWidth,img.naturalHeight));var cv=document.createElement('canvas');cv.width=Math.round(img.naturalWidth*k);cv.height=Math.round(img.naturalHeight*k);cv.getContext('2d').drawImage(img,0,0,cv.width,cv.height);cv.toBlob(function(b){b?res(b):rej(new Error('blob'));},'image/jpeg',0.9);};img.onerror=function(){rej(new Error('img'));};img.src=URL.createObjectURL(fl);});}
function post(path,body,onp){return new Promise(function(res,rej){var x=new XMLHttpRequest();x.open('POST',path);x.setRequestHeader('Content-Type','application/octet-stream');if(onp)x.upload.onprogress=function(e){if(e.lengthComputable)onp(e.loaded/e.total);};x.onload=function(){x.status===200?res():rej(x.status);};x.onerror=function(){rej(0);};x.send(body);});}
function add(fl){var isV=(fl.type||'').indexOf('video')===0,it=el('div','it'),pv=el(isV?'video':'img'),m=el('div','m'),bar=el('div','bar'),i=el('i'),s=el('div','s','بالانتظار…');
 pv.src=URL.createObjectURL(fl);if(isV){pv.muted=true;pv.preload='metadata';}
 bar.appendChild(i);m.appendChild(el('div','n',fl.name));m.appendChild(bar);m.appendChild(s);it.appendChild(pv);it.appendChild(m);document.getElementById('list').prepend(it);
 queue.push({fl:fl,isV:isV,i:i,s:s,it:it});next();}
function next(){if(busy||!queue.length)return;busy=true;var q=queue.shift();q.s.textContent='جاري الإرسال…';
 var prep=q.isV?Promise.resolve(q.fl):shrink(q.fl).catch(function(){return q.fl;});
 prep.then(function(body){var t=q.isV?(q.fl.type||'video/mp4'):(body===q.fl?(q.fl.type||'image/jpeg'):'image/jpeg');
   return post(base+'/media?n='+encodeURIComponent(q.fl.name)+'&t='+encodeURIComponent(t),body,function(p){var v=Math.round(p*100);q.i.style.width=v+'%';q.s.textContent='جاري الإرسال… '+v+'٪';});})
 .then(function(){q.i.style.width='100%';q.it.className='it ok2';q.s.textContent='وصلت ✓ شوف التلفزيون';})
 .catch(function(c){q.it.className='it err';q.s.textContent=c===413?'الملف كبير مرة':c===507?'مساحة التلفزيون ما تكفي':c===415?'نوع الملف ما ينفع':'ما وصلت. تأكد إن الجوال والتلفزيون على نفس الواي فاي';})
 .then(function(){busy=false;next();});}
document.getElementById('f').onchange=function(e){[].slice.call(e.target.files||[]).forEach(add);e.target.value='';};
document.getElementById('w').onchange=function(e){var fl=e.target.files&&e.target.files[0];if(!fl)return;var ws=document.getElementById('ws');ws.textContent='جاري الإرسال…';ws.style.color='';
 shrink(fl).catch(function(){return fl;}).then(function(b){return post(base+'/img',b);})
 .then(function(){ws.textContent='صارت خلفية الشاشة ✓';ws.style.color='#4fd18b';}).catch(function(){ws.textContent='ما وصلت. جرّب مرة ثانية';ws.style.color='#ff9a8f';});e.target.value='';};
</script></body></html>
""";
}
