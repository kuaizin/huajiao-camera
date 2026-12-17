package com.kuaizi.zoetrope;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * 唱片取景框：画出唱片边缘弧在<b>真正的取景画面</b>里的真实投影，外加盘心标记。
 *
 * <p><b>这不再是一把随便画的取景尺，而是「实物唱片在该焦段下的样子」。</b>
 * 三种模式对应三种视野宽度，也就对应三种距离感：
 * <pre>
 *   整圆      视野＝盘全宽    → 远景：整张盘进得来
 *   半圆      视野＝盘半径    → 中景：拍到从盘心到盘边的那半张
 *   四分之一圆 视野＝盘宽 1/4 → 近景：斜切过盘边，画面里只剩盘的一角
 * </pre>
 *
 * <p><b>为什么框线要按「取景画面」而不是「整个屏幕」来画</b>（v1.18 修的关键 bug）：
 * PreviewView 用的是 fitCenter，16:9 的取景流放进 20:9 的屏幕后上下各留一条黑边，
 * 真正的画面只占中间一块。框线若按整屏高度算，弧线会整体错位，
 * 用户照着框线对距离永远对不准。所以这里所有几何都以
 * {@link #setContentRect} 给出的「画面真实区域」为基准。
 *
 * <p><b>半径不是画着好看的，是算出来的</b>：视野宽 = 唱片宽 × viewRatio，
 * 也就是唱片直径正好占画面宽度的 1/viewRatio，因此
 * <pre>
 *   半径 = 画面宽度 ÷ (2 × viewRatio)
 * </pre>
 * 整圆 = 半屏宽，半圆 = 一屏宽，四分之一圆 = 两屏宽 —— 与实拍照片逐一对上。
 *
 * <p>四分之一圆的盘心位置也不是拍脑袋定的：弧线固定穿过画面上边缘 60% 处
 * 与右边缘 11% 处，圆心落在这条弦的垂直平分线上、离弦中点
 * √(r² − (弦长/2)²) 处。这一组解出来的圆心位置与用户实拍照片的圆拟合结果
 * 几乎完全重合（照片实测 −0.089w, 1.057h；本解 −0.074w, 1.060h）。
 *
 * <p>盘心标记分三种情况：画面内画圆环 + 十字；压在边缘上时圆环被裁成半圆环；
 * 落在画面外时画一条虚线引线指向盘心方向。
 *
 * <p><b>半圆 / 四分之一圆也画同心弧</b>（v1.23 新增）：只画一条盘边弧时，
 * 用户无从判断「弧度对不对、盘边离画面边差多少」。所以这两种模式额外画两条
 * 与盘边弧同心的参考弧，参照物从 1 条变成 3 条，定位一下就有依据了：
 * <ul>
 *   <li><b>半圆</b>：画的是与整圆模式一模一样的两个环带地标（0.68 / 0.46），
 *       画面里能看到什么就画什么，切换模式时地标不跳；</li>
 *   <li><b>四分之一圆</b>：画面里只剩外格带，上面两个地标都在画面外画不出来，
 *       于是改成盘边内侧的两条参考弧（0.95 / 0.85），与盘边弧同心、同弧度。</li>
 * </ul>
 *
 * <p>不消费触摸事件，点击会穿透到下面的取景画面。
 */
public class DiscGuideView extends View {

    /** 中间参考圈占外圈半径的比例（对应盘上外环带与内环带之间）。 */
    private static final float MID_RATIO = 0.68f;
    /** 内圈（内环带）占外圈半径的比例。 */
    private static final float INNER_RATIO = 0.46f;

    /** 四分之一圆：弧线与画面上边缘的交点位置（占画面宽度比例）。 */
    private static final float QUARTER_TOP_CROSS = 0.60f;
    /** 四分之一圆：弧线与画面右边缘的交点位置（占画面高度比例）。 */
    private static final float QUARTER_RIGHT_CROSS = 0.11f;

    /**
     * 半圆模式的两条同心弧（占唱片半径的比例）。
     *
     * <p>取的是与<b>整圆模式完全一致的两个实体地标</b>：
     * 外格带与内格带的分界线（0.68）、内格带的内边界（0.46）。
     * 换句话说，半圆画面里能看到哪两个环带边界，这里就画哪两个 ——
     * 用户在整圆 / 半圆之间切换时，地标不会跳，参照物始终对得上。
     */
    private static final float HALF_REF_OUTER = MID_RATIO;
    private static final float HALF_REF_INNER = INNER_RATIO;

    /**
     * 四分之一圆模式的两条同心弧（占唱片半径的比例）。
     *
     * <p>这个模式下画面里<b>只剩外格带（画格那一环）</b>，
     * 上面的两个地标（0.68 / 0.46）全都落在画面之外，画了也看不见。
     * 所以改为在盘边内侧给两条参考弧：0.95 紧贴盘边、0.85 更靠里，
     * 两条弧与盘边弧同心，弧度一致，用户照着弧的弯曲程度就能判出
     * 「盘边到画面顶边/右边还差多少」，据此微调距离。
     */
    private static final float QUARTER_REF_OUTER = 0.95f;
    private static final float QUARTER_REF_INNER = 0.85f;

    private DiscMath.Mode mode = DiscMath.Mode.FULL;

    /** 取景画面在视图里的真实区域（fitCenter 之后）。 */
    private final RectF content = new RectF();
    private boolean contentReady = false;
    /** 状态栏高度（像素）：提示文字要排在它下面，不能压在时间/电量上。 */
    private int topInset = 0;
    /** 唱片半径 ÷ 画面宽度。由外部按视野模型算好传进来。 */
    private float radiusRatio = 0.5f;

    private final Paint shapePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint midPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint refPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint anchorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path scratch = new Path();

    public DiscGuideView(Context context) {
        super(context);
        init();
    }

    public DiscGuideView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public DiscGuideView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        setClickable(false);
        setFocusable(false);

        // 唱片边缘弧：亮白粗线
        shapePaint.setStyle(Paint.Style.STROKE);
        shapePaint.setStrokeWidth(dp(2.2f));
        shapePaint.setColor(Color.argb(235, 255, 255, 255));
        shapePaint.setShadowLayer(dp(2), 0, dp(1), Color.argb(200, 0, 0, 0));

        // 外环带边界
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(dp(1.6f));
        ringPaint.setColor(Color.argb(200, 255, 255, 255));

        // 中间参考圈
        midPaint.setStyle(Paint.Style.STROKE);
        midPaint.setStrokeWidth(dp(1f));
        midPaint.setColor(Color.argb(95, 255, 255, 255));

        // 半圆 / 四分之一圆模式的两条同心参考弧。
        // 比整圆模式的中间圈略亮一点 —— 这两条弧是用户对位的主要参照物，
        // 在明亮的取景画面上不能淡到看不见。
        refPaint.setStyle(Paint.Style.STROKE);
        refPaint.setStrokeWidth(dp(1.2f));
        refPaint.setColor(Color.argb(150, 255, 255, 255));
        refPaint.setShadowLayer(dp(1.5f), 0, dp(0.5f), Color.argb(180, 0, 0, 0));

        // 格位刻度
        tickPaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeWidth(dp(1f));
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        tickPaint.setColor(Color.argb(170, 110, 226, 255));

        // 盘外压暗
        scrimPaint.setStyle(Paint.Style.FILL);
        scrimPaint.setColor(Color.argb(120, 0, 0, 0));

        labelPaint.setColor(Color.argb(240, 255, 255, 255));
        labelPaint.setTextSize(dp(10.5f));
        labelPaint.setShadowLayer(dp(2), 0, dp(1), Color.argb(200, 0, 0, 0));

        anchorPaint.setStyle(Paint.Style.STROKE);
        anchorPaint.setStrokeWidth(dp(1.4f));
        anchorPaint.setColor(Color.argb(235, 255, 196, 64));

        // 引线：盘心在画面外时，从画面中心指向盘心方向
        leaderPaint.setStyle(Paint.Style.STROKE);
        leaderPaint.setStrokeWidth(dp(1.2f));
        leaderPaint.setColor(Color.argb(210, 255, 196, 64));

        hintPaint.setColor(Color.argb(235, 255, 255, 255));
        hintPaint.setTextSize(dp(12f));
        hintPaint.setTextAlign(Paint.Align.CENTER);
        hintPaint.setShadowLayer(dp(3), 0, dp(1), Color.argb(220, 0, 0, 0));
    }

    public void setMode(DiscMath.Mode m) {
        if (m == null || m == this.mode) return;
        this.mode = m;
        invalidate();
    }

    public DiscMath.Mode getMode() {
        return mode;
    }

    /**
     * 设置取景画面在本视图里的真实区域。
     *
     * @param rect 画面区域（视图坐标）；传 null 表示按整个视图算
     */
    public void setContentRect(RectF rect) {
        if (rect == null) {
            contentReady = false;
        } else {
            content.set(rect);
            contentReady = rect.width() > 1f && rect.height() > 1f;
        }
        invalidate();
    }

    /**
     * 设置状态栏高度（像素），提示文字排到它下面。
     */
    public void setTopInset(int inset) {
        if (inset == topInset) return;
        topInset = inset;
        invalidate();
    }

    /**
     * 设置唱片半径占画面宽度的比例。
     *
     * <p>正常就是 1/(2×viewRatio)；只有在取景流与录像流比例不一致时才会被修正。
     */
    public void setRadiusRatio(float ratio) {
        if (ratio <= 0.01f) return;
        this.radiusRatio = ratio;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(android.view.MotionEvent event) {
        // 触摸一律穿透给下面的取景画面
        return false;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        // 没有画面区域信息时退回到整屏，保证不会画错位置
        RectF box = contentReady ? content : new RectF(0, 0, w, h);
        float cw = box.width();
        float ch = box.height();
        if (cw <= 0 || ch <= 0) return;

        // 唱片半径：由视野模型算出，唱片直径正好占画面宽度的 1/viewRatio
        float rOut = cw * radiusRatio;

        float cx;
        float cy;
        switch (mode) {
            case HALF:
                // 盘心压在画面左边缘中点，半径 = 一个画面宽
                // → 弧线从左上角附近弯到右边缘中点再回左下角附近，
                //   画面里就是唱片的右半张
                cx = box.left;
                cy = box.centerY();
                break;
            case QUARTER:
                // 盘心在画面左下角外侧：弧线固定穿过上边缘 60% 处与右边缘 11% 处，
                // 圆心取这条弦的垂直平分线上、离弦中点 √(r² − 半弦²) 处。
                // 这个解与实拍照片的圆拟合结果几乎重合。
                float[] q = quarterCenter(box, rOut);
                cx = q[0];
                cy = q[1];
                break;
            case FULL:
            default:
                // 整张盘入镜：盘心在正中，半径 = 半个画面宽
                cx = box.centerX();
                cy = box.centerY();
                break;
        }

        // 盘外压暗：画面矩形减去唱片圆（只在取景画面范围内做）
        int save = canvas.save();
        canvas.clipRect(box);
        drawScrim(canvas, box, cx, cy, rOut);

        // 唱片边缘弧：把画布裁到画面内再描圆周，
        // 落在画面里的那一段弧自然就是「唱片边缘在画面里的投影」
        canvas.drawCircle(cx, cy, rOut, shapePaint);

        if (mode == DiscMath.Mode.FULL) {
            // 只有整圆模式下 rOut 才是盘外径的真实投影，
            // 这时才画得出内外环带的同心圈与 54 格位刻度
            canvas.drawCircle(cx, cy, rOut * MID_RATIO, midPaint);
            canvas.drawCircle(cx, cy, rOut * INNER_RATIO, ringPaint);
            drawTicks(canvas, cx, cy, rOut);
        } else {
            // 半圆 / 四分之一圆：加两条与盘边弧同心的参考弧，帮助定位。
            // 画布已经裁到取景画面内，画面外的部分自然被裁掉。
            if (mode == DiscMath.Mode.HALF) {
                // 与整圆一致的两个环带地标
                canvas.drawCircle(cx, cy, rOut * HALF_REF_OUTER, refPaint);
                canvas.drawCircle(cx, cy, rOut * HALF_REF_INNER, ringPaint);
            } else {
                // 画面里只剩外格带，改用盘边内侧的两条参考弧
                canvas.drawCircle(cx, cy, rOut * QUARTER_REF_OUTER, ringPaint);
                canvas.drawCircle(cx, cy, rOut * QUARTER_REF_INNER, refPaint);
            }
        }
        canvas.restoreToCount(save);

        // 唱片盘心锚点
        drawAnchor(canvas, cx, cy, box);

        // 顶部提示
        drawHint(canvas, w, h);
    }

    /**
     * 四分之一圆模式的盘心位置。
     *
     * <p>弧线穿过 P1（上边缘 60% 处）与 P2（右边缘 11% 处），
     * 圆心在弦 P1P2 的垂直平分线上，且到 P1、P2 的距离都等于 r。
     * 取「左下」那一侧的那个解 —— 盘心因此落在画面左下角外侧，
     * 画面里几乎全是唱片外圈，右上角一小块才是盘外。
     */
    private float[] quarterCenter(RectF box, float r) {
        float cw = box.width();
        float ch = box.height();
        float p1x = box.left + QUARTER_TOP_CROSS * cw;
        float p1y = box.top;
        float p2x = box.right;
        float p2y = box.top + QUARTER_RIGHT_CROSS * ch;

        float dx = p2x - p1x;
        float dy = p2y - p1y;
        float len = (float) Math.hypot(dx, dy);
        float half = len / 2f;
        float mx = (p1x + p2x) / 2f;
        float my = (p1y + p2y) / 2f;

        if (len < 1f || half >= r * 0.98f) {
            // 兜底：画面太扁 / 半径太小，硬解不出来时就把盘心压到左下角外侧
            return new float[]{box.left - 0.08f * cw, box.bottom + 0.06f * ch};
        }
        float off = (float) Math.sqrt(Math.max(r * r - half * half, 1f));
        // 弦方向 (dx,dy) 的左法线 (-dy,dx) 指向左下，正是我们要的那一侧
        return new float[]{mx + (-dy / len) * off, my + (dx / len) * off};
    }

    /** 盘外压暗。 */
    private void drawScrim(Canvas canvas, RectF box, float cx, float cy, float r) {
        scratch.reset();
        scratch.addRect(box.left, box.top, box.right, box.bottom, Path.Direction.CW);
        scratch.addCircle(cx, cy, r, Path.Direction.CW);
        scratch.setFillType(Path.FillType.EVEN_ODD);
        canvas.drawPath(scratch, scrimPaint);
    }

    /** 54 个格位刻度（每格 6.67°）。 */
    private void drawTicks(Canvas canvas, float cx, float cy, float rOut) {
        int cells = DiscMath.OUTER_CELLS;
        float step = 360f / cells;
        float tickLen = dp(9);
        for (int i = 0; i < cells; i++) {
            double a = Math.toRadians(i * step);
            float cos = (float) Math.cos(a);
            float sin = (float) Math.sin(a);
            canvas.drawLine(cx + cos * (rOut - tickLen), cy + sin * (rOut - tickLen),
                    cx + cos * rOut, cy + sin * rOut, tickPaint);
        }
    }

    /**
     * 唱片盘心锚点。
     *
     * <p>盘心可能落在画面正中、压在画面边缘上，或者干脆在画面之外，
     * 三种情况分别用不同的标记方式：
     * <ul>
     *   <li><b>画面内</b>：小圆环 + 十字，直接标出盘心；</li>
     *   <li><b>压在边缘上</b>：圆环被画面裁掉一半，天然形成「半圆环」，
     *       一眼就知道盘心就在这条边上；</li>
     *   <li><b>画面外</b>：画一条虚线引线指向盘心方向，
     *       落点画个小圆点并标注「盘心在此方向」。</li>
     * </ul>
     */
    private void drawAnchor(Canvas canvas, float cx, float cy, RectF box) {
        boolean inside = cx > box.left - dp(2) && cx < box.right + dp(2)
                && cy > box.top - dp(2) && cy < box.bottom + dp(2);

        if (inside) {
            float r = dp(9);
            canvas.drawCircle(cx, cy, r, anchorPaint);
            canvas.drawLine(cx - r * 1.7f, cy, cx + r * 1.7f, cy, anchorPaint);
            // 十字的竖臂：两个 x 都必须是 cx。
            // 以前这里写成了 (cx, cy - r*1.7f, cy, cy + r*1.7f) —— 第二个 x 误写成 cy，
            // 于是这根竖臂变成一条从盘心上方斜着甩到画面右下的长线：
            // 整圆模式下像根乱指的指针，半圆模式下直接横穿整个画面。
            canvas.drawLine(cx, cy - r * 1.7f, cx, cy + r * 1.7f, anchorPaint);
            // 盘心压在画面边缘时，圆环会被裁掉一半，天然形成「半圆环」
            float tx = Math.min(box.right - dp(40), Math.max(box.left + dp(40), cx));
            float ty = cy + r * 3.4f;
            if (ty > box.bottom - dp(6)) ty = cy - r * 3.2f;
            if (ty < box.top + dp(18)) ty = box.top + dp(18);
            canvas.drawText("唱片盘心", tx, ty, labelPaint);
            return;
        }

        // 盘心在画面外：从画面中心朝盘心方向画虚线，直到画面边界
        float ccx = box.centerX();
        float ccy = box.centerY();
        float dx = cx - ccx;
        float dy = cy - ccy;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1) return;

        float t = boundaryHit(ccx, ccy, dx, dy, box);
        float ex = ccx + dx * t;
        float ey = ccy + dy * t;

        // 虚线引线（自己画短线段，避免不同 ROM 虚线笔刷表现不一致）
        float step = dp(9);
        float total = len * t;
        for (float d = 0; d < total; d += step * 2) {
            float d2 = Math.min(d + step, total);
            canvas.drawLine(ccx + dx / len * d, ccy + dy / len * d,
                    ccx + dx / len * d2, ccy + dy / len * d2, leaderPaint);
        }

        canvas.drawCircle(ex, ey, dp(5), anchorPaint);
        // 文字放在落点内侧，别跑出屏幕
        boolean right = ex < box.centerX();
        float tx = right ? ex + dp(10) : ex - dp(10) - dp(72);
        float ty = Math.min(box.bottom - dp(6), Math.max(box.top + dp(16), ey));
        canvas.drawText("盘心在此方向", tx, ty, labelPaint);
    }

    /**
     * 射线 (x,y)+t·(dx,dy) 与画面矩形边界相交的参数 t（取最近的交点）。
     */
    private static float boundaryHit(float x, float y, float dx, float dy, RectF box) {
        float best = Float.MAX_VALUE;
        if (dx > 0) best = Math.min(best, (box.right - x) / dx);
        if (dx < 0) best = Math.min(best, (box.left - x) / dx);
        if (dy > 0) best = Math.min(best, (box.bottom - y) / dy);
        if (dy < 0) best = Math.min(best, (box.top - y) / dy);
        if (best == Float.MAX_VALUE || best < 0) best = 0.5f;
        return Math.min(best, 1f);
    }

    /**
     * 顶部一行操作提示。
     *
     * <p>v1.18 起不再往屏幕上画这行字 —— 画面上方的状态行（打开就拍…）
     * 和取景画面本身都该保持干净，说明文字挪到右下角的面板里。
     */
    private void drawHint(Canvas canvas, float w, float h) {
        // 保留空实现：说明文字已移入右侧面板
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
