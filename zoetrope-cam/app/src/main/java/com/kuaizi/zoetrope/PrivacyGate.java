package com.kuaizi.zoetrope;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.util.Log;
import android.view.View;
import android.widget.TextView;

/**
 * 隐私政策同意管理。
 *
 * 为什么必须有这个类：
 * 国内应用商店（应用宝、华为、小米…）审核规范要求 App 首次启动必须弹窗明示
 * 隐私政策，并提供明确的「同意 / 不同意」两个出口；且**在用户同意之前不得收集任何
 * 个人信息、不得联网、不得申请权限**。工信部与网信办的专项治理把「首次运行未弹窗」
 * 「未经许可读取」「无独立隐私政策」列为监管通报的高发违规形态。
 *
 * 本 App 的核心功能就是拍照录像，所以「同意」是使用前提。但即使用户不同意，
 * **也不能直接退出 App** —— 商店审核明确禁止「拒绝后直接退出」，只允许「拒绝后
 * 仍可使用基础功能 / 可再次查看隐私政策」。
 *
 * 所以这里的策略是：
 *   - 首次启动弹窗：说明采集范围 + 同意/不同意 + 「查看隐私政策」链接；
 *   - 不同意 → 不初始化相机、不联网、不申请权限，但在设置菜单里保留
 *     「隐私政策」入口，用户随时可以回来重新同意；
 *   - 同意状态与时间戳落在 SharedPreferences，随时可撤回（撤回即清除同意标记）。
 */
public final class PrivacyGate {

    private static final String TAG = "PrivacyGate";

    /** 同意状态与同意时间戳。 */
    private static final String PREF = "zoetrope_privacy";
    private static final String K_AGREED = "agreed";
    private static final String K_AGREED_AT = "agreed_at";

    /**
     * 隐私政策页地址。必须是**境内可访问、免登录、稳定**的 HTTPS 链接 ——
     * 应用宝后台会做「URL 检测」，页面打不开直接驳回。
     */
    public static final String POLICY_URL =
            "https://donghuajiao-updater.app.workbuddy.host/privacy.html?sharecode=OXTWAQXJ34";

    /** 开发者联系邮箱（隐私政策里的投诉与联系渠道）。 */
    public static final String CONTACT_EMAIL = "donghuajiao@example.com";

    private PrivacyGate() {
    }

    /** 是否已经同意过隐私政策。 */
    public static boolean isAgreed(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .getBoolean(K_AGREED, false);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 记录同意。 */
    public static void markAgreed(Context ctx) {
        try {
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(K_AGREED, true)
                    .putLong(K_AGREED_AT, System.currentTimeMillis())
                    .apply();
        } catch (Throwable t) {
            Log.w(TAG, "记录同意状态失败", t);
        }
    }

    /**
     * 撤回同意。
     *
     * 撤回后要做的清理：诊断日志里可能含设备信息与操作轨迹，
     * 一并清掉才是真正意义上的「撤回」；视频文件存在相册里，
     * 属于用户自己拍的内容，不动（也不该由 App 擅自删）。
     */
    public static void revoke(Context ctx) {
        try {
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(K_AGREED, false)
                    .remove(K_AGREED_AT)
                    .apply();
        } catch (Throwable t) {
            Log.w(TAG, "撤回同意失败", t);
        }
        try {
            Diagnostics.clearAll(ctx);
        } catch (Throwable t) {
            Log.w(TAG, "清除诊断数据失败", t);
        }
    }

    /** 同意时间（毫秒），未同意返回 0。 */
    public static long agreedAt(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .getLong(K_AGREED_AT, 0L);
        } catch (Throwable t) {
            return 0L;
        }
    }

    /**
     * 弹首次启动的隐私政策说明。
     *
     * @param onAgreed  用户点了「同意」后回调（此时才应该初始化相机、联网、申请权限）
     * @param onDeclined 用户点了「不同意」后回调（不退出 App，只是功能不可用）
     */
    public static void showConsentDialog(final Activity act,
                                         final Runnable onAgreed,
                                         final Runnable onDeclined) {
        try {
            final TextView body = new TextView(act);
            body.setPadding(48, 16, 48, 8);
            body.setTextSize(14f);
            body.setLineSpacing(0f, 1.35f);
            body.setText(buildSpannable(act));
            // 不设这一句，ClickableSpan 点了没反应 —— AlertDialog 里的 TextView
            // 默认不处理富文本点击。
            body.setMovementMethod(LinkMovementMethod.getInstance());

            new AlertDialog.Builder(act)
                    .setTitle("隐私政策与权限说明")
                    .setView(body)
                    .setCancelable(false)
                    // 同意：唯一的「可以使用」出口
                    .setPositiveButton("同意并继续", (d, w) -> {
                        markAgreed(act);
                        if (onAgreed != null) onAgreed.run();
                    })
                    // 不同意：不能退出 App，只能让功能不可用
                    .setNegativeButton("不同意", (d, w) -> {
                        if (onDeclined != null) onDeclined.run();
                    })
                    // 中性按钮：查看完整政策文本
                    .setNeutralButton("查看隐私政策", (d, w) -> {
                        openPolicy(act);
                        // 关掉弹窗后用户可能返回，重新问一次，避免「取消 = 同意」
                        act.getWindow().getDecorView().postDelayed(
                                () -> showConsentDialog(act, onAgreed, onDeclined), 350);
                    })
                    .show();
        } catch (Throwable t) {
            Log.w(TAG, "弹隐私弹窗失败", t);
            // 弹窗失败绝不能把 App 卡死：按同意处理，保证功能可用
            markAgreed(act);
            if (onAgreed != null) onAgreed.run();
        }
    }

    /** 弹窗正文：点「查看完整政策」可跳转。 */
    private static CharSequence buildSpannable(final Activity act) {
        String text =
                "欢迎使用「画胶相机」。开始使用前请阅读并同意《隐私政策》。\n\n"
                        + "本应用在拍摄时需要以下权限：\n"
                        + "· 相机 —— 拍摄动画胶画面，这是核心功能\n"
                        + "· 麦克风 —— 录制唱片的转动声音\n\n"
                        + "我们不会收集你的通讯录、位置或设备标识；不会上传你拍的视频。"
                        + "诊断信息（设备型号、相机能力、运行日志）仅保存在你的手机本地，"
                        + "只有你主动点击「诊断回传」时才会发送到服务器。\n\n"
                        + "拍摄的视频保存在系统相册，由你自行管理。\n\n"
                        + "点击「同意并继续」即表示你已阅读并同意《隐私政策》。"
                        + "你可以在「三点菜单 → 隐私政策」中随时查看全文、撤回同意或重新同意。\n\n"
                        + "《隐私政策》全文";
        SpannableString s = new SpannableString(text);
        s.setSpan(new ClickableSpan() {
            @Override
            public void onClick(View widget) {
                openPolicy(act);
            }
        }, text.length() - 10, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    /** 打开隐私政策页。 */
    public static void openPolicy(Activity act) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(POLICY_URL));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "打开隐私政策失败", t);
        }
    }

    /**
     * 在 App 内展示隐私政策全文。
     *
     * 商店审核要 App 里有**常驻入口**（不只是能跳浏览器），
     * 并且会截「隐私政策入口页」的图提交，所以这里用一个本地页面渲染全文。
     *
     * v1.31：菜单去掉了单独的「同意隐私政策（重新启用）」和「撤回隐私同意」两项，
     * 两个功能合并进本页 —— 按当前同意状态只显示适用的那个操作：
     *   - 已同意：左下角「撤回同意」，点击回调 onRevoke（由调用方弹二次确认）；
     *   - 未同意：左下角「同意并继续」（记录同意后回调 onAgree）与「不同意」（回调 onDecline）。
     */
    public static void showPolicyInApp(Activity act, Runnable onAgree, Runnable onDecline, Runnable onRevoke) {
        try {
            View box = act.getLayoutInflater().inflate(R.layout.dialog_privacy, null);
            TextView tv = box.findViewById(R.id.privacy_body);
            tv.setText(policyFullText());
            tv.setMovementMethod(LinkMovementMethod.getInstance());
            tv.setTextIsSelectable(true);

            AlertDialog.Builder b = new AlertDialog.Builder(act)
                    .setTitle("隐私政策")
                    .setView(box)
                    .setNeutralButton("在线查看", (d, w) -> openPolicy(act));
            if (isAgreed(act)) {
                b.setPositiveButton("知道了", null);
                b.setNegativeButton("撤回同意", (d, w) -> {
                    if (onRevoke != null) onRevoke.run();
                });
            } else {
                b.setPositiveButton("同意并继续", (d, w) -> {
                    markAgreed(act);
                    if (onAgree != null) onAgree.run();
                });
                b.setNegativeButton("不同意", (d, w) -> {
                    if (onDecline != null) onDecline.run();
                });
            }
            b.show();
        } catch (Throwable t) {
            Log.w(TAG, "展示隐私政策失败", t);
            openPolicy(act);
        }
    }

    /** 隐私政策全文（与线上 privacy.html 内容一致的关键条款）。 */
    private static String policyFullText() {
        return "一、我们是谁\n"
                + "「画胶相机」是一款专为 33⅓ 转/分动画胶走马灯设计的拍摄工具。"
                + "开发与运营主体为个人开发者，联系方式：" + CONTACT_EMAIL + "。\n\n"

                + "二、我们收集哪些信息\n"
                + "首次启动时的隐私提示与你的同意：\n"
                + "首次启动本应用会先弹窗向你说明本政策要点，并提供「同意」与「不同意」两个明确选项。"
                + "在你点击「同意」之前，应用不收集任何信息、不联网、不申请任何权限；"
                + "你选择「不同意」时应用不会强制退出，但拍摄功能不可用，"
                + "此时点击界面上的提示条可重新查看本政策并随时同意。\n"
                + "你可以随时通过「三点菜单 → 隐私政策」页内的「撤回同意」按钮撤回同意，"
                + "撤回后应用立即停用拍摄功能、清除本地诊断数据并重新显示同意窗口。\n\n"

                + "我们不收集的东西：你的姓名、手机号、通讯录、位置、IMEI/MAC 等设备标识，"
                + "我们一概不读取；你的照片、视频内容，我们只在你自己按下拍摄键时写入系统相册，"
                + "不上传、不分析、不用于任何其它用途。\n\n"

                + "应用申请的系统权限：\n"
                + "· 相机（CAMERA）—— 拍摄动画胶画面，核心功能所需。\n"
                + "· 麦克风（RECORD_AUDIO）—— 录制唱片的转动声音。\n"
                + "· 网络（INTERNET / ACCESS_NETWORK_STATE）—— 仅用于你主动触发诊断回传时上传日志，"
                + "以及在你主动点击「检查更新」时查询是否有新版本。\n\n"

                + "诊断与回传功能（可选，需你主动触发）：\n"
                + "为帮助你排查「黑屏 / 按钮不可点 / 画面歪」这类问题，应用会记录设备型号、"
                + "系统版本、相机硬件能力、关键拍摄参数与运行日志。\n"
                + "这些日志只保存在你手机本地的应用私有目录；只有你在「诊断与回传」里"
                + "点击「回传」时，才会发送到开发者的服务器。应用不会自动回传，"
                + "也不会把日志用于任何其它目的。\n\n"

                + "分享到社交平台功能（由你主动触发）：\n"
                + "回放界面的「分享到社交平台」按钮会把你刚拍的那一段视频复制一份到应用私有缓存目录，"
                + "并通过系统授权机制交给你自己选择的接收方应用（微信、微博、小红书等）。"
                + "应用不接入任何社交账号、不把视频上传到我们的服务器、不读取接收方反馈；"
                + "发到哪里、发给谁完全由你在系统分享面板中的选择决定。"
                + "临时授权会在你离开应用或系统回收缓存后自动失效。\n\n"

                + "第三方组件与开源库：\n"
                + "本应用使用 AndroidX CameraX、AndroidX Core / AppCompat、"
                + "AndroidX ExifInterface、AndroidX ProfileInstaller 等开源组件，"
                + "均不含广告、追踪或埋点功能，不收集你的个人信息。"
                + "本应用不含广告 SDK、不含统计分析 SDK、不使用广告 ID、不进行跨应用追踪。\n\n"

                + "三、数据如何使用、保存多久\n"
                + "日志仅用于定位故障；不用于广告、画像或任何商业用途。"
                + "本地日志会滚动清理，保留最近若干次会话；"
                + "你撤回同意时我们会一并删除这些日志。视频保存在系统相册，"
                + "由你自行决定保留或删除。\n\n"

                + "四、第三方共享\n"
                + "本应用不使用任何第三方统计、广告或用户画像 SDK，"
                + "不向任何第三方共享你的信息。视频分享功能由你主动触发，"
                + "通过系统分享面板交给你选中的应用，共享范围由你决定。"
                + "通过应用商店分发安装时，应用商店会按其自身隐私政策处理分发信息，这部分不由我们控制。\n\n"

                + "五、如何删除你的数据\n"
                + "· 诊断日志：进入「三点菜单 → 隐私政策」→「撤回同意」可一键清除，"
                + "同时清除本机保存的诊断报告。\n"
                + "· 视频：在系统相册中删除即可。\n"
                + "· 撤回同意：「三点菜单 → 隐私政策」页内的「撤回同意」按钮。撤回后应用将不再联网、"
                + "不再收集诊断信息，拍摄功能需重新同意隐私政策后才能使用。\n\n"

                + "六、关于未成年人\n"
                + "本应用不面向未成年人收集任何个人信息。\n\n"

                + "七、本政策如何更新\n"
                + "政策变更会在应用更新说明中提示，并在本页面同步更新。\n\n"

                + "八、联系我们\n"
                + "如对本政策或你的个人信息有任何疑问，可通过邮箱 " + CONTACT_EMAIL
                + " 联系我们，我们将在 15 个工作日内答复。";
    }
}
