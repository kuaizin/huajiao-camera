# -*- coding: utf-8 -*-
"""离线复刻 DiscGuideView 的几何，验算同心弧的落位并出预览图。

坐标与 Android 一致：x 向右、y 向下；content box 就是「真正的取景画面」。
"""
import math
import os

# ---- 与 DiscGuideView / DiscMath 一致的常量 ----
QUARTER_TOP_CROSS = 0.60
QUARTER_RIGHT_CROSS = 0.11
MID_RATIO = 0.68
INNER_RATIO = 0.46
HALF_REF = (0.68, 0.46)
QUARTER_REF = (0.95, 0.85)

VIEW_RATIO = {"FULL": 1.0, "HALF": 0.5, "QUARTER": 0.25}


def quarter_center(box, r):
    left, top, right, bottom = box
    cw = right - left
    ch = bottom - top
    p1x = left + QUARTER_TOP_CROSS * cw
    p1y = top
    p2x = right
    p2y = top + QUARTER_RIGHT_CROSS * ch
    dx, dy = p2x - p1x, p2y - p1y
    ln = math.hypot(dx, dy)
    half = ln / 2.0
    mx, my = (p1x + p2x) / 2.0, (p1y + p2y) / 2.0
    if ln < 1 or half >= r * 0.98:
        return left - 0.08 * cw, bottom + 0.06 * ch
    off = math.sqrt(max(r * r - half * half, 1.0))
    return mx + (-dy / ln) * off, my + (dx / ln) * off


def geometry(mode, box, radius_ratio=None):
    """返回 (cx, cy, r_out, [(ratio, radius), ...])"""
    left, top, right, bottom = box
    cw = right - left
    if radius_ratio is None:
        radius_ratio = 1.0 / (2.0 * VIEW_RATIO[mode])
    r = cw * radius_ratio
    if mode == "HALF":
        cx, cy = left, (top + bottom) / 2.0
    elif mode == "QUARTER":
        cx, cy = quarter_center(box, r)
    else:
        cx, cy = (left + right) / 2.0, (top + bottom) / 2.0
    if mode == "FULL":
        refs = [(MID_RATIO, r * MID_RATIO), (INNER_RATIO, r * INNER_RATIO)]
    elif mode == "HALF":
        refs = [(q, r * q) for q in HALF_REF]
    else:
        refs = [(q, r * q) for q in QUARTER_REF]
    return cx, cy, r, refs


def visible_arc_len(cx, cy, radius, box, samples=4000):
    """圆与取景画面相交出来的弧长占比（采样法），用于判断这条弧是否真的画得出来。"""
    left, top, right, bottom = box
    hit = 0
    step = 2 * math.pi / samples
    for i in range(samples):
        a = i * step
        x = cx + math.cos(a) * radius
        y = cy + math.sin(a) * radius
        if left - 1e-6 <= x <= right + 1e-6 and top - 1e-6 <= y <= bottom + 1e-6:
            hit += 1
    return hit / samples


def radius_span(box, cx, cy):
    """取景画面里能看到的半径范围（盘心到画面四角的距离）。"""
    left, top, right, bottom = box
    ds = []
    for x in (left, right):
        for y in (top, bottom):
            ds.append(math.hypot(x - cx, y - cy))
    return min(ds), max(ds)


# ---------------- 验算 ----------------
print("=" * 74)
print("同心弧可见性验算（内容框按 16:9 / 4:3 / 1:1 三种取景比例）")
print("=" * 74)
for aspect, tag in ((16 / 9, "16:9"), (4 / 3, "4:3"), (1.0, "1:1")):
    cw = 1000.0
    ch = cw / aspect
    box = (0.0, 0.0, cw, ch)
    print(f"\n--- 取景画面比例 {tag}（{cw:.0f}×{ch:.0f}）---")
    for mode in ("FULL", "HALF", "QUARTER"):
        cx, cy, r, refs = geometry(mode, box)
        rmin, rmax = radius_span(box, cx, cy)
        print(f"  {mode:8s} 盘心=({cx:8.1f},{cy:8.1f}) rOut={r:7.1f} "
              f"画面可见半径 {rmin / r:.3f}~{rmax / r:.3f} rOut")
        for ratio, rad in refs:
            frac = visible_arc_len(cx, cy, rad, box)
            state = "可见" if frac > 0.005 else "★画面外，看不见"
            print(f"      弧 ratio={ratio:.2f}  半径={rad:8.1f}  "
                  f"在画面内的弧长占比={frac * 100:5.1f}%  {state}")


# ---------------- 预览图 ----------------
def render(mode, box, W, H, path, title):
    from PIL import Image, ImageDraw, ImageFilter
    cx, cy, r, refs = geometry(mode, box)
    left, top, right, bottom = [int(v) for v in box]

    # 1) 底图：屏幕黑边 + 取景画面区域
    img = Image.new("RGB", (W, H), (12, 13, 16))
    d = ImageDraw.Draw(img)
    for y in range(top, bottom):
        t = (y - top) / max(1, (bottom - top))
        d.line([(left, y), (right, y)], fill=(int(56 + 34 * t), int(60 + 34 * t), int(66 + 36 * t)))

    # 2) 盘外压暗：只压在取景画面内，画面外（黑边）不受影响
    dark = Image.new("L", (W, H), 0)
    dd = ImageDraw.Draw(dark)
    dd.rectangle([left, top, right, bottom], fill=120)
    hole = Image.new("L", (W, H), 0)
    ImageDraw.Draw(hole).ellipse([cx - r, cy - r, cx + r, cy + r], fill=255)
    dark = Image.composite(Image.new("L", (W, H), 0), dark, hole)
    img = Image.composite(Image.new("RGB", (W, H), (0, 0, 0)), img, dark)

    # 3) 取景框图层：所有线条都裁到取景画面内
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    # 盘边弧：2.2dp 亮白粗线（1080 宽 ≈ 2.75 密度 → 6px）
    ld.ellipse([cx - r, cy - r, cx + r, cy + r], outline=(255, 255, 255, 235), width=6)
    for ratio, rad in refs:
        if ratio in (0.46, 0.95):
            w, col = 4, (255, 255, 255, 200)      # ringPaint：1.6dp / alpha 200
        else:
            w, col = 3, (255, 255, 255, 150)      # refPaint：1.2dp / alpha 150
        ld.ellipse([cx - rad, cy - rad, cx + rad, cy + rad], outline=col, width=w)
    if mode == "FULL":
        # 54 格位刻度（对照用，整圆模式本来就有）
        import math as _m
        for i in range(54):
            a = _m.radians(i * 360.0 / 54)
            ld.line([cx + _m.cos(a) * (r - 25), cy + _m.sin(a) * (r - 25),
                     cx + _m.cos(a) * r, cy + _m.sin(a) * r],
                    fill=(110, 226, 255, 170), width=3)
    # 盘心锚点
    ld.ellipse([cx - 9, cy - 9, cx + 9, cy + 9], outline=(255, 196, 64, 235), width=3)
    ld.line([cx - 16, cy, cx + 16, cy], fill=(255, 196, 64, 235), width=3)
    ld.line([cx, cy - 16, cx, cy + 16], fill=(255, 196, 64, 235), width=3)

    mask = Image.new("L", (W, H), 0)
    ImageDraw.Draw(mask).rectangle([left, top, right, bottom], fill=255)
    layer.putalpha(Image.composite(layer.getchannel("A"), Image.new("L", (W, H), 0), mask))
    img = Image.alpha_composite(img.convert("RGBA"), layer).convert("RGB")

    d = ImageDraw.Draw(img)
    d.text((16, 16), title, fill=(255, 255, 255))
    img.save(path)
    print("  写出", path)


if __name__ == "__main__":
    os.makedirs(os.path.dirname(os.path.abspath(__file__)), exist_ok=True)
    out = os.path.dirname(os.path.abspath(__file__))
    # 模拟 1080×2400 屏幕，16:9 取景画面 fitCenter 居中
    W, H = 1080, 2400
    cw = 1080.0
    ch = cw / (16 / 9)
    top = (H - ch) / 2.0
    box = (0.0, top, cw, top + ch)
    render("HALF", box, W, H, os.path.join(out, "preview_half.png"), "HALF  半圆 + 2 条同心弧")
    render("QUARTER", box, W, H, os.path.join(out, "preview_quarter.png"), "QUARTER  四分之一圆 + 2 条同心弧")
    render("FULL", box, W, H, os.path.join(out, "preview_full.png"), "FULL  整圆（对照，无改动）")
