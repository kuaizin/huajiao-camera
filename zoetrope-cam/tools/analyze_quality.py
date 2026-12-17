#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""成片画质综合分析：帧率稳定性 + 清晰度曲线 + 纹样对齐角。

三项核心指标
------------
1) 帧率与帧间隔分布 —— 掉帧在哪、有多严重
2) 逐帧清晰度（Laplacian 方差）时间曲线 —— 有没有跑焦段
3) 相邻帧旋转对齐角 + NCC —— **锁相判据**
   把后一帧在 ±8° 内旋转，找与前一帧最匹配的角。
   · 30fps 锁相档：盘每帧正好推进一格(6.67°)，纹样转回原位 → 最佳角 ≈ 0°，NCC 高
   · 60fps 连续档：每帧推进半格(3.33°)，纹样错开 → 最佳角 ≈ 3.33°，NCC 明显低
   这是「动画看不看得见」的物理判据。

用法: python analyze_quality.py <视频> [取样帧对数]
"""
import os
import sys

import cv2
import numpy as np


def frame_stats(cap):
    """逐帧读出：时间戳、清晰度、亮度、灰度图（降采样）。"""
    ts, sharp, bright, thumbs = [], [], [], []
    w = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
    h = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
    tw, th = 270, 480
    while True:
        ok, fr = cap.read()
        if not ok:
            break
        g = cv2.cvtColor(fr, cv2.COLOR_BGR2GRAY)
        small = cv2.resize(g, (tw, th), interpolation=cv2.INTER_AREA)
        lap = cv2.Laplacian(g, cv2.CV_64F).var()
        ts.append(cap.get(cv2.CAP_PROP_POS_MSEC))
        sharp.append(float(lap))
        bright.append(float(g.mean()))
        thumbs.append(small)
    return w, h, np.array(ts), np.array(sharp), np.array(bright), thumbs


def ncc(a, b, mask):
    x = a[mask].astype(np.float64)
    y = b[mask].astype(np.float64)
    x -= x.mean()
    y -= y.mean()
    d = np.sqrt((x * x).sum() * (y * y).sum())
    return float((x * y).sum() / d) if d > 1e-9 else 0.0


def best_rotation(a, b, max_deg=8.0, step=0.1):
    """在 ±max_deg 内旋转 b，找与 a 最匹配的角（亚度级）。"""
    h, w = a.shape
    cy, cx = h / 2.0, w / 2.0
    # 只在中心区域比较，避开边缘的旋转插值伪影
    yy, xx = np.mgrid[0:h, 0:w]
    rr = np.sqrt((yy - cy) ** 2 + (xx - cx) ** 2)
    mask = rr < (min(h, w) * 0.36)
    best_ang, best_score = None, -2.0
    for ang in np.arange(-max_deg, max_deg + step / 2, step):
        M = cv2.getRotationMatrix2D((cx, cy), ang, 1.0)
        br = cv2.warpAffine(b, M, (w, h), flags=cv2.INTER_LINEAR)
        s = ncc(a, br, mask)
        if s > best_score:
            best_ang, best_score = float(ang), s
    return best_ang, best_score


def main(path, npairs=12):
    cap = cv2.VideoCapture(path)
    if not cap.isOpened():
        print("打开失败:", path)
        return 1
    w, h, ts, sharp, bright, thumbs = frame_stats(cap)
    cap.release()
    n = len(ts)
    if n < 5:
        print("帧数不足")
        return 1

    d = np.diff(ts)
    dur = float(d.sum()) / 1000.0
    size = os.path.getsize(path)
    print("=" * 70)
    print("文件:", os.path.basename(path), f"  {w}x{h}")
    print(f"帧数={n}  时长≈{dur:.2f}s  平均帧率={(n-1)/dur:.3f}  "
          f"码率={size*8/dur/1000:.0f} kbps")
    print("-" * 70)
    print("① 帧间隔分布")
    bins = [("~16.7ms (60fps)", d < 25), ("~33ms (30fps)", (d >= 25) & (d < 45)),
            ("45~60ms", (d >= 45) & (d < 60)), (">60ms", d >= 60)]
    for name, m in bins:
        print(f"   {name:<16} {m.sum():4d} 帧 ({m.mean()*100:5.1f}%)")
    print(f"   min={d.min():.2f}  max={d.max():.2f}  mean={d.mean():.2f}  std={d.std():.3f} ms")

    print("-" * 70)
    print("② 清晰度时间曲线（拉普拉斯方差）")
    q = max(1, n // 8)
    segs = []
    for i in range(0, n, q):
        segs.append(sharp[i:i + q])
    segs = [s for s in segs if len(s)]
    print("   " + "  ".join(f"{s.mean():.0f}" for s in segs))
    med = np.median(sharp)
    dip = np.argmin(sharp)
    print(f"   整体中位={med:.1f}  最低={sharp.min():.1f}（第 {dip} 帧，占比 "
          f"{sharp.min()/max(med,1e-9)*100:.0f}%）  最高={sharp.max():.1f}")
    # 跑焦判定：连续 3 帧以上低于中位的 60%
    low = sharp < med * 0.6
    runs, cur = [], 0
    for v in low:
        if v:
            cur += 1
        else:
            if cur >= 3:
                runs.append(cur)
            cur = 0
    if cur >= 3:
        runs.append(cur)
    print(f"   低于中位60%的连续段: {len(runs)} 段 " +
          (f"最长 {max(runs)} 帧" if runs else "（无明显跑焦）"))

    print("-" * 70)
    print("③ 相邻帧旋转对齐（锁相判据）")
    angs, scores = [], []
    step = max(1, (n - 1) // npairs)
    for i in range(0, n - 1, step):
        if i + 1 >= n:
            break
        a, b = thumbs[i], thumbs[i + 1]
        ang, sc = best_rotation(a, b)
        angs.append(ang)
        scores.append(sc)
    if angs:
        angs = np.array(angs)
        scores = np.array(scores)
        print(f"   样本 {len(angs)} 对")
        print(f"   最佳对齐角: 均值={angs.mean():+.2f}°  中位={np.median(angs):+.2f}°  "
              f"std={angs.std():.2f}°")
        print(f"   对齐 NCC  : 均值={scores.mean():.4f}  中位={np.median(scores):.4f}")
        print(f"   逐对角度: {['%+.1f' % a for a in angs]}")
        print(f"   逐对 NCC : {['%.3f' % s for s in scores]}")
        # 判据
        th30, th60 = 6.667, 3.333
        print("   → 判读：")
        print(f"     30fps 锁相档预期最佳角 ≈ 0.00°（纹样转回原位）")
        print(f"     60fps 连续档预期最佳角 ≈ {th60:.2f}°（纹样错开半格）")
        if abs(np.median(angs)) < 1.0:
            print(f"     实际 ≈ 0°  → **纹样锁相**：画面里的图案每帧转回原位，看起来纹丝不动")
        elif abs(abs(np.median(angs)) - th60) < 1.5:
            print(f"     实际 ≈ {np.median(angs):+.2f}° → **纹样已解除锁相**，图案每帧都在移动")
        else:
            print(f"     实际 ≈ {np.median(angs):+.2f}° → 与两档理论值都不完全吻合")
    print("=" * 70)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "pulled_final60.mp4",
                  int(sys.argv[2]) if len(sys.argv) > 2 else 12))
