#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""回传原文件的实拍质量体检：清晰度曲线 / 曝光呼吸 / 手持抖动 / 转盘转速。

跟 analyze_quality.py 的区别：
  analyze_quality.py 判的是「纹样锁相」（动画定格对不对）
  本脚本判的是「实拍质量」（为什么看着糊）

指标
----
1) 逐帧清晰度（Laplacian 方差），看前 N 帧有没有虚焦段
2) 逐帧平均亮度 → 曝光呼吸幅度（峰值/谷值/标准差）
3) 相邻帧整体平移（相位相关）→ 手持抖动幅度（像素/帧）
4) 圆周纹样角向自相关 → 纹样周期数 N 与每帧推进角

用法: python analyze_footage.py <视频> [视频2 ...]
"""
import os
import sys

import cv2
import numpy as np


def phase_shift(a, b):
    """求 b 相对 a 的平移 (dx, dy)，单位像素。"""
    win = cv2.createHanningWindow((a.shape[1], a.shape[0]), cv2.CV_32F)
    (dx, dy), resp = cv2.phaseCorrelate(a.astype(np.float32), b.astype(np.float32), win)
    return float(dx), float(dy), float(resp)


def radial_profile(img, cx, cy, r0, r1, n_theta=720, n_ring=60):
    """在以 (cx,cy) 为心、r0~r1 为半径的环带上取角向剖面，返回 (n_theta, n_ring)。"""
    h, w = img.shape[:2]
    yy, xx = np.mgrid[0:h, 0:w]
    dx = xx - cx
    dy = yy - cy
    rr = np.sqrt(dx * dx + dy * dy)
    th = np.arctan2(dy, dx)
    mask = (rr >= r0) & (rr < r1)
    # 角度直方图加权平均
    prof = np.zeros((n_ring, n_theta), dtype=np.float64)
    wsum = np.zeros((n_ring, n_theta), dtype=np.float64)
    t_idx = ((th + np.pi) / (2 * np.pi) * n_theta).astype(int) % n_theta
    r_idx = np.clip(((rr - r0) / max(r1 - r0, 1) * n_ring).astype(int), 0, n_ring - 1)
    g = img.astype(np.float64)
    np.add.at(prof, (r_idx[mask], t_idx[mask]), g[mask])
    np.add.at(wsum, (r_idx[mask], t_idx[mask]), 1.0)
    prof /= np.maximum(wsum, 1.0)
    return prof


def analyze(path):
    cap = cv2.VideoCapture(path)
    name = os.path.basename(path)
    ts, sharp, bright = [], [], []
    prev = None
    shifts = []
    frames = []
    while True:
        ok, fr = cap.read()
        if not ok:
            break
        g = cv2.cvtColor(fr, cv2.COLOR_BGR2GRAY)
        ts.append(cap.get(cv2.CAP_PROP_POS_MSEC))
        sharp.append(float(cv2.Laplacian(g, cv2.CV_64F).var()))
        bright.append(float(g.mean()))
        small = cv2.resize(g, (g.shape[1] // 2, g.shape[0] // 2), interpolation=cv2.INTER_AREA)
        frames.append(small)
        if prev is not None:
            dx, dy, resp = phase_shift(prev, small)
            shifts.append((dx, dy, resp))
        prev = small
    cap.release()

    n = len(ts)
    out = {'name': name, 'frames': n}
    if n < 3:
        return out

    sharp = np.array(sharp)
    bright = np.array(bright)

    # 清晰度：前 45 帧 vs 稳态
    head = sharp[:45]
    steady = sharp[45:] if n > 60 else sharp
    out['sharp_head_mean'] = float(head.mean())
    out['sharp_steady_mean'] = float(steady.mean())
    out['sharp_first'] = float(sharp[0])
    out['sharp_max'] = float(sharp.max())
    out['sharp_min'] = float(sharp.min())
    # 明显虚焦的帧：低于稳态中位数 60%
    med = float(np.median(steady))
    out['sharp_median'] = med
    out['blur_frames'] = int((sharp < med * 0.6).sum())
    # 找到连续虚焦段
    bad = sharp < med * 0.6
    segs, start = [], None
    for i, b in enumerate(bad):
        if b and start is None:
            start = i
        elif not b and start is not None:
            segs.append((start, i - 1))
            start = None
    if start is not None:
        segs.append((start, n - 1))
    out['blur_segments'] = segs

    # 曝光呼吸
    out['bright_min'] = float(bright.min())
    out['bright_max'] = float(bright.max())
    out['bright_std'] = float(bright.std())
    out['bright_p2p'] = float(bright.max() - bright.min())
    # 低频起伏：减去滑动平均后的残差
    k = max(3, n // 20)
    kern = np.ones(k) / k
    sm = np.convolve(bright, kern, mode='same')
    out['bright_ripple_pp'] = float((bright - sm).max() - (bright - sm).min())

    # 手持抖动
    if shifts:
        sh = np.array([[s[0], s[1]] for s in shifts])
        mag = np.sqrt((sh ** 2).sum(axis=1))
        out['shift_mean_px'] = float(mag.mean())
        out['shift_max_px'] = float(mag.max())
        out['shift_p95_px'] = float(np.percentile(mag, 95))
        out['shift_resp'] = float(np.mean([s[2] for s in shifts]))
    return out


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    for p in sys.argv[1:]:
        r = analyze(p)
        print('=' * 72)
        print('%s   帧数=%d' % (r['name'], r['frames']))
        print('  清晰度  首帧=%.1f  前45帧均值=%.1f  稳态中位=%.1f  最高=%.1f'
              % (r['sharp_first'], r['sharp_head_mean'], r['sharp_median'], r['sharp_max']))
        print('          明显虚焦帧=%d  连续虚焦段=%s'
              % (r['blur_frames'], r['blur_segments'] if r['blur_segments'] else '无'))
        print('  曝光    亮度 min=%.1f max=%.1f 峰峰值=%.1f  std=%.2f  去趋势起伏=%.1f'
              % (r['bright_min'], r['bright_max'], r['bright_p2p'],
                 r['bright_std'], r['bright_ripple_pp']))
        print('  抖动    相邻帧平移 均值=%.2fpx  p95=%.2fpx  最大=%.2fpx'
              % (r['shift_mean_px'], r['shift_p95_px'], r['shift_max_px']))
