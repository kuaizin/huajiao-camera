package com.kuaizi.zoetrope;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 自动更新器：启动时后台检查 version.json，发现新版自动下载 APK 并拉起系统安装界面。
 * 所有异常都被吞掉只记日志，绝不影响拍照主流程。
 */
public final class Updater {

    private static final String TAG = "DongHuaJiaoUpdate";

    // 公网托管入口。该站点要求带 sharecode 参数，否则 403。
    private static final String BASE = "https://donghuajiao-updater.app.workbuddy.host/";
    private static final String SHARE = "?sharecode=OXTWAQXJ34";
    private static final String VERSION_URL = BASE + "version.json" + SHARE;
    private static final String APK_URL = BASE + "app.apk" + SHARE;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean checkedThisSession = false;

    /**
     * 是否是 Google Play 商店版。
     * 商店版不做「下载外部 APK 再拉起安装」的自更新：
     * Google Play 政策不允许应用引导用户从 Play 以外渠道安装自身更新包。
     * 商店版的更新统一交给 Play，菜单里的「检查更新」改为跳转商店页面。
     */
    private static final boolean PLAY_BUILD = BuildConfig.PLAY_BUILD;

    /**
     * 是否是应用宝（腾讯）商店版。
     *
     * 国内应用商店的审核规范同样禁止 App 引导用户从商店以外渠道下载安装
     * 自身更新包 —— 属于「绕过商店分发」，是驳回理由里排前列的一条。
     * 所以应用宝版也不自更新，「检查更新」改为打开更新站网页，
     * 由用户自己判断要不要下载。
     */
    private static final boolean MYAPP_BUILD = BuildConfig.MYAPP_BUILD;

    /** 任何商店版都不做 APK 自更新。 */
    private static final boolean STORE_BUILD = PLAY_BUILD || MYAPP_BUILD;

    private Updater() {
    }

    /** 在 Activity onCreate 里调用，延迟一点避免抢相机初始化 */
    public static void check(final Activity activity) {
        if (STORE_BUILD) return;   // 商店版不检查、不下载、不安装
        if (checkedThisSession) return;
        checkedThisSession = true;
        MAIN.postDelayed(() -> new Thread(() -> doCheck(activity, false), "updater").start(), 1500);
    }

    /** 菜单里手动点「检查更新」：忽略本次会话防抖，无更新也给出提示 */
    public static void checkManually(final Activity activity) {
        if (MYAPP_BUILD) {
            openUpdateSite(activity);
            return;
        }
        if (PLAY_BUILD) {
            openStorePage(activity);
            return;
        }
        new Thread(() -> doCheck(activity, true), "updater-manual").start();
    }

    /** 应用宝版：打开更新站网页，由用户自行决定是否下载。 */
    private static void openUpdateSite(Activity activity) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(BASE + "index.html" + SHARE));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "打开更新站失败", t);
            MAIN.post(() -> android.widget.Toast.makeText(
                    activity, "请到应用商店搜索「画胶相机」更新",
                    android.widget.Toast.LENGTH_LONG).show());
        }
    }

    /** 商店版：跳转本应用的 Play 商店页面，由商店负责分发更新 */
    private static void openStorePage(Activity activity) {
        try {
            String pkg = activity.getPackageName();
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg));
            activity.startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "跳转商店失败", t);
            try {
                String pkg = activity.getPackageName();
                Intent i = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=" + pkg));
                activity.startActivity(i);
            } catch (Throwable ignored) {
                MAIN.post(() -> android.widget.Toast.makeText(
                        activity, "请到 Google Play 商店搜索「画胶相机」更新",
                        android.widget.Toast.LENGTH_LONG).show());
            }
        }
    }

    private static void doCheck(final Activity activity, final boolean manual) {
        try {
            String json = httpGet(VERSION_URL);
            JSONObject obj = new JSONObject(json);
            int remote = obj.optInt("versionCode", 0);
            String note = obj.optString("note", "发现新版本");
            int local = localVersion(activity);
            Log.i(TAG, "local=" + local + " remote=" + remote);

            if (remote <= local) {
                if (manual) MAIN.post(() -> android.widget.Toast.makeText(
                        activity, "已是最新版本 (" + versionName(activity) + ")",
                        android.widget.Toast.LENGTH_SHORT).show());
                return;
            }

            // 下载 APK 到 cacheDir/update.apk（先下临时文件再改名，避免读到半截）
            File dir = activity.getCacheDir();
            File tmp = new File(dir, "update.apk.tmp");
            File apk = new File(dir, ApkProvider.APK_NAME);
            download(APK_URL, tmp);
            if (!tmp.renameTo(apk)) {
                // 某些系统 rename 会失败，退化为复制
                copyFile(tmp, apk);
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
            Log.i(TAG, "下载完成 " + apk.length() + " bytes");

            MAIN.post(() -> offerInstall(activity, note));
        } catch (Exception e) {
            // 更新失败完全不影响主流程
            Log.w(TAG, "检查更新失败", e);
            if (manual) MAIN.post(() -> android.widget.Toast.makeText(
                    activity, "检查更新失败，请检查网络", android.widget.Toast.LENGTH_SHORT).show());
        }
    }

    /** 从系统读当前版本名 */
    private static String versionName(Activity activity) {
        try {
            return activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "未知";
        }
    }

    /** 从系统读当前版本号，不依赖 BuildConfig */
    private static int localVersion(Activity activity) {
        try {
            return activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return Integer.MAX_VALUE; // 读不到就当最新，避免误更新
        }
    }

    private static void offerInstall(final Activity activity, String note) {
        if (activity.isFinishing()) return;

        // Android 8+ 需要「安装未知应用」权限
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(activity)
                    .setTitle("需要一次授权")
                    .setMessage("自动更新需要允许本应用安装未知来源应用。点「去设置」打开一次即可，之后都自动。")
                    .setPositiveButton("去设置", (d, w) -> {
                        try {
                            Intent s = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName()));
                            activity.startActivity(s);
                        } catch (Exception e) {
                            Log.w(TAG, "打开安装权限设置失败", e);
                        }
                    })
                    .setNegativeButton("稍后", null)
                    .show();
            return;
        }

        new AlertDialog.Builder(activity)
                .setTitle("发现新版本")
                .setMessage(note + "\n\n已下载完成，点「安装」即可更新（其余无需操作）。")
                .setPositiveButton("安装", (d, w) -> install(activity))
                .setNegativeButton("稍后", null)
                .show();
    }

    private static void install(Activity activity) {
        try {
            File apk = new File(activity.getCacheDir(), ApkProvider.APK_NAME);
            if (!apk.exists() || apk.length() < 10000) {
                Log.e(TAG, "APK 不完整，放弃安装");
                return;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(ApkProvider.apkUri(), "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                intent.putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true);
            }
            activity.startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "拉起安装失败", e);
        }
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestMethod("GET");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException2("HTTP " + code);
            }
            try (InputStream in = conn.getInputStream();
                 BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) sb.append(line);
                return sb.toString();
            }
        } finally {
            conn.disconnect();
        }
    }

    private static void download(String urlStr, File dst) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        try {
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException2("HTTP " + code);
            try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static void copyFile(File src, File dst) throws Exception {
        try (InputStream in = new java.io.FileInputStream(src); FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    /** 轻量异常，避免依赖 android 额外类 */
    private static final class IOException2 extends Exception {
        IOException2(String m) { super(m); }
    }
}
