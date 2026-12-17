package com.kuaizi.zoetrope;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.RectF;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.media.MediaMetadataRetriever;
import android.media.MediaRecorder;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Range;
import android.util.Size;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;
import android.widget.EditText;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.activity.ComponentActivity;
import androidx.camera.camera2.interop.Camera2CameraControl;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.CaptureRequestOptions;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraControl;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.SessionConfig;
import androidx.camera.core.resolutionselector.AspectRatioStrategy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.video.FallbackStrategy;
import androidx.camera.video.HighSpeedVideoSessionConfig;
import androidx.camera.video.MediaStoreOutputOptions;
import androidx.camera.video.PendingRecording;
import androidx.camera.video.Quality;
import androidx.camera.video.QualitySelector;
import androidx.camera.video.Recorder;
import androidx.camera.video.Recording;
import androidx.camera.video.VideoCapture;
import androidx.camera.video.VideoCapabilities;
import androidx.camera.video.VideoRecordEvent;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 画胶相机 v1.24
 *
 * v1.24 变更（修「拍完回看动画不清晰」的根因）：
 *  1) **新增 60fps 连续动画档（默认）**。原来的 30fps 与 33⅓ 转/分的唱片
 *     刚好咬合：54 格/圈 ÷ 30fps = 每帧推进一格。这对纯黑胶是好事
 *     （每帧跳一格，走马灯效果成立），但画面里只要有**沿圆周 54 等分重复**
 *     的纹样（彩色贴纸、图案盘、密集沟槽），每帧都会转回原位 ——
 *     看起来纹丝不动，这就是频闪混叠。
 *     实测（用户提供的样片）：相邻两帧最佳对齐角仅 **0.10°**、NCC 0.97，
 *     而唱片实际转了 **6.67°** —— 纹样确实锁死了。
 *     60fps 每帧转 3.33°（半格），纹样不再锁相，连续动画才看得见。
 *  2) **30fps 档保留**，面板上一键切换。想要传统走马灯质感的用户仍可用。
 *  3) **帧率真正下发到编码器**：通过 Camera2Interop 把
 *     CONTROL_AE_TARGET_FPS_RANGE 写进 Preview 与 Recorder 的构建器。
 *     只改相机侧的 capture request 没用 —— 编码器仍按 30fps 出片。
 *  4) **60fps 不支持时自动降级**：绑定失败就退回 30fps 并重建管线，
 *     可选档位永远不能让 App 打不开。
 *  5) DiscMath 里把「转一圈 1.8 秒」从 `60 × 帧率 ÷ 54` 改成物理常量
 *     `60 ÷ 33⅓` —— 那是盘本身的属性，不该跟着相机帧率漂。
 *
 * v1.23 变更（取景框对位辅助）：
 *  1) **半圆模式加两条同心参考弧**：画的是与整圆模式完全一致的两个实体地标
 *     （外格带 / 内格带的分界线、内格带的内边界）—— 整圆与半圆来回切换时，
 *     参照物不跳，用户的肌肉记忆能直接迁移。
 *  2) **四分之一圆模式加两条同心参考弧**：这个取景比例下画面里只剩外格带，
 *     上面两个地标全部落在画面之外（16:9 取景画面能看到的半径只有盘半径的
 *     0.76~1.03 倍），照抄过来一条也看不见 —— 改成在盘边内侧画参考弧
 *     （0.95 紧贴盘边、0.85 更靠里），与盘边弧同心同弧度，
 *     照着弧的弯曲程度就能判出还差多少。
 *  3) 参考弧线型单独调过（比整圆模式的中间圈略亮），
 *     在明亮的取景画面上不会淡到看不见。
 *  4) 菜单「取景框说明」新增一节【三种模式都有同心弧可对位】。
 *
 * v1.22 变更（应用宝 / 国内商店上架前的隐私合规补全）：
 *  1) **应用内隐私政策全文补齐四段**：首次启动同意机制、撤回同意的路径、
 *     分享功能的数据流向、第三方组件与开源库清单。
 *     应用内展示的版本必须与线上隐私政策一致 —— 审核会逐条对照，
 *     两边说法不一致直接驳回。
 *  2) 线上新增独立的「权限使用说明」页（permissions.html），
 *     逐项说明相机 / 麦克风 / 网络的用途、为什么必要、拒绝会怎样、
 *     以及我们不申请哪些敏感权限。
 *  3) 线上隐私政策同步更新，补齐应用宝审核必查的章节。
 *
 * v1.21 变更（为上架国内应用商店做合规改造）：
 *  1) **新增首次启动的隐私政策弹窗**。以前 App 一打开就直接要权限、连网、记日志，
 *     在国内商店审核里这属于「未经许可收集个人信息 / 首次运行未弹隐私政策」，
 *     是被驳回率最高的形态。现在首次启动先弹窗明示采集范围，
 *     给出明确的「同意 / 不同意」和「查看隐私政策」。
 *  2) **同意之前零收集**：隐私同意前不初始化诊断（不读设备信息）、
 *     不联网检查更新、不申请相机与麦克风权限。
 *  3) **用户点「不同意」不退出 App**。商店规范禁止「拒绝后直接退出」，
 *     正确做法是功能停用 + 保留重新同意的入口 ——
 *     界面上留了提示条，点一下就能重新同意。
 *  4) **菜单新增三个常驻入口**：「隐私政策」（App 内渲染全文，不只跳浏览器）、
 *     「权限使用说明」（用业务语言说明相机/麦克风/网络的用途）、
 *     「撤回隐私同意」（清除同意标记并一并删除本机诊断日志）。
 *  5) 新增 `myapp` 打包变体：移除 REQUEST_INSTALL_PACKAGES 与 ApkProvider，
 *     商店版不自更新、只跳转更新站网页 —— 国内商店禁止 App 引导用户
 *     从商店外下载安装自身更新包。签名用独立的正式密钥。
 *
 * v1.20 变更（用户需求「拍完直接进回放，并能一键发布到社交媒体」）：
 *  1) **拍完自动弹回放界面**。以前拍完只在底部多一个缩略图，还要再点一下才看得到。
 *     现在录制结束直接进回放层，「看刚拍的」和「发出去」在同一个界面里一次做完。
 *  2) **回放界面新增「分享到社交平台」按钮**：一点就调起系统分享面板，
 *     把这一段视频交给本机已装的微信/微博/小红书等应用去发，
 *     不用先存相册再切出去翻。
 *  3) **分享靠 FileProvider 授权**，不裸交 file://：
 *     Android 7 以后外部应用收到 file:// 会直接打不开；
 *     这里把视频复制一份到 cacheDir/share，用 content:// URI + 临时读授权交出去，
 *     对方一定能读到内容。副本固定一个文件名（每次覆盖），不会越攒越多。
 *  4) **拍完就在后台预热副本**，用户按分享时通常已经备好，点一下立即弹面板。
 *  5) **分享面板弹出时视频自动暂停**，关掉面板回来接着播 ——
 *     不然唱片声会在分享界面旁边一直响。
 *  6) 顺手修掉一个老 bug：播完关掉回放，底部缩略图条再也不出现
 *     （播放时藏了、关闭时忘了还回来）。
 *
 * v1.15 变更（用户反馈「半圆要全屏显示」「框线用来快速调整手机与唱片的距离」）：
 *  1) **框线重做成取景尺**：三种框线不再是缩在中间的同心圆装饰，而是
 *     对应三种**视野宽度**（唱片全宽 / 一半 / 四分之一），也就是远中近三档距离。
 *  2) **半圆与四分之一圆按实物取景重画**：框线画的是**唱片边缘弧在画面里的
 *     真实投影**，不是装饰形状。半圆＝盘心压在画面左边缘、弧线从左上角弯到
 *     右边缘中点（画面里正好是唱片的右半张）；四分之一圆＝盘心在画面左下角外侧、
 *     弧线斜切过右上角（画面里几乎全是唱片外圈）；整圆＝盘心在正中、整张盘贴边，
 *     并保留 54 格位刻度与内外环带同心圈。
 *     （两种几何都是把实物走马灯盘照片里的印刷圆弧抠出来拟合弧心后定出来的。）
 *  3) **算得出焦段与距离**：从 Camera2 读传感器物理尺寸与实际焦距，换算出
 *     35mm 等效焦距，再按「视野宽 = 36 × 距离 ÷ 焦段」反推
 *     ① 要这个视野需要多长的焦段、② 保持当前焦段手机该放多远。
 *     切模式时自动设定变焦；设备变焦不够就由面板直接给出该放多远。
 *  4) 设置里新增**唱片直径**与**拍摄距离**两项输入（10 英寸盘 = 254 mm），
 *     取景框的一切读数都基于这两项。
 *  5) 盘速结论不变：54 格/圈、30fps、33.33 转/分，每帧正好推进一格。
 *
 * v1.14 变更（新增「唱片框线」）：
 *  1) 取景画面上叠加**唱片框线**：同心圆组标出唱片的内圈（画面环内径）与
 *     外圈（画面环外径），外圈上再刻 54 个格位（每格 6.667°），主体该摆在
 *     哪个半径上一眼就清楚。
 *  2) 三种框线：**整圆 / 半圆 / 四分之一圆**，对应主体的一次动作循环在唱片上
 *     占满一圈、半圈、四分之一圈。
 *  3) 右侧有**开关**控制框线显隐，关掉时只留开关本身，取景画面保持干净；
 *     旁边实时显示按考证结论算出来的推荐盘速、每帧推进格数、内外圈回放格率
 *     与频闪判定（流畅 / 临界 / 会频闪）。
 *  4) 菜单新增「唱片框线说明」，写清了考证过程与全部公式。
 *  5) 顺手修掉一个**会砸掉直连渠道升级**的构建配置问题：AGP 的属性合并优先级是
 *     「buildType 显式值 > productFlavor 显式值」，buildTypes.release 里写死的
 *     signingConfig 会让 direct 变体也被签成上传密钥，与线上 v1.0~v1.13 的调试
 *     签名不一致 → 已安装用户直接装不上。现已把签名交给各 flavor 决定。
 *
 * v1.13 变更（用户实测 v1.12：能装能跑，但「画面还是太暗」）：
 *  1) **修掉「画面暗」的真正根因**。v1.9 的自动测光把目标亮度定成了 YUV 的 70，
 *     而 YUV 走的是 limited range（黑=16、白=235），70 换算过来只有约 25% 灰 ——
 *     于是测光闭环会「成功地」把画面稳定在偏暗的位置。这就是为什么调 ISO、
 *     调快门都没用：目标本身就不亮。现在目标改成 125（标准中灰）。
 *  2) 曝光改用**曝光总量闭环**（快门 × ISO），而不是只调 ISO。
 *     旧版一旦 ISO 顶到传感器上限就彻底没牌了；新版按「先加 ISO、到顶再加快门」
 *     的顺序分配，尽量保住锐利度。
 *  3) 每次改完曝光参数，等画面真正生效（600ms）才测下一轮。
 *     旧版改完立刻测，测到的是还没生效的旧画面，收敛方向经常是错的。
 *  4) 取景顶部新增**曝光实时读数**：亮度 / ISO / 快门，一眼看出画面暗不暗，
 *     不用再靠描述来回反馈。
 *  5) **回读相机实际生效的曝光参数**（CaptureResult）。我们下发的是请求值，
 *     HAL 可能改写它；只有实际值才能证明参数有没有落地。回读结果写进诊断报告。
 *  6) 亮度档位改为按**曝光总量倍数**（0.5×~3×），改快门后亮度保持一致。
 *  7) 三路流绑定失败时不再关掉测光（那会导致画面永久偏暗且无人察觉），
 *     改为直接用「最高 ISO + 8ms」的亮度过曝默认值。
 *  8) 升级 CameraX 到 1.6.2（底层换成 CameraPipe，与 Pixel 相机同源的现代相机栈），
 *     compileSdk / targetSdk 升到 36。
 *
 * v1.12 变更：
 *  1) 修计时器与顶部提示重叠（改为锚在提示正下方）。
 *  2) 修诊断回传 payload 被截断的严重 bug（相机能力/时间线/崩溃堆栈此前全丢）。
 *  3) 回传前先预热服务器，解决「第一次失败第二次成功」。
 */
public class MainActivity extends ComponentActivity implements View.OnClickListener {

    private static final int REQ_PERM = 1001;

    // 决定动画效果的核心参数
    /**
     * 锁相档帧率：30。
     *
     * 54 格/圈、33⅓ 转/分 → 每格正好 33.3ms。30fps 每帧 33.3ms，
     * 于是每帧恰好推进一格 —— 这正是传统走马灯要的「一格一格跳」。
     */
    private static final int FPS_LOCKED = 30;
    /**
     * 连续档帧率：60。
     *
     * 30fps 锁相有一个致命副作用：**画面上任何沿圆周 54 等分（或其约数倍）
     * 重复的纹样，每帧都转回原位，看起来纹丝不动** —— 这就是频闪混叠。
     * 实测（v1.24 诊断）：相邻两帧的最佳对齐角只有 0.10°，NCC 0.97，
     * 而唱片实际转了 6.67°。
     *
     * 60fps 下每帧转 3.33°（半格），纹样每帧错开半格，不再锁相，
     * 连续动画才看得见。
     */
    private static final int FPS_SMOOTH = 60;

    /**
     * 60fps 档的编码码率（bps）。
     *
     * <p>不是随便挑的：CameraX 按「帧率 × 分辨率」自动放大码率，
     * 1080p60 会落到 ~31Mbps，而 31Mbps 编码 1080p60 的负载足以把
     * Pixel 7 推进 Thermal Status 4（CRITICAL），相机的
     * {@code VideoFpsThrottle} 随即把帧率砍到 ~43fps。
     *
     * <p>实测（v1.24，Pixel 7，同一台设备、同一次会话）：
     * <pre>
     *   31Mbps → 相机侧 37.6fps，成片 39.6fps，帧间隔 std 20.96ms
     *   16Mbps → 相机侧 59.3fps，成片 59.1fps，帧间隔 std  2.52ms
     * </pre>
     * 16Mbps 对 1080p60 约合 2.1 bit/像素/帧，视觉上仍属高质量档，
     * 而且文件体积减半，转发时被二次压缩的概率与损失都更小。
     */
    private static final int FPS_SMOOTH_BITRATE = 16_000_000;

    /** 短快门时长。54 格/圈、33⅓ 转/分 → 每格约 33ms，快门远小于它就不会明显拖影。 */
    private static final long TARGET_EXPOSURE_NS = 4_000_000L; // 4ms

    /**
     * 曝光总量的目标档位（单位：ns × ISO，即「曝光量」）。
     *
     * 参照系：手机自动曝光在室内典型给 1/30s × ISO400 = 33,000,000ns × 400 ≈ 1.3e10。
     * 这里取 2.5e10 —— 约为自动曝光的 2 倍，保证画面明显偏亮而不是偏暗。
     *
     * 之所以用「曝光总量」而不是单独调 ISO：短快门（2~4ms）配高 ISO，与长快门（8ms）
     * 配低 ISO，亮度可以一样，但噪点与拖影的取舍完全不同。总量对齐后，
     * 按「先加 ISO、再加快门」的顺序分配，尽量保住锐利度。
     */
    private static final double TARGET_EV_PRODUCT = 2.5e10;

    /** 曝光总量的允许偏差：超出这个范围就继续调整。 */
    private static final double EV_TOLERANCE = 0.28;   // ±28%

    /** 快门可选档位（ns）。越短越锐利、越暗；越长越亮、越拖影。 */
    private static final long[] EXPOSURE_CHOICES_NS = {
            2_000_000L, 4_000_000L, 6_000_000L, 8_000_000L
    };

    /**
     * 目标亮度（YUV 的 Y 分量）。
     *
     * 关键：YUV 走的是 limited range，黑 = 16、白 = 235，不是 0~255。
     * 之前 v1.9 定的是 70 —— 换算过来只有 (70-16)/219 ≈ 25% 灰，
     * 于是测光闭环会「成功」地把画面稳定在偏暗的位置，这正是调 ISO、调快门
     * 都没用的原因（测光目标本身就不亮）。现在取 125 ≈ 标准中灰，
     * 画面亮度与手机自动曝光相当。
     */
    private static final int TARGET_LUMA = 125;

    /** 自动模式下快门允许的最大值（ns）。超过这个值转动画面会明显拖影。 */
    private static final long MAX_AUTO_SHUTTER_NS = 16_000_000L;

    private static final String PREF = "zoetrope";
    private static final String K_FIT = "fit_mode";
    private static final String K_SHUTTER = "shutter_ns";
    private static final String K_AUTO_ISO = "auto_iso";
    /** 唱片框线开关（是否在取景上叠加取景框）。 */
    private static final String K_GUIDE_ON = "guide_on";
    /** 唱片框线模式（0=整圆 1=半圆 2=四分之一圆）。 */
    private static final String K_GUIDE_MODE = "guide_mode";
    /** 实物唱片直径（毫米），默认 10 英寸 = 254。 */
    private static final String K_DISC_MM = "disc_mm";
    /** 目标帧率（30=锁相走马灯档 / 60=连续动画档）。 */
    private static final String K_FPS = "target_fps";
    /** 当前大致拍摄距离（毫米），默认 400。 */
    private static final String K_DIST_MM = "dist_mm";
    /** 开发者服务器地址（v1.26）。 */
    private static final String K_DEV_BASE = "dev_base";
    /** 基准唱片直径（毫米）：10 英寸。 */
    private static final double DEFAULT_DISC_MM = 254.0;
    /** 基准拍摄距离（毫米）：40 厘米。 */
    private static final double DEFAULT_DIST_MM = 400.0;

    private RelativeLayout root;
    private PreviewView preview;
    private Button btn;
    private TextView hint;
    private ImageButton menuBtn;
    private TextView timer;
    private TextView expoInfo;

    // 唱片框线
    private DiscGuideView guideOverlay;
    private LinearLayout guidePanel;
    private LinearLayout guideDetail;
    private Switch guideSwitch;
    private LinearLayout guideBody;
    private TextView guideInfo;
    private ImageButton guideModeFull;
    private ImageButton guideModeHalf;
    private ImageButton guideModeQuarter;
    /** 帧率档切换按钮。 */
    private Button fpsBtn;

    // ===== v2.0 首页 / 我的 / 底部三键 =====
    private static final String K_NICK = "nickname";
    private static final int TAB_HOME = 0;
    private static final int TAB_CAMERA = 1;
    private static final int TAB_MINE = 2;
    private int currentTab = TAB_HOME;

    private RelativeLayout screenCamera;
    private ScrollView screenHome;
    private ScrollView screenMine;
    private LinearLayout navBar;
    private LinearLayout navHome;
    /** v2.2 起 nav_capture 由 LinearLayout 改为 FrameLayout（内置 idle 外观 + 快门 btn 二选一）。 */
    private FrameLayout navCapture;
    /** 导航栏中间格的「拍摄」常态外观（相机图标+文字）；拍摄页时让位给快门按钮 btn。 */
    private LinearLayout navCaptureIdle;
    private LinearLayout navMine;
    private ImageView navHomeIcon;
    private ImageView navCaptureIcon;
    private ImageView navMineIcon;
    private TextView navHomeLabel;
    private TextView navCaptureLabel;
    private TextView navMineLabel;
    private LinearLayout detailOverlay;
    private ScrollView detailScroll;
    private ImageView detailCover;
    private TextView detailTitle;
    private TextView detailSub;
    private TextView detailMeta;
    private TextView detailDesc;
    private TextView detailHighlight;
    private TextView detailTip;
    private GridLayout homeGrid;
    private GridLayout mineGrid;
    private LinearLayout mineProfileCard;
    private TextView mineName;
    private TextView mineDevice;
    private TextView mineCount;
    private TextView mineDuration;
    private TextView mineEmpty;

    // ===== v2.3 「我的」视频多选 / 删除 =====
    /** 是否处于多选模式（点「选择」或长按缩略图进入）。 */
    private boolean mineSelecting = false;
    /** 已选视频的 uri 字符串集合。 */
    private final java.util.LinkedHashSet<String> mineSelected = new java.util.LinkedHashSet<>();
    /** 最近一次渲染到「我的」网格的数据（切换选择状态时不用重新查相册）。 */
    private java.util.List<Uri> mineUris = new java.util.ArrayList<>();
    private java.util.List<Long> mineDurs = new java.util.ArrayList<>();
    private java.util.List<Bitmap> mineThumbs = new java.util.ArrayList<>();
    private long mineTotalMs = 0L;
    private LinearLayout mineSelBar;
    private TextView mineSelCount;
    private TextView mineSelectBtn;
    private Button mineSelAll;
    private Button mineSelDelete;
    private Button mineSelCancel;
    private static final int REQ_DELETE_MEDIA = 1002;
    /** Android 10 逐个删时用的待处理队列。 */
    private java.util.List<Uri> pendingDeleteUris;
    private int pendingDeleteIndex = 0;
    private boolean pendingDeleteAny = false;

    /** 当前目标帧率。默认 60（连续动画），用户可切回 30（锁相走马灯）。 */
    private int targetFps = FPS_SMOOTH;

    /**
     * 本机相机真正支持的帧率区间集合（来自 CameraCharacteristics 的
     * {@code CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES}）。null = 还没探测到。
     *
     * <p><b>v1.25 的教训</b>：不能假设设备支持 60fps。小米 2308CPXD0C 的
     * 可用区间最高只有 {@code [30,30]}，我们硬下发 {@code [60,60]} 之后：
     * <ul>
     *   <li>相机直接不产帧 → 主界面预览黑屏</li>
     *   <li>录制时编码器一个有效帧都收不到 →
     *       {@code VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA(8)}，
     *       产出 0 字节、时长 00:00</li>
     * </ul>
     * 所以帧率必须先跟设备能力对账，再下发。
     */
    private Set<Range<Integer>> deviceFpsRanges = null;
    /** 本机相机支持的最高帧率；0 = 未知（不做限制）。 */
    private int deviceMaxFps = 0;
    /** 本次是否因为设备能力不足而把帧率档位降了下来（用于提示用户）。 */
    private boolean fpsDowngraded = false;
    /** 本次会话是否已经用过「无画面自愈」重建（防止反复重建刷屏）。 */
    private boolean selfHealUsed = false;
    private DiscMath.Mode guideMode = DiscMath.Mode.FULL;
    /** 实物唱片直径（毫米）。 */
    private double discMm = DEFAULT_DISC_MM;
    /** 当前大致拍摄距离（毫米）。 */
    private double distMm = DEFAULT_DIST_MM;
    /** 相机 1× 时的 35mm 等效焦距（毫米），从 Camera2 特性读；读不到则按 25 估。 */
    private double focal35 = 25.0;
    /**
     * 传感器物理尺寸的长宽比（竖屏下 横向/纵向），从 Camera2 读；读不到按 4:3 估。
     *
     * <p>竖着拍时，传感器的长边（36mm 等效）变成了竖直方向，
     * 横向只能看到短边那一窄条 —— 这一项决定「裁切系数」。
     */
    private double sensorAspect = 0.75;
    /** 取景流画面的长宽比（竖屏），运行时从 CameraX 读；读不到按 16:9 估。 */
    private double previewAspect = 9.0 / 16.0;
    /** 录像流画面的长宽比（竖屏），运行时从 CameraX 读；读不到按 16:9 估。 */
    private double videoAspect = 9.0 / 16.0;
    /** 取景画面在视图里的真实区域（fitCenter 之后，框线必须画在这里面）。 */
    private final RectF guideContent = new RectF();
    /** 上次记录过的框线几何，避免重复写日志。 */
    private String lastGuideGeom = "";
    /** 当前实际变焦倍率。 */
    private double currentZoom = 1.0;
    /** 设备支持的最大变焦倍率（从 ZoomState 读，读不到按 1 估）。 */
    private double maxZoom = 1.0;
    /** 是否已经拿到过 ZoomState（拿到后才好应用变焦）。 */
    private boolean zoomPrimed = false;

    // 回看
    private HorizontalScrollView replayBar;
    private LinearLayout replayList;
    private LinearLayout replayOverlay;
    private VideoView replayVideo;
    private TextView replayTitle;
    private Button replayShare;

    // ---------- 分享 ----------
    /** 分享副本在 cacheDir 下的文件名前缀。实际文件名会带上源的指纹。 */
    private static final String SHARE_FILE_PREFIX = "zoetrope_share_";
    /** 分享目录最多留几个副本，多了从最旧的开始删。 */
    private static final int SHARE_CACHE_KEEP = 3;
    /** 回放层正在播的那一段（原始 MediaStore URI）。 */
    private Uri currentReplayUri = null;
    /** 已备好的分享副本（FileProvider 的 content:// URI）。 */
    private Uri shareReadyUri = null;
    /** 副本对应的原始视频 URI —— 用来判断副本是不是已经过期。 */
    private Uri shareReadySource = null;
    /** 副本在磁盘上的实际文件。 */
    private File shareReadyFile = null;
    /** 正在（或已经排进队列）拷贝副本的那一段。 */
    private Uri sharePendingSource = null;
    /** 系统分享面板已弹出（用来在回到 App 时接上播放）。 */
    private boolean shareSheetOpen = false;
    /** 等副本备好的人。 */
    private final java.util.List<PendingShare> shareWaiters = new java.util.ArrayList<>();

    /** 副本备好的回调。ready 为 null 表示这一份没备成。 */
    private interface ShareCallback {
        void onShareReady(Uri source, Uri ready);
    }

    /** 一个等待中的分享请求：它要哪一段，以及备好了要通知谁。 */
    private static final class PendingShare {
        final Uri source;
        final ShareCallback callback;

        PendingShare(Uri source, ShareCallback callback) {
            this.source = source;
            this.callback = callback;
        }
    }

    private ProcessCameraProvider provider;
    private VideoCapture<Recorder> videoCapture;
    private Camera camera;
    private Recording activeRecording;
    private ExecutorService analysisExecutor;
    private ExecutorService ioExecutor;

    private boolean recording = false;
    private boolean bound = false;

    private SharedPreferences prefs;
    private int fitMode = 1;       // 0=完整 1=铺满
    private long exposureNs = TARGET_EXPOSURE_NS;
    private boolean autoIso = true;         // 自动测光（按曝光总量闭环调节）
    private int appliedIso = 1600;          // 当前真正生效的 ISO
    private int autoTuneCount = 0;          // 自动测光调整次数，防止来回震荡
    private int lastLuma = -1;              // 最近一次测得的画面亮度
    private Uri lastVideoUri = null;
    private String lastDurationText = null;  // 最近一段的时长，如 "00:12"

    // ---------- 开发者通道（v1.26） ----------
    /** 开发者服务器地址（局域网直传或公网沙箱），记在本地设置里。 */
    private String devBaseUrl = DevChannel.DEFAULT_LAN;
    /** devauth 换来的上传令牌，只存在内存里，进程结束即失效。 */
    private String devToken = "";
    /** 本次要回传的原始文件。 */
    private Uri devTargetUri = null;
    /** 「从相册选择」的结果回调。 */
    private ActivityResultLauncher<Intent> devPickLauncher = null;
    /** 当前诊断弹窗里刷新开发者面板的回调（弹窗关了就是 null）。 */
    private Runnable devPanelRefresh = null;

    // 录制计时
    private long recordStartMs = 0;         // 录制开始的墙上时钟
    private final Handler timerHandler = new Handler(Looper.getMainLooper());
    private final Runnable timerTick = new Runnable() {
        @Override
        public void run() {
            updateTimer();
            timerHandler.postDelayed(this, 200);
        }
    };

    private int topInset = 0;
    private int bottomInset = 0;
    /**
     * 是否已经完成过一次「同意后启动」。
     *
     * 用于让 startAfterConsent() 可重复调用：用户拒绝后重新同意时，
     * 相机要重新启动，但诊断会话不能重复初始化。
     */
    private boolean booted = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        setContentView(R.layout.activity_main);

        if (ioExecutor == null || ioExecutor.isShutdown()) {
            ioExecutor = Executors.newSingleThreadExecutor();
        }

        prefs = getSharedPreferences(PREF, MODE_PRIVATE);
        fitMode = prefs.getInt(K_FIT, 1);
        exposureNs = prefs.getLong(K_SHUTTER, TARGET_EXPOSURE_NS);
        brightnessLevel = prefs.getFloat(K_BRIGHT, 1.0f);
        // 开发者服务器地址（v1.26）：默认局域网直传，用户可以在诊断界面上改
        devBaseUrl = prefs.getString(K_DEV_BASE, DevChannel.DEFAULT_LAN);
        if (devBaseUrl == null || devBaseUrl.trim().isEmpty()) {
            devBaseUrl = DevChannel.DEFAULT_LAN;
        }
        // 「从相册选择原始录像」的结果回调。
        // 注册必须放在 onCreate 里、STARTED 之前，ActivityResultLauncher 不允许延后注册。
        devPickLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result == null || result.getData() == null) return;
                    Uri picked = result.getData().getData();
                    if (picked == null) return;
                    devTargetUri = picked;
                    Diagnostics.log("开发者通道", "已选择待回传文件：" + picked);
                    if (devPanelRefresh != null) {
                        devPanelRefresh.run();
                    } else {
                        toast("已选择：" + DevChannel.displayName(this, picked));
                    }
                });
        // v1.13 起测光始终开启（不再有「自动/手动」开关）。
        // 旧版本可能存过 auto_iso=false，若沿用会导致升级后永远没有亮度校正、
        // 画面一直偏暗——这里直接忽略旧值，强制开启。
        autoIso = true;
        // 初始 ISO 按「目标曝光量 ÷ 快门」算出来，直接落在正确亮度附近，
        // 不必等测光跑完才亮起来
        appliedIso = (int) Math.max(1,
                Math.min(6400, (long) (TARGET_EV_PRODUCT * brightnessLevel)
                        / Math.max(1L, exposureNs)));

        root = findViewById(R.id.root);
        preview = findViewById(R.id.preview);
        btn = findViewById(R.id.btn);
        hint = findViewById(R.id.hint);
        menuBtn = findViewById(R.id.menu_btn);
        timer = findViewById(R.id.timer);
        expoInfo = findViewById(R.id.expo_info);
        replayBar = findViewById(R.id.replay_bar);
        replayList = findViewById(R.id.replay_list);
        replayOverlay = findViewById(R.id.replay_overlay);
        replayVideo = findViewById(R.id.replay_video);
        replayTitle = findViewById(R.id.replay_title);
        replayShare = findViewById(R.id.replay_share);

        // ---- 唱片框线 ----
        guideOverlay = findViewById(R.id.guide_overlay);
        guidePanel = findViewById(R.id.guide_panel);
        guideDetail = findViewById(R.id.guide_detail);
        guideSwitch = findViewById(R.id.guide_switch);
        guideBody = findViewById(R.id.guide_body);
        guideInfo = findViewById(R.id.guide_info);
        guideModeFull = findViewById(R.id.guide_mode_full);
        guideModeHalf = findViewById(R.id.guide_mode_half);
        guideModeQuarter = findViewById(R.id.guide_mode_quarter);
        fpsBtn = findViewById(R.id.fps_btn);

        guideMode = DiscMath.Mode.fromOrdinal(prefs.getInt(K_GUIDE_MODE, 0));
        discMm = prefs.getFloat(K_DISC_MM, (float) DEFAULT_DISC_MM);
        distMm = prefs.getFloat(K_DIST_MM, (float) DEFAULT_DIST_MM);
        targetFps = prefs.getInt(K_FPS, FPS_SMOOTH) == FPS_LOCKED ? FPS_LOCKED : FPS_SMOOTH;
        // 先设状态再挂监听，避免恢复偏好时误触发一次回调
        guideSwitch.setChecked(prefs.getBoolean(K_GUIDE_ON, true));
        guideSwitch.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(K_GUIDE_ON, checked).apply();
            applyGuide();
        });
        guideModeFull.setOnClickListener(this);
        guideModeHalf.setOnClickListener(this);
        guideModeQuarter.setOnClickListener(this);
        // 长按任一模式按钮：切换右侧详细信息面板（v1.28）
        android.view.View.OnLongClickListener guideLongClick = v -> {
            toggleGuideDetail();
            return true;
        };
        guideModeFull.setOnLongClickListener(guideLongClick);
        guideModeHalf.setOnLongClickListener(guideLongClick);
        guideModeQuarter.setOnLongClickListener(guideLongClick);
        fpsBtn.setOnClickListener(this);
        updateFpsBtn();
        // 视图尺寸变了（旋转、分屏、状态栏变化）都要重算画面区域
        preview.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                updateGuideGeometry());
        applyGuide();

        menuBtn.setOnClickListener(this);
        btn.setOnClickListener(this);
        hint.setOnClickListener(this);
        findViewById(R.id.replay_close).setOnClickListener(this);
        if (replayShare != null) replayShare.setOnClickListener(this);

        initShell();

        applySystemBarInsets();
        applyFitMode();
        setupBackHandler();

        btn.setEnabled(false);

        // ---- 隐私门禁 ----
        //
        // 合规要点（应用宝 / 华为 / 小米审核规范 + 网信办专项治理）：
        //   1. 首次启动必须弹窗明示隐私政策，提供明确的同意/不同意；
        //   2. **同意之前不得收集任何个人信息、不得联网、不得申请权限**；
        //   3. 用户不同意时不得直接退出 App，只能让功能不可用并保留
        //      「隐私政策」入口，让用户随时能回来重新同意。
        //
        // 上面的 findViewById / 偏好读取都不涉及个人信息与联网，所以放在门禁之前；
        // 而 Diagnostics.init（读设备信息写日志）、Updater.check（联网）、
        // requestPermissions（申请相机/麦克风）一律要等同意之后才做。
        if (!PrivacyGate.isAgreed(this)) {
            setHint("请先阅读并同意隐私政策", false);
            PrivacyGate.showConsentDialog(this,
                    this::startAfterConsent,      // 同意 → 正常启动
                    this::onPrivacyDeclined);      // 不同意 → 不退出，功能不可用
            return;
        }

        startAfterConsent();
    }

    /**
     * 同意隐私政策（或此前已同意）后的正式启动流程。
     *
     * 这里才允许做「收集 / 联网 / 申请权限」这三类动作。
     *
     * **必须可重复调用**：用户可能先点「不同意」，再从菜单里重新同意 ——
     * 这时整个流程要再走一遍。所以「一次性」的初始化（诊断会话）
     * 用 booted 标志挡住，只有需要重跑的（启动相机、检查更新）才重跑。
     * 否则 Diagnostics.init() 会被调两次，诊断会话编号错乱、
     * 上一会话摘要也会被自己覆盖。
     */
    private void startAfterConsent() {
        if (!booted) {
            booted = true;
            Diagnostics.init(this);
            Diagnostics.log("启动", "Android " + Build.VERSION.RELEASE
                    + " / " + Build.MANUFACTURER + " " + Build.MODEL);
        } else {
            Diagnostics.log("隐私", "重新同意隐私政策，恢复功能");
        }
        // v2.0：打开软件默认停在首页，不主动开相机、不申请权限；
        // 只有用户点底部「拍摄」、真正进入拍摄页时才初始化相机。
        refreshMine();
        updateNavState();
        if (currentTab == TAB_CAMERA) {
            ensureCameraRunning();
        }
        Updater.check(this);
    }

    /**
     * 用户点了「不同意」。
     *
     * 商店审核明令禁止「拒绝后直接退出 App」—— 正确做法是让功能不可用，
     * 同时保留隐私政策入口，让用户改主意后能回来重新同意。
     * 这里的实现：不退出、不联网、不申请权限、不初始化诊断，
     * 只在界面上说明状态，并提示可以从右上角菜单重新同意。
     */
    private void onPrivacyDeclined() {
        try {
            btn.setEnabled(false);
            setHint("未同意隐私政策 · 拍摄功能已停用（右上角菜单 → 隐私政策可重新同意）", true);
        } catch (Throwable ignored) {
        }
        try {
            toast("未同意隐私政策，拍摄功能不可用。可在右上角菜单 → 隐私政策中重新同意。");
        } catch (Throwable ignored) {
        }
    }

    // ---------- 权限 ----------
    private boolean hasPermissions() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_PERM) return;
        for (int r : grantResults) {
            if (r != PackageManager.PERMISSION_GRANTED) {
                Diagnostics.log("权限", "有权限被拒绝");
                setHint("需要相机和麦克风权限", true);
                return;
            }
        }
        Diagnostics.log("权限", "相机与麦克风已授权");
        if (currentTab == TAB_CAMERA && !bound) {
            btn.setEnabled(false);
            setHint("正在启动…", false);
            startCamera();
        }
    }

    // ---------- 相机 ----------
    /**
     * 探测本机相机真正支持的帧率区间，并据此校准目标帧率。
     *
     * <p><b>为什么必须做（v1.25 的实测教训）</b>：不同机型的
     * {@code AE_AVAILABLE_TARGET_FPS_RANGES} 差别极大 ——
     * Pixel 7 有 {@code [60,60]}，小米 2308CPXD0C 最高只有 {@code [30,30]}。
     * 硬下发设备不支持的帧率区间，相机不会报错，而是<b>直接不产帧</b>：
     * 用户看到的是「主界面黑屏」，录制时收到
     * {@code ERROR_NO_VALID_DATA(8)}（0 字节、时长 00:00）。
     *
     * <p>探测走 CameraX 的 {@link CameraInfo#getSupportedFrameRateRanges()}，
     * 它读的就是同一份 CameraCharacteristics，比自己再开一遍 Camera2 稳。
     */
    private void probeDeviceFpsCapability(CameraSelector selector) {
        deviceFpsRanges = null;
        deviceMaxFps = 0;
        fpsDowngraded = false;
        try {
            if (provider == null) return;
            List<CameraInfo> matched = selector.filter(provider.getAvailableCameraInfos());
            if (matched == null || matched.isEmpty()) {
                // 过滤不出来就退回「取第一个」，总比盲目下发 60fps 好
                List<CameraInfo> all = provider.getAvailableCameraInfos();
                if (all == null || all.isEmpty()) return;
                matched = all;
            }
            Set<Range<Integer>> ranges = matched.get(0).getSupportedFrameRateRanges();
            if (ranges == null || ranges.isEmpty()) {
                Diagnostics.log("帧率", "读不到本机帧率能力，按默认档位请求");
                return;
            }
            deviceFpsRanges = ranges;
            for (Range<Integer> r : ranges) {
                if (r.getUpper() != null && r.getUpper() > deviceMaxFps) {
                    deviceMaxFps = r.getUpper();
                }
            }
            Diagnostics.log("帧率", "本机相机支持区间 = " + describeFpsRanges(ranges)
                    + "，最高 " + deviceMaxFps + "fps");
            publishFpsCapability();
        } catch (Throwable t) {
            Diagnostics.log("帧率", "探测本机帧率能力失败，按默认档位请求：" + shortError(t));
        }
    }

    /** 把帧率区间集合渲染成人能读的文本。 */
    private static String describeFpsRanges(Set<Range<Integer>> ranges) {
        if (ranges == null || ranges.isEmpty()) return "[]";
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (Range<Integer> r : ranges) {
            if (!first) sb.append(", ");
            first = false;
            sb.append("[").append(r.getLower()).append(",").append(r.getUpper()).append("]");
        }
        return sb.append("]").toString();
    }

    /**
     * 在设备支持的区间里，挑一个能覆盖目标帧率的**真值**区间。
     *
     * <p>返回 null 表示设备根本不支持这个帧率 —— 此时不应该下发，
     * 交给 CameraX 按设备能力自行协商。
     */
    private Range<Integer> pickDeviceFpsRange(int fps) {
        if (deviceFpsRanges == null || deviceFpsRanges.isEmpty()) return null;
        Range<Integer> exact = null;      // 完全相等 [fps, fps]
        Range<Integer> narrowest = null;  // 最窄的覆盖区间
        for (Range<Integer> r : deviceFpsRanges) {
            Integer lo = r.getLower();
            Integer hi = r.getUpper();
            if (lo == null || hi == null) continue;
            if (lo <= fps && fps <= hi) {
                if (lo == fps && hi == fps) {
                    exact = r;
                    break;
                }
                if (narrowest == null
                        || (hi - lo) < (narrowest.getUpper() - narrowest.getLower())) {
                    narrowest = r;
                }
            }
        }
        return exact != null ? exact : narrowest;
    }

    /**
     * 目标帧率与设备能力对账：撑不住就降到设备能跑的档位。
     *
     * <p>降级时会同步写回偏好设置并刷新按钮 —— 因为下游所有逻辑
     * （AE 手动/自动、测光流挂不挂、码率限不限）都是按 {@code targetFps}
     * 分支的，保持一处真值才不会走岔。
     *
     * @return true 表示发生了降级
     */
    private boolean reconcileFpsWithDevice() {
        if (deviceMaxFps <= 0) return false;   // 能力未知，不做限制
        if (targetFps <= deviceMaxFps) return false;
        if (targetFps <= FPS_LOCKED) {
            // 已经是最保守的 30fps 档，本机连它都撑不住（极罕见）。
            // 此时**不能再重建** —— 否则「探测 → 降级 → 重建 → 再探测」
            // 会绕成死循环。交给 CameraX 自行协商即可。
            Diagnostics.log("帧率", "本机最高 " + deviceMaxFps
                    + "fps，连 30fps 档都超出，由 CameraX 自行协商");
            return false;
        }
        // 一律退到 30fps 档：下游所有分支（AE 手动/自动、测光流挂不挂、
        // 码率限不限）都以 30/60 两个值区分，退到别的数字（比如 24）
        // 会让这些判断全部走岔。至于本机连 30 都做不到的极端情况，
        // 由 pickDeviceFpsRange 返回 null 来兜 —— 那时不硬下发帧率区间，
        // 交给 CameraX 自己去协商。
        Diagnostics.log("帧率", "本机最高只支持 " + deviceMaxFps
                + "fps，无法满足 " + targetFps + "fps，自动切到 " + FPS_LOCKED + "fps 档");
        targetFps = FPS_LOCKED;
        prefs.edit().putInt(K_FPS, targetFps).apply();
        updateFpsBtn();
        fpsDowngraded = true;
        publishFpsCapability();
        return true;
    }

    /**
     * 把本机帧率能力写进诊断报告。
     *
     * <p>下次用户回传数据时，这一节能直接回答「这台机器到底能跑多少帧」，
     * 不用再靠日志里的零散线索反推。
     */
    private void publishFpsCapability() {
        if (deviceFpsRanges == null || deviceFpsRanges.isEmpty()) {
            Diagnostics.setFpsCapability("  （尚未探测到本机帧率能力）");
            return;
        }
        Diagnostics.setFpsCapability("  可用帧率区间：" + describeFpsRanges(deviceFpsRanges)
                + "\n  最高帧率：" + deviceMaxFps + "fps"
                + "\n  当前档位：" + targetFps + "fps"
                + (fpsDowngraded ? "（已因本机能力不足自动降档）" : "")
                + "\n  实测出帧：" + (measuredFps > 0 ? measuredFps + "fps" : "尚未测量"));
    }

    /**
     * 绑定后的「无画面自愈」：3 秒内相机一帧都没交出来，就降到 30fps 重建。
     *
     * <p><b>v1.25</b>：小米机上出现过「绑定成功但相机一帧不产」的情况 ——
     * 硬下发了设备不支持的 {@code [60,60]} 帧率区间。
     * 表现是主界面一片黑、录制直接报「错误码 8」。
     *
     * <p>能力探测能把绝大多数机型挡在门外，但 ROM 各有各的怪癖，
     * 所以再加一道**行为层的兜底**：不看参数，只看相机到底出不出帧。
     * 出不来就退到最保守的 30fps 档重来 —— 30fps 几乎所有机型都支持。
     */
    private void scheduleNoFrameSelfHeal() {
        if (selfHealUsed) return;      // 每次会话只自愈一次，避免死循环
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                if (!bound || recording) return;
                if (totalSensorFrames > 0) return;      // 有帧，说明一切正常
                selfHealUsed = true;
                Diagnostics.log("帧率", "绑定后 3 秒内相机未产出任何帧（黑屏），"
                        + "自动降到 " + FPS_LOCKED + "fps 重建");
                setHint("相机没有输出画面，已自动切到 30fps 档", true);
                toast("相机没有输出画面，已自动切到 30fps 档");
                targetFps = FPS_LOCKED;
                prefs.edit().putInt(K_FPS, targetFps).apply();
                updateFpsBtn();
                provider.unbindAll();
                startCamera();
            } catch (Throwable t) {
                Diagnostics.error("帧率-自愈", t);
            }
        }, 3000);
    }

    private void startCamera() {
        Diagnostics.log("相机", "开始初始化 CameraX");
        fpsLogged = false;   // 重建管线后要重新记一次帧率回读
        fpsWindowStartTs = 0;   // 重建管线后重新开始量出帧率
        fpsWindowCount = 0;
        measuredFps = 0;
        lastMeasuredFps = 0;
        totalSensorFrames = 0;
        try {
            final Context ctx = this;
            ProcessCameraProvider.getInstance(ctx).addListener(() -> {
                try {
                    provider = ProcessCameraProvider.getInstance(ctx).get();
                    if (currentTab != TAB_CAMERA || !PrivacyGate.isAgreed(MainActivity.this)) {
                        Diagnostics.log("相机", "已离开拍摄页或未同意隐私，放弃本次启动");
                        return;
                    }
                    Diagnostics.log("相机", "CameraX Provider 就绪");

                    CameraSelector selector = CameraSelector.DEFAULT_BACK_CAMERA;
                    if (!provider.hasCamera(selector)) {
                        selector = CameraSelector.DEFAULT_FRONT_CAMERA;
                        Diagnostics.log("相机", "无后置摄像头，改用前置");
                    }

                    // ==== 帧率与设备能力对账（v1.25 新增，务必在构造 use case 之前）====
                    // 顺序不能反：setTargetFrameRate / AE_TARGET_FPS_RANGE 都要用对账后的值，
                    // 否则在「最高只支持 30fps」的机型上硬下发 [60,60]，
                    // 相机会静默地一帧都不产 —— 表现为黑屏 + 录制 ERROR_NO_VALID_DATA(8)。
                    probeDeviceFpsCapability(selector);
                    if (reconcileFpsWithDevice()) {
                        toast("本机最高 " + deviceMaxFps + "fps，已自动切到 "
                                + targetFps + "fps 档");
                    }
                    // 下发给相机的 AE 帧率区间必须是**设备支持的真值**，
                    // 不能自造 [60,60] 硬塞。
                    final Range<Integer> aeFpsRange = pickDeviceFpsRange(targetFps);
                    if (aeFpsRange != null) {
                        Diagnostics.log("帧率", "下发给相机的帧率区间 = " + aeFpsRange);
                    } else {
                        Diagnostics.log("帧率", "设备不支持 " + targetFps
                                + "fps 区间，交给 CameraX 自行协商");
                    }

                    // 取景：CameraX 官方处理传感器方向与比例适配
                    Preview.Builder previewBuilder = new Preview.Builder();
                    // 关键：取景流必须与录像流同一个比例（16:9）。
                    // 实测 Pixel 7 上 CameraX 默认给取景流 4:3、录像流 16:9，
                    // 两者构图不同 —— 照着取景框对好了位置，录出来的画面却不一样。
                    // 统一成 16:9 后，取景画面 = 录像画面，框线才对得上。
                    try {
                        previewBuilder.setResolutionSelector(new ResolutionSelector.Builder()
                                .setAspectRatioStrategy(
                                        AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                                .build());
                    } catch (Throwable t) {
                        Diagnostics.log("取景框", "设置取景流比例失败，用 CameraX 默认值");
                    }
                    attachExposureReader(previewBuilder);
                    // 取景流也要跟录制流同一个帧率，否则「看着动的」和「录下来的」不是一回事。
                    //
                    // v1.24 的教训（踩了两轮才定位到）：
                    // **帧率必须写在 use case 上（setTargetFrameRate），不能只写在
                    // SessionConfig 上**。CameraX 内部协商流配置时读的是
                    // use case 的 targetFrameRate（SupportedSurfaceCombination.getTargetFpsRange
                    // → getUpdatedTargetFrameRate），SessionConfig.setFrameRateRange 在
                    // camera2 新路径上**根本没人读**（只有 legacy CameraUseCaseAdapter 会读）。
                    // 所以 v1.24 只设 SessionConfig 的结果是：
                    //   · AE 帧率范围下发成功 → 相机回读 [60,60]（看起来一切正常）
                    //   · 但流配置仍按 30fps 协商 → 编码器按 30fps 出片 → 成片 30.29fps
                    // use case 级 + capture request 双管齐下，才是真的 60fps。
                    try {
                        previewBuilder.setTargetFrameRate(new Range<>(targetFps, targetFps));
                    } catch (Throwable t) {
                        Diagnostics.log("帧率", "取景流设置帧率失败，用相机默认：" + shortError(t));
                    }
                    // Camera2Interop.Extender 的 Kotlin 泛型是自引用约束（T : ExtendableBuilder<T>），
                    // 而 Preview.Builder 实现的是 ExtendableBuilder<Preview>，Java 侧无法推断，
                    // 只能按原始类型用 —— 它内部只是往 builder 的 MutableConfig 里插 option。
                    //
                    // v1.25 订正：这里必须下发**设备支持的**帧率区间，
                    // 不能像 v1.24 那样直接自造 [60,60] 硬塞 ——
                    // 在只有 [30,30] 的机型上，那会让相机一帧都不产（黑屏 + 录制错误码 8）。
                    try {
                        if (aeFpsRange != null) {
                            @SuppressWarnings("rawtypes")
                            Camera2Interop.Extender pExt = new Camera2Interop.Extender(previewBuilder);
                            pExt.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                                    aeFpsRange);
                        }
                    } catch (Throwable t) {
                        Diagnostics.log("帧率", "取景流设置帧率失败，用相机默认");
                    }
                    Preview previewUseCase = previewBuilder.build();
                    previewUseCase.setSurfaceProvider(preview.getSurfaceProvider());

                    // 录制：Recorder 负责编码，VideoCapture 负责相机会话
                    //
                    // 60fps 的关键在 Recorder 的「视频能力来源」：
                    // 默认是 CAMCORDER_PROFILE —— 也就是照系统 CamcorderProfile 办事。
                    // Pixel 7 的 CamcorderProfile 里 FHD 档写的 frameRate 就是 30，
                    // 所以编码器照着配成 30fps，哪怕相机侧已经真的在跑 60fps
                    // （v1.24 实测：相机回读 [60,60]，出片仍是 30.29fps）。
                    // 改成 CODEC_CAPABILITIES 后，按编码器实际能力选档位，
                    // 60fps 才真正落到成片上。
                    Recorder.Builder recorderBuilder = new Recorder.Builder()
                            .setQualitySelector(QualitySelector.from(
                                    Quality.FHD,
                                    FallbackStrategy.higherQualityOrLowerThan(Quality.FHD)))
                            .setVideoCapabilitiesSource(targetFps == FPS_SMOOTH
                                    ? Recorder.VIDEO_CAPABILITIES_SOURCE_CODEC_CAPABILITIES
                                    : Recorder.VIDEO_CAPABILITIES_SOURCE_CAMCORDER_PROFILE);
                    // 60fps 档必须限码率 —— 这是实测里最关键的一条（v1.24）。
                    //
                    // CameraX 按「帧率×分辨率」自动放大码率，1080p60 会落到 ~31Mbps。
                    // 31Mbps 编码 1080p60 的负载足以把 Pixel 7 推进
                    // Thermal Status 4（CRITICAL），相机的 VideoFpsThrottle
                    // 随即把帧率砍到 ~43fps —— 表现为成片忽快忽慢。
                    // 降到 16Mbps 后同样条件稳定 59.08fps（99.8% 的帧是 16.7ms 间隔）。
                    //
                    // 附带好处：文件体积减半，转发时被二次压缩的概率与损失都更小。
                    if (targetFps == FPS_SMOOTH) {
                        recorderBuilder.setTargetVideoEncodingBitRate(FPS_SMOOTH_BITRATE);
                        Diagnostics.log("帧率", "60fps 档锁定码率 "
                                + FPS_SMOOTH_BITRATE / 1000 + " kbps（防热节流）");
                    }
                    Recorder recorder = recorderBuilder.build();
                    // 帧率范围写在 VideoCapture 上：CameraX 据此决定编码器输出多少帧。
                    // 只在运行期改相机的 capture request 没用 —— 编码器仍按 30fps 出片，
                    // 「锁相混叠」就又回来了（v1.24 的根因）。
                    //
                    // 关键（v1.24 定位）：setTargetFrameRate 是 use case 级入口，
                    // CameraX 协商流配置时读的就是它；写进 capture request 的
                    // CONTROL_AE_TARGET_FPS_RANGE 只是「每帧请求里的参数」，
                    // 决定不了流配置，也就决定不了编码器帧率。
                    VideoCapture<Recorder> capture = VideoCapture.withOutput(recorder);
                    try {
                        VideoCapture.Builder<Recorder> vcBuilder =
                                new VideoCapture.Builder<>(recorder);
                        vcBuilder.setTargetFrameRate(new Range<>(targetFps, targetFps));
                        // 同上：AE_TARGET_FPS_RANGE 必须是设备支持的真值（v1.25）
                        if (aeFpsRange != null) {
                            @SuppressWarnings("rawtypes")
                            Camera2Interop.Extender vcExt = new Camera2Interop.Extender(vcBuilder);
                            vcExt.setCaptureRequestOption(
                                    CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, aeFpsRange);
                        }
                        capture = vcBuilder.build();
                    } catch (Throwable t) {
                        Diagnostics.log("帧率", "录制流设置帧率失败，用相机默认：" + shortError(t));
                    }
                    // 测光：AE 关闭后相机不再自动调亮度，得自己测一帧来定曝光。
                    //
                    // 只在 30fps 锁相档需要：那一档是 AE_OFF + 手动短快门，
                    // 亮度得自己兜住。
                    // 60fps 档是 AE 自动，亮度由相机自己负责，再挂一条 YUV 测光流
                    // 只会多占一路带宽、白白增加 ISP 负载（实测无测光流可稳 59.08fps）。
                    ImageAnalysis analysis = null;
                    if (autoIso && targetFps == FPS_LOCKED) {
                        if (analysisExecutor == null || analysisExecutor.isShutdown()) {
                            analysisExecutor = Executors.newSingleThreadExecutor();
                        }
                        analysis = new ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build();
                        analysis.setAnalyzer(analysisExecutor, this::analyzeLuma);
                    }

                    provider.unbindAll();
                    try {
                        // 帧率**不在这里**设（v1.24 定位到的关键点）。
                        //
                        // CameraX 的 SessionConfig 有两条互斥的帧率入口：
                        //   ① SessionConfig.setFrameRateRange() —— 公开 API
                        //   ② UseCase.setTargetFrameRate()（Preview/VideoCapture）
                        // 两者**不能同时用**，SessionConfig.validateFrameRate() 会直接抛
                        // IllegalArgumentException。
                        //
                        // 而真正决定「成片多少帧」的是 ②：
                        // CameraX 协商流配置时读的是 use case 的 targetFrameRate
                        // （SupportedSurfaceCombination.getTargetFpsRange），
                        // 它决定相机会话的流配置，进而决定编码器配多少 fps。
                        // ① 在 camera2 新路径上**根本没人消费**
                        // （只有 legacy CameraUseCaseAdapter 会读），设了等于没设。
                        //
                        // v1.24 就栽在这里：相机回读 [60,60] 看着一切正常，
                        // 但流配置仍是 30fps，成片就还是 30.29fps。
                        //
                        // 放在常规会话里（而不是 high-speed 会话），
                        // AE 手动控制 + 短快门 + 自动测光这三样都还能保住。
                        // （high-speed 会话要求帧率 ≥120fps 且为 30 的倍数，60 不合格。）
                        SessionConfig.Builder sb = (analysis != null)
                                ? new SessionConfig.Builder(previewUseCase, capture, analysis)
                                : new SessionConfig.Builder(previewUseCase, capture);
                        camera = provider.bindToLifecycle(this, selector, sb.build());
                    } catch (Throwable bindErr) {
                        // v1.24 新增 60fps 档后，老机型 / 特定 ROM 可能不支持 1080p60，
                        // 绑定会直接报错。这时自动退回 30fps 并重建整条管线，
                        // 绝不能让 App 因为一个可选档位就打不开。
                        if (targetFps != FPS_LOCKED) {
                            Diagnostics.error("相机-帧率绑定", bindErr);
                            Diagnostics.log("帧率", targetFps + "fps 绑定失败，自动降到 "
                                    + FPS_LOCKED + "fps");
                            targetFps = FPS_LOCKED;
                            prefs.edit().putInt(K_FPS, targetFps).apply();
                            updateFpsBtn();
                            provider.unbindAll();
                            startCamera();   // 用 30fps 重建
                            return;
                        }
                        if (analysis == null) throw bindErr;
                        // 三路流（预览+录像+测光）有些机型扛不住，退回两路。
                        // 注意：这里**不能**把 autoIso 关掉——没有测光就没有亮度校正，
                        // 画面会永远停在偏暗状态，用户还毫无察觉。
                        // 改为：把默认曝光直接调到很亮的位置，宁可过曝也不能欠曝。
                        Diagnostics.error("相机-三路绑定", bindErr);
                        Diagnostics.log("相机", "三路绑定失败，退回两路；自动测光不可用，"
                                + "改用高曝光默认值");
                        provider.unbindAll();
                        SessionConfig.Builder sb2 =
                                new SessionConfig.Builder(previewUseCase, capture);
                        camera = provider.bindToLifecycle(this, selector, sb2.build());
                        autoIso = false;
                        appliedIso = maxIso();
                        exposureNs = 6_000_000L;   // 6ms × 最高 ISO，尽量亮
                        Diagnostics.log("相机", "降级曝光：6ms + ISO" + appliedIso);
                    }
                    videoCapture = capture;
                    try {
                        Diagnostics.log("帧率", "CameraX 目标帧率 = " + capture.getTargetFrameRate()
                                + "  分辨率 = " + capture.getResolutionInfo());
                    } catch (Throwable t) {
                        Diagnostics.log("帧率", "读不到 CameraX 目标帧率");
                    }
                    // 回读本机真正支持的帧率范围：这才是「这台机器能不能跑 60fps」的答案。
                    // Pixel 7 实测：1080p 的 minFrameDuration = 16.67ms → 常规会话最高 60fps，
                    // 所以 60fps 是能跑的，不需要 high-speed 会话。
                    //
                    // v1.25：绑定之后再复核一次。bind 之前那轮探测走的是
                    // availableCameraInfos（缓存），万一某些 ROM 给的是旧值，
                    // 这里用**实际绑定的相机**再确认一遍 ——
                    // 小米机上就是靠这一步才发现「最高只有 30fps」。
                    try {
                        Set<Range<Integer>> realRanges =
                                camera.getCameraInfo().getSupportedFrameRateRanges();
                        Diagnostics.log("帧率", "本机支持的帧率范围 = " + describeFpsRanges(realRanges));
                        if (realRanges != null && !realRanges.isEmpty()) {
                            int realMax = 0;
                            for (Range<Integer> r : realRanges) {
                                if (r.getUpper() != null && r.getUpper() > realMax) {
                                    realMax = r.getUpper();
                                }
                            }
                            if (realMax > 0 && targetFps > realMax && targetFps != FPS_LOCKED) {
                                Diagnostics.log("帧率", "绑定后复核：本机实际最高 " + realMax
                                        + "fps，当前 " + targetFps + "fps 不可用，重建管线");
                                deviceFpsRanges = realRanges;
                                deviceMaxFps = realMax;
                                if (reconcileFpsWithDevice()) {
                                    toast("本机最高 " + realMax + "fps，已自动切到 "
                                            + targetFps + "fps 档");
                                }
                                provider.unbindAll();
                                startCamera();
                                return;
                            }
                        }
                    } catch (Throwable t) {
                        Diagnostics.log("帧率", "读不到本机支持的帧率范围");
                    }

                    bound = true;

                    // 取景框要靠焦段算出「手机该放多远」，先把镜头信息读出来
                    readFocalLength();
                    // 再读取景流/录像流的真实比例：框线要画在真正的画面区域里
                    readStreamAspects(previewUseCase);
                    updateGuideGeometry();
                    observeZoom();   // 变焦上限要等 ZoomState 回调才有，应用变焦在回调里做

                    Diagnostics.log("相机", "绑定成功，会话已建立"
                            + (analysis != null ? "（含自动测光）" : ""));
                    scheduleNoFrameSelfHeal();

                    if (autoIso) {
                        // 有测光：按当前档位算好 ISO 再下发 —— 首次打开就是对的亮度，
                        // 不必等测光闭环跑完
                        applyBrightnessLevel();
                    } else {
                        // 无测光（降级）：直接用「最高 ISO + 较长快门」，宁可过曝也不能欠曝
                        appliedIso = maxIso();
                        exposureNs = 8_000_000L;
                        applyCameraOptions();
                        Diagnostics.log("相机", "无测光降级曝光：8ms + ISO" + appliedIso);
                    }
                    updateExpoInfo();

                    btn.setEnabled(true);
                    setHint("打开就拍 · 视频自动存相册", false);
                    loadRecentVideos();
                } catch (Throwable t) {
                    Diagnostics.error("相机", t);
                    setHint("相机启动失败：" + shortError(t) + " · 点击重试", true);
                }
            }, ContextCompat.getMainExecutor(this));
        } catch (Throwable t) {
            Diagnostics.error("相机", t);
            setHint("相机启动失败：" + shortError(t) + " · 点击重试", true);
        }
    }

    /**
     * 挂一个会话级采集回调，**回读相机真正生效的曝光参数**。
     *
     * 为什么必须回读：我们下发的是「请求值」，相机 HAL 可能改写它
     * （例如把 ISO 夹到上限、把 AE 模式退回自动）。只有 CaptureResult 里
     * 的实际值才能证明参数有没有真的落地——这是判断「画面为什么暗」的决定性证据。
     */
    private void attachExposureReader(Preview.Builder builder) {
        try {
            new androidx.camera.camera2.interop.Camera2Interop.Extender<Preview>(builder)
                    .setSessionCaptureCallback(new android.hardware.camera2.CameraCaptureSession
                            .CaptureCallback() {
                        @Override
                        public void onCaptureCompleted(
                                android.hardware.camera2.CameraCaptureSession session,
                                android.hardware.camera2.CaptureRequest request,
                                android.hardware.camera2.TotalCaptureResult result) {
                            try {
                                // 注意：CaptureResult.get 接收的是 CaptureResult.Key，
                                // 不是 CaptureRequest.Key —— 两个类的 Key 不通用，
                                // 用错了编译器报「无法将类 CaptureResult中的方法 get应用到给定类型」。
                                Long exp = result.get(
                                        android.hardware.camera2.CaptureResult.SENSOR_EXPOSURE_TIME);
                                Integer iso = result.get(
                                        android.hardware.camera2.CaptureResult.SENSOR_SENSITIVITY);
                                Integer ae = result.get(
                                        android.hardware.camera2.CaptureResult.CONTROL_AE_MODE);
                                Range<Integer> fps = result.get(
                                        android.hardware.camera2.CaptureResult.CONTROL_AE_TARGET_FPS_RANGE);
                                actualExposureNs = exp == null ? -1 : exp;
                                actualIso = iso == null ? -1 : iso;
                                actualAeMode = ae == null ? -1 : ae;
                                actualFps = fps;
                                // 第一次读到真实帧率就记一笔：这是「相机侧」是否真的跑在
                                // 目标帧率上的硬证据，光看下发参数不作数。
                                if (fps != null && !fpsLogged) {
                                    fpsLogged = true;
                                    Diagnostics.log("帧率", "相机回读实际帧率范围 = " + fps
                                            + "（目标 " + targetFps + "）");
                                }
                                // 用传感器时间戳量「真正出帧了多少」。
                                // aeTargetFpsRange 只是相机的**承诺**，不是事实：
                                // 设备发热触发 VideoFpsThrottle 时，相机会自行把帧率砍掉，
                                // 而回读的区间仍然是 [60,60]。不量这一下，
                                // 用户只会拿到一段忽快忽慢的视频却不知道发生了什么。
                                Long sensorTs = result.get(
                                        android.hardware.camera2.CaptureResult.SENSOR_TIMESTAMP);
                                if (sensorTs != null) {
                                    onSensorTimestamp(sensorTs);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    });
            Diagnostics.log("相机", "已挂载曝光参数回读回调");
        } catch (Throwable t) {
            // 回读只是锦上添花，失败不影响主流程
            Diagnostics.error("曝光回读-挂载", t);
        }
    }

    /** 相机实际生效的曝光参数（由 CaptureResult 回读）。-1 表示尚未读到。 */
    private volatile long actualExposureNs = -1;
    private volatile int actualIso = -1;
    private volatile int actualAeMode = -1;
    private volatile Range<Integer> actualFps = null;

    // ---------- 真实出帧率测量 ----------
    //
    // 为什么要自己量：aeTargetFpsRange 是相机的承诺，不是事实。
    // 设备发热时相机的 VideoFpsThrottle 会自行降帧，回读的区间仍是 [60,60]，
    // 成片却只有 43fps。量出来才敢说「这一段到底是多少帧」。
    /** 最近一次统计窗口内相机实际交出的帧数。 */
    private volatile int measuredFps = 0;
    /** 测量窗口起点（传感器时间戳，ns）。 */
    private long fpsWindowStartTs = 0;
    /** 测量窗口内累计的帧数。 */
    private int fpsWindowCount = 0;
    /** 上一窗口测出的帧率，用于判断是否掉帧。 */
    private volatile int lastMeasuredFps = 0;
    /** 本次管线建立后相机累计交付的帧数（不重置，用于判断「一帧都没出」）。 */
    private volatile int totalSensorFrames = 0;

    /**
     * 收到一帧的传感器时间戳，累计到 1 秒窗口后算出真实帧率。
     */
    private void onSensorTimestamp(long ts) {
        totalSensorFrames++;
        if (fpsWindowStartTs == 0) {
            fpsWindowStartTs = ts;
            fpsWindowCount = 0;
            return;
        }
        fpsWindowCount++;
        long span = ts - fpsWindowStartTs;
        if (span >= 1_000_000_000L) {
            int fps = (int) (fpsWindowCount * 1_000_000_000L / span);
            fpsWindowStartTs = ts;
            fpsWindowCount = 0;
            lastMeasuredFps = fps;
            measuredFps = fps;
            // 明显低于目标就是掉帧：先记一笔日志（诊断里能查）
            if (fps < targetFps * 0.85 && fps > 0) {
                Diagnostics.log("帧率", "实测出帧 " + fps + "fps，低于目标 " + targetFps
                        + "fps（可能设备发热触发相机节流）");
            }
            // 刷新取景上方的读数，让「实测 xx fps」实时可见
            try {
                runOnUiThread(this::updateExpoInfo);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 帧率回读是否已记过日志（只记第一次，避免刷屏）。 */
    private volatile boolean fpsLogged = false;

    // ---------- 曝光下发串行化（v1.27） ----------
    //
    // CameraX 的 setCaptureRequestOptions 有个决定性的行为：**后一次下发会取消
    // 前一次尚未完成的 future**（OperationCanceledException），这不是失败，
    // 而是"被更新的请求接管了"。
    //
    // 旧代码把它当成"需要重试"，在 listener 里立即递归调用 applyCameraOptions()，
    // 递归又是一次新下发 → 取消掉别人的（主要是自动测光那条）下发 →
    // 别人的取消回调也重试 → 自我维持的死循环。
    // Pixel 7 实测：一段 14 秒视频刷了 400 条日志，全是
    // 「已下发…」「被新选项取消，重试」交替，间隔 1~2ms，短快门从未锁定成功。
    //
    // 修法：所有下发走同一入口，带单调递增的代次。
    //  - 被取消时若自己已不是最新 → 有更新的下发接管，静默退出，绝不重试；
    //  - 只有"自己是最新却被取消"才重试，且限次 + 延迟，不能再紧密递归。

    /** 曝光下发代次：每次下发 +1；回调里只认等于当前值的那一次。 */
    private final java.util.concurrent.atomic.AtomicInteger exposureGen =
            new java.util.concurrent.atomic.AtomicInteger(0);
    /** 连续"自己是最新却被取消"的次数，限次防死循环。 */
    private volatile int exposureCancelRetries = 0;
    private static final int MAX_EXPOSURE_CANCEL_RETRY = 3;
    /** 取消后重试间隔：给相机一次消化的时间，避免 1ms 级紧密递归刷屏。 */
    private static final long EXPOSURE_RETRY_DELAY_MS = 150;
    /** 延迟重试用的主线程 handler。 */
    private final Handler exposureHandler = new Handler(Looper.getMainLooper());

    /**
     * 统一的曝光参数下发入口。
     *
     * @param options   要下发的参数集
     * @param tag       日志标签（"短快门" / "自动测光"）
     * @param lockDesc  非 null 表示这是需要确认落地的短快门下发，
     *                  字符串内容用于成功后的日志；null 表示不确认（测光闭环）
     */
    private void issueExposureOptions(final CaptureRequestOptions options,
                                      final String tag,
                                      final String lockDesc) {
        if (camera == null) return;
        final int gen = exposureGen.incrementAndGet();
        final ListenableFuture<Void> f;
        try {
            f = Camera2CameraControl.from(camera.getCameraControl())
                    .setCaptureRequestOptions(options);
        } catch (Throwable t) {
            Diagnostics.error("参数-" + tag, t);
            return;
        }
        f.addListener(() -> {
            try {
                f.get();
                // 成功。但可能已经过时——更有更新的下发接手了，旧的不记成功。
                if (gen == exposureGen.get()) {
                    exposureCancelRetries = 0;
                    if (lockDesc != null) {
                        Diagnostics.log("参数", "短快门已锁定：" + lockDesc + "（AE 已关闭）");
                    }
                }
            } catch (Throwable t) {
                if (isOptionCanceled(t)) {
                    // 关键：被取消通常意味着"有更新的下发接管"，此时**绝不能重试**。
                    // 旧代码在这里立即递归，是 400 条日志死循环的直接原因。
                    if (gen != exposureGen.get()) return;   // 已被接管，静默退出

                    // 自己是最新却被取消（相机重建/变焦冲突等）：限次 + 延迟重试
                    if (exposureCancelRetries < MAX_EXPOSURE_CANCEL_RETRY) {
                        exposureCancelRetries++;
                        Diagnostics.log("参数", tag + " 被系统取消（无更新下发接管），"
                                + exposureCancelRetries + "/" + MAX_EXPOSURE_CANCEL_RETRY
                                + " 延迟重试");
                        exposureHandler.postDelayed(
                                () -> issueExposureOptions(options, tag, lockDesc),
                                EXPOSURE_RETRY_DELAY_MS);
                    } else {
                        exposureCancelRetries = 0;
                        if (lockDesc != null) {
                            Diagnostics.log("参数", "短快门连续 " + MAX_EXPOSURE_CANCEL_RETRY
                                    + " 次被取消，降级为自动曝光 + 锁 " + targetFps + "fps");
                            try {
                                applyFallbackOptions(
                                        Camera2CameraControl.from(camera.getCameraControl()));
                            } catch (Throwable ignored) {
                            }
                        } else {
                            Diagnostics.log("参数", tag + " 连续被取消，本轮跳过（测光下轮会再试）");
                        }
                    }
                    return;
                }
                // 真正的错误。不要误判成"不支持"而降级——那会白白丢掉手动快门。
                if (gen == exposureGen.get()) {
                    Diagnostics.error("参数-" + tag, t);
                }
            }
        }, ContextCompat.getMainExecutor(this));
    }

    /**
     * 下发 30fps 与短快门：固定帧率对齐唱片的 54 格画面，短快门把转动冻住。
     *
     * 关键点：只设 SENSOR_EXPOSURE_TIME 是不够的——AE 处于自动模式时相机会自行
     * 决定曝光时间并覆盖手动值。必须同时把 CONTROL_AE_MODE 置为 OFF，
     * 才算真正锁定短快门。
     *
     * 走 Camera2CameraControl.setCaptureRequestOptions（公开 API），由
     * issueExposureOptions 统一下发：被更新的请求接管时静默退出，
     * 真正不支持才降级为「自动曝光 + 锁 30fps」，
     * 绝不因为参数问题黑屏或卡住启动。
     */
    private void applyCameraOptions() {
        try {
            if (camera == null) return;
            // 60fps 档：曝光完全交给相机，帧率选项已经在 use case 的 interop 里设好了，
            // 这里**不能再下发 capture request option** ——
            // CameraX 的 CaptureRequestOptions 不允许同一个 option 设两次，
            // 第二次会抛异常 → 走「被新选项取消，重试」分支 → 无限重试链。
            // （小米机上日志里 17:32:59 / 17:33:10 / 17:33:28 刷了三轮就是这个。）
            if (targetFps == FPS_SMOOTH) {
                Diagnostics.log("参数", "60fps 档：相机自动曝光 + 锁 " + targetFps
                        + "fps（曝光不下发，实际快门见实时读数）");
                return;
            }
            final long exposure = resolveExposureNs();
            final int iso = resolveIso(appliedIso);
            appliedIso = iso;

            // 第一档：AE 关闭 + 手动短快门。
            // 取消/重试/降级全部交给 issueExposureOptions 统一裁定：
            // 被更新的下发接管 → 静默退出；自己最新却被取消 → 限次延迟重试。
            // 这里绝不能再递归调用 applyCameraOptions()——那正是死循环源头。
            Diagnostics.log("参数", "已下发 " + targetFps + "fps + " + exposure / 1000
                    + "µs 短快门请求");
            issueExposureOptions(buildExposureOptions(exposure, iso), "短快门",
                    targetFps + "fps + " + exposure / 1000 + "µs 快门 + ISO" + iso
                            + "，曝光量=" + evProduct(exposure, iso));
        } catch (Throwable t) {
            Diagnostics.error("参数", t);
            Diagnostics.log("参数", "自定义曝光不被支持，改用自动曝光");
            try {
                applyFallbackOptions(Camera2CameraControl.from(camera.getCameraControl()));
            } catch (Throwable ignored) {
            }
        }
    }

    /** 曝光量 = 快门(ns) × ISO。用于跨档位比较亮度。 */
    private static long evProduct(long exposureNs, int iso) {
        return exposureNs * Math.max(1, iso);
    }

    /** 判断异常链里是否有「操作被新选项取消」。 */
    private static boolean isOptionCanceled(Throwable t) {
        Throwable c = t;
        int guard = 0;
        while (c != null && guard++ < 8) {
            if (c instanceof CameraControl.OperationCanceledException) return true;
            c = c.getCause();
        }
        return false;
    }

    /**
     * 刷新取景上方的曝光实时读数。
     * 让「画面暗不暗」变成看得见的数字，用户不必再靠描述反馈问题。
     */
    private void updateExpoInfo() {
        try {
            if (expoInfo == null) return;
            if (lastLuma < 0 && appliedIso <= 0 && measuredFps <= 0) return;
            expoInfo.setVisibility(View.VISIBLE);
            String luma = lastLuma < 0 ? "--" : String.valueOf(lastLuma);
            long expMs = resolveExposureNs() / 1000000;
            StringBuilder sb = new StringBuilder();
            if (targetFps == FPS_SMOOTH) {
                // 60fps 档的曝光完全由相机决定（AE 自动），
                // 所以只显示相机**实际生效**的值 —— 请求值在这里没有意义。
                sb.append("ISO ").append(actualIso > 0 ? actualIso : appliedIso);
                if (actualExposureNs > 0) {
                    sb.append(" · 快门").append(actualExposureNs / 1000).append("µs");
                }
            } else {
                sb.append("亮度 ").append(luma)
                        .append(" · ISO ").append(appliedIso)
                        .append(" · ").append(expMs).append("ms")
                        .append(autoIso ? " · 自动" : "");
            }
            // 实测出帧率：承诺不等于事实，掉帧要让用户一眼看见
            if (measuredFps > 0) {
                sb.append(" · 实测 ").append(measuredFps).append("fps");
                if (measuredFps < targetFps * 0.85) {
                    sb.append("(发热降帧)");
                }
            }
            expoInfo.setText(sb.toString());

            // 同步进诊断报告：下次用户回传，我就能直接看到真实亮度值
            Diagnostics.setExposureState("亮度 " + luma + " / 255（YUV limited range 换算）"
                    + "，请求 ISO " + appliedIso
                    + "，请求快门 " + expMs + "ms"
                    + "，曝光量 " + evProduct(resolveExposureNs(), appliedIso)
                    + "，档位 " + brightnessLevel + "×"
                    + "，测光 " + (autoIso ? "开启" : "不可用")
                    + "，亮度目标 " + (int) (TARGET_LUMA * brightnessLevel)
                    + "，相机实际生效 " + actualSummary());
        } catch (Throwable t) {
            Diagnostics.error("曝光读数", t);
        }
    }

    /** 相机真正生效的曝光参数摘要（回读值）。 */
    private String actualSummary() {
        if (actualIso < 0 && actualExposureNs < 0) return "（尚未回读到）";
        StringBuilder sb = new StringBuilder();
        if (actualIso >= 0) sb.append("ISO ").append(actualIso);
        if (actualExposureNs > 0) {
            if (sb.length() > 0) sb.append("，");
            sb.append("快门 ").append(actualExposureNs / 1000).append("µs");
        }
        if (actualAeMode >= 0) {
            if (sb.length() > 0) sb.append("，");
            sb.append("AE模式 ").append(aeModeName(actualAeMode));
        }
        if (actualFps != null) {
            if (sb.length() > 0) sb.append("，");
            sb.append("帧率 ").append(actualFps.getLower())
                    .append("-").append(actualFps.getUpper());
        }
        return sb.toString();
    }

    private static String aeModeName(int mode) {
        switch (mode) {
            case 0: return "OFF(手动)";
            case 1: return "ON(自动)";
            case 2: return "ON_ALWAYS_FLASH";
            case 3: return "ON_AUTO_FLASH";
            case 4: return "ON_AUTO_FLASH_REDEYE";
            case 5: return "ON_AUTO_FLASH_FRONT";
            default: return String.valueOf(mode);
        }
    }

    /**
     * 组装采集参数。
     *
     * <p><b>两档帧率的曝光策略完全不同，这是实测逼出来的</b>（v1.24）：
     * <ul>
     *   <li><b>30fps 锁相走马灯档</b>：AE 关闭 + 手动短快门 + 手动 ISO。
     *       快门 1/250s 把转动的盘冻住，每一格都最锐利；
     *       曝光量不够时由自动测光流补偿。</li>
     *   <li><b>60fps 连续动画档</b>：<b>必须交给相机自动曝光</b>。
     *       实测 Pixel 7 在 {@code CONTROL_AE_MODE = OFF} 时，
     *       AE 算法停摆、硬件把帧率锁死在 30fps ——
     *       即使 capture request 里明明写着 {@code aeTargetFpsRange = [60,60]}，
     *       相机也只交 30.29fps（成片同样是 30fps）。
     *       换成 AE 自动后相机才真的跑 60fps。</li>
     * </ul>
     */
    private CaptureRequestOptions buildExposureOptions(long exposure, int iso) {
        CaptureRequestOptions.Builder b = new CaptureRequestOptions.Builder();
        if (targetFps == FPS_SMOOTH) {
            // 60fps 档：相机自动曝光。AE 关闭 = 硬件锁 30fps，60fps 档就无从谈起。
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON);
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    new Range<>(targetFps, targetFps));
            return b.build();
        }
        // 30fps 档：AE 关闭 + 手动短快门 + 手动 ISO（原有逻辑）
        b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE,
                CaptureRequest.CONTROL_AE_MODE_OFF);
        b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                new Range<>(targetFps, targetFps));
        b.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, exposure);
        b.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, iso);
        return b.build();
    }

    /**
     * 自动测光：AE 关闭后相机不再自己调亮度，这里取一帧算平均亮度，
     * 反推出合适的曝光量再下发下去，把画面拉到正常亮度。
     *
     * 三处关键设计（v1.13）：
     *  1) 以「曝光总量 = 快门 × ISO」为单位调节，而不是只调 ISO。
     *     旧版只调 ISO，一旦 ISO 顶到传感器上限就没牌了 —— 这正是画面一直暗的原因。
     *     新版按「先加 ISO、到顶再加快门」的顺序分配，尽量保住锐利度。
     *  2) 每次改完参数要等画面真正生效（新的 capture request 生效）才测下一轮。
     *     旧版改完立刻测，测到的是还没生效的旧画面，收敛方向经常是错的。
     *  3) 用开方收敛，避免「调过头→再调回来」来回震荡。
     */
    private void analyzeLuma(@NonNull ImageProxy image) {
        try {
            ImageProxy.PlaneProxy plane = image.getPlanes()[0];
            ByteBuffer buf = plane.getBuffer();
            int w = image.getWidth();
            int h = image.getHeight();
            if (w <= 0 || h <= 0) return;

            int rowStride = plane.getRowStride();
            int pixelStride = plane.getPixelStride();
            // 只取画面中心 60% 区域，避开背景干扰（动画胶在中间）
            int x0 = w / 5, x1 = w * 4 / 5;
            int y0 = h / 5, y1 = h * 4 / 5;
            int stepX = Math.max(1, (x1 - x0) / 32);
            int stepY = Math.max(1, (y1 - y0) / 32);
            long sum = 0;
            int n = 0;
            for (int y = y0; y < y1; y += stepY) {
                int rowBase = y * rowStride;
                for (int x = x0; x < x1; x += stepX) {
                    int idx = rowBase + x * pixelStride;
                    if (idx < 0 || idx >= buf.limit()) continue;
                    sum += buf.get(idx) & 0xFF;
                    n++;
                }
            }
            if (n > 0) onLumaMeasured(sum / n);
        } catch (Throwable t) {
            Diagnostics.error("测光", t);
        } finally {
            try {
                image.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 调整曝光后，等这个时长再采下一帧，避免测到未生效的画面。 */
    private static final long SETTLE_MS = 600;
    private long settleUntilMs = 0;

    private void onLumaMeasured(long luma) {
        // YUV 是 limited range：黑 = 16，白 = 235。换算成 0~255 才好和目标值比。
        int y = (int) Math.round((luma - 16.0) * 255.0 / 219.0);
        y = Math.max(0, Math.min(255, y));
        lastLuma = y;

        // 读数刷新要回主线程（测光跑在后台 executor 上）
        try {
            runOnUiThread(this::updateExpoInfo);
        } catch (Throwable ignored) {
        }

        if (!autoIso || camera == null) return;
        // 收敛后仍持续微调（低频），场景变亮/变暗都能跟上；
        // 但每次调整后要等画面生效，所以由 settleUntilMs 控制节奏。
        if (autoTuneCount >= 30) return;

        // 上一轮刚改过参数，这一帧可能还是旧画面，等它生效
        if (System.currentTimeMillis() < settleUntilMs) return;

        if (y < 8) return;                    // 全黑，测出来的值不可信

        // 档位倍数作用于目标亮度：档位越高，目标越亮
        int targetY = (int) Math.round(TARGET_LUMA * brightnessLevel);
        double ratio = (double) targetY / (double) y;
        if (ratio > 1.0 - EV_TOLERANCE && ratio < 1.0 + EV_TOLERANCE) {
            autoTuneCount++;                 // 达标，保持当前参数
            return;
        }

        // 开方收敛，避免一步调过头
        double tuned = Math.sqrt(ratio);

        long exp = resolveExposureNs();
        int iso = appliedIso;
        int isoMax = maxIso();

        // 顺序：先加 ISO（不牺牲锐利度），ISO 到顶了再加快门
        int wantIso = (int) Math.round(iso * tuned);
        if (ratio > 1.0) {
            // 偏暗：优先抬 ISO
            if (wantIso <= isoMax && wantIso > iso) {
                iso = wantIso;
            } else {
                // ISO 到顶 → 改为加快门（曝光总量随之上升）
                long nextExp = nextExposureUp(exp);
                if (nextExp > 0) {
                    exp = nextExp;
                    // 保持曝光总量对齐目标，重新反推 ISO
                    long wantProduct = (long) (TARGET_EV_PRODUCT * Math.min(1.6, tuned));
                    iso = (int) Math.max(iso, Math.min(isoMax, wantProduct / Math.max(1L, exp)));
                } else {
                    autoTuneCount = 30;
                    Diagnostics.log("测光", "亮度 " + y + " 偏暗，但 ISO 与快门都已到顶，无法再提升");
                    return;
                }
            }
        } else {
            // 偏亮：先降 ISO，ISO 到底再降快门
            if (wantIso >= minIso() && wantIso < iso) {
                iso = wantIso;
            } else {
                long nextExp = nextExposureDown(exp);
                if (nextExp > 0) {
                    exp = nextExp;
                    long wantProduct = (long) (TARGET_EV_PRODUCT * Math.max(0.6, tuned));
                    iso = (int) Math.max(minIso(), Math.min(iso, wantProduct / Math.max(1L, exp)));
                } else {
                    autoTuneCount = 30;
                    Diagnostics.log("测光", "亮度 " + y + " 偏亮，已到最低曝光");
                    return;
                }
            }
        }

        iso = resolveIso(iso);
        if (iso == appliedIso && exp == resolveExposureNs()) {
            autoTuneCount++;                 // 已经是最合理的组合了
            return;
        }

        appliedIso = iso;
        exposureNs = exp;
        autoTuneCount++;
        settleUntilMs = System.currentTimeMillis() + SETTLE_MS;
        Diagnostics.log("测光", "亮度 " + y + " → 快门 " + exp / 1000 + "µs + ISO"
                + iso + "（曝光量 " + evProduct(exp, iso) + "）");

        // 测光闭环也下发同一组参数（AE 关闭下必须手动给快门+ISO），
        // 必须走统一入口 —— 否则它的下发会取消短快门那条，而短快门那条
        // 的旧回调又递归重试，形成互相取消的死循环。
        // 这里 lockDesc 传 null：测光是持续闭环，成功/取消都不记"锁定"，
        // 由短快门下发那条负责产出唯一的锁定日志。
        issueExposureOptions(buildExposureOptions(exp, iso), "自动测光", null);
    }

    /** 本机传感器支持的 ISO 上限。 */
    private int maxIso() {
        try {
            Range<Integer> r = Camera2CameraInfo.from(camera.getCameraInfo())
                    .getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            if (r != null) return r.getUpper();
        } catch (Throwable t) {
            Diagnostics.error("参数-ISO上限", t);
        }
        return 6400;
    }

    /** 本机传感器支持的 ISO 下限。 */
    private int minIso() {
        try {
            Range<Integer> r = Camera2CameraInfo.from(camera.getCameraInfo())
                    .getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            if (r != null) return r.getLower();
        } catch (Throwable t) {
            Diagnostics.error("参数-ISO下限", t);
        }
        return 50;
    }

    /** 下一档更长的快门；已是最长返回 0。 */
    private long nextExposureUp(long cur) {
        for (long v : EXPOSURE_CHOICES_NS) {
            if (v > cur) return v;
        }
        // 预设档位走完了，若还没到拖影上限，继续按 2 倍延长
        if (cur < MAX_AUTO_SHUTTER_NS) {
            long next = cur * 2;
            return next > MAX_AUTO_SHUTTER_NS ? MAX_AUTO_SHUTTER_NS : next;
        }
        return 0;
    }

    /** 下一档更短的快门；已是最短返回 0。 */
    private long nextExposureDown(long cur) {
        for (int i = EXPOSURE_CHOICES_NS.length - 1; i >= 0; i--) {
            if (EXPOSURE_CHOICES_NS[i] < cur) return EXPOSURE_CHOICES_NS[i];
        }
        if (cur > EXPOSURE_CHOICES_NS[0]) return EXPOSURE_CHOICES_NS[0];
        return 0;
    }

    /**
     * 降级档：只锁帧率，曝光交回自动，绝不黑屏。
     *
     * v1.27 修复：旧版只下发 FPS range，**没有把 CONTROL_AE_MODE 设回 ON**。
     * CameraX 的 CaptureRequestOptions 是累积的——之前成功下发的 AE_MODE_OFF
     * 不会因为这次没提它就自动撤销。结果日志写着"降级为自动曝光"，
     * 相机其实还停在 AE 关闭 + 上一次的手动快门/ISO，既不自动也没恢复亮度。
     * 降级必须显式写回 AE_MODE_ON，把手动曝光参数一并交还给相机。
     */
    private void applyFallbackOptions(Camera2CameraControl c2) {
        try {
            exposureGen.incrementAndGet();  // 作废所有在飞的下发，避免它们再触发回调
            CaptureRequestOptions.Builder b = new CaptureRequestOptions.Builder();
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON);
            b.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                    new Range<>(targetFps, targetFps));
            // 直接下发不监听结果：降级是最后兜底，不能再进入重试链。
            c2.setCaptureRequestOptions(b.build());
            Diagnostics.log("参数", "降级完成：AE 已交回自动 + 锁 " + targetFps + "fps");
        } catch (Throwable t) {
            Diagnostics.error("参数-降级", t);
        }
    }

    /** 把目标快门夹到本机传感器支持的范围内。 */
    private long resolveExposureNs() {
        long want = exposureNs > 0 ? exposureNs : TARGET_EXPOSURE_NS;
        try {
            Range<Long> r = Camera2CameraInfo.from(camera.getCameraInfo())
                    .getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
            if (r != null) {
                if (want < r.getLower()) return r.getLower();
                if (want > r.getUpper()) return r.getUpper();
            }
        } catch (Throwable t) {
            Diagnostics.error("参数-快门范围", t);
        }
        return want;
    }

    /** 把目标 ISO 夹到本机传感器支持的范围内。 */
    private int resolveIso(int want) {
        try {
            Range<Integer> r = Camera2CameraInfo.from(camera.getCameraInfo())
                    .getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
            if (r != null) {
                if (want < r.getLower()) return r.getLower();
                if (want > r.getUpper()) return r.getUpper();
            }
        } catch (Throwable t) {
            Diagnostics.error("参数-ISO范围", t);
        }
        return want;
    }

    private void applyFitMode() {
        try {
            if (preview == null) return;
            preview.setScaleType(fitMode == 1
                    ? PreviewView.ScaleType.FILL_CENTER
                    : PreviewView.ScaleType.FIT_CENTER);
        } catch (Throwable t) {
            Diagnostics.error("适配", t);
        }
    }

    // ---------- 录制 ----------
    private void startRecording() {
        if (!bound || videoCapture == null) {
            toast("相机未就绪");
            return;
        }
        // 设备太热时相机会自行降帧（VideoFpsThrottle），录出来就是一段忽快忽慢的片子。
        // 这不是 App 能绕过去的（硬件行为），但**可以提前告诉用户**：
        // 让他先把手机放凉，或者干脆切到 30fps 档。
        int thermal = currentThermalStatus();
        if (thermal >= 3) {
            Diagnostics.log("录制", "设备热状态 " + thermal + "（≥3 为严重），"
                    + "相机会自行降帧，建议先降温或切 30fps");
            if (targetFps == FPS_SMOOTH) {
                setHint("手机发热，60fps 可能掉帧 · 可切 30fps 锁相档", true);
            }
        }
        try {
            MediaStoreOutputOptions options = new MediaStoreOutputOptions.Builder(
                    getContentResolver(), MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                    .setContentValues(buildVideoValues())
                    .build();

            PendingRecording pending = videoCapture.getOutput()
                    .prepareRecording(this, options);

            // 保留唱片声音：必须显式开启音频，否则录出来是哑片
            try {
                pending = pending.withAudioEnabled();
                Diagnostics.log("录制", "音频录制已开启（唱片声音）");
            } catch (Throwable t) {
                Diagnostics.error("录制-音频", t);
                Diagnostics.log("录制", "音频开启失败，降级为无声录制");
            }

            Recording rec = pending.start(ContextCompat.getMainExecutor(this), event -> {
                        if (event instanceof VideoRecordEvent.Start) {
                            Diagnostics.log("录制", "已开始");
                        } else if (event instanceof VideoRecordEvent.Finalize) {
                            VideoRecordEvent.Finalize f = (VideoRecordEvent.Finalize) event;
                            // 结束计时：以 CameraX 报告的实际录制时长为准，比墙上时钟准
                            long recordedMs = 0;
                            try {
                                if (f.getRecordingStats() != null) {
                                    recordedMs = f.getRecordingStats().getRecordedDurationNanos() / 1000000L;
                                }
                            } catch (Throwable t) {
                                Diagnostics.error("录制-取时长", t);
                            }
                            finishTimer(recordedMs);
                            Diagnostics.log("录制", "已结束，错误码=" + f.getError()
                                    + " 输出=" + (f.getOutputResults() != null)
                                    + " 时长=" + formatDuration(recordedMs));
                            if (f.hasError()) {
                                toast("录制失败：" + describeRecordError(f.getError()));
                            } else {
                                Uri saved = null;
                                try {
                                    if (f.getOutputResults() != null) {
                                        saved = f.getOutputResults().getOutputUri();
                                    }
                                } catch (Throwable t) {
                                    Diagnostics.error("录制-取URI", t);
                                }
                                if (saved != null) {
                                    onVideoSaved(saved);
                                } else {
                                    toast("视频已保存到相册");
                                }
                            }
                        }
                    });

            activeRecording = rec;
            recording = true;
            btn.setText("停止");
            if (replayBar != null) replayBar.setVisibility(View.GONE);
            setHint("录制中 · 正在录入唱片声音", false);
            startTimer();
            Diagnostics.log("录制", "状态切换为录制中");
        } catch (Throwable t) {
            Diagnostics.error("录制", t);
            toast("开始录制失败：" + shortError(t));
        }
    }

    // ---------- 录制计时 ----------
    /**
     * 开始计时：录制过程中每 200ms 刷新一次画面顶部的时长码。
     * 用 SystemClock.elapsedRealtime 而不是 currentTimeMillis，
     * 免得用户改系统时间把时长算歪。
     */
    private void startTimer() {
        recordStartMs = android.os.SystemClock.elapsedRealtime();
        if (timer != null) {
            timer.setVisibility(View.VISIBLE);
            timer.setText("00:00");
        }
        timerHandler.removeCallbacks(timerTick);
        timerHandler.post(timerTick);
        Diagnostics.log("计时", "计时开始");
    }

    /**
     * 录制结束：定格时长码。
     * recordedMs 是 CameraX 报告的真实录制时长（毫秒）；拿不到时退回墙上时钟差值。
     */
    private void finishTimer(long recordedMs) {
        timerHandler.removeCallbacks(timerTick);
        if (recordedMs <= 0) {
            recordedMs = recordStartMs > 0
                    ? (android.os.SystemClock.elapsedRealtime() - recordStartMs) : 0;
        }
        if (recordedMs < 0) recordedMs = 0;
        if (timer != null) {
            timer.setVisibility(View.VISIBLE);
            timer.setText(formatDuration(recordedMs));
        }
        lastDurationText = formatDuration(recordedMs);
        recordStartMs = 0;
        Diagnostics.log("计时", "最终时长 " + formatDuration(recordedMs));
    }

    /** 刷新时长码。录制中走实时差值；停止后定格。 */
    private void updateTimer() {
        if (timer == null) return;
        if (recordStartMs <= 0) return;
        long ms = android.os.SystemClock.elapsedRealtime() - recordStartMs;
        if (ms < 0) ms = 0;
        timer.setText(formatDuration(ms));
    }

    /** 毫秒 → mm:ss（超过一小时用 h:mm:ss）。 */
    private static String formatDuration(long ms) {
        long totalSec = ms / 1000;
        long h = totalSec / 3600;
        long m = (totalSec % 3600) / 60;
        long s = totalSec % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    /**
     * 把 CameraX 的录制错误码翻译成人话。
     *
     * <p>常量取自 {@code androidx.camera.video.VideoRecordEvent.Finalize}：
     * 0=NONE 1=UNKNOWN 2=FILE_SIZE_LIMIT 3=INSUFFICIENT_STORAGE 4=SOURCE_INACTIVE
     * 5=INVALID_OUTPUT_OPTIONS 6=ENCODING_FAILED 7=RECORDER_ERROR
     * 8=NO_VALID_DATA 9=DURATION_LIMIT 10=GARBAGE_COLLECTED。
     *
     * <p>8 是最需要说人话的一个：它表示<b>相机一个有效帧都没送出来</b>，
     * 最常见的原因就是「本机不支持当前帧率档」（v1.25 在小米机上实测到的）。
     */
    private static String describeRecordError(int code) {
        switch (code) {
            case 1:
                return "未知错误，请重试";
            case 2:
                return "文件超出大小限制";
            case 3:
                return "存储空间不足";
            case 4:
                return "相机会话已断开，请重试";
            case 5:
                return "输出参数无效（本机可能不支持当前分辨率）";
            case 6:
                return "编码失败（本机可能不支持当前分辨率或码率）";
            case 7:
                return "录制器异常，请重试";
            case 8:
                return "相机没有输出画面（本机可能不支持当前帧率档，或相机被其他应用占用）";
            case 9:
                return "超过单段时长限制";
            case 10:
                return "录制被系统回收";
            default:
                return "错误码 " + code;
        }
    }

    private ContentValues buildVideoValues() {
        ContentValues cv = new ContentValues();
        String name = "画胶_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss",
                Locale.getDefault()).format(new java.util.Date()) + ".mp4";
        cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        cv.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            cv.put(MediaStore.Video.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + "/画胶相机");
        }
        return cv;
    }

    // ---------- 回看 ----------
    /**
     * 拍完一段：立刻弹出回放界面。
     *
     * v1.20 的改动：以前拍完只在底部多一个缩略图，还得再点一下才看得到，
     * 分享更是完全没有入口。现在拍完直接进回放层 —— 用户的第一诉求就是
     * 「看看刚拍的」和「发出去」，这两件事在同一个界面里一次做完。
     */
    private void onVideoSaved(Uri uri) {
        lastVideoUri = uri;
        Diagnostics.log("回看", "已保存 " + uri);

        Bitmap thumb = loadThumbnail(uri);
        if (thumb != null) {
            addReplayItem(uri, thumb, lastDurationText);
        } else {
            // 取不到缩略图也要照样弹回放，不能因为一张图就把播放入口卡住
            Diagnostics.log("回看", "缩略图没取到，直接进回放");
        }

        playVideo(uri, true);
        setHint("已拍摄 · 回放里可以分享到社交平台", false);

        // 后台预热分享副本：等用户真的按「分享」时通常已经备好，点一下就弹面板。
        // 这里不传回调，纯粹是预热。
        prepareShareCopy(uri, null);
    }

    /** 往回看条里加一个缩略图，新的永远排在最前。 */
    private void addReplayItem(Uri uri, Bitmap thumb) {
        addReplayItem(uri, thumb, null);
    }

    /**
     * 往回看条里加一个缩略图，新的永远排在最前。
     * durationText 非空时在缩略图右下角叠一个时长角标（如 00:12）。
     */
    private void addReplayItem(Uri uri, Bitmap thumb, String durationText) {
        try {
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(thumb);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackgroundResource(R.drawable.round_btn);
            iv.setContentDescription("回看视频");
            iv.setOnClickListener(v -> playVideo(uri));

            FrameLayout holder = new FrameLayout(this);
            FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(64), dp(64));
            holder.addView(iv, ivLp);

            if (durationText != null && !durationText.isEmpty()) {
                TextView badge = new TextView(this);
                badge.setText(durationText);
                badge.setTextColor(0xFFFFFFFF);
                badge.setTextSize(10f);
                badge.setGravity(android.view.Gravity.CENTER);
                badge.setBackgroundResource(R.drawable.badge_bg);
                FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT);
                bLp.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.END;
                bLp.rightMargin = dp(2);
                bLp.bottomMargin = dp(2);
                holder.addView(badge, bLp);
            }

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(64), dp(64));
            lp.setMarginEnd(dp(8));
            holder.setLayoutParams(lp);
            holder.setOnClickListener(v -> playVideo(uri));

            replayList.addView(holder, 0, lp);
            while (replayList.getChildCount() > 12) {
                replayList.removeViewAt(replayList.getChildCount() - 1);
            }
            replayBar.setVisibility(View.VISIBLE);
        } catch (Throwable t) {
            Diagnostics.error("回看-加缩略图", t);
        }
    }

    /**
     * App 重启后，把相册里这个 App 拍过的视频恢复进回看条，
     * 免得每次都得切出去到相册里翻。
     */
    private void loadRecentVideos() {
        try {
            if (ioExecutor == null || ioExecutor.isShutdown()) return;
            ioExecutor.execute(() -> {
                try {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
                    Uri collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
                    String[] proj = {MediaStore.Video.Media._ID};
                    String sel = "(" + MediaStore.Video.Media.RELATIVE_PATH + " LIKE ? OR "
                            + MediaStore.Video.Media.RELATIVE_PATH + " LIKE ?)";
                    // v1.31 改名「画胶相机」：新录像存 Movies/画胶相机；
                    // 旧名目录 Movies/动画胶相机 里的历史录像也要继续进回看条，不能升级后就消失。
                    String[] args = {"%" + "画胶相机" + "%", "%" + "动画胶相机" + "%"};
                    String order = MediaStore.Video.Media.DATE_ADDED + " DESC";

                    java.util.ArrayList<Uri> found = new java.util.ArrayList<>();
                    try (android.database.Cursor c = getContentResolver()
                            .query(collection, proj, sel, args, order)) {
                        if (c == null) return;
                        int idx = c.getColumnIndex(MediaStore.Video.Media._ID);
                        while (c.moveToNext() && found.size() < 6) {
                            long id = c.getLong(idx);
                            found.add(android.content.ContentUris
                                    .withAppendedId(collection, id));
                        }
                    }
                    if (found.isEmpty()) return;
                    Diagnostics.log("回看", "恢复历史 " + found.size() + " 段");

                    // 倒着加（最旧先加到最前），最终最新的排在最前面
                    for (int i = found.size() - 1; i >= 0; i--) {
                        Uri u = found.get(i);
                        Bitmap bmp = loadThumbnail(u);
                        if (bmp == null) continue;
                        final Uri uu = u;
                        final Bitmap bb = bmp;
                        runOnUiThread(() -> addReplayItem(uu, bb));
                    }
                } catch (Throwable t) {
                    Diagnostics.error("回看-历史", t);
                }
            });
        } catch (Throwable t) {
            Diagnostics.error("回看-历史调度", t);
        }
    }

    /** 取视频首帧当缩略图。 */
    private Bitmap loadThumbnail(Uri uri) {
        MediaMetadataRetriever mmr = null;
        try {
            mmr = new MediaMetadataRetriever();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                mmr.setDataSource(this, uri);
            } else {
                mmr.setDataSource(this, uri);
            }
            return mmr.getFrameAtTime(0,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
        } catch (Throwable t) {
            Diagnostics.error("回看-取帧", t);
            return null;
        } finally {
            try {
                if (mmr != null) mmr.release();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 在 App 内播放。 */
    private void playVideo(Uri uri) {
        playVideo(uri, false);
    }

    /**
     * 在 App 内播放。
     *
     * @param justRecorded true 表示这是刚拍完的那一段（标题和分享按钮的措辞不一样）
     */
    private void playVideo(Uri uri, boolean justRecorded) {
        try {
            currentReplayUri = uri;
            replayVideo.setVideoURI(uri);
            replayVideo.setOnPreparedListener(mp -> {
                mp.setLooping(false);
                mp.start();
            });
            replayVideo.setOnErrorListener((mp, what, extra) -> {
                Diagnostics.error("回看-播放", new RuntimeException(
                        "MediaPlayer what=" + what + " extra=" + extra));
                toast("这个视频播不了");
                closeReplay();
                return true;
            });
            // 播放时把主界面的拍摄按钮收起来：Material 主题下 Button 自带 elevation，
            // 即使全屏层在布局上更靠后，按钮仍会盖在上面压住「关闭」。
            if (btn != null) btn.setVisibility(View.INVISIBLE);
            if (replayBar != null) replayBar.setVisibility(View.GONE);
            if (navBar != null) navBar.setVisibility(View.GONE);
            replayOverlay.setVisibility(View.VISIBLE);
            replayOverlay.bringToFront();
            if (justRecorded) {
                String d = lastDurationText;
                replayTitle.setText(d != null && !d.isEmpty()
                        ? "刚拍好的 · " + d : "刚拍好的视频");
            } else {
                replayTitle.setText("回看");
            }
            // 有视频可分享时分享键才可用
            if (replayShare != null) {
                replayShare.setEnabled(uri != null);
                replayShare.setAlpha(uri != null ? 1f : 0.55f);
            }
            replayVideo.start();
        } catch (Throwable t) {
            Diagnostics.error("回看-播放", t);
            toast("播放失败");
        }
    }

    /** 关闭播放，回到实时取景。 */
    private void closeReplay() {
        try {
            replayVideo.stopPlayback();
        } catch (Throwable ignored) {
        }
        replayOverlay.setVisibility(View.GONE);
        if (navBar != null) navBar.setVisibility(View.VISIBLE);
        // v2.2：快门按钮就是导航栏中间格，不能再无条件显示。
        // 如果在「我的」页打开回看，关闭后仍应停在「我的」，中间格还是普通导航项。
        updateNavState();
        // 把底部缩略图条还回来。
        // v1.20 修：以前播放时把缩略图条藏了，关闭后没还回去，
        // 于是「拍完 → 回看 → 关闭」走一圈下来，缩略图条就永远消失了。
        if (replayBar != null && replayList != null && replayList.getChildCount() > 0) {
            replayBar.setVisibility(View.VISIBLE);
        }
    }

    // ---------- 分享 ----------
    /**
     * 分享当前回放层里的这一段视频：调起系统分享面板，
     * 让用户选微信/微博/小红书等本机已装的应用发出去。
     *
     * 关键点是**授权**：Android 7 以后不能把 file:// 交给外部应用，
     * 必须用 content:// URI 并附带临时读授权，否则对方拿到的就是空文件。
     */
    private void shareVideo() {
        final Uri src = currentReplayUri;
        if (src == null) {
            toast("没有可分享的视频");
            return;
        }
        // 副本已经备好（拍完就预热了）→ 立即弹面板，零等待
        if (shareCopyReady(src)) {
            launchShare(shareReadyUri);
            return;
        }
        // 还没备好：现备，备好再弹
        setShareBusy(true);
        toast("正在准备视频…");
        prepareShareCopy(src, (source, ready) -> {
            setShareBusy(false);
            if (ready == null) {
                toast("准备失败，可以从相册里分享");
                return;
            }
            launchShare(ready);
        });
    }

    /** 分享键的忙碌态：按下去以后置灰，免得连点弹出一堆面板。 */
    private void setShareBusy(boolean busy) {
        if (replayShare == null) return;
        try {
            replayShare.setEnabled(!busy);
            replayShare.setAlpha(busy ? 0.55f : 1f);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 副本是不是正好是这一段、而且文件还在。
     *
     * 还要看文件在不在：cacheDir 会被系统在空间紧张时清掉，
     * 留着 URI 不用、实际文件没了的话，分享出去对方会收到「文件不存在」。
     */
    private boolean shareCopyReady(Uri source) {
        if (shareReadyUri == null || shareReadySource == null) return false;
        if (!source.equals(shareReadySource)) return false;
        try {
            File f = shareReadyFile;
            return f != null && f.exists() && f.length() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 备一份可分享的副本。
     *
     * 为什么不把相册里的 MediaStore URI 直接交出去：
     * 那样能不能读到，取决于接收方自己有没有读媒体权限 ——
     * 微信/微博在部分机型上会拿到 0 字节的文件。复制一份由本 App 自己授权，
     * 接收方一定能读到内容。
     *
     * 拷贝在后台线程做，副本固定一个文件名（每次覆盖），不会越攒越多。
     *
     * @param onDone 备好后的回调（ready 为 null 表示失败），可为 null（纯粹预热）
     */
    private void prepareShareCopy(final Uri source, final ShareCallback onDone) {
        if (source == null) return;
        if (shareCopyReady(source)) {
            if (onDone != null) onDone.onShareReady(source, shareReadyUri);
            return;
        }
        if (onDone != null) shareWaiters.add(new PendingShare(source, onDone));
        // 同一个源已经在队列里，别重复拷贝
        if (source.equals(sharePendingSource)) return;
        sharePendingSource = source;
        try {
            ioExecutor.execute(() -> {
                File file = null;
                try {
                    file = copyForShare(source);
                } catch (Throwable t) {
                    Diagnostics.error("分享-备副本", t);
                }
                finishShareCopy(file, source);
            });
        } catch (Throwable t) {
            Diagnostics.error("分享-调度", t);
            sharePendingSource = null;
            runOnUiThread(() -> {
                setShareBusy(false);
                toast("准备失败：" + shortError(t));
            });
        }
    }

    /** 拷贝原视频到 cacheDir/share/，返回副本文件。 */
    private File copyForShare(Uri source) throws java.io.IOException {
        File dir = new File(getCacheDir(), "share");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new java.io.IOException("建缓存目录失败");
        }
        // 文件名带上源的指纹：不同视频各占一个文件，
        // 不会出现「B 的拷贝把 A 的副本盖掉、A 的等待者醒来拿到 B 的内容」。
        String tag = Integer.toHexString(source.toString().hashCode());
        File dst = new File(dir, SHARE_FILE_PREFIX + tag + ".mp4");
        long total = 0;
        try (java.io.InputStream in = getContentResolver().openInputStream(source);
             java.io.OutputStream out = new java.io.FileOutputStream(dst)) {
            if (in == null) throw new java.io.IOException("打不开原视频");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                total += n;
            }
            out.flush();
        }
        if (total <= 0) throw new java.io.IOException("原视频是空的");
        cleanupShareDir(dir);
        Diagnostics.log("分享", "副本已就绪 " + (total >> 10) + "KB");
        return dst;
    }

    /**
     * 分享目录只留最近几个副本，多了从最旧的开始删。
     *
     * 不立刻删光，是为了给正在进行的分享留余量 ——
     * 微信可能还在读上一个副本，删太早它就报「文件不存在」。
     */
    private void cleanupShareDir(File dir) {
        try {
            File[] fs = dir.listFiles();
            if (fs == null || fs.length <= SHARE_CACHE_KEEP) return;
            java.util.Arrays.sort(fs, (a, b) ->
                    Long.compare(a.lastModified(), b.lastModified()));
            for (int i = 0; i < fs.length - SHARE_CACHE_KEEP; i++) {
                try {
                    fs[i].delete();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            Diagnostics.error("分享-清理副本", t);
        }
    }

    /**
     * 这一份备完了：记账 + 只通知「自己要的就是这一份」的等待者。
     *
     * 这里必须按源来对账 —— 队列里可能同时排着好几段视频，
     * 早先写过一版「备完就把结果广播给所有等待者」，
     * 结果 A 段备完会把 B 段的等待者也叫醒，B 段分享出去的是 A 的内容。
     */
    private void finishShareCopy(final File file, final Uri source) {
        runOnUiThread(() -> {
            if (source.equals(sharePendingSource)) sharePendingSource = null;
            Uri ready = null;
            if (file != null) {
                try {
                    ready = androidx.core.content.FileProvider.getUriForFile(this,
                            getPackageName() + ".fileprovider", file);
                    shareReadyUri = ready;
                    shareReadySource = source;
                    shareReadyFile = file;
                } catch (Throwable t) {
                    Diagnostics.error("分享-授权", t);
                    ready = null;
                }
            }
            if (ready == null && source.equals(shareReadySource)) {
                // 这一份没备成，作废它（免得分享到上一段）
                shareReadyUri = null;
                shareReadySource = null;
                shareReadyFile = null;
            }

            java.util.List<PendingShare> remaining = new java.util.ArrayList<>();
            for (PendingShare p : shareWaiters) {
                if (p.source.equals(source)) {
                    // 刚备完的就是它要的：ready 为 null 表示失败
                    notifyShare(p, ready);
                } else if (shareReadyUri != null && p.source.equals(shareReadySource)) {
                    // 它要的那份早就备好了
                    notifyShare(p, shareReadyUri);
                } else {
                    remaining.add(p);   // 还没轮到它，继续等
                }
            }
            shareWaiters.clear();
            shareWaiters.addAll(remaining);
        });
    }

    private void notifyShare(PendingShare p, Uri ready) {
        try {
            if (p.callback != null) p.callback.onShareReady(p.source, ready);
        } catch (Throwable t) {
            Diagnostics.error("分享-回调", t);
        }
    }

    /** 调起系统分享面板。 */
    private void launchShare(Uri uri) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("video/mp4");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, "画胶");
            // 同时挂 ClipData：部分接收方只认 ClipData 里的授权，
            // 光放 EXTRA_STREAM 会拿到「文件不存在」的报错
            send.setClipData(ClipData.newRawUri("画胶视频", uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

            Intent chooser = Intent.createChooser(send, "发布到社交媒体");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            // 分享面板会盖住 App，视频先暂停，免得唱片声在旁边一直响
            shareSheetOpen = true;
            try {
                if (replayVideo != null) replayVideo.pause();
            } catch (Throwable ignored) {
            }
            startActivity(chooser);
            Diagnostics.log("分享", "已调起系统分享面板 " + uri);
        } catch (android.content.ActivityNotFoundException e) {
            Diagnostics.error("分享-没有接收方", e);
            toast("没找到能分享的应用");
        } catch (Throwable t) {
            Diagnostics.error("分享", t);
            toast("分享失败：" + shortError(t));
        }
    }

    private void stopRecording() {
        if (!recording) return;
        recording = false;
        btn.setText("拍摄");
        setHint("正在保存…", false);
        if (replayBar != null) replayBar.setVisibility(View.GONE);
        try {
            if (activeRecording != null) {
                activeRecording.stop();
                activeRecording = null;
            }
            Diagnostics.log("录制", "已请求停止");
        } catch (Throwable t) {
            Diagnostics.error("录制", t);
            toast("停止失败：" + shortError(t));
        }
    }

    // ---------- 菜单 ----------
    @Override
    public void onClick(View v) {
        if (v == btn) {
            if (recording) stopRecording();
            else startRecording();
        } else if (v == hint) {
            // 未同意隐私政策时，提示条就是「重新同意」的入口 ——
            // 用户拒绝后不能是死路，得有明确的下一步。
            if (!PrivacyGate.isAgreed(this)) {
                requestConsentAgain();
                return;
            }
            retry();
        } else if (v == menuBtn) {
            if (!recording) showMenu();
        } else if (v.getId() == R.id.replay_close) {
            closeReplay();
        } else if (v.getId() == R.id.replay_share) {
            shareVideo();
        } else if (v.getId() == R.id.guide_mode_full) {
            setGuideMode(DiscMath.Mode.FULL);
        } else if (v.getId() == R.id.guide_mode_half) {
            setGuideMode(DiscMath.Mode.HALF);
        } else if (v.getId() == R.id.guide_mode_quarter) {
            setGuideMode(DiscMath.Mode.QUARTER);
        } else if (v.getId() == R.id.fps_btn) {
            setTargetFps(targetFps == FPS_SMOOTH ? FPS_LOCKED : FPS_SMOOTH);
        }
    }

    // ---------- 唱片取景框 ----------

    /** 切换取景模式：整圆 / 半圆 / 四分之一圆。 */
    private void setGuideMode(DiscMath.Mode mode) {
        if (mode == null) return;
        guideMode = mode;
        prefs.edit().putInt(K_GUIDE_MODE, mode.ordinal()).apply();
        applyGuide();
    }

    /**
     * 切换帧率档：60（连续动画）↔ 30（锁相走马灯）。
     *
     * <p><b>为什么必须给两档</b>（v1.24 诊断实测）：
     * 33⅓ 转/分的唱片一圈 54 格。30fps 每帧 33.3ms，正好推进一格 ——
     * 这对<b>纯黑胶 / 等分纹样</b>是好事，每帧跳一格，走马灯效果成立。
     * 但画面上只要有沿圆周 54 等分重复的纹样（彩色贴纸、图案盘、密集沟槽），
     * 每帧都会转回原位，看起来<b>纹丝不动</b>，这就是频闪混叠。
     *
     * <p>实测数据：相邻两帧最佳对齐角仅 0.10°、NCC 0.97，
     * 而唱片实际转了 6.67° —— 纹样确实锁死了。
     *
     * <p>60fps 每帧转 3.33°（半格），纹样每帧错开半格，不再锁相，
     * 连续动画才看得见。所以 60fps 是默认档，30fps 留给追求走马灯质感的用户。
     */
    private void setTargetFps(int fps) {
        if (fps == targetFps) return;
        if (recording) {
            setHint("录制中不能切换帧率", true);
            return;
        }
        // v1.25：切换前先跟设备能力对账。
        // 在「最高只支持 30fps」的机型上切到 60fps，相机不会报错而是不产帧 ——
        // 用户看到的是黑屏 + 录制直接失败（错误码 8）。所以这里直接拦住。
        if (deviceMaxFps > 0 && fps > deviceMaxFps) {
            toast("本机相机最高只支持 " + deviceMaxFps + "fps");
            setHint("本机最高 " + deviceMaxFps + "fps，无法使用 " + fps + "fps 档", true);
            return;
        }
        targetFps = fps;
        prefs.edit().putInt(K_FPS, fps).apply();
        updateFpsBtn();
        Diagnostics.log("帧率", "切换到 " + fps + "fps，重建相机会话");
        setHint(fps == FPS_SMOOTH
                ? "60fps · 连续动画 · 曝光交给相机自动"
                : "30fps · 锁相走马灯 · 手动 1/250s 短快门", false);
        // 帧率写在 capture request 里，必须重建 Preview + VideoCapture 才生效
        retry();
    }

    /** 刷新帧率按钮上的文字。 */
    private void updateFpsBtn() {
        if (fpsBtn == null) return;
        if (targetFps == FPS_SMOOTH) {
            fpsBtn.setText("60fps · 连续动画");
        } else {
            fpsBtn.setText("30fps · 锁相走马灯");
        }
        // 本机撑不住 60fps 时，在按钮上直接标出来（v1.25）
        if (deviceMaxFps > 0 && deviceMaxFps < FPS_SMOOTH && targetFps != FPS_SMOOTH) {
            fpsBtn.setText("30fps · 锁相走马灯（本机无 60fps）");
        }
    }

    /**
     * 应用取景框状态。
     *
     * <p>开关关掉时只保留开关本身，取景画面保持干净；打开时叠上取景框、
     * 唱片圆心锚点，并把「视野 / 焦段 / 该放多远」的读数显示在右侧面板。
     */
    private void applyGuide() {
        if (guideOverlay == null) return;
        boolean on = guideSwitch != null && guideSwitch.isChecked();

        guideOverlay.setMode(guideMode);
        guideOverlay.setVisibility(on ? View.VISIBLE : View.GONE);
        if (guideBody != null) {
            guideBody.setVisibility(on ? View.VISIBLE : View.GONE);
        }

        if (guideModeFull != null) {
            guideModeFull.setSelected(guideMode == DiscMath.Mode.FULL);
            guideModeHalf.setSelected(guideMode == DiscMath.Mode.HALF);
            guideModeQuarter.setSelected(guideMode == DiscMath.Mode.QUARTER);
        }

        // 换模式就换焦段：三种模式对应三种视野。
        // 只有开着取景框才自动变焦 —— 取景框关了就应该给最宽的视野，
        // 不然白白把传感器裁一刀，画质变差、看得还更少。
        updateGuideGeometry();
        if (on) {
            applyGuideZoom();
        } else {
            resetZoom();
        }
        updateGuideInfo();
    }

    /** 复位到 1×：取景框关闭时不要留着之前的数码变焦。 */
    private void resetZoom() {
        if (camera == null) return;
        try {
            camera.getCameraControl().setZoomRatio(1f);
            Diagnostics.log("取景框", "取景框已关闭，变焦复位 1×");
        } catch (Throwable t) {
            Diagnostics.error("取景框-复位变焦", t);
        }
    }

    /** 刷新右侧读数。变焦倍率变了也要刷新（距离建议随焦段变）。 */
    private void updateGuideInfo() {
        if (guideInfo == null) return;
        boolean on = guideSwitch != null && guideSwitch.isChecked();
        if (!on) {
            guideInfo.setText("开启后显示取景框与距离读数");
            return;
        }
        try {
            guideInfo.setText(DiscMath.summary(guideMode, discMm, distMm, focal35,
                    currentZoom, DiscMath.frameFactor(videoAspect, sensorAspect)));
        } catch (Throwable t) {
            // 读数只是辅助信息，格式化出错也不能让 App 崩掉
            guideInfo.setText("整圆 · 远景\n距离  约40cm");
            Diagnostics.error("取景框-读数", t);
        }
    }

    /**
     * 长按任一模式按钮：显示/隐藏右侧详细信息面板（v1.28）。
     *
     * <p>平时主界面只留三个圆形图标按钮（纵向、靠右边缘），不显示文字读数；
     * 长按才展开取景框开关、帧率档和焦段/距离读数。展开时顺带刷新一次读数，
     * 保证里面显示的是当前模式/焦段下的最新值。
     */
    private void toggleGuideDetail() {
        if (guideDetail == null) return;
        boolean show = guideDetail.getVisibility() != View.VISIBLE;
        guideDetail.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            updateGuideInfo();
            Diagnostics.log("取景框", "长按模式按钮：显示详细信息面板");
        } else {
            Diagnostics.log("取景框", "再次长按：收起详细信息面板");
        }
    }

    /**
     * 读相机 1× 时的 35mm 等效焦距。
     *
     * <p>等效焦距 = 实际焦距 × 36 ÷ 传感器物理宽度。
     * 这是「取景框能算出距离」的前提：不知道焦段就算不出视野宽。
     */
    private void readFocalLength() {
        try {
            Camera2CameraInfo info = Camera2CameraInfo.from(camera.getCameraInfo());
            float[] focals = info.getCameraCharacteristic(
                    CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            android.util.SizeF sensor = info.getCameraCharacteristic(
                    CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            if (focals != null && focals.length > 0 && sensor != null && sensor.getWidth() > 0) {
                focal35 = focals[0] * DiscMath.SENSOR_35MM / sensor.getWidth();
                // 传感器长宽比：竖屏时横向只能看到短边那一条，裁切系数由它决定
                if (sensor.getHeight() > 0) {
                    sensorAspect = (double) sensor.getHeight() / (double) sensor.getWidth();
                }
                Diagnostics.log("镜头", "等效焦距 " + Math.round(focal35) + "mm（实际 "
                        + focals[0] + "mm，传感器 " + fmtMm(sensor.getWidth())
                        + "×" + fmtMm(sensor.getHeight()) + "mm）");
            }
        } catch (Throwable t) {
            Diagnostics.log("镜头", "读不到焦距，按 25mm 估算");
        }
    }

    private static String fmtMm(float v) {
        return String.format(Locale.CHINA, "%.1f", v);
    }

    /**
     * 读取取景流与录像流的实际分辨率，换算成竖屏长宽比。
     *
     * <p>这两个比例决定三件事：框线画在哪（取景流比例）、
     * 录像的真实取景范围（录像流比例）、以及「裁切系数」取谁。
     * CameraX 会把预览流的比例对齐到录像流，但不同机型不一定，
     * 所以运行时读一次最保险，读不到就退回 16:9。
     */
    private void readStreamAspects(Preview previewUseCase) {
        try {
            android.util.Size sz = previewUseCase.getResolutionInfo().getResolution();
            if (sz != null && sz.getWidth() > 0 && sz.getHeight() > 0) {
                previewAspect = portraitAspect(sz.getWidth(), sz.getHeight());
            }
        } catch (Throwable t) {
            Diagnostics.log("取景框", "读不到取景流分辨率，按 16:9 估");
        }
        try {
            if (videoCapture != null) {
                android.util.Size sz = videoCapture.getResolutionInfo().getResolution();
                if (sz != null && sz.getWidth() > 0 && sz.getHeight() > 0) {
                    videoAspect = portraitAspect(sz.getWidth(), sz.getHeight());
                }
            }
        } catch (Throwable t) {
            Diagnostics.log("取景框", "读不到录像流分辨率，按 16:9 估");
        }
        Diagnostics.log("取景框", "画面比例：取景 " + fmtAspect(previewAspect)
                + "，录像 " + fmtAspect(videoAspect)
                + "，传感器 " + fmtAspect(sensorAspect)
                + "，横向裁切系数 " + fmtAspect(DiscMath.frameFactor(videoAspect, sensorAspect)));
    }

    /** 竖屏长宽比 = 短边 ÷ 长边（不关心设备把流报成横还是竖）。 */
    private static double portraitAspect(int w, int h) {
        int a = Math.min(w, h);
        int b = Math.max(w, h);
        return b <= 0 ? 1.0 : (double) a / (double) b;
    }

    private static String fmtAspect(double a) {
        return String.format(Locale.CHINA, "%.3f", a);
    }

    /**
     * 把框线对准「真正的取景画面」，并按视野模型算出唱片半径。
     *
     * <p>PreviewView 是 fitCenter：16:9 的取景流放进 20:9 的屏幕后上下各留一条黑边，
     * 真正的画面只占中间一块。框线必须按这块区域算，否则弧线整体错位，
     * 用户照着框线对距离永远对不准。
     */
    private void updateGuideGeometry() {
        if (guideOverlay == null || preview == null) return;
        int vw = preview.getWidth();
        int vh = preview.getHeight();
        if (vw <= 0 || vh <= 0) return;

        float a = (float) previewAspect;
        float cw;
        float ch;
        if (vw / (float) vh > a) {
            // 画面比视图窄 → 左右留黑边
            ch = vh;
            cw = vh * a;
        } else {
            // 画面比视图高 → 上下留黑边
            cw = vw;
            ch = vw / a;
        }
        float left = (vw - cw) / 2f;
        float top = (vh - ch) / 2f;
        guideContent.set(left, top, left + cw, top + ch);
        guideOverlay.setContentRect(guideContent);

        // 唱片半径占画面宽度的比例：正常就是 1/(2×viewRatio)；
        // 只有取景流与录像流比例不一致时才需要修正
        double rRatio = DiscMath.guideRadiusRatio(guideMode);
        double kPreview = DiscMath.frameFactor(previewAspect, sensorAspect);
        double kVideo = DiscMath.frameFactor(videoAspect, sensorAspect);
        if (kPreview > 0.01 && kVideo > 0.01) {
            rRatio = rRatio * kVideo / kPreview;
        }
        guideOverlay.setRadiusRatio((float) rRatio);

        // 几何变了才记日志，免得布局变化刷屏
        String sig = Math.round(cw) + "x" + Math.round(ch) + "@" + Math.round(left)
                + "," + Math.round(top) + "/" + String.format(Locale.CHINA, "%.3f", rRatio)
                + "/" + guideMode.label;
        if (!sig.equals(lastGuideGeom)) {
            lastGuideGeom = sig;
            Diagnostics.log("取景框", "画面区域 " + Math.round(cw) + "×" + Math.round(ch)
                    + "（视口 " + vw + "×" + vh + "，起点 " + Math.round(left) + "," + Math.round(top)
                    + "），唱片半径 " + String.format(Locale.CHINA, "%.2f", rRatio) + "×画面宽");
        }
    }

    /** 监听实际变焦倍率：用户自己捏合缩放后，距离建议要跟着变。 */
    private void observeZoom() {
        try {
            camera.getCameraInfo().getZoomState().observe(this, zs -> {
                if (zs == null) return;
                currentZoom = zs.getZoomRatio();
                maxZoom = zs.getMaxZoomRatio();
                updateGuideInfo();
                if (!zoomPrimed) {
                    // 第一次拿到 ZoomState 才知道设备变焦上限，这时才好把目标倍率夹进合法范围
                    zoomPrimed = true;
                    applyGuideZoom();
                }
            });
        } catch (Throwable t) {
            Diagnostics.error("取景框-监听变焦", t);
        }
    }

    /**
     * 按当前模式把变焦设到「能拍到这个视野」的倍率。
     *
     * <p>设备变焦能力不够时不动镜头，改由面板提示「手机该放多远」——
     * 把手机拿近/拿远比数字裁剪更能保住画质。
     */
    private void applyGuideZoom() {
        if (camera == null) return;
        try {
            double ff = DiscMath.frameFactor(videoAspect, sensorAspect);
            double need = DiscMath.zoomNeeded(guideMode, discMm, distMm, focal35, ff);
            double max = maxZoom > 1.0 ? maxZoom : 1.0;
            double target = Math.min(max, Math.max(1.0, need));
            camera.getCameraControl().setZoomRatio((float) target);
            Diagnostics.log("取景框", guideMode.label + " 需要 "
                    + String.format(Locale.CHINA, "%.2f", need) + "×，设备上限 "
                    + String.format(Locale.CHINA, "%.1f", max)
                    + "×，设定 " + String.format(Locale.CHINA, "%.2f", target) + "×");
        } catch (Throwable t) {
            Diagnostics.error("取景框-变焦", t);
        }
    }

    /** 菜单里的「唱片框线说明」。 */
    private void showGuideHelp() {
        try {
            new AlertDialog.Builder(this)
                    .setTitle("取景框说明")
                    .setMessage(DiscMath.explanation())
                    .setPositiveButton("知道了", null)
                    .show();
        } catch (Throwable t) {
            toast("说明页打不开：" + shortError(t));
        }
    }

    /** 回看时按返回键先关掉播放，而不是直接退出 App。 */
    private void setupBackHandler() {
        try {
            getOnBackPressedDispatcher().addCallback(this,
                    new androidx.activity.OnBackPressedCallback(true) {
                        @Override
                        public void handleOnBackPressed() {
                            if (detailOverlay != null
                                    && detailOverlay.getVisibility() == View.VISIBLE) {
                                closeDetail();
                            } else if (replayOverlay != null
                                    && replayOverlay.getVisibility() == View.VISIBLE) {
                                closeReplay();
                            } else if (mineSelecting && currentTab == TAB_MINE) {
                                exitSelectionMode();
                            } else if (currentTab == TAB_CAMERA || currentTab == TAB_MINE) {
                                switchTab(TAB_HOME);
                            } else {
                                setEnabled(false);
                                getOnBackPressedDispatcher().onBackPressed();
                            }
                        }
                    });
        } catch (Throwable t) {
            Diagnostics.error("返回键", t);
        }
    }

    private void showMenu() {
        PopupMenu popup = new PopupMenu(this, menuBtn);
        popup.getMenuInflater().inflate(R.menu.main_menu, popup.getMenu());
        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_settings) {
                showSettings();
                return true;
            } else if (id == R.id.action_diag) {
                showDiagnostics();
                return true;
            } else if (id == R.id.action_guide) {
                showGuideHelp();
                return true;
            } else if (id == R.id.action_update) {
                Updater.checkManually(this);
                return true;
            } else if (id == R.id.action_privacy) {
                showPrivacyPolicy();
                return true;
            } else if (id == R.id.action_permission_note) {
                showPermissionNote();
                return true;
            } else if (id == R.id.action_about) {
                showAbout();
                return true;
            }
            return false;
        });
        popup.show();
    }

    /**
     * 取景亮度档位。
     *
     * v1.13 改为按「曝光总量」而不是单独 ISO —— 这样不管快门选的是 2ms 还是 8ms，
     * 亮度都保持一致（只是锐利度与噪点的取舍不同）。
     * 档位是目标曝光量的倍数：0.5× = 偏暗，1× = 与手机自动曝光相当，2× = 很亮。
     */
    private static final double[] BRIGHTNESS_LEVELS = {0.5, 0.75, 1.0, 1.5, 2.0, 3.0};
    private static final String[] BRIGHTNESS_NAMES = {
            "偏暗（0.5×）", "稍暗（0.75×）", "标准（1×，推荐）",
            "偏亮（1.5×）", "很亮（2×）", "极亮（3×）"
    };
    private double brightnessLevel = 1.0;   // 当前档位倍数
    private static final String K_BRIGHT = "bright_level";

    private void showSettings() {
        String[] items = {
                "取景亮度：" + brightnessLabel(),
                "快门时间：" + shutterLabel(),
                "画面适配：" + fitLabel(),
                "取景框：" + guideMode.label + " · " + guideMode.shot
                        + (guideSwitch != null && guideSwitch.isChecked() ? "（显示中）" : "（已隐藏）"),
                "唱片直径：" + Math.round(discMm) + " mm（点此修改）",
                "拍摄距离：" + Math.round(distMm) + " mm（点此修改）",
                "镜头：等效 " + Math.round(focal35) + " mm（当前 "
                        + String.format(Locale.CHINA, "%.1f", currentZoom) + "×）",
                "拍摄参数：" + targetFps + "fps 固定帧率（54 格/圈；60fps 为连续动画档，30fps 为锁相走马灯档）",
                "录制声音：开启",
                "视频保存：相册 / 画胶相机 · 主界面可回看"
        };
        new AlertDialog.Builder(this)
                .setTitle("设置")
                .setItems(items, (d, which) -> {
                    if (which == 0) showBrightnessPicker();
                    else if (which == 1) showShutterPicker();
                    else if (which == 2) showFitPicker();
                    else if (which == 4) showDiscSizeDialog();
                    else if (which == 5) showDistanceDialog();
                })
                .setPositiveButton("知道了", null)
                .show();
    }

    /**
     * 输入实物唱片的直径（毫米）。
     *
     * <p>取景框要算「视野宽 = 盘宽 × 比例」，盘宽就是从这里来的。
     * 10 英寸走马灯盘 = 254 mm，12 英寸 = 305 mm。
     */
    private void showDiscSizeDialog() {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setText(String.valueOf(Math.round(discMm)));
        et.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
                .setTitle("唱片直径（毫米）")
                .setMessage("10 英寸 = 254，12 英寸 = 305。\n这是取景框算视野的基准。")
                .setView(et)
                .setPositiveButton("保存", (d, w) -> {
                    try {
                        double v = Double.parseDouble(et.getText().toString().trim());
                        if (v >= 50 && v <= 600) {
                            discMm = v;
                            prefs.edit().putFloat(K_DISC_MM, (float) v).apply();
                            applyGuide();
                            toast("唱片直径已改：" + Math.round(v) + " mm");
                        } else {
                            toast("请填 50~600 之间的毫米数");
                        }
                    } catch (Throwable t) {
                        toast("数字格式不对");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /**
     * 输入当前大致拍摄距离（毫米）。
     *
     * <p>有了盘径和距离，App 才能算出该用多长的焦段；反过来也能算出
     * 「当前焦段下手机该放多远」——这就是取景框当距离尺用的地方。
     */
    private void showDistanceDialog() {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        et.setText(String.valueOf(Math.round(distMm)));
        et.setSelectAllOnFocus(true);
        new AlertDialog.Builder(this)
                .setTitle("拍摄距离（毫米）")
                .setMessage("手机镜头到唱片的距离，大概量一下即可。\n"
                        + "填得越准，算出的焦段和建议距离越准。")
                .setView(et)
                .setPositiveButton("保存", (d, w) -> {
                    try {
                        double v = Double.parseDouble(et.getText().toString().trim());
                        if (v >= 50 && v <= 5000) {
                            distMm = v;
                            prefs.edit().putFloat(K_DIST_MM, (float) v).apply();
                            applyGuide();
                            toast("拍摄距离已改：" + Math.round(v) + " mm");
                        } else {
                            toast("请填 50~5000 之间的毫米数");
                        }
                    } catch (Throwable t) {
                        toast("数字格式不对");
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showBrightnessPicker() {
        int checked = 0;
        for (int i = 0; i < BRIGHTNESS_LEVELS.length; i++) {
            if (Math.abs(BRIGHTNESS_LEVELS[i] - brightnessLevel) < 0.01) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("取景亮度")
                .setSingleChoiceItems(BRIGHTNESS_NAMES, checked, (d, which) -> {
                    d.dismiss();
                    brightnessLevel = BRIGHTNESS_LEVELS[which];
                    prefs.edit().putFloat(K_BRIGHT, (float) brightnessLevel).apply();
                    autoTuneCount = 0;
                    applyBrightnessLevel();
                    toast("亮度已改：" + BRIGHTNESS_NAMES[which]);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /**
     * 当前设备的散热状态（0=无 1=轻 2=中 3=严重 4=危急 5=紧急 6=关机）。
     *
     * <p>Android 11（API 29）起可读。返回 -1 表示读不到。
     * 状态到 3（严重）时，Pixel 相机会触发 VideoFpsThrottle 自��降帧，
     * 这时候继续拍 60fps 只会得到一段忽快忽慢的成片。
     */
    private int currentThermalStatus() {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return -1;
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm == null) return -1;
            return pm.getCurrentThermalStatus();
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * 按当前档位与快门算出该用的 ISO。
     * 曝光总量 = 快门 × ISO = 目标总量 × 档位倍数。
     */
    private void applyBrightnessLevel() {
        try {
            long exp = resolveExposureNs();
            long target = (long) (TARGET_EV_PRODUCT * brightnessLevel);
            int iso = (int) Math.max(minIso(),
                    Math.min(maxIso(), target / Math.max(1L, exp)));
            appliedIso = iso;
            applyCameraOptions();
            updateExpoInfo();
        } catch (Throwable t) {
            Diagnostics.error("亮度档位", t);
        }
    }

    private void showShutterPicker() {
        if (targetFps == FPS_SMOOTH) {
            // 60fps 档的曝光是相机自动决定的，这里改手动快门不会生效 ——
            // 与其让用户以为改了有用，不如直说。
            new AlertDialog.Builder(this)
                    .setTitle("快门时间")
                    .setMessage("60fps 连续动画档的快门由相机自动决定，不能手动调。\n\n"
                            + "原因：这一档必须用相机的自动曝光 —— 关掉自动曝光，"
                            + "硬件会把帧率锁死在 30fps（实测过）。\n\n"
                            + "室内光线够时，相机会自己选到 1/600s 左右的短快门，"
                            + "锐度不比手动差。\n\n"
                            + "想手动控制快门，请切到 30fps 锁相走马灯档。")
                    .setPositiveButton("知道了", null)
                    .show();
            return;
        }
        final String[] names = {"2ms（最锐利，最暗）", "4ms（推荐）", "6ms（更亮，略拖影）",
                "8ms（最亮，拖影明显）"};
        int checked = 1;
        for (int i = 0; i < EXPOSURE_CHOICES_NS.length; i++) {
            if (EXPOSURE_CHOICES_NS[i] == exposureNs) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle("快门时间")
                .setSingleChoiceItems(names, checked, (d, which) -> {
                    exposureNs = EXPOSURE_CHOICES_NS[which];
                    prefs.edit().putLong(K_SHUTTER, exposureNs).apply();
                    autoTuneCount = 0;
                    d.dismiss();
                    applyBrightnessLevel();   // 快门变了，ISO 要跟着重算才能保持亮度
                    toast("快门已改：" + names[which]);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showFitPicker() {
        final String[] names = {"完整（不裁切画面）", "铺满（裁掉两侧）"};
        new AlertDialog.Builder(this)
                .setTitle("画面适配")
                .setSingleChoiceItems(names, fitMode, (d, which) -> {
                    fitMode = which;
                    prefs.edit().putInt(K_FIT, fitMode).apply();
                    d.dismiss();
                    applyFitMode();
                    toast("适配已改：" + names[which]);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private String brightnessLabel() {
        for (int i = 0; i < BRIGHTNESS_LEVELS.length; i++) {
            if (Math.abs(BRIGHTNESS_LEVELS[i] - brightnessLevel) < 0.01) {
                return BRIGHTNESS_NAMES[i];
            }
        }
        return "标准（1×）";
    }

    private String shutterLabel() {
        return (exposureNs / 1000) + "ms";
    }

    private String fitLabel() {
        return fitMode == 1 ? "铺满" : "完整";
    }

    // ---------- 隐私合规 ----------
    /**
     * 权限使用说明。
     *
     * 商店审核要求敏感权限（相机、麦克风）必须用**业务语言**说明用途，
     * 并且要截取 App 内这张说明页的图提交 —— 「为了功能需要获取相机权限」
     * 这种套话会被退回，必须说清楚「用来做什么、为什么非要不可」。
     */
    private void showPermissionNote() {
        new AlertDialog.Builder(this)
                .setTitle("权限使用说明")
                .setMessage(
                        "相机（CAMERA）\n"
                                + "· 用途：拍摄动画胶画面。打开 App 后取景框实时显示，"
                                + "按下拍摄键即录制视频。\n"
                                + "· 为什么必要：动画胶是实体走马灯，"
                                + "必须靠手机镜头记录唱片的旋转画面，没有它就没有核心功能。\n"
                                + "· 拍摄时机：只在你自己按下拍摄键时才录制；"
                                + "不在后台或无操作时偷拍。\n\n"

                                + "麦克风（RECORD_AUDIO）\n"
                                + "· 用途：录制唱片的转动声音，让拍出来的视频带有唱片原声。\n"
                                + "· 为什么必要：动画胶的声音来自唱针划过唱片沟槽，"
                                + "这个声音只能靠麦克风采集。\n"
                                + "· 录制时机：只在录制视频时开启，停止录制立即释放。\n\n"

                                + "网络（INTERNET / ACCESS_NETWORK_STATE）\n"
                                + "· 用途：仅两处 —— 你主动点击「诊断回传」时上传故障日志；"
                                + "你主动点击「检查更新」时查询是否有新版本。\n"
                                + "· 应用不会自动回传，不会后台连接服务器。\n\n"

                                + "我们不申请也不读取：通讯录、位置、短信、"
                                + "IMEI/MAC 等设备标识。")
                .setPositiveButton("知道了", null)
                .show();
    }

    /**
     * 隐私政策入口（v1.31 起整合原「同意隐私政策」「撤回隐私同意」两个菜单项）。
     *
     * 菜单只保留一个「隐私政策」项；页面按当前同意状态给出对应操作：
     *   - 未同意 → 页内「同意并继续」：记录同意并恢复拍摄（与提示条重新同意等价）；
     *   - 已同意 → 页内「撤回同意」：弹二次确认，确认后停用拍摄、清本地诊断数据。
     * 这样两个功能都在隐私政策页里完成，菜单里不再单独占按钮。
     */
    private void showPrivacyPolicy() {
        PrivacyGate.showPolicyInApp(this,
                () -> {
                    toast("已同意隐私政策");
                    startAfterConsent();
                },
                () -> {
                    setHint("仍未同意隐私政策 · 拍摄功能已停用", true);
                    toast("仍未同意隐私政策");
                },
                this::confirmRevokePrivacy);
    }

    /**
     * 撤回隐私同意后释放相机。
     *
     * 「撤回」在合规上的含义是**立刻停止采集**。如果只是把日志开关关掉，
     * 相机还开着、取景画面还在实时进入内存 —— 审核员用相机权限指示器
     * 一看就知道还在采集，这跟用户理解的「撤回」也对不上。
     */
    private void stopCameraForPrivacy() {
        try {
            if (activeRecording != null) {
                activeRecording.stop();
                activeRecording = null;
            }
            recording = false;
            bound = false;
            autoTuneCount = 0;
            btn.setText("拍摄");
            if (provider != null) {
                provider.unbindAll();
            }
            videoCapture = null;
            camera = null;
        } catch (Throwable ignored) {
            // 释放失败也不能影响撤回流程本身
        }
    }

    /**
     * 撤回隐私同意的二次确认。
     *
     * 撤回要做三件事：清掉同意标记、清掉本地诊断日志、停掉网络行为。
     * 之后用户仍可从菜单重新同意 —— 这是「撤回」而非「卸载」的关键区别。
     */
    private void confirmRevokePrivacy() {
        new AlertDialog.Builder(this)
                .setTitle("撤回隐私同意")
                .setMessage(
                        "撤回后将：\n"
                                + "· 停止收集诊断信息，并删除本机已保存的诊断日志\n"
                                + "· 不再联网（诊断回传与检查更新停用）\n"
                                + "· 拍摄功能停用，需重新同意隐私政策后才能继续使用\n\n"
                                + "你拍的视频保存在系统相册，不受影响，仍由你自行管理。\n\n"
                                + "之后可在「三点菜单 → 隐私政策」页内重新同意。")
                .setPositiveButton("确认撤回", (d, w) -> {
                    PrivacyGate.revoke(this);
                    // 撤回意味着停止采集 —— 相机必须马上释放，
                    // 否则「撤回」只是关了个日志开关，取景画面其实还在采集。
                    stopCameraForPrivacy();
                    try {
                        btn.setEnabled(false);
                        setHint("已撤回隐私同意 · 点这里可重新同意", true);
                    } catch (Throwable ignored) {
                    }
                    toast("已撤回隐私同意并清除本地诊断数据");
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /**
     * 重新同意隐私政策。
     *
     * 用户拒绝之后（或撤回之后）想重新使用时的入口 —— 审核要求「撤回同意」
     * 必须有可再次操作的路径，不能变成死路。
     */
    private void requestConsentAgain() {
        PrivacyGate.showConsentDialog(this,
                () -> {
                    toast("已同意隐私政策");
                    startAfterConsent();
                },
                () -> {
                    setHint("未同意隐私政策 · 拍摄功能已停用", true);
                    toast("仍未同意隐私政策");
                });
    }

    private void showAbout() {
        String ver = "未知";
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
        }
        // 备案号要显著标注 —— 工信部要求 APP 备案号在「设置或介绍页面」显著位置可见，
        // 商店审核也会查这一项。备案办下来后把下面的占位替换成真实备案号即可。
        String filing = "（备案号待补充）";

        new AlertDialog.Builder(this)
                .setTitle("关于 画胶相机")
                .setMessage("版本 " + ver + "\n\n2.0 全新首页：打开软件先看动画胶介绍与知名动画胶封面墙，点封面看详细介绍；底部三键「首页 / 拍摄 / 我的」，中间进入拍摄页，「我的」里看个人信息和拍过的视频。\n\n专为动画胶走马灯设计：可选 60fps 连续动画档 / 30fps 锁相走马灯档（对齐 33⅓ 转唱片的 54 格画面），视频自动存相册。\n\n取景框：整圆 / 半圆 / 四分之一圆三种取景，对应远中近三种距离；右侧面板给出等效焦段与「手机该放多远」，切模式时自动变焦。\n\nAPP 备案号：" + filing + "\n\n隐私政策与权限说明：右上角菜单内可查。")
                .setPositiveButton("好", null)
                .setNeutralButton("隐私政策", (d, w) -> showPrivacyPolicy())
                .show();
    }

    // ---------- 诊断回传 ----------
    /**
     * 诊断与回传对话框。
     * 用户反馈「界面没有按钮，也没有确定性的提示，不知道回传是否进行或成功与否」，
     * 所以这里不用 setItems 列表项（那是纯文字行，不像按钮），改成自定义布局：
     *   - 顶部状态区实时显示状态：未回传 / 回传中… / 已回传（服务端已确认）/ 回传失败（原因）
     *   - 回传期间主按钮置灰 + 转圈进度条，杜绝"不知道有没有在动"
     *   - 失败时把服务端返回的原文直接显示出来，并允许再试一次
     */
    private void showDiagnostics() {
        final String report = Diagnostics.buildReport();

        View box = getLayoutInflater().inflate(R.layout.dialog_diagnostics, null);
        final TextView status = box.findViewById(R.id.diag_status);
        final TextView detail = box.findViewById(R.id.diag_detail);
        final ProgressBar progress = box.findViewById(R.id.diag_progress);
        final Button bUpload = box.findViewById(R.id.diag_upload);
        final Button bCopy = box.findViewById(R.id.diag_copy);
        final Button bShare = box.findViewById(R.id.diag_share);
        final Button bClose = box.findViewById(R.id.diag_close);

        // ---- 开发者通道控件（v1.26）----
        final EditText devBase = box.findViewById(R.id.dev_base);
        final EditText devCode = box.findViewById(R.id.dev_code);
        final Button devUseLan = box.findViewById(R.id.dev_use_lan);
        final Button devUseCloud = box.findViewById(R.id.dev_use_cloud);
        final Button devUnlock = box.findViewById(R.id.dev_unlock);
        final View devPanel = box.findViewById(R.id.dev_panel);
        final TextView devStatus = box.findViewById(R.id.dev_status);
        final TextView devTarget = box.findViewById(R.id.dev_target);
        final Button devUpload = box.findViewById(R.id.dev_upload);
        final Button devPick = box.findViewById(R.id.dev_pick);
        final ProgressBar devProgress = box.findViewById(R.id.dev_progress);

        devBase.setText(devBaseUrl);
        devBase.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                String b = DevChannel.normalizeBase(devBase.getText().toString());
                if (!b.isEmpty()) {
                    devBaseUrl = b;
                    devBase.setText(b);
                    prefs.edit().putString(K_DEV_BASE, b).apply();
                }
            }
        });

        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("诊断与回传")
                .setView(box)
                .create();

        bClose.setOnClickListener(v -> {
            devPanelRefresh = null;
            dialog.dismiss();
        });
        bCopy.setOnClickListener(v -> {
            copyReport(report);
            detail.setText("报告已复制到剪贴板，可直接粘贴发给我。");
        });
        bShare.setOnClickListener(v -> {
            shareReport(report);
            detail.setText("已调起系统分享，选择一个 App 发送即可。");
        });
        bUpload.setOnClickListener(v -> {
            // 回传中：锁按钮 + 转圈，用户一定看得出在进行
            bUpload.setEnabled(false);
            bUpload.setText("回传中…");
            bUpload.setAlpha(0.5f);
            progress.setVisibility(View.VISIBLE);
            status.setText("状态：回传中…");
            status.setTextColor(0xFFF0B429);
            detail.setText("正在把报告发送到服务器，请稍候。");

            Diagnostics.upload((ok, msg) -> runOnUiThread(() -> {
                progress.setVisibility(View.GONE);
                bUpload.setEnabled(true);
                bUpload.setAlpha(1f);
                if (ok) {
                    bUpload.setText("已回传");
                    status.setText("状态：回传成功 · 服务端已收到");
                    status.setTextColor(0xFF34C759);
                    detail.setText(msg);
                    toast("回传成功");
                    Diagnostics.log("回传", "成功：" + msg);
                } else {
                    bUpload.setText("重试回传");
                    status.setText("状态：回传失败");
                    status.setTextColor(0xFFFF3B30);
                    detail.setText(msg + "\n\n可点「重试回传」，或用「复制报告」/「分享报告」发给我。");
                    toast("回传失败：" + msg);
                    Diagnostics.log("回传", "失败：" + msg);
                }
            }));
        });

        // ============ 开发者通道（v1.26）============
        // 口令锁的核心：口令只在开发者服务器上，App 只是转发。
        // 拿到 token 之前，下面这个上传面板是收起来的 —— 普通用户看不到，也用不了。
        devUseLan.setOnClickListener(v -> devBase.setText(DevChannel.DEFAULT_LAN));
        devUseCloud.setOnClickListener(v -> devBase.setText(DevChannel.DEFAULT_CLOUD));

        /** 刷新「待回传文件」那一行。 */
        final Runnable refreshTarget = () -> {
            Uri t = devTargetUri != null ? devTargetUri : lastVideoUri;
            if (t == null) {
                devTarget.setText("待回传：还没有录像。先拍一段，或点「从相册选择…」");
                return;
            }
            String name = DevChannel.displayName(this, t);
            long size = DevChannel.querySize(this, t);
            devTarget.setText("待回传：" + name + "（" + DevChannel.formatSize(size) + "）"
                    + (devTargetUri != null ? " · 相册选择" : " · 最近一次录制"));
        };
        devPanelRefresh = refreshTarget;

        devUnlock.setOnClickListener(v -> {
            String base = DevChannel.normalizeBase(devBase.getText().toString());
            if (base.isEmpty()) {
                devStatus.setText("请先填开发者服务器地址。");
                return;
            }
            devBaseUrl = base;
            prefs.edit().putString(K_DEV_BASE, base).apply();
            String code = devCode.getText().toString();
            if (code.isEmpty()) {
                devStatus.setText("请输入开发者口令。");
                return;
            }
            devUnlock.setEnabled(false);
            devUnlock.setText("验证中…");
            devStatus.setText("正在向服务器验证口令…\n" + DevChannel.describeBase(base));
            DevChannel.auth(base, code, (ok, msg, token) -> runOnUiThread(() -> {
                devUnlock.setEnabled(true);
                devUnlock.setText("验证口令并解锁");
                devStatus.setText(msg);
                if (ok) {
                    devToken = token == null ? "" : token;
                    devPanel.setVisibility(View.VISIBLE);
                    devCode.setEnabled(false);
                    devUnlock.setEnabled(false);
                    devUnlock.setText("已解锁");
                    refreshTarget.run();
                    Diagnostics.log("开发者通道", "解锁成功：" + DevChannel.describeBase(base));
                    toast("开发者通道已解锁");
                } else {
                    devStatus.setText("解锁失败：" + msg);
                    Diagnostics.log("开发者通道", "解锁失败：" + msg);
                }
            }));
        });

        devPick.setOnClickListener(v -> {
            try {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("video/*");
                if (devPickLauncher != null) devPickLauncher.launch(i);
                else toast("选择器不可用");
            } catch (Throwable t) {
                Diagnostics.error("开发者通道-选择", t);
                toast("打不开系统选择器");
            }
        });

        devUpload.setOnClickListener(v -> {
            Uri t = devTargetUri != null ? devTargetUri : lastVideoUri;
            if (t == null) {
                devStatus.setText("没有可回传的文件。先拍一段，或点「从相册选择…」。");
                return;
            }
            if (devToken.isEmpty()) {
                devStatus.setText("令牌已失效，请重新验证口令。");
                devPanel.setVisibility(View.GONE);
                devCode.setEnabled(true);
                devUnlock.setEnabled(true);
                devUnlock.setText("验证口令并解锁");
                return;
            }
            String base = DevChannel.normalizeBase(devBase.getText().toString());
            devBaseUrl = base;
            String name = DevChannel.displayName(this, t);
            long size = DevChannel.querySize(this, t);

            devUpload.setEnabled(false);
            devUpload.setAlpha(0.5f);
            devProgress.setVisibility(View.VISIBLE);
            devProgress.setProgress(0);
            devStatus.setText("正在回传原文件…\n"
                    + name + " · " + DevChannel.formatSize(size) + "\n"
                    + DevChannel.describeBase(base));
            Diagnostics.log("开发者通道", "开始上传 " + name + " (" + size + " 字节)");

            DevChannel.upload(this, t, base, devToken, name,
                    (sent, total) -> runOnUiThread(() -> {
                        int pct = total > 0 ? (int) Math.min(100, sent * 100 / total) : 0;
                        devProgress.setProgress(pct);
                        devStatus.setText("正在回传原文件… " + pct + "%\n"
                                + DevChannel.formatSize(sent)
                                + (total > 0 ? " / " + DevChannel.formatSize(total) : ""));
                    }),
                    (ok, msg) -> runOnUiThread(() -> {
                        devUpload.setEnabled(true);
                        devUpload.setAlpha(1f);
                        devProgress.setVisibility(View.GONE);
                        devStatus.setText(msg);
                        toast(ok ? "原文件已回传" : "回传失败");
                        Diagnostics.log("开发者通道", ok ? ("上传成功：" + msg) : ("上传失败：" + msg));
                    }));
        });

        dialog.setOnShowListener(d -> {
            android.view.Window w = dialog.getWindow();
            if (w != null) {
                int wPx = (int) (getResources().getDisplayMetrics().widthPixels * 0.92f);
                int maxPx = dp(460);
                w.setLayout(Math.min(wPx, maxPx),
                        android.view.WindowManager.LayoutParams.WRAP_CONTENT);
            }
        });
        dialog.setOnDismissListener(d -> devPanelRefresh = null);
        dialog.show();
    }

    private void copyReport(String report) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("画胶相机诊断报告", report));
                toast("已复制到剪贴板");
            } else {
                toast("复制失败，请改用分享");
            }
        } catch (Throwable t) {
            Diagnostics.error("复制", t);
            toast("复制失败");
        }
    }

    private void shareReport(String report) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "画胶相机 诊断报告");
            send.putExtra(Intent.EXTRA_TEXT, report);
            startActivity(Intent.createChooser(send, "分享诊断报告"));
        } catch (Throwable t) {
            Diagnostics.error("分享", t);
            toast("分享失败，请改用复制");
        }
    }

    // ---------- 重试 ----------
    private void retry() {
        // 守卫：没同意隐私政策就不碰相机。
        // retry() 有可能从「相机启动失败」等路径被调到，那时若用户还没同意，
        // 启动相机就等于「未经同意收集个人信息」，合规上不成立。
        if (!PrivacyGate.isAgreed(this)) {
            requestConsentAgain();
            return;
        }
        Diagnostics.log("重试", "用户点击重试");
        try {
            if (activeRecording != null) {
                activeRecording.stop();
                activeRecording = null;
            }
            recording = false;
            bound = false;
            autoTuneCount = 0;
            btn.setText("拍摄");
            btn.setEnabled(false);
            setHint("正在启动…", false);
            if (provider != null) {
                provider.unbindAll();
            }
            videoCapture = null;
            camera = null;
            startCamera();
        } catch (Throwable t) {
            Diagnostics.error("重试", t);
            setHint("重启失败：" + shortError(t), true);
        }
    }

    // ===================== v2.0 首页 / 我的 / 底部三键 =====================

    /** 绑定新界面视图、挂导航点击、铺首页封面墙。onCreate 里在隐私门禁之前调用（纯本地视图操作）。 */
    private void initShell() {
        screenCamera = findViewById(R.id.screen_camera);
        screenHome = findViewById(R.id.screen_home);
        screenMine = findViewById(R.id.screen_mine);
        navBar = findViewById(R.id.nav_bar);
        navHome = findViewById(R.id.nav_home);
        navCapture = findViewById(R.id.nav_capture);
        navCaptureIdle = findViewById(R.id.nav_capture_idle);
        navMine = findViewById(R.id.nav_mine);
        navHomeIcon = findViewById(R.id.nav_home_icon);
        navCaptureIcon = findViewById(R.id.nav_capture_icon);
        navMineIcon = findViewById(R.id.nav_mine_icon);
        navHomeLabel = findViewById(R.id.nav_home_label);
        navCaptureLabel = findViewById(R.id.nav_capture_label);
        navMineLabel = findViewById(R.id.nav_mine_label);
        detailOverlay = findViewById(R.id.detail_overlay);
        detailScroll = findViewById(R.id.detail_scroll);
        detailCover = findViewById(R.id.detail_cover);
        detailTitle = findViewById(R.id.detail_title);
        detailSub = findViewById(R.id.detail_sub);
        detailMeta = findViewById(R.id.detail_meta);
        detailDesc = findViewById(R.id.detail_desc);
        detailHighlight = findViewById(R.id.detail_highlight);
        detailTip = findViewById(R.id.detail_tip);
        homeGrid = findViewById(R.id.home_grid);
        mineGrid = findViewById(R.id.mine_grid);
        mineProfileCard = findViewById(R.id.mine_profile_card);
        mineName = findViewById(R.id.mine_name);
        mineDevice = findViewById(R.id.mine_device);
        mineCount = findViewById(R.id.mine_count);
        mineDuration = findViewById(R.id.mine_duration);
        mineEmpty = findViewById(R.id.mine_empty);
        mineSelBar = findViewById(R.id.mine_sel_bar);
        mineSelCount = findViewById(R.id.mine_sel_count);
        mineSelectBtn = findViewById(R.id.mine_select_btn);
        mineSelAll = findViewById(R.id.mine_sel_all);
        mineSelDelete = findViewById(R.id.mine_sel_delete);
        mineSelCancel = findViewById(R.id.mine_sel_cancel);

        if (mineSelectBtn != null) mineSelectBtn.setOnClickListener(v -> enterSelectionMode());
        if (mineSelAll != null) mineSelAll.setOnClickListener(v -> toggleSelectAll());
        if (mineSelDelete != null) mineSelDelete.setOnClickListener(v -> confirmDeleteSelected());
        if (mineSelCancel != null) mineSelCancel.setOnClickListener(v -> exitSelectionMode());

        navHome.setOnClickListener(v -> switchTab(TAB_HOME));
        navCapture.setOnClickListener(v -> switchTab(TAB_CAMERA));
        navMine.setOnClickListener(v -> switchTab(TAB_MINE));
        findViewById(R.id.detail_back).setOnClickListener(v -> closeDetail());
        if (mineProfileCard != null) {
            mineProfileCard.setOnClickListener(v -> editNickname());
        }

        // 首页固定文案
        TextView introTitle = findViewById(R.id.home_intro_title);
        TextView introBody = findViewById(R.id.home_intro_body);
        if (introTitle != null) introTitle.setText(DiscCollection.INTRO_TITLE);
        if (introBody != null) introBody.setText(DiscCollection.INTRO_BODY);
        TextView verTag = findViewById(R.id.home_version);
        if (verTag != null) {
            try {
                String v = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
                verTag.setText("v" + v);
            } catch (Throwable ignored) {
            }
        }

        buildHomeList();

        // 默认进入首页：相机页隐藏，不启动相机
        currentTab = TAB_HOME;
        screenCamera.setVisibility(View.GONE);
        screenHome.setVisibility(View.VISIBLE);
        screenMine.setVisibility(View.GONE);
        navBar.setVisibility(View.VISIBLE);
        updateNavState();
    }

    /** 切换底部三键页面：首页 / 拍摄 / 我的。从拍摄页离开会释放相机。 */
    private void switchTab(int tab) {
        if (tab == currentTab) return;
        if (currentTab == TAB_CAMERA) {
            if (recording) {
                toast("正在录制，请先点停止拍摄");
                return;
            }
            releaseCamera();
        }
        if (currentTab == TAB_MINE && tab != TAB_MINE) {
            exitSelectionMode();
        }
        currentTab = tab;
        screenHome.setVisibility(tab == TAB_HOME ? View.VISIBLE : View.GONE);
        screenCamera.setVisibility(tab == TAB_CAMERA ? View.VISIBLE : View.GONE);
        screenMine.setVisibility(tab == TAB_MINE ? View.VISIBLE : View.GONE);
        updateNavState();
        if (tab == TAB_CAMERA) {
            Diagnostics.log("页面", "进入拍摄");
            ensureCameraRunning();
        } else if (tab == TAB_HOME) {
            Diagnostics.log("页面", "回到首页");
            if (screenHome != null) screenHome.scrollTo(0, 0);
        } else {
            Diagnostics.log("页面", "进入我的");
            refreshMine();
        }
    }

    /** 离开拍摄页：关回放、解绑相机，避免在首页 / 我的页还占着摄像头。 */
    private void releaseCamera() {
        try {
            if (replayOverlay != null && replayOverlay.getVisibility() == View.VISIBLE) {
                closeReplay();
            }
        } catch (Throwable ignored) {
        }
        try {
            if (provider != null) provider.unbindAll();
        } catch (Throwable ignored) {
        }
        recording = false;
        bound = false;
        videoCapture = null;
        camera = null;
        timerHandler.removeCallbacks(timerTick);
        try {
            btn.setText("拍摄");
            btn.setEnabled(false);
            if (timer != null) timer.setVisibility(View.GONE);
            if (expoInfo != null) expoInfo.setVisibility(View.GONE);
        } catch (Throwable ignored) {
        }
    }

    /** 进入拍摄页后：已同意 + 有权限 → 启动相机；没权限 → 当场申请。 */
    private void ensureCameraRunning() {
        if (!PrivacyGate.isAgreed(this)) {
            btn.setEnabled(false);
            setHint("未同意隐私政策 · 拍摄功能已停用（右上角菜单 → 隐私政策可重新同意）", true);
            return;
        }
        if (bound) return;
        if (!hasPermissions()) {
            btn.setEnabled(false);
            setHint("需要相机和麦克风权限", false);
            requestPermissions(new String[]{Manifest.permission.CAMERA,
                    Manifest.permission.RECORD_AUDIO}, REQ_PERM);
            return;
        }
        btn.setEnabled(false);
        setHint("正在启动…", false);
        startCamera();
    }

    /** 导航选中态：当前页图标与文字高亮为白色，其余灰色。 */
    private void updateNavState() {
        int dim = 0xFF7C8696;
        int hi = 0xFFFFFFFF;
        tintIcon(navHomeIcon, currentTab == TAB_HOME ? hi : dim);
        tintIcon(navMineIcon, currentTab == TAB_MINE ? hi : dim);
        tintIcon(navCaptureIcon, 0xFF14171D);
        if (navHomeLabel != null) navHomeLabel.setTextColor(currentTab == TAB_HOME ? hi : dim);
        if (navMineLabel != null) navMineLabel.setTextColor(currentTab == TAB_MINE ? hi : dim);
        if (navCaptureLabel != null) {
            navCaptureLabel.setTextColor(currentTab == TAB_CAMERA ? hi : dim);
        }
        // v2.2 底部中间格二合一：
        //   · 拍摄页 → 显示快门按钮本体（带「拍摄 / 停止」文字），直接按就是开拍/停止；
        //   · 其他页 → 显示普通「拍摄」导航项（红白相机图标 + 文字），点了切到拍摄页。
        boolean onCamera = currentTab == TAB_CAMERA;
        if (navCaptureIdle != null) {
            navCaptureIdle.setVisibility(onCamera ? View.GONE : View.VISIBLE);
        }
        if (btn != null) {
            btn.setVisibility(onCamera ? View.VISIBLE : View.GONE);
        }
    }

    private void tintIcon(ImageView v, int color) {
        if (v != null) {
            v.setImageTintList(android.content.res.ColorStateList.valueOf(color));
        }
    }

    /** 铺首页两列封面墙。 */
    private void buildHomeList() {
        if (homeGrid == null) return;
        homeGrid.removeAllViews();
        int gap = dp(5);
        int colW = (getResources().getDisplayMetrics().widthPixels - dp(32) - gap * 2) / 2;
        if (colW < dp(80)) colW = dp(80);
        for (int i = 0; i < DiscCollection.ITEMS.length; i++) {
            final DiscCollection.Item it = DiscCollection.ITEMS[i];
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.home_card_bg);
            card.setPadding(dp(8), dp(8), dp(8), dp(10));
            card.setClickable(true);
            card.setFocusable(true);

            ImageView cover = new ImageView(this);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackgroundResource(R.drawable.thumb_bg);
            cover.setClipToOutline(true);
            cover.setImageResource(it.coverRes);
            cover.setContentDescription(it.title);
            card.addView(cover, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, colW));

            TextView title = new TextView(this);
            title.setText(it.title);
            title.setTextColor(0xFFFFFFFF);
            title.setTextSize(14f);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(8);
            card.addView(title, tlp);

            TextView sub = new TextView(this);
            sub.setText(it.sub);
            sub.setTextColor(0xFF8E97A8);
            sub.setTextSize(10.5f);
            sub.setMaxLines(1);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(2);
            card.addView(sub, slp);

            final int idx = i;
            card.setOnClickListener(v -> openDetail(idx));

            GridLayout.LayoutParams gp = new GridLayout.LayoutParams();
            gp.width = 0;
            gp.height = LinearLayout.LayoutParams.WRAP_CONTENT;
            gp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            gp.setMargins(gap, gap, gap, gap);
            homeGrid.addView(card, gp);
        }
    }

    /** 打开某张动画胶的详情页。 */
    private void openDetail(int index) {
        if (index < 0 || index >= DiscCollection.ITEMS.length || detailOverlay == null) return;
        DiscCollection.Item it = DiscCollection.ITEMS[index];
        detailCover.setImageResource(it.coverRes);
        detailTitle.setText(it.title);
        detailSub.setText(it.sub);
        detailMeta.setText(it.meta);
        detailDesc.setText(it.desc);
        detailHighlight.setText(it.highlight);
        detailTip.setText(it.tip);
        if (detailScroll != null) detailScroll.scrollTo(0, 0);
        detailOverlay.setVisibility(View.VISIBLE);
        detailOverlay.bringToFront();
        Diagnostics.log("首页", "打开动画胶详情：" + it.title);
    }

    private void closeDetail() {
        if (detailOverlay != null) detailOverlay.setVisibility(View.GONE);
    }

    /** 刷新「我的」：昵称 / 设备信息 / 视频列表。 */
    private void refreshMine() {
        if (mineName == null || prefs == null) return;
        mineName.setText(prefs.getString(K_NICK, "画胶相机用户"));
        if (mineDevice != null) {
            mineDevice.setText(Build.MANUFACTURER + " " + Build.MODEL
                    + " · Android " + Build.VERSION.RELEASE);
        }
        loadMyVideos();
    }

    /** 读相册里「画胶相机」目录（含改名前的旧目录）的全部视频，铺到「我的」。 */
    private void loadMyVideos() {
        try {
            if (ioExecutor == null || ioExecutor.isShutdown()) {
                ioExecutor = Executors.newSingleThreadExecutor();
            }
            ioExecutor.execute(() -> {
                final java.util.List<Uri> uris = new java.util.ArrayList<>();
                final java.util.List<Long> durs = new java.util.ArrayList<>();
                long totalMs = 0;
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        Uri collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
                        String[] proj = {MediaStore.Video.Media._ID,
                                MediaStore.Video.Media.DURATION};
                        String sel = "(" + MediaStore.Video.Media.RELATIVE_PATH + " LIKE ? OR "
                                + MediaStore.Video.Media.RELATIVE_PATH + " LIKE ?)";
                        String[] args = {"%" + "画胶相机" + "%", "%" + "动画胶相机" + "%"};
                        String order = MediaStore.Video.Media.DATE_ADDED + " DESC";
                        try (android.database.Cursor c = getContentResolver()
                                .query(collection, proj, sel, args, order)) {
                            if (c != null) {
                                int idIdx = c.getColumnIndex(MediaStore.Video.Media._ID);
                                int durIdx = c.getColumnIndex(MediaStore.Video.Media.DURATION);
                                while (c.moveToNext() && uris.size() < 60) {
                                    long id = c.getLong(idIdx);
                                    long dur = (durIdx >= 0 && !c.isNull(durIdx))
                                            ? c.getLong(durIdx) : 0L;
                                    uris.add(android.content.ContentUris
                                            .withAppendedId(collection, id));
                                    durs.add(dur);
                                    totalMs += Math.max(0L, dur);
                                }
                            }
                        }
                    }
                } catch (Throwable t) {
                    Diagnostics.error("我的-查询视频", t);
                }
                final java.util.List<Bitmap> thumbs = new java.util.ArrayList<>();
                for (Uri u : uris) {
                    thumbs.add(loadThumbnail(u));
                }
                final long total = totalMs;
                runOnUiThread(() -> renderMyVideos(uris, durs, thumbs, total));
            });
        } catch (Throwable t) {
            Diagnostics.error("我的-调度", t);
        }
    }

    private void renderMyVideos(java.util.List<Uri> uris, java.util.List<Long> durs,
                                java.util.List<Bitmap> thumbs, long totalMs) {
        if (mineGrid == null || mineCount == null) return;
        mineUris = uris;
        mineDurs = durs;
        mineThumbs = thumbs;
        mineTotalMs = totalMs;
        // 已不在相册里的视频从选中集合剔除
        if (!mineSelected.isEmpty()) {
            java.util.Set<String> alive = new java.util.HashSet<>();
            for (Uri u : uris) alive.add(u.toString());
            mineSelected.retainAll(alive);
        }
        boolean empty = uris.isEmpty();
        if (empty) {
            mineSelecting = false;
            mineSelected.clear();
        }
        mineGrid.removeAllViews();
        mineCount.setText(String.valueOf(uris.size()));
        mineDuration.setText(formatTotalDuration(totalMs));
        if (mineEmpty != null) mineEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        mineGrid.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (!empty) {
            int gap = dp(5);
            int colW = (getResources().getDisplayMetrics().widthPixels - dp(32) - gap * 2) / 2;
            if (colW < dp(80)) colW = dp(80);

            for (int i = 0; i < uris.size(); i++) {
                final Uri u = uris.get(i);
                FrameLayout cell = new FrameLayout(this);
                cell.setBackgroundResource(R.drawable.thumb_bg);
                cell.setClickable(true);
                cell.setFocusable(true);

                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Bitmap bmp = thumbs.get(i);
                if (bmp != null) iv.setImageBitmap(bmp);
                cell.addView(iv, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

                TextView badge = new TextView(this);
                badge.setText("▶ " + formatVideoDuration(durs.get(i)));
                badge.setTextColor(0xFFFFFFFF);
                badge.setTextSize(11f);
                badge.setBackgroundResource(R.drawable.video_badge_bg);
                badge.setPadding(dp(6), dp(2), dp(6), dp(2));
                FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.view.Gravity.BOTTOM | android.view.Gravity.RIGHT);
                blp.setMargins(dp(6), dp(6), dp(6), dp(6));
                cell.addView(badge, blp);

                // 选择指示圈（左上角，第 3 个子视图；refreshChecks 按位置找它）
                TextView check = new TextView(this);
                check.setGravity(android.view.Gravity.CENTER);
                check.setTextColor(0xFFFFFFFF);
                check.setTextSize(13f);
                check.setTypeface(null, android.graphics.Typeface.BOLD);
                check.setVisibility(mineSelecting ? View.VISIBLE : View.GONE);
                applyCheckState(check, mineSelected.contains(u.toString()));
                FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                        dp(24), dp(24),
                        android.view.Gravity.TOP | android.view.Gravity.LEFT);
                clp.setMargins(dp(6), dp(6), 0, 0);
                cell.addView(check, clp);

                // 平时点开回看；选择模式下点一下勾选/取消；长按任意一项进入多选
                cell.setOnClickListener(v -> {
                    if (mineSelecting) {
                        toggleSelected(u);
                    } else {
                        playVideo(u, false);
                    }
                });
                cell.setOnLongClickListener(v -> {
                    if (!mineSelecting) enterSelectionMode();
                    toggleSelected(u);
                    return true;
                });

                GridLayout.LayoutParams gp = new GridLayout.LayoutParams();
                gp.width = 0;
                gp.height = colW;
                gp.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                gp.setMargins(gap, gap, gap, gap);
                mineGrid.addView(cell, gp);
            }
        }
        updateSelectionUi();
    }

    // ---------- v2.3 「我的」视频多选 / 删除 ----------

    private void applyCheckState(TextView check, boolean on) {
        if (check == null) return;
        check.setBackgroundResource(on ? R.drawable.sel_circle_on : R.drawable.sel_circle_off);
        check.setText(on ? "✓" : "");
    }

    /** 进入多选模式：显示每格左上角的勾选圈，底部弹「已选 N 个 / 全选 / 删除 / 取消」操作条。 */
    private void enterSelectionMode() {
        if (currentTab != TAB_MINE || mineSelecting) return;
        if (mineUris == null || mineUris.isEmpty()) return;
        mineSelecting = true;
        mineSelected.clear();
        refreshChecks();
        updateSelectionUi();
    }

    /** 退出多选模式：清空选中、隐藏勾选圈与操作条。 */
    private void exitSelectionMode() {
        if (!mineSelecting && mineSelected.isEmpty()) {
            updateSelectionUi();
            return;
        }
        mineSelecting = false;
        mineSelected.clear();
        refreshChecks();
        updateSelectionUi();
    }

    /** 勾选 / 取消某一个视频。 */
    private void toggleSelected(Uri u) {
        String key = u.toString();
        if (!mineSelected.remove(key)) mineSelected.add(key);
        refreshChecks();
        updateSelectionUi();
    }

    /** 全选 / 取消全选。 */
    private void toggleSelectAll() {
        if (!mineSelecting || mineUris == null) return;
        if (!mineUris.isEmpty() && mineSelected.size() >= mineUris.size()) {
            mineSelected.clear();
        } else {
            for (Uri u : mineUris) mineSelected.add(u.toString());
        }
        refreshChecks();
        updateSelectionUi();
    }

    /** 按当前选中集合刷新所有格子的勾选圈（仅 60 个以内，开销很小）。 */
    private void refreshChecks() {
        if (mineGrid == null || mineUris == null) return;
        int n = Math.min(mineGrid.getChildCount(), mineUris.size());
        for (int i = 0; i < n; i++) {
            View cell = mineGrid.getChildAt(i);
            if (cell instanceof FrameLayout && ((FrameLayout) cell).getChildCount() > 2) {
                View c = ((FrameLayout) cell).getChildAt(2);
                if (c instanceof TextView) {
                    TextView check = (TextView) c;
                    check.setVisibility(mineSelecting ? View.VISIBLE : View.GONE);
                    applyCheckState(check, mineSelected.contains(mineUris.get(i).toString()));
                }
            }
        }
    }

    /** 刷新操作条文字 / 按钮可用状态，以及列表标题右侧「选择」入口。 */
    private void updateSelectionUi() {
        int n = mineSelected.size();
        int total = mineUris == null ? 0 : mineUris.size();
        boolean showBar = mineSelecting && currentTab == TAB_MINE;
        if (mineSelBar != null) {
            mineSelBar.setVisibility(showBar ? View.VISIBLE : View.GONE);
        }
        if (mineSelCount != null) mineSelCount.setText("已选 " + n + " 个");
        if (mineSelAll != null) {
            boolean all = n > 0 && n >= total;
            mineSelAll.setText(all ? "取消全选" : "全选");
        }
        if (mineSelDelete != null) {
            mineSelDelete.setEnabled(n > 0);
            mineSelDelete.setAlpha(n > 0 ? 1f : 0.45f);
            mineSelDelete.setText(n > 0 ? "删除 (" + n + ")" : "删除");
        }
        if (mineSelectBtn != null) {
            // 有视频且不在选择模式时才显示「选择」；空白页不显示
            mineSelectBtn.setVisibility(total > 0 && !mineSelecting ? View.VISIBLE : View.GONE);
        }
    }

    /** 删除前二次确认（删除后视频不进回收站，无法恢复）。 */
    private void confirmDeleteSelected() {
        final java.util.List<Uri> targets = new java.util.ArrayList<>();
        if (mineUris != null) {
            for (Uri u : mineUris) {
                if (mineSelected.contains(u.toString())) targets.add(u);
            }
        }
        if (targets.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle("删除选中的 " + targets.size() + " 个视频？")
                .setMessage("视频会从手机相册里永久删除，删除后无法恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> deleteVideos(targets))
                .show();
    }

    /**
     * 真正删除视频。
     *
     * <p>Android 11+（API 30）走系统 {@link MediaStore#createDeleteRequest}：
     * 由系统弹一次确认框，用户点允许后统一删除（跨应用归属的视频也能删）。
     * Android 10 逐条删自己创建的视频，遇到其他归属的用
     * {@code RecoverableSecurityException} 逐条请系统确认。
     */
    private void deleteVideos(java.util.List<Uri> targets) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                android.app.PendingIntent pi = MediaStore.createDeleteRequest(
                        getContentResolver(), targets);
                startIntentSenderForResult(pi.getIntentSender(), REQ_DELETE_MEDIA,
                        null, 0, 0, 0);
            } catch (Throwable t) {
                Diagnostics.error("我的-删除", t);
                toast("删除失败：" + shortError(t));
            }
            return;
        }
        deleteNextQ(targets, 0, false);
    }

    /** Android 10 及以下：逐条删除，能直删就直删，需要授权就拉起系统确认。 */
    private void deleteNextQ(java.util.List<Uri> targets, int index, boolean anyDeleted) {
        if (targets == null) {
            onDeleteFinished(false);
            return;
        }
        while (index < targets.size()) {
            Uri u = targets.get(index);
            try {
                getContentResolver().delete(u, null, null);
                anyDeleted = true;
                index++;
            } catch (SecurityException se) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        && se instanceof android.app.RecoverableSecurityException) {
                    pendingDeleteUris = new java.util.ArrayList<>(targets);
                    pendingDeleteIndex = index;
                    pendingDeleteAny = anyDeleted;
                    try {
                        android.app.PendingIntent pi =
                                ((android.app.RecoverableSecurityException) se)
                                        .getUserAction().getActionIntent();
                        startIntentSenderForResult(pi.getIntentSender(), REQ_DELETE_MEDIA,
                                null, 0, 0, 0);
                        return;
                    } catch (Throwable t) {
                        Diagnostics.error("我的-删除", t);
                        break;
                    }
                }
                Diagnostics.log("我的-删除", "跳过无权删除的视频：" + shortError(se));
                index++;
            } catch (Throwable t) {
                Diagnostics.error("我的-删除", t);
                index++;
            }
        }
        onDeleteFinished(anyDeleted);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_DELETE_MEDIA) return;
        if (resultCode != RESULT_OK) {
            boolean reload = pendingDeleteAny;
            pendingDeleteUris = null;
            pendingDeleteAny = false;
            toast("已取消删除");
            if (reload) refreshMine();
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && pendingDeleteUris != null) {
            java.util.List<Uri> rest = pendingDeleteUris;
            int next = pendingDeleteIndex + 1;
            pendingDeleteUris = null;
            pendingDeleteAny = false;
            // 刚才那条已获系统确认删除，所以 anyDeleted 一定为 true
            deleteNextQ(rest, next, true);
        } else {
            onDeleteFinished(true);
        }
    }

    /** 删除流程结束：退出多选、清空勾选、按相册最新内容重新铺列表。 */
    private void onDeleteFinished(boolean anyDeleted) {
        pendingDeleteUris = null;
        pendingDeleteAny = false;
        mineSelecting = false;
        mineSelected.clear();
        refreshChecks();
        updateSelectionUi();
        if (anyDeleted) {
            Diagnostics.log("我的-删除", "已删除所选视频");
            toast("已删除");
        }
        refreshMine();
    }

    private String formatVideoDuration(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long m = sec / 60, s = sec % 60;
        return String.format(java.util.Locale.US, "%02d:%02d", m, s);
    }

    private String formatTotalDuration(long ms) {
        long sec = Math.max(0L, ms / 1000L);
        long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        if (h > 0) return String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s);
        return String.format(java.util.Locale.US, "%02d:%02d", m, s);
    }

    /** 点个人资料卡：改昵称（只存在本机 SharedPreferences，不上传）。 */
    private void editNickname() {
        if (prefs == null) return;
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setSingleLine(true);
        input.setText(prefs.getString(K_NICK, "画胶相机用户"));
        input.setSelection(input.getText().length());
        int pad = dp(18);
        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(pad, dp(6), pad, 0);
        wrap.addView(input, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this)
                .setTitle("改昵称")
                .setView(wrap)
                .setPositiveButton("保存", (d, w) -> {
                    String n = input.getText().toString().trim();
                    if (n.isEmpty()) n = "画胶相机用户";
                    if (n.length() > 16) n = n.substring(0, 16);
                    prefs.edit().putString(K_NICK, n).apply();
                    if (mineName != null) mineName.setText(n);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------- 系统栏避让 ----------
    private void applySystemBarInsets() {
        getWindow().getDecorView().setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                topInset = bars.top;
                bottomInset = bars.bottom;
            } else {
                topInset = insets.getSystemWindowInsetTop();
                bottomInset = insets.getSystemWindowInsetBottom();
            }
            applyControlMargins();
            return insets;
        });
        getWindow().getDecorView().requestApplyInsets();
    }

    private void applyControlMargins() {
        if (hint == null || menuBtn == null || btn == null) return;

        RelativeLayout.LayoutParams lp = (RelativeLayout.LayoutParams) hint.getLayoutParams();
        lp.topMargin = dp(20) + topInset;
        hint.setLayoutParams(lp);

        RelativeLayout.LayoutParams mp = (RelativeLayout.LayoutParams) menuBtn.getLayoutParams();
        mp.topMargin = dp(12) + topInset;
        mp.rightMargin = dp(12);
        menuBtn.setLayoutParams(mp);

        // v2.2：快门按钮已并入底部导航中间格（是 nav_bar 的子视图、不是本 RelativeLayout 的直接子视图），
        // 不能再操作它的 RelativeLayout.LayoutParams；改为把回看条压在导航栏上方。
        if (replayBar != null) {
            RelativeLayout.LayoutParams rp =
                    (RelativeLayout.LayoutParams) replayBar.getLayoutParams();
            rp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM, RelativeLayout.TRUE);
            rp.bottomMargin = dp(64 + 12) + bottomInset;
            replayBar.setLayoutParams(rp);
        }

        // 取景框的提示文字要排在状态栏下面，别压住时间/电量
        if (guideOverlay != null) {
            guideOverlay.setTopInset(topInset);
        }

        // 底部导航栏让出系统手势区；首页 / 我的 / 详情页顶部避开状态栏
        if (navBar != null) {
            navBar.setPadding(0, 0, 0, bottomInset);
        }
        // 「我的」多选操作条压在底部导航栏上方
        if (mineSelBar != null) {
            RelativeLayout.LayoutParams sp =
                    (RelativeLayout.LayoutParams) mineSelBar.getLayoutParams();
            sp.bottomMargin = dp(64 + 12) + bottomInset;
            mineSelBar.setLayoutParams(sp);
        }
        if (screenHome != null) {
            screenHome.setPadding(0, topInset, 0, 0);
        }
        if (screenMine != null) {
            screenMine.setPadding(0, topInset, 0, 0);
        }
        if (detailScroll != null) {
            detailScroll.setPadding(0, topInset, 0, bottomInset);
        }
        // v1.28：三个模式按钮已改成垂直居中、靠右边缘，不再贴屏幕底部，
        // 不需要 bottomMargin 避让导航栏。
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    // ---------- 杂项 ----------
    private String shortError(Throwable e) {
        String m = e.getMessage();
        if (m == null || m.length() > 90) m = e.getClass().getSimpleName();
        return m;
    }

    private void setHint(String text, boolean error) {
        runOnUiThread(() -> {
            if (hint == null) return;
            hint.setText(text);
            hint.setTextColor(error ? Color.parseColor("#FF8A80") : Color.WHITE);
        });
    }

    private void toast(String message) {
        runOnUiThread(() -> Toast.makeText(this, message, Toast.LENGTH_SHORT).show());
    }

    /**
     * 从系统分享面板回到 App：如果回放层还开着，把刚才暂停的视频接着播。
     * 只在「确实是分享面板导致的这次暂停」情况下恢复，
     * 不会把已经看完的视频又从头播一遍。
     */
    @Override
    protected void onResume() {
        super.onResume();
        if (!shareSheetOpen) return;
        shareSheetOpen = false;
        try {
            if (replayOverlay != null && replayOverlay.getVisibility() == View.VISIBLE
                    && replayVideo != null) {
                replayVideo.start();
            }
        } catch (Throwable t) {
            Diagnostics.error("分享-恢复播放", t);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        timerHandler.removeCallbacks(timerTick);
        try {
            if (activeRecording != null) activeRecording.stop();
        } catch (Throwable ignored) {
        }
        if (provider != null) {
            try {
                provider.unbindAll();
            } catch (Throwable ignored) {
            }
        }
        if (analysisExecutor != null) {
            try {
                analysisExecutor.shutdown();
            } catch (Throwable ignored) {
            }
        }
        if (ioExecutor != null) {
            try {
                ioExecutor.shutdown();
            } catch (Throwable ignored) {
            }
        }
    }
}
