# -*- coding: utf-8 -*-
"""在真机截图上找出取景框的白线位置，与几何预测值逐条核对。

用法: python check_overlay_pixels.py <截图> [FULL|HALF|QUARTER]
"""
import math
import sys

from PIL import Image

PNG = sys.argv[1]
MODE = sys.argv[2] if len(sys.argv) > 2 else "QUARTER"

# 与 App 一致的几何（竖屏，9:16 取景流在 1080x2400 屏上 fitCenter → 上下各留 240 黑边）
W, H = 1080, 2400
cw = W
ch = cw * 16 / 9          # 竖向取景流：1080x1920
top = (H - ch) / 2.0        # 240
box = (0.0, top, W, top + ch)

VIEW_RATIO = {"FULL": 1.0, "HALF": 0.5, "QUARTER": 0.25}
R_OUT = cw / (2 * VIEW_RATIO[MODE])

if MODE == "FULL":
    CX, CY = cw / 2.0, top + ch / 2.0
    ARCS = [("盘边弧 1.00", R_OUT), ("参考圈 0.68", R_OUT * 0.68),
            ("内圈 0.46", R_OUT * 0.46)]
elif MODE == "HALF":
    CX, CY = 0.0, top + ch / 2.0
    ARCS = [("盘边弧 1.00", R_OUT), ("参考弧 0.68", R_OUT * 0.68),
            ("参考弧 0.46", R_OUT * 0.46)]
else:
    # 四分之一圆：弧线固定穿过上边缘 60% 处与右边缘 11% 处，圆心取左下那一侧
    P1 = (0.60 * cw, top)
    P2 = (W, top + 0.11 * ch)
    dx, dy = P2[0] - P1[0], P2[1] - P1[1]
    ln = math.hypot(dx, dy)
    half = ln / 2
    mx, my = (P1[0] + P2[0]) / 2, (P1[1] + P2[1]) / 2
    off = math.sqrt(R_OUT ** 2 - half ** 2)
    CX = mx + (-dy / ln) * off
    CY = my + (dx / ln) * off
    ARCS = [("盘边弧 1.00", R_OUT), ("参考弧 0.95", R_OUT * 0.95),
            ("参考弧 0.85", R_OUT * 0.85)]


def arc_x(y, r):
    """圆在扫描线 y 处的右侧交点 x；无交点返回 None。"""
    v = y - CY
    if abs(v) > r:
        return None
    x = CX + math.sqrt(r * r - v * v)
    return x if box[0] <= x <= box[2] else None


img = Image.open(PNG).convert("RGB")
px = img.load()
print(f"截图 {PNG}  {img.size}   模式 {MODE}")
print(f"预测盘心 = ({CX:.1f}, {CY:.1f})，盘半径 = {R_OUT:.0f}，取景画面 = {box}")
print()
print(f"{'扫描线 y':>9} | {'实测白线 x':<26} | 预测")
for y in (280, 320, 400, 500, 600, 700, 800, 900, 1000, 1100, 1200, 1300, 1500, 1700, 1900, 2100):
    xs = []
    run = None
    for x in range(W):
        r, g, b = px[x, y]
        bright = r > 140 and g > 140 and b > 140 and max(r, g, b) - min(r, g, b) < 45
        if bright and run is None:
            run = x
        elif not bright and run is not None:
            if x - run >= 2:
                xs.append((run + x - 1) / 2)
            run = None
    if run is not None:
        xs.append((run + W - 1) / 2)
    pred = [(n, arc_x(y, r)) for n, r in ARCS]
    pred_s = "  ".join(f"{n.split()[0]}:{v:.0f}" for n, v in pred if v is not None)
    print(f"{y:>9} | {str([round(v) for v in xs]):<26} | {pred_s}")
