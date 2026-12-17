package com.kuaizi.zoetrope;

import android.content.Context;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.TextUtils;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;

/**
 * 开发者通道：口令认证 + <b>原始录像文件</b>回传。
 *
 * <p><b>为什么要有这条通道</b>：诊断报告是文本，几十 KB，走哪儿都行；
 * 但要判断「成片到底是不是 60fps、码率多少、有没有被转码」，
 * 必须拿到<b>没被任何中间环节碰过的原始 mp4</b>。
 * 微信一转发就会压成 320×568 / 30fps / 800kbps，分析结论直接作废。
 *
 * <p><b>锁的原理（重要）</b>：App 里<b>不存口令，也不存口令的哈希</b>。
 * 口令只存在于开发者服务器（dev-secret.json 里只留盐和哈希，明文不落盘）。
 * App 做的事只有一件：把用户输入的口令原样转发给服务器，服务器判定后
 * 回一个 30 分钟有效的 token。于是：
 * <ul>
 *   <li>反编译 App 拿不到任何能直接上传的东西（只能拿到一个转发函数）；</li>
 *   <li>即使有人绕过 App 直接打接口，没有口令就换不到 token；</li>
 *   <li>换到 token 的人也只能上传文件，<b>看不到别人传过什么</b>
 *       （/uploads 与 /file 都要求 token）。</li>
 * </ul>
 *
 * <p><b>两台服务器同一套代码</b>：开发机本地跑一份（手机走局域网直传，
 * 文件直接落在开发机磁盘，永久可取）；公网沙箱跑一份（人在外面时兜底，
 * 但沙箱实例会被回收，文件要尽快取走）。口令一致，App 里输一次。
 */
public final class DevChannel {

    /** 局域网默认地址：开发机当前 WLAN IP + 本地端口。 */
    public static final String DEFAULT_LAN = "http://192.168.50.139:8730";

    /** 公网兜底地址（WorkBuddy 沙箱）。 */
    public static final String DEFAULT_CLOUD = "https://donghuajiao-diag.app.workbuddy.host";

    /** 沙箱网关的 sharecode。局域网那台会忽略这个参数，带上无害，两边统一。 */
    private static final String SHARECODE = "MNVY2NCHQM";

    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 60000;
    /** 上传大文件时，读超时也要放宽：等服务器回 200 的时间跟文件大小成正比。 */
    private static final int UPLOAD_READ_TIMEOUT_MS = 180000;

    /** 口令验证的结果。 */
    public interface AuthCallback {
        void onAuth(boolean ok, String message, String token);
    }

    /** 上传进度。 */
    public interface ProgressCallback {
        void onProgress(long sent, long total);
    }

    /** 上传结束。 */
    public interface DoneCallback {
        void onDone(boolean ok, String message);
    }

    private DevChannel() {
    }

    // ------------------------------------------------------------------
    // 地址处理
    // ------------------------------------------------------------------

    /**
     * 把用户填的地址收拾成能用的 base URL。
     * 允许只写「192.168.50.139:8730」，自动补 http://。
     */
    public static String normalizeBase(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "http://" + s;
        }
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String buildUrl(String base, String path) {
        return base + path + "?sharecode=" + SHARECODE;
    }

    /** 展示用：把地址里的端口和主机名分开显示。 */
    public static String describeBase(String base) {
        try {
            URL u = new URL(normalizeBase(base));
            String host = u.getHost();
            int port = u.getPort();
            String scheme = u.getProtocol();
            if (host == null || host.isEmpty()) return base;
            boolean local = host.startsWith("192.168.") || host.startsWith("10.")
                    || host.startsWith("127.") || host.equals("localhost");
            return (local ? "局域网直传" : "公网服务器") + " · " + scheme + "://" + host
                    + (port > 0 ? ":" + port : "");
        } catch (Throwable t) {
            return base;
        }
    }

    // ------------------------------------------------------------------
    // 口令认证
    // ------------------------------------------------------------------

    /**
     * 用口令换一个上传 token。
     * 跑在后台线程，结果回调在后台线程（调用方自己切回 UI 线程）。
     */
    public static void auth(final String base, final String code, final AuthCallback cb) {
        new Thread(() -> {
            String b = normalizeBase(base);
            if (b.isEmpty()) {
                cb.onAuth(false, "请先填写开发者服务器地址。", null);
                return;
            }
            HttpURLConnection conn = null;
            try {
                JSONObject payload = new JSONObject();
                payload.put("code", code == null ? "" : code);
                byte[] data = payload.toString().getBytes("utf-8");

                conn = (HttpURLConnection) new URL(buildUrl(b, "/devauth")).openConnection();
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(READ_TIMEOUT_MS);
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setFixedLengthStreamingMode(data.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(data);
                }
                int code2 = conn.getResponseCode();
                String body = readBody(conn, code2);
                if (code2 == 200) {
                    JSONObject obj = new JSONObject(body);
                    String token = obj.optString("token", "");
                    if (token.isEmpty()) {
                        cb.onAuth(false, "服务器没有返回令牌，请检查口令。", null);
                    } else {
                        int ttl = obj.optInt("ttlSeconds", 1800);
                        cb.onAuth(true, "已解锁 · 令牌有效期 " + (ttl / 60) + " 分钟", token);
                    }
                } else if (code2 == 403) {
                    cb.onAuth(false, "口令不正确（服务器返回 403）。", null);
                } else {
                    cb.onAuth(false, "服务器返回 HTTP " + code2 + "\n" + body, null);
                }
            } catch (java.net.SocketTimeoutException t) {
                cb.onAuth(false, "连接超时。检查地址对不对、手机和服务器在不在同一个网络。", null);
            } catch (java.net.UnknownHostException t) {
                cb.onAuth(false, "域名解析失败：" + t.getMessage(), null);
            } catch (Throwable t) {
                cb.onAuth(false, "认证失败：" + t.getClass().getSimpleName() + " " + t.getMessage(), null);
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "dev-auth").start();
    }

    // ------------------------------------------------------------------
    // 原文件上传
    // ------------------------------------------------------------------

    /**
     * 把 uri 指向的视频原样上传（不转码、不压缩、不改字节）。
     *
     * @param uri      源文件（MediaStore 的 content:// 或系统选择器返回的 content://）
     * @param base     服务器地址
     * @param token    devauth 换来的 token
     * @param fileName 落盘用的文件名
     * @param pc       进度回调（后台线程）
     * @param dc       结束回调（后台线程）
     */
    public static void upload(final Context ctx, final Uri uri, final String base,
                              final String token, final String fileName,
                              final ProgressCallback pc, final DoneCallback dc) {
        new Thread(() -> {
            String b = normalizeBase(base);
            if (b.isEmpty()) {
                dc.onDone(false, "没有开发者服务器地址。");
                return;
            }
            if (TextUtils.isEmpty(token)) {
                dc.onDone(false, "尚未解锁开发者通道，请先验证口令。");
                return;
            }
            HttpURLConnection conn = null;
            InputStream in = null;
            OutputStream out = null;
            try {
                long total = querySize(ctx, uri);
                conn = (HttpURLConnection) new URL(buildUrl(b, "/upload")).openConnection();
                conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
                conn.setReadTimeout(UPLOAD_READ_TIMEOUT_MS);
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/octet-stream");
                conn.setRequestProperty("X-Dev-Token", token);
                conn.setRequestProperty("X-Filename",
                        URLEncoder.encode(fileName == null ? "video.mp4" : fileName, "utf-8"));
                conn.setRequestProperty("X-Device-Info", deviceInfo());
                if (total > 0) {
                    conn.setFixedLengthStreamingMode((int) Math.min(total, Integer.MAX_VALUE));
                } else {
                    conn.setChunkedStreamingMode(64 * 1024);
                }

                in = ctx.getContentResolver().openInputStream(uri);
                if (in == null) {
                    dc.onDone(false, "打不开这个视频文件。");
                    return;
                }
                out = conn.getOutputStream();
                byte[] buf = new byte[256 * 1024];
                long sent = 0;
                int n;
                long lastReport = 0;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    sent += n;
                    if (pc != null && sent - lastReport >= 512 * 1024) {
                        lastReport = sent;
                        pc.onProgress(sent, total);
                    }
                }
                out.flush();
                if (pc != null) pc.onProgress(sent, total);

                int code = conn.getResponseCode();
                String body = readBody(conn, code);
                if (code == 200) {
                    JSONObject obj = new JSONObject(body);
                    dc.onDone(true, "服务器已收到原文件\n"
                            + "文件名：" + obj.optString("name", fileName) + "\n"
                            + "大小：" + formatSize(obj.optLong("size", sent)) + "\n"
                            + "编号：" + obj.optString("id", ""));
                } else if (code == 403) {
                    dc.onDone(false, "令牌无效或已过期，请重新验证口令。\n" + body);
                } else {
                    dc.onDone(false, "服务器返回 HTTP " + code + "\n" + body);
                }
            } catch (java.net.SocketTimeoutException t) {
                dc.onDone(false, "上传超时（" + UPLOAD_READ_TIMEOUT_MS / 1000 + " 秒）。"
                        + "大文件走公网容易超时，改用局域网直传更快更稳。");
            } catch (java.net.UnknownHostException t) {
                dc.onDone(false, "域名解析失败：" + t.getMessage());
            } catch (Throwable t) {
                dc.onDone(false, "上传失败：" + t.getClass().getSimpleName() + " " + t.getMessage());
            } finally {
                closeQuietly(in);
                closeQuietly(out);
                if (conn != null) conn.disconnect();
            }
        }, "dev-upload").start();
    }

    /** 拿文件大小；拿不到就返回 -1（走 chunked）。 */
    public static long querySize(Context ctx, Uri uri) {
        try {
            if (uri.getScheme() != null && uri.getScheme().startsWith("content")) {
                android.database.Cursor c = ctx.getContentResolver().query(
                        uri, new String[]{OpenableColumns.SIZE}, null, null, null);
                if (c != null) {
                    try {
                        if (c.moveToFirst()) {
                            int i = c.getColumnIndex(OpenableColumns.SIZE);
                            if (i >= 0 && !c.isNull(i)) return c.getLong(i);
                        }
                    } finally {
                        c.close();
                    }
                }
            }
            android.database.Cursor c2 = ctx.getContentResolver().query(
                    uri, new String[]{android.provider.MediaStore.MediaColumns.SIZE},
                    null, null, null);
            if (c2 != null) {
                try {
                    if (c2.moveToFirst()) {
                        int i = c2.getColumnIndex(android.provider.MediaStore.MediaColumns.SIZE);
                        if (i >= 0 && !c2.isNull(i)) return c2.getLong(i);
                    }
                } finally {
                    c2.close();
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            android.content.res.AssetFileDescriptor afd =
                    ctx.getContentResolver().openAssetFileDescriptor(uri, "r");
            if (afd != null) {
                long len = afd.getLength();
                afd.close();
                if (len > 0) return len;
            }
        } catch (Throwable ignored) {
        }
        return -1L;
    }

    /** 展示用的文件名。 */
    public static String displayName(Context ctx, Uri uri) {
        try {
            if (uri.getScheme() != null && uri.getScheme().startsWith("content")) {
                android.database.Cursor c = ctx.getContentResolver().query(
                        uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
                if (c != null) {
                    try {
                        if (c.moveToFirst()) {
                            int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                            if (i >= 0 && !c.isNull(i)) return c.getString(i);
                        }
                    } finally {
                        c.close();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        String last = uri.getLastPathSegment();
        return (last == null || last.isEmpty()) ? "video.mp4" : last;
    }

    public static String formatSize(long bytes) {
        if (bytes < 0) return "未知大小";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.CHINA, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.CHINA, "%.1f MB", bytes / 1048576.0);
        return String.format(Locale.CHINA, "%.2f GB", bytes / 1073741824.0);
    }

    private static String deviceInfo() {
        String model = android.os.Build.MODEL == null ? "?" : android.os.Build.MODEL;
        String brand = android.os.Build.BRAND == null ? "?" : android.os.Build.BRAND;
        return brand + " " + model + " / Android " + android.os.Build.VERSION.RELEASE;
    }

    private static String readBody(HttpURLConnection conn, int code) {
        String body = "";
        try (InputStream in = code == 200 ? conn.getInputStream() : conn.getErrorStream()) {
            if (in != null) {
                java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                body = bos.toString("utf-8");
            }
        } catch (Throwable ignored) {
        }
        return body;
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Throwable ignored) {
            }
        }
    }
}
