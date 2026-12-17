package com.kuaizi.zoetrope;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.util.Log;
import android.util.Range;
import android.util.Size;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * 诊断采集与回传。
 *
 * 目的：手机端复现「黑屏 / 按钮不可点 / 画面歪」这类问题时，
 * 开发者拿不到设备现场。此模块负责：
 *   1. 记录设备与系统信息、相机硬件能力、关键参数与全流程状态时间线；
 *   2. 捕获所有异常堆栈；
 *   3. 生成可读报告，一键回传到服务器（失败可降级为分享/复制）。
 *
 * 设计要点：
 *   - 事件写入内存环形缓冲 + 磁盘文件，App 被杀也不丢；
 *   - 每条事件带时间戳，形成可还原因果顺序的时间线；
 *   - 任何采集失败都不能影响拍照主流程，全部吞异常。
 */
public final class Diagnostics {

    private static final String TAG = "DongHuaJiaoDiag";

    /** 诊断报告回传地址（需带 sharecode，否则服务端返回 403） */
    private static final String REPORT_URL =
            "https://donghuajiao-diag.app.workbuddy.host/report?sharecode=MNVY2NCHQM";

    /** 健康检查地址：用来预热服务器 */
    private static final String HEALTH_URL =
            "https://donghuajiao-diag.app.workbuddy.host/health?sharecode=MNVY2NCHQM";

    /**
     * 服务器是按需拉起的 Node 实例，冷启动要好几秒。
     * 用户实测「第一次点回传失败，再点一次成功」——正是首次请求赶上了冷启动，
     * 12 秒连接超时不够用。所以这里：先发一个轻量 GET 把实例叫醒，再正式 POST。
     */
    private static final int WARMUP_TIMEOUT_MS = 20000;
    private static final int CONNECT_TIMEOUT_MS = 15000;
    private static final int READ_TIMEOUT_MS = 20000;

    private static final int MAX_EVENTS = 400;

    /**
     * 单会话日志文件的硬上限（512 KB）。
     *
     * 背景（2026-12-17 Pixel 7 实测）：v1.26 的短快门重试死循环把 session.log
     * 写成了 479 MB / 719 万行。v1.27 虽然修掉了循环本身，但旧文件还留在手机上：
     * 每次启动 Diagnostics.init() 都在主线程把整个文件读进内存再 split，
     * 冷启动被拖到 10 秒，而且 loadPrevious() 归档失败（OOM 被吞），
     * 旧文件永远删不掉、每次还继续往后追加，形成永久退化。
     *
     * 有了上限：读取只读尾部、追加超限就按内存环形缓冲重写，
     * 磁盘日志永远有界，再也不会把启动拖慢。
     */
    private static final long MAX_SESSION_LOG_BYTES = 512L * 1024;

    private static final List<String> EVENTS = new ArrayList<>();
    private static final List<String> CRASHES = new ArrayList<>();
    private static final Object LOCK = new Object();

    /** 当前曝光状态快照（由 MainActivity 更新）。判断「画面暗不暗」的关键证据。 */
    private static volatile String exposureState = "（尚未采样）";

    /** 由主界面把最新曝光状态注入诊断报告。 */
    public static void setExposureState(String s) {
        // 曝光参数属于相机硬件信息，同意之前不保存。
        if (!initialized) return;
        if (s != null) exposureState = s;
    }

    private static Context appContext;
    private static String sessionId = "";
    private static boolean uploaded;
    /**
     * 是否已经初始化（也就是用户是否已经同意隐私政策）。
     *
     * 这个开关是合规的关键：**在用户同意之前，任何日志都不允许被记录**。
     *
     * 以前 log() 只在落盘时判断 appContext == null，所以「同意前」写进内存缓冲的
     * 事件不会立刻落盘 —— 但它们会留在 EVENTS 里，等用户同意后 init() 一执行，
     * 这些同意前就已经记下的内容就被一起写进了磁盘。
     * 从审核视角看，「同意前就已经在采集设备信息」这个事实仍然成立。
     *
     * 所以现在直接卡在入口：没同意就一条都不记，内存里也不留。
     */
    private static volatile boolean initialized = false;
    /** 已经落盘的事件绝对序号。 */
    private static int persistedCount = 0;
    /** 因为超过 MAX_EVENTS 而从队首丢掉的事件条数。 */
    private static int droppedCount = 0;

    private Diagnostics() {
    }

    public static void init(Context context) {
        try {
            appContext = context.getApplicationContext();
            // 先开闸再记「会话开始」，否则下面这行 log 会被自己挡住。
            initialized = true;
            sessionId = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.getDefault())
                    .format(new Date());
            // 顺序很要紧：必须先把上次会话读走，再记本次会话。
            // 反过来的话，本次会话的「会话开始」会先被追加到旧文件末尾，
            // 于是「上次会话」摘要的最后一行会是**当前**会话，读起来莫名其妙。
            loadPrevious();
            log("会话开始", "session=" + sessionId);
        } catch (Throwable t) {
            Log.w(TAG, "init 失败", t);
        }
    }

    // ---------- 事件记录 ----------

    /** 记录一条状态事件 */
    public static void log(String stage, String message) {
        // 合规闸门：用户同意隐私政策之前，一条日志都不记。
        // 这不只是「不落盘」，是连内存缓冲都不进 ——
        // 否则同意后 init() 一执行，这些同意前记下的内容就会跟着写进磁盘。
        if (!initialized) return;
        try {
            String line = time() + "  [" + stage + "]  " + message;
            synchronized (LOCK) {
                EVENTS.add(line);
                while (EVENTS.size() > MAX_EVENTS) {
                    EVENTS.remove(0);
                    droppedCount++;   // 队首被丢，EVENTS 的下标整体前移一位
                }
            }
            Log.i(TAG, "[" + stage + "] " + message);
            persist();
        } catch (Throwable t) {
            // 诊断绝不影响主流程
        }
    }

    /** 记录异常（含完整堆栈） */
    public static void error(String stage, Throwable t) {
        // 同 log()：同意之前不记异常堆栈。
        if (!initialized) return;
        try {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            String stack = sw.toString();
            synchronized (LOCK) {
                CRASHES.add(time() + "  [" + stage + "]\n" + stack);
                while (CRASHES.size() > 30) CRASHES.removeFirst();
            }
            log(stage, "异常：" + t.getClass().getSimpleName() + ": " + t.getMessage());
        } catch (Throwable ignored) {
        }
    }

    // ---------- 报告生成 ----------

    /** 生成完整诊断报告（人类可读文本） */
    public static String buildReport() {
        StringBuilder sb = new StringBuilder();
        sb.append("===== 画胶相机 诊断报告 =====\n");
        sb.append("生成时间：").append(time()).append("\n");

        // 设备信息
        sb.append("\n【设备】\n");
        sb.append("  厂商：").append(Build.MANUFACTURER).append("\n");
        sb.append("  型号：").append(Build.MODEL).append("\n");
        sb.append("  设备：").append(Build.DEVICE).append("\n");
        sb.append("  Android：").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("  指纹：").append(Build.FINGERPRINT).append("\n");

        // 应用信息
        sb.append("\n【应用】\n");
        try {
            if (appContext != null) {
                PackageInfo pi = appContext.getPackageManager()
                        .getPackageInfo(appContext.getPackageName(), 0);
                sb.append("  版本：").append(pi.versionName)
                        .append(" (").append(pi.versionCode).append(")\n");
                sb.append("  包名：").append(appContext.getPackageName()).append("\n");
            }
        } catch (Throwable ignored) {
            sb.append("  版本：读取失败\n");
        }
        sb.append("  会话：").append(sessionId).append("\n");
        sb.append("  诊断存储：").append(storageState()).append("\n");

        // 曝光状态：判断「画面暗不暗」最直接的证据
        sb.append("\n【曝光状态】\n");
        sb.append("  ").append(exposureState).append("\n");

        // 相机能力
        sb.append("\n【相机能力】\n");
        sb.append(cameraCapabilities());
        // v1.25：把「本机帧率能力」单独列出来。
        // v1.24 在小米机上翻车，就是因为不同机型的 AE 可用帧率区间差别极大
        // （Pixel 7 有 [60,60]，小米 2308CPXD0C 最高只有 [30,30]），
        // 而报告里看不到这一项，只能靠猜。
        sb.append("\n【帧率能力】\n");
        sb.append(fpsCapabilityState());

        // 权限
        sb.append("\n【权限】\n");
        sb.append(permissionState());

        // 事件时间线
        sb.append("\n【状态时间线】\n");
        synchronized (LOCK) {
            for (String e : EVENTS) sb.append("  ").append(e).append("\n");
        }

        // 异常堆栈
        synchronized (LOCK) {
            if (!CRASHES.isEmpty()) {
                sb.append("\n【异常堆栈】\n");
                for (String c : CRASHES) sb.append(c).append("\n");
            }
        }

        return sb.toString();
    }

    /**
     * 安全地往 JSON 里放一段文本：失败只记日志，不影响其他字段。
     * 以前一处 put 抛异常会让整个 payload 半截截断，回传上去等于没传。
     */
    private static void putText(JSONObject o, String key, String value) {
        try {
            o.put(key, value == null ? "" : value);
        } catch (Throwable t) {
            Log.w(TAG, "put " + key, t);
        }
    }

    /** 生成机器可读报告（用于上传） */
    public static JSONObject buildPayload() {
        JSONObject o = new JSONObject();
        try {
            o.put("session", sessionId);
            o.put("generatedAt", time());
            o.put("device", Build.MANUFACTURER + " " + Build.MODEL);
            o.put("android", Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT);
            o.put("fingerprint", Build.FINGERPRINT);

            try {
                if (appContext != null) {
                    PackageInfo pi = appContext.getPackageManager()
                            .getPackageInfo(appContext.getPackageName(), 0);
                    o.put("appVersion", pi.versionName + " (" + pi.versionCode + ")");
                }
            } catch (Throwable ignored) {
            }

            // 注意：cameraCapabilities() / permissionState() 返回的是**可读中文文本**，
            // 不是 JSON 字符串。以前写成 new JSONObject(...) 会立刻抛 JSON 解析异常，
            // 被外层 catch 吞掉 → payload 从此截断，回传上来的报告只剩设备信息，
            // 相机能力、时间线、崩溃堆栈全丢。这里直接 put 文本。
            // 每段各自 try/catch：一段失败不影响其他段落地。
            putText(o, "capabilities", cameraCapabilities());
            putText(o, "permissions", permissionState());

            try {
                JSONArray events = new JSONArray();
                synchronized (LOCK) {
                    for (String e : EVENTS) events.put(e);
                }
                o.put("events", events);
            } catch (Throwable t) {
                Log.w(TAG, "events", t);
            }

            try {
                JSONArray crashes = new JSONArray();
                synchronized (LOCK) {
                    for (String c : CRASHES) crashes.put(c);
                }
                o.put("crashes", crashes);
            } catch (Throwable t) {
                Log.w(TAG, "crashes", t);
            }

            // 报告全文也带上，方便直接阅读
            putText(o, "report", buildReport());
        } catch (Throwable t) {
            Log.w(TAG, "buildPayload", t);
        }
        return o;
    }

    /**
     * 本机帧率能力（由 MainActivity 探测后写入）。
     *
     * <p>v1.25 新增。不同机型的 AE 可用帧率区间差别极大 ——
     * Pixel 7 有 {@code [60,60]}，小米 2308CPXD0C 最高只有 {@code [30,30]}。
     * v1.24 就是在「不支持 60fps 的机型上硬下发 [60,60]」上翻的车，
     * 而报告里没有这一项，只能靠猜。
     */
    private static volatile String fpsCapabilityText = "  （尚未探测）";

    /** 由 MainActivity 在探测完设备帧率能力后调用。 */
    public static void setFpsCapability(String text) {
        fpsCapabilityText = text == null ? "  （未知）" : text;
    }

    private static String fpsCapabilityState() {
        return fpsCapabilityText;
    }

    /** 读取相机硬件能力：这是判断「参数是否被支持」的关键依据 */
    private static String cameraCapabilities() {        StringBuilder sb = new StringBuilder();
        try {
            if (appContext == null) return "  （未初始化）";
            CameraManager cm = (CameraManager) appContext.getSystemService(Context.CAMERA_SERVICE);
            if (cm == null) return "  （无 CameraManager）";
            String[] ids = cm.getCameraIdList();
            sb.append("  相机数量：").append(ids.length).append("\n");
            if (ids.length == 0) {
                // 小米等 ROM 会让第三方应用的 CameraManager 查询返回空列表，
                // 但 CameraX 内部走的是另一条路，照样能开相机。
                // 这个「0」很容易被误读成「设备没有相机」，必须标注清楚。
                sb.append("    （本 ROM 限制 CameraManager 的相机列表查询，\n");
                sb.append("      该数字不代表设备没有相机；以「帧率能力」一节为准）\n");
            }
            for (String id : ids) {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                Integer sensor = c.get(CameraCharacteristics.SENSOR_ORIENTATION);
                Integer level = c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);
                sb.append("  · 相机 ").append(id).append("\n");
                sb.append("      镜头方向：").append(facing == null ? "未知"
                        : (facing == CameraCharacteristics.LENS_FACING_BACK ? "后置"
                        : facing == CameraCharacteristics.LENS_FACING_FRONT ? "前置" : "外置")).append("\n");
                sb.append("      传感器方向：").append(sensor == null ? "未知" : sensor).append("\n");
                sb.append("      硬件等级：").append(level == null ? "未知" : level).append("\n");

                Range<Integer>[] fps = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
                sb.append("      可用帧率：").append(fps == null ? "未知" : rangeList(fps)).append("\n");

                Range<Long> exp = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
                if (exp != null) {
                    sb.append("      快门范围：").append(exp.getLower() / 1000).append("µs ~ ")
                            .append(exp.getUpper() / 1000).append("µs\n");
                }
                Range<Integer> iso = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
                if (iso != null) {
                    sb.append("      ISO 范围：").append(iso.getLower()).append(" ~ ").append(iso.getUpper()).append("\n");
                }

                android.hardware.camera2.params.StreamConfigurationMap map =
                        c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if (map != null) {
                    Size[] rec = map.getOutputSizes(android.media.MediaRecorder.class);
                    sb.append("      录像尺寸：").append(countSizes(rec)).append("\n");
                    Size[] tex = map.getOutputSizes(android.graphics.SurfaceTexture.class);
                    sb.append("      取景尺寸：").append(countSizes(tex)).append("\n");
                }
            }
        } catch (Throwable t) {
            sb.append("  读取失败：").append(t.getClass().getSimpleName())
                    .append(": ").append(t.getMessage()).append("\n");
        }
        return sb.toString();
    }

    /** 把帧率区间数组拼成可读文本 */
    private static String rangeList(Range<Integer>[] ranges) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ranges.length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(ranges[i]);
        }
        return sb.length() == 0 ? "无" : sb.toString();
    }

    private static String countSizes(Size[] sizes) {
        if (sizes == null || sizes.length == 0) return "无";
        StringBuilder sb = new StringBuilder();
        int n = Math.min(sizes.length, 8);
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append(", ");
            sb.append(sizes[i].getWidth()).append("x").append(sizes[i].getHeight());
        }
        if (sizes.length > n) sb.append(" …共").append(sizes.length).append("种");
        return sb.toString();
    }

    private static String permissionState() {
        StringBuilder sb = new StringBuilder();
        try {
            if (appContext == null) return "  （未初始化）";
            sb.append("  相机：").append(state(
                    appContext.checkSelfPermission(android.Manifest.permission.CAMERA))).append("\n");
            sb.append("  麦克风：").append(state(
                    appContext.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO))).append("\n");
        } catch (Throwable t) {
            sb.append("  读取失败：").append(t.getMessage()).append("\n");
        }
        return sb.toString();
    }

    private static String state(int result) {
        return result == android.content.pm.PackageManager.PERMISSION_GRANTED ? "已授权" : "未授权";
    }

    // ---------- 回传 ----------

    /**
     * 回传诊断报告到服务器。
     * 失败时回调 reason，用户可改用分享/复制兜底。
     * 允许重复回传（用户点「重试」或补传新报告时要用）。
     *
     * <p><b>为什么要有自动重试</b>：服务器是按需拉起的实例，冷启动要好几秒。
     * 用户实测「第一次失败、第二次成功」就是这个原因 —— 预热请求打过去时实例
     * 还没就绪（返回 404），紧接着的正式回传撞上代理拿不到后端（502）。
     * 与其让用户自己再点一次，不如在 App 里自动重试。
     */
    public static void upload(final Callback cb) {
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            String lastMessage = "";
            try {
                JSONObject payload = buildPayload();
                final int maxAttempts = 3;
                for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                    if (attempt > 1) {
                        log("回传-重试", "第 " + attempt + " 次尝试（等待 2.5 秒）");
                        try {
                            Thread.sleep(2500L);
                        } catch (Throwable ignored) {
                        }
                    }
                    // 每次尝试前都先叫醒实例。失败不致命，接着照样尝试正式回传。
                    try {
                        warmUp();
                    } catch (Throwable ignored) {
                    }

                    int code;
                    String body;
                    try {
                        PostResult r = postReport(payload);
                        code = r.code;
                        body = r.body;
                    } catch (java.net.SocketTimeoutException t) {
                        lastMessage = "连接超时（服务器没能在时限内响应）。";
                        continue;
                    } catch (java.net.UnknownHostException t) {
                        cb.onResult(false, "连不上服务器域名（没有网络或 DNS 不通）。"
                                + "请检查网络后重试，或用「复制报告」发给我。");
                        return;
                    } catch (java.io.IOException t) {
                        lastMessage = "网络中断：" + t.getClass().getSimpleName() + " "
                                + t.getMessage();
                        continue;
                    }

                    if (code == 200) {
                        uploaded = true;
                        long cost = System.currentTimeMillis() - t0;
                        // 把服务端返回的确认信息原样带回，让用户看到"确实收到了"
                        String ack = body;
                        if (ack.length() > 300) ack = ack.substring(0, 300);
                        cb.onResult(true, "服务端已确认接收 · HTTP 200 · 耗时 " + cost + " 毫秒\n"
                                + "服务端返回：" + ack);
                        return;
                    }

                    // 502/503/504：代理连不上还在启动的后端实例 —— 重试有意义
                    if (code == 502 || code == 503 || code == 504) {
                        lastMessage = "服务端返回 HTTP " + code + "（实例正在启动）";
                        continue;
                    }

                    // 其余状态码（400/403/404…）重试也没意义，直接报
                    String detail = body.length() > 300 ? body.substring(0, 300) : body;
                    if (detail.isEmpty()) detail = "（服务端未返回内容）";
                    cb.onResult(false, "服务端返回 HTTP " + code + "\n" + detail);
                    return;
                }

                // 重试用尽
                cb.onResult(false, lastMessage + "\n已自动重试 " + maxAttempts
                        + " 次仍未成功。请检查网络后重试，或用「复制报告」发给我。");
            } catch (Throwable t) {
                try {
                    error("回传", t);
                } catch (Throwable ignored) {
                }
                cb.onResult(false, "回传异常：" + t.getClass().getSimpleName() + " " + t.getMessage());
            }
        }, "diag-upload").start();
    }

    /** 一次 POST 的结果。 */
    private static final class PostResult {
        int code;
        String body;
    }

    /**
     * 发一次正式回传。HTTP 错误码不抛异常（交给上层判断要不要重试），
     * 只有网络层错误才往上抛。
     */
    private static PostResult postReport(JSONObject payload) throws java.io.IOException {
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection)
                new java.net.URL(REPORT_URL).openConnection();
        try {
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] data = payload.toString().getBytes("utf-8");
            conn.setFixedLengthStreamingMode(data.length);
            try (java.io.OutputStream os = conn.getOutputStream()) {
                os.write(data);
            }
            int code = conn.getResponseCode();
            String body = "";
            try (java.io.InputStream in = code == 200
                    ? conn.getInputStream() : conn.getErrorStream()) {
                if (in != null) {
                    java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    body = bos.toString("utf-8");
                }
            } catch (Throwable ignored) {
            }
            PostResult r = new PostResult();
            r.code = code;
            r.body = body;
            return r;
        } finally {
            conn.disconnect();
        }
    }

    /**
     * 预热：先 GET 一次 /health，把按需拉起的服务实例叫醒。
     * 用户的实测是「第一次点失败、再点成功」，正是首次请求撞上冷启动。
     * 这一步单独算失败也不影响后面的正式回传。
     */
    private static void warmUp() {
        java.net.HttpURLConnection conn = null;
        try {
            conn = (java.net.HttpURLConnection) new java.net.URL(HEALTH_URL).openConnection();
            conn.setConnectTimeout(WARMUP_TIMEOUT_MS);
            conn.setReadTimeout(WARMUP_TIMEOUT_MS);
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            if (code != 200) {
                // 实例还没起来（常见 404）。这里不要去读正文，
                // 否则 getInputStream() 会抛 FileNotFoundException，把真实原因盖掉。
                log("回传-预热", "实例尚未就绪 HTTP " + code);
                return;
            }
            try (java.io.InputStream in = conn.getInputStream()) {
                if (in != null) {
                    byte[] buf = new byte[1024];
                    while (in.read(buf) > 0) {
                        // 读到就行，目的是让连接走完
                    }
                }
            }
            log("回传-预热", "服务器已就绪 HTTP " + code);
        } catch (Throwable t) {
            log("回传-预热", "预热未成功（不致命）：" + t.getClass().getSimpleName());
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public interface Callback {
        void onResult(boolean ok, String message);
    }

    // ---------- 本地持久化 ----------

    private static File logFile() {
        if (appContext == null) return null;
        try {
            File dir = new File(appContext.getFilesDir(), "diagnostics");
            if (!dir.exists()) dir.mkdirs();
            return new File(dir, "session.log");
        } catch (Throwable t) {
            return null;
        }
    }

    /** 事件落盘，防止 App 被杀后丢失 */
    private static void persist() {
        File f = logFile();
        if (f == null) return;
        try {
            // 只追加尚未落盘的新事件，避免重复写整个缓冲。
            //
            // 注意下标口径：EVENTS 是环形缓冲，超过 MAX_EVENTS 会从队首丢事件，
            // 于是 EVENTS.get(i) 对应的「绝对序号」是 i + droppedCount。
            // 以前直接拿 persistedCount（绝对序号）去当 EVENTS 的下标用，
            // 一旦开始丢事件，from 就会越过 size，落盘就静默失效了 ——
            // 表现是「跑着跑着日志就不更新了」。这里统一用绝对序号。
            List<String> fresh = new ArrayList<>();
            synchronized (LOCK) {
                int absSize = droppedCount + EVENTS.size();
                int fromAbs = Math.max(persistedCount, droppedCount);
                for (int a = fromAbs; a < absSize; a++) {
                    fresh.add(EVENTS.get(a - droppedCount));
                }
                persistedCount = absSize;
            }
            if (fresh.isEmpty()) return;
            StringBuilder sb = new StringBuilder();
            for (String e : fresh) sb.append(e).append('\n');
            byte[] chunk = sb.toString().getBytes("utf-8");

            // 文件已超上限：不再追加，直接用内存里的环形缓冲（最多 MAX_EVENTS 条）重写。
            // 这样即使将来再出现刷屏式日志，磁盘占用也有硬上限，不会拖垮下次启动。
            if (f.length() + chunk.length > MAX_SESSION_LOG_BYTES) {
                StringBuilder all = new StringBuilder();
                synchronized (LOCK) {
                    for (String e : EVENTS) all.append(e).append('\n');
                }
                try (FileOutputStream out = new FileOutputStream(f, false)) {
                    out.write(all.toString().getBytes("utf-8"));
                }
                return;
            }
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                out.write(chunk);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 读取上次会话的日志（App 重启后仍能看到之前发生了什么）。
     *
     * <p><b>这里以前有个会把日志撑爆的坑</b>：把上次的整份日志塞进「上次会话」
     * 这一行，而上次的日志里也有它自己的「上次会话」——那一行里又嵌着更早的。
     * 于是每启动一次就多套一层，日志体积一轮轮地涨，回传出去的载荷也跟着涨。
     * 解决办法：把上一份日志里「上次会话」那一行整条剔掉，递归到此为止；
     * 更早的历史本来就在磁盘上的 session-*.log 归档里，需要时可以查。
     */
    private static void loadPrevious() {
        File f = logFile();
        if (f == null || !f.exists()) return;
        try {
            // 超大文件只读尾部（正常情况远小于上限，读的是全文）。
            // 绝不能像以前那样无条件 readAll + split：几百 MB 的文件在主线程上
            // 会把冷启动拖到 10 秒甚至直接 OOM。
            final long size = f.length();
            String text = size > MAX_SESSION_LOG_BYTES
                    ? readTail(f, MAX_SESSION_LOG_BYTES)
                    : readAll(f);

            // 剔掉嵌套的「上次会话」行，掐断递归
            List<String> clean = cleanLines(text);

            // 归档旧会话，新会话从空文件开始
            File old = new File(f.getParentFile(), "session-" + sessionId + ".log");
            try (FileOutputStream out = new FileOutputStream(old)) {
                out.write(String.join("\n", clean).getBytes("utf-8"));
            }
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            persistedCount = 0;

            // 归档文件每次启动建一个，以前从不清除 —— 用得久了会堆几百个。
            // 只保留最近几个。
            pruneArchives(f.getParentFile(), 8);
            log("诊断存储", "目录占用 " + storageState());

            if (clean.isEmpty()) return;
            log("上次会话", summarize(clean));
        } catch (Throwable ignored) {
        }
    }

    /** 读整个文件为字符串。 */
    private static String readAll(File f) throws java.io.IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toString("utf-8");
        }
    }

    /**
     * 只读文件末尾最多 maxBytes 字节，并丢掉可能被截断的第一行。
     *
     * 用于超大日志的降级读取：宁可只保留最近的几百 KB 摘要，
     * 也不把几百 MB 整个读进内存。
     */
    private static String readTail(File f, long maxBytes) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            long len = raf.length();
            long start = Math.max(0, len - maxBytes);
            raf.seek(start);
            byte[] buf = new byte[(int) (len - start)];
            raf.readFully(buf);
            String s = new String(buf, "utf-8");
            if (start > 0) {
                int nl = s.indexOf('\n');
                if (nl >= 0) s = s.substring(nl + 1);
            }
            return s;
        }
    }

    /**
     * 剔除「上次会话」行与空行 —— 这是打断递归嵌套的关键一步。
     */
    private static List<String> cleanLines(String text) {
        List<String> out = new ArrayList<>();
        for (String ln : text.split("\n")) {
            if (ln.contains("[上次会话]")) continue;
            String t = ln.trim();
            if (t.isEmpty()) continue;
            out.add(t);
        }
        return out;
    }

    /** 把上一次会话的事件压成一行摘要（有行数与长度上限）。 */
    private static String summarize(List<String> lines) {
        int maxLines = 60;
        List<String> tail = lines.size() > maxLines
                ? lines.subList(lines.size() - maxLines, lines.size())
                : lines;
        String s = String.join(" ⏎ ", tail);
        if (s.length() > 4000) s = s.substring(0, 4000) + " …（过长已截断）";
        return s;
    }

    /** 只保留最近 keep 个 session-*.log 归档，其余删掉。 */
    private static void pruneArchives(File dir, int keep) {
        try {
            File[] all = dir.listFiles();
            if (all == null) return;
            List<File> archives = new ArrayList<>();
            for (File x : all) {
                if (x.isFile() && x.getName().startsWith("session-")
                        && x.getName().endsWith(".log")) {
                    archives.add(x);
                }
            }
            if (archives.size() <= keep) return;
            // 按修改时间从新到旧排
            archives.sort((a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (int i = keep; i < archives.size(); i++) {
                //noinspection ResultOfMethodCallIgnored
                archives.get(i).delete();
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 诊断目录的占用情况。
     * 出问题时一眼就能看出是不是日志把空间吃光了 —— 这正是以前那个
     * 「每次启动翻一倍」的套娃 bug 会暴露出来的地方。
     */
    public static String storageState() {
        try {
            if (appContext == null) return "（未初始化）";
            File dir = new File(appContext.getFilesDir(), "diagnostics");
            File[] all = dir.listFiles();
            if (all == null) return "（无法读取目录）";
            int n = 0;
            long total = 0;
            long max = 0;
            for (File f : all) {
                if (!f.isFile()) continue;
                long len = f.length();
                n++;
                total += len;
                if (len > max) max = len;
            }
            return String.format(Locale.CHINA, "%d 个文件，共 %.1f KB（最大 %.1f KB）",
                    n, total / 1024.0, max / 1024.0);
        } catch (Throwable t) {
            return "（读取失败）";
        }
    }

    /**
     * 清除全部本地诊断数据。
     *
     * 用途：用户撤回隐私同意时，日志里含设备信息与操作轨迹，
     * 必须一并删除，「撤回」才名副其实。
     *
     * 同时要把内存里的环形缓冲和落盘计数一起清零 —— 只删文件不清计数的话，
     * 下次 persist() 会算出「没有新事件」而不再写盘，日志就静默失效了。
     */
    public static void clearAll(Context context) {
        try {
            // 先关闸：撤回同意后不能继续采集，哪怕 App 还活着。
            initialized = false;
            synchronized (LOCK) {
                EVENTS.clear();
                CRASHES.clear();
                droppedCount = 0;
                persistedCount = 0;
            }
            File dir = new File(context.getFilesDir(), "diagnostics");
            File[] all = dir.listFiles();
            if (all != null) {
                for (File f : all) {
                    try {
                        if (f.isFile()) f.delete();
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "清除诊断数据失败", t);
        }
    }

    private static String time() {
        return new SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(new Date());
    }
}
