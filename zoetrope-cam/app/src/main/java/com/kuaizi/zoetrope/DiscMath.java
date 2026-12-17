package com.kuaizi.zoetrope;

import java.util.Locale;

/**
 * 唱片（走马灯盘）的取景视野、镜头焦段与拍摄距离计算。
 *
 * <p><b>这一版把「框线」重新定义成一把取景尺</b>。三种框线不是随便画的装饰，
 * 而是对应三种<b>视野宽度</b>，也就是三种距离感：
 * <pre>
 *   整圆     视野宽 = 唱片全宽     → 远景
 *   半圆     视野宽 = 唱片宽的一半 → 中景
 *   四分之一 视野宽 = 唱片宽的四分之一 → 近景
 * </pre>
 *
 * <p><b>核心几何</b>：35mm 等效焦距 f（毫米）在距离 d（毫米）处的视野宽度为
 * <pre>
 *   视野宽 W = 36 × d × 裁切系数 ÷ f
 * </pre>
 * 所以反过来：
 * <pre>
 *   要看到宽度为 V 的范围，需要的焦段  f = 36 × d × 裁切系数 ÷ V
 *   保持焦段 f 不变，要看到 V，手机要放到  d = f × V ÷ (36 × 裁切系数)
 * </pre>
 * 这两条式子就是「快速调整手机与唱片距离」的依据：框线一变，目标视野就变，
 * App 能立刻算出该用多长的焦段、以及手机该放多远。
 *
 * <p><b>裁切系数为什么不能省</b>（这一条是 v1.18 修的关键 bug）：
 * 36mm 是 35mm 画幅的<b>长边</b>，对应传感器的长边；手机竖着拍时，
 * 传感器的长边变成了<b>竖直</b>方向，横向只能看到短边那一窄条。
 * 再取景画面本身又是 16:9，传感器 4:3 —— 两层裁切叠起来，
 * 画面横向实际只看到传感器宽度的 56% 左右。
 * <pre>
 *   裁切系数 = min(画面长宽比, 传感器长宽比)
 * </pre>
 * 少了这一项，App 会多变焦 1.78 倍：整圆模式下整张唱片根本塞不进圆里，
 * 照着框线对距离只会越对越离谱。
 *
 * <p><b>为什么必须是「距离尺」而不是装饰线</b>：盘径固定时，
 * <pre>
 *   视野 = 盘径 × 1    →  等效焦段 f0    →  距离 d0
 *   视野 = 盘径 × 0.5  →  等效焦段 2f0   →  距离 0.5 d0
 *   视野 = 盘径 × 0.25 →  等效焦段 4f0   →  距离 0.25 d0
 * </pre>
 * 距离正好是 1 : 1/2 : 1/4 的关系 —— 这就是「远中近」三个距离的来源。
 * 手机主摄等效 25mm 拍一张 10 英寸盘，1× 时根本看不清半张盘，
 * 要么换长焦（画质被数字裁剪），要么<b>把手机拿近</b>。
 *
 * <p><b>盘速结论不变</b>（v1.13 起就是这套）：54 格/圈、33.33 转/分，
 * 转盘每帧正好推进一格，不重不漏不漂移。
 *
 * <p><b>v1.24 新增：两档帧率的取舍</b>。33⅓ 转/分 + 54 格/圈 + 30fps
 * 三者刚好咬合：每帧推进一格。这对纯黑胶是好事，走马灯效果成立。
 * 但画面里只要有<b>沿圆周 54 等分重复</b>的纹样（彩色贴纸、图案盘、
 * 密集沟槽），每帧都会转回原位，看起来纹丝不动 —— 频闪混叠。
 * 实测相邻两帧最佳对齐角仅 0.10°、NCC 0.97，而唱片实际转了 6.67°。
 *
 * <p><b>60fps 是「解除锁相」，但不是「平滑旋转」</b>（这点要说准）：
 * 60fps 下每帧推进 3.33°，正好是 6.67° 纹样周期的<b>一半</b>，
 * 落在奈奎斯特定理的分界线上。纹样不再转回原位（锁相解除了，
 * 这是它比 30fps 强的地方），但相邻两帧的图案仍然错开半格，
 * 视觉上表现为「一格一格地跳」而不是连续旋转。
 * <p>
 * 想要真正平滑的旋转，得让每帧推进远小于半个周期：
 * 把盘速降到 <b>16.67 转/分</b>（60fps 下每帧只走 1/4 格），
 * 或者换 120fps 拍摄（但那需要 high-speed 会话，App 目前没走那条路）。
 * <p>
 * 另外 30fps 锁相档的<b>单帧锐度更高</b>：那一档是手动 1/250s 短快门；
 * 60fps 档的曝光交给相机自动决定（原因见 MainActivity.buildExposureOptions
 * 的注释：AE 关闭时硬件会锁死 30fps）。不过实测 60fps 档相机在室内
 * 往往自己就选了 1/600s 左右的短快门，锐度并不吃亏。
 *
 * <p><b>内外环呈现不同</b>：一张盘是刚体，各环角速度相同；
 * 呈现速度的差别来自<b>两环带的格数不同</b>（经典走马灯盘外环格多、内环格少）——
 * 格数少的一圈循环周期短，图案就转得快。这与视场无关，
 * 但框线决定你把哪一圈拍全、拍多大。
 */
public final class DiscMath {

    private DiscMath() {
    }

    /** 外圈格数：本机 30fps「一帧一格」的对齐设计。 */
    public static final int OUTER_CELLS = 54;

    /** 每格圆心角（度）。 */
    public static final double CELL_DEG = 360.0 / OUTER_CELLS;

    /**
     * 黑胶标准转速（转/分）：33⅓。
     *
     * <p>这是<b>盘本身的物理属性</b>，与相机帧率无关 —— 换任何帧率，
     * 33⅓ 转/分的唱片转一圈都是 1.8 秒。早先这里写的是
     * {@code 60 * CAMERA_FPS / OUTER_CELLS}，等于把物理量挂在相机参数上，
     * 一旦加 60fps 档，这个数就会跟着漂。
     */
    public static final double DISC_RPM = 100.0 / 3.0;

    /** 相机录制帧率（锁相档）：30fps 每帧 33.3ms，正好推进一格。 */
    public static final int CAMERA_FPS = 30;

    /** 锁定盘速（转/分）：与黑胶标准转速一致，转盘每帧推进一格。 */
    public static final double LOCK_RPM = DISC_RPM;

    /** 一次动作循环占用时间（秒）：唱片转一圈 = 60 ÷ 33⅓ = 1.8 秒。 */
    public static final double CYCLE_SECONDS = 60.0 / DISC_RPM;

    /** 35mm 等效画幅宽度（毫米）：所有视野公式的基准。 */
    public static final double SENSOR_35MM = 36.0;

    /** 走马灯盘画面环的格数比（外环 : 内环），经典盘内环格数约为外环一半。 */
    public static final int INNER_RING_CELLS = OUTER_CELLS / 2;

    /** 三种取景。 */
    public enum Mode {
        /** 视野宽 = 唱片全宽：整张盘进得来，远景。 */
        FULL("整圆", "远景", 360.0, 1.00),
        /** 视野宽 = 唱片宽的一半：只看到半张盘，中景。 */
        HALF("半圆", "中景", 180.0, 0.50),
        /** 视野宽 = 唱片宽的四分之一：特写一角的盘，近景。 */
        QUARTER("四分之一圆", "近景", 90.0, 0.25);

        public final String label;
        /** 距离感：远 / 中 / 近。 */
        public final String shot;
        /** 框线扇区角度（度）：整圆 / 半圆 / 四分之一圆。 */
        public final double sweepDeg;
        /** 视野宽 = 唱片全宽 × viewRatio。 */
        public final double viewRatio;

        Mode(String label, String shot, double sweepDeg, double viewRatio) {
            this.label = label;
            this.shot = shot;
            this.sweepDeg = sweepDeg;
            this.viewRatio = viewRatio;
        }

        public static Mode fromOrdinal(int i) {
            Mode[] all = values();
            return (i >= 0 && i < all.length) ? all[i] : FULL;
        }
    }

    // ---------- 视野 / 焦段 / 距离 ----------

    /**
     * 画面横向「实际能看到传感器多少比例」。
     *
     * <p>画面比例（长宽比）比传感器更「窄」时，多出来的部分被裁掉了；
     * 反之以传感器为准，取两者小的那个。
     *
     * @param frameAspect  取景/录像画面的长宽比（竖屏下通常 9:16 = 0.5625）
     * @param sensorAspect 传感器物理尺寸的长宽比（竖屏下通常 4:3 = 0.75）
     */
    public static double frameFactor(double frameAspect, double sensorAspect) {
        double a = frameAspect > 0.05 ? frameAspect : 1.0;
        double k = sensorAspect > 0.05 ? sensorAspect : 1.0;
        return Math.min(a, k);
    }

    /** 当前焦段下、距离 dist 处**画面横向**能看到的视野宽度（毫米）。 */
    public static double viewWidthMm(double distMm, double focal35, double frameFactor) {
        if (focal35 <= 0 || distMm <= 0 || frameFactor <= 0) return 0;
        return SENSOR_35MM * distMm * frameFactor / focal35;
    }

    /** 要看到宽度为 viewMm 的范围，等效焦距需要多少（毫米）。 */
    public static double focalForView(double distMm, double viewMm, double frameFactor) {
        if (distMm <= 0 || viewMm <= 0 || frameFactor <= 0) return 0;
        return SENSOR_35MM * distMm * frameFactor / viewMm;
    }

    /** 保持等效焦距 focal35 不变，要看到 viewMm，手机该放多远（毫米）。 */
    public static double distanceForView(double focal35, double viewMm, double frameFactor) {
        if (focal35 <= 0 || viewMm <= 0 || frameFactor <= 0) return 0;
        return focal35 * viewMm / (SENSOR_35MM * frameFactor);
    }

    /** 该模式下的目标视野宽度（毫米）：唱片全宽 × viewRatio。 */
    public static double targetViewMm(Mode mode, double discMm) {
        if (discMm <= 0) return 0;
        return discMm * mode.viewRatio;
    }

    /** 该模式下的目标等效焦距（毫米）。 */
    public static double targetFocalMm(Mode mode, double discMm, double distMm, double frameFactor) {
        return focalForView(distMm, targetViewMm(mode, discMm), frameFactor);
    }

    /** 达到目标视野所需的变焦倍数（相对 1×）。 */
    public static double zoomNeeded(Mode mode, double discMm, double distMm,
                                    double f1x35, double frameFactor) {
        double f = targetFocalMm(mode, discMm, distMm, frameFactor);
        if (f <= 0 || f1x35 <= 0) return 1.0;
        return f / f1x35;
    }

    /** 保持当前等效焦距时，为了达到目标视野，手机该放多远（毫米）。 */
    public static double targetDistanceMm(Mode mode, double discMm, double focal35, double frameFactor) {
        return distanceForView(focal35, targetViewMm(mode, discMm), frameFactor);
    }

    /**
     * 框线上画的「唱片半径」占画面宽度的比例。
     *
     * <p>视野宽 = 唱片全宽 × viewRatio，也就是唱片直径正好占画面宽度的 1/viewRatio，
     * 所以半径 = 画面宽度 ÷ (2 × viewRatio)：
     * <pre>
     *   整圆       1/2 → 整张盘左右贴边
     *   半圆        1  → 盘心在左边缘，右半张铺满
     *   四分之一圆  2  → 盘心在左下外侧，边缘弧斜切右上角
     * </pre>
     */
    public static double guideRadiusRatio(Mode mode) {
        return 1.0 / (2.0 * mode.viewRatio);
    }

    // ---------- 文案 ----------

    private static String fmt1(double v) {
        return String.format(Locale.CHINA, "%.1f", v);
    }

    private static String fmt0(double v) {
        return String.format(Locale.CHINA, "%.0f", v);
    }

    private static String fmtZoom(double v) {
        return String.format(Locale.CHINA, "%.1f×", v);
    }

    /** 比例文字：1 → 「1」；0.5 → 「1/2」；0.25 → 「1/4」。 */
    private static String ratioText(double r) {
        if (Math.abs(r - 1.0) < 1e-6) return "1";
        if (Math.abs(r - 0.5) < 1e-6) return "1/2";
        if (Math.abs(r - 0.25) < 1e-6) return "1/4";
        return fmt1(r);
    }

    private static String cmText(double mm) {
        if (mm <= 0) return "—";
        return String.format(Locale.CHINA, "%.0fcm", mm / 10.0);
    }

    /**
     * 面板读数。
     *
     * <p>刻意做得很短：面板压在屏幕右下角（要避开四分之一圆模式的弧线），
     * 行数越少越好，每行也要短到不换行。
     */
    public static String summary(Mode mode, double discMm, double distMm,
                                  double f1x35, double currentZoom, double frameFactor) {
        double zoom = (currentZoom <= 0) ? 1.0 : currentZoom;
        double fNow = f1x35 * zoom;
        double dTarget = targetDistanceMm(mode, discMm, fNow, frameFactor);

        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.CHINA, "%s · %s%n", mode.label, mode.shot));
        sb.append(String.format(Locale.CHINA, "怎么对  %s%n", howToAlign(mode)));
        sb.append(String.format(Locale.CHINA, "视野  唱片宽 %s%n", ratioText(mode.viewRatio)));
        sb.append(String.format(Locale.CHINA, "焦段(等效)%smm%n", fmt1(fNow)));
        sb.append(String.format(Locale.CHINA, "变焦  %s%n", fmtZoom(zoom)));
        sb.append(String.format(Locale.CHINA, "距离  约%smm %s%n",
                fmt0(dTarget), cmText(dTarget)));
        sb.append(String.format(Locale.CHINA, "横向  取传感器%s%%",
                fmt0(frameFactor * 100)));
        return sb.toString();
    }

    /** 一句话说明这一档该怎么对。 */
    private static String howToAlign(Mode mode) {
        switch (mode) {
            case HALF:
                return "盘心贴左边缘";
            case QUARTER:
                return "盘心在左下外侧";
            case FULL:
            default:
                return "整张盘放进圆里";
        }
    }

    /** 菜单里的「取景框说明」全文。 */
    public static String explanation() {
        StringBuilder sb = new StringBuilder();
        sb.append("【框线是取景尺，不是装饰】\n");
        sb.append("三种框线对应三种视野宽度，也就对应三种距离：\n");
        sb.append("· 整圆 —— 视野 = 唱片全宽（远景）\n");
        sb.append("· 半圆 —— 视野 = 唱片宽的一半（中景）\n");
        sb.append("· 四分之一圆 —— 视野 = 唱片宽的四分之一（近景）\n\n");

        sb.append("【算式】\n");
        sb.append("1. 35mm 等效焦距 f（毫米）在距离 d（毫米）处的视野宽度：\n");
        sb.append("     视野宽 W = 36 × d × 裁切系数 ÷ f\n");
        sb.append("   裁切系数 = min(画面比例, 传感器比例) ≈ 56%\n");
        sb.append("   （竖屏时传感器的长边变成了竖直方向，横向只能看到窄窄一条）\n");
        sb.append("2. 反过来，要看到宽度 V：\n");
        sb.append("     需要焦段 f = 36 × d × 裁切系数 ÷ V\n");
        sb.append("     保持焦段不变，手机该放 d = f × V ÷ (36 × 裁切系数)\n");
        sb.append("3. 盘径固定时，三种视野对应的距离正好是 1 : 1/2 : 1/4 ——\n");
        sb.append("   这就是「远中近」三个距离的来源。\n\n");

        sb.append("【怎么用】\n");
        sb.append("1. 在设置里填两项：唱片直径、当前大致距离。\n");
        sb.append("2. 选一种框线。App 会算出该用的等效焦段并自动变焦；\n");
        sb.append("   如果设备变焦能力不够，面板会直接给出「手机该放多远」。\n");
        sb.append("3. 看着框线，把唱片边缘对齐到框线上 —— 距离就对了。\n\n");

        sb.append("【框线上画的是什么】\n");
        sb.append("画的是**唱片边缘弧在画面里的真实投影**，不是装饰线。\n");
        sb.append("框线画在真正的取景画面里（不是屏幕的信箱黑边上），\n");
        sb.append("所以弧线的位置和实物照片能对上：\n");
        sb.append("· 整圆：盘心在画面正中，整张盘左右正好贴边。\n");
        sb.append("· 半圆：盘心压在画面左边缘，弧线从左上角弯到右边缘\n");
        sb.append("  中点 —— 画面里正好是唱片的右半张。\n");
        sb.append("· 四分之一圆：盘心在画面左下角外侧，弧线斜切过右上角，\n");
        sb.append("  画面里几乎全是唱片外圈（画格那一环）。\n");
        sb.append("弧线之外是盘外，会被压暗，方便你对齐。\n\n");

        sb.append("【三种模式都有同心弧可对位】\n");
        sb.append("只有一条盘边弧时，很难看出「弧度对不对、盘边离画面边差多少」，\n");
        sb.append("所以半圆和四分之一圆都额外画了两条同心弧当参照：\n");
        sb.append("· 半圆：画的是与整圆一模一样的两个环带地标\n");
        sb.append("  （外格带/内格带分界、内格带内边界），切换模式地标不跳；\n");
        sb.append("· 四分之一圆：画面里只剩外格带，上面两个地标都在画面外，\n");
        sb.append("  改成在盘边内侧画两条参考弧，与盘边弧同心、同弧度，\n");
        sb.append("  照着弧的弯曲程度就能判出还差多少。\n\n");

        sb.append("【盘速与两档帧率】\n");
        sb.append("盘速是物理量：54 格/圈、33.33 转/分，转一圈 1.8 秒。\n");
        sb.append("· 30fps（锁相走马灯）—— 每帧 33.3ms，正好推进一格。\n");
        sb.append("  适合纯黑胶：每帧跳一格，走马灯效果成立；\n");
        sb.append("  这一档是手动 1/250s 短快门，单帧最锐利。\n");
        sb.append("  但画面里只要有沿圆周 54 等分重复的纹样\n");
        sb.append("  （彩色贴纸、图案盘、密集沟槽），每帧都会转回原位，\n");
        sb.append("  看起来纹丝不动 —— 这叫频闪混叠。\n");
        sb.append("  实测相邻两帧最佳对齐角只有 0.10°，而唱片实际转了 6.67°。\n");
        sb.append("· 60fps（连续动画，默认）—— 每帧 3.33°，正好半格。\n");
        sb.append("  纹样不再转回原位，锁相解除了，图案看得见在动。\n");
        sb.append("  注意它是「一格一格地跳」，不是连续旋转 ——\n");
        sb.append("  半格正好在奈奎斯特定理的分界线上。\n");
        sb.append("  想看真正平滑的旋转，把盘速降到 16.67 转/分（每帧 1/4 格）。\n");
        sb.append("  这一档曝光由相机自动决定（手动快门会让硬件锁死 30fps），\n");
        sb.append("  室内通常也会自己选到 1/600s 左右的短快门，锐度并不吃亏。\n\n");
        sb.append("手机相机支持的帧率因机型而异（有的最高只有 30fps）。\n");
        sb.append("App 启动时会先跟本机能力对账：撑不住 60fps 就自动切到 30fps 档，\n");
        sb.append("并在按钮上标出「本机无 60fps」，不会让你对着黑屏干瞪眼。\n\n");
        sb.append("所以：盘上有图案就用 60fps；纯黑胶想看走马灯就切 30fps。\n\n");
        sb.append("【两档帧率都怕手机发热】\n");
        sb.append("手机烫了，相机会自行把帧率降下来（硬件行为，App 挡不住），\n");
        sb.append("录出来就会忽快忽慢。取景上方会实时显示「实测 xx fps」，\n");
        sb.append("看到它掉到目标以下，说明该让手机歇一会儿了。\n\n");

        sb.append("【内外环为什么会呈现不同】\n");
        sb.append("一张盘是刚体，各环角速度相同；差别来自两环带的格数不同 ——\n");
        sb.append("格数少的一圈循环周期短，图案转得快。\n");
        sb.append("外环 54 格一圈 1.8 秒；内环 27 格一圈 0.9 秒。\n");
        sb.append("（把上面的 27 换成你自己盘上的实际内环格数即可）\n");
        return sb.toString();
    }
}
