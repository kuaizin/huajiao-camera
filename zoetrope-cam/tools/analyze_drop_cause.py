#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""分析 AE 自动模式下的掉帧：帧间隔 vs 画面亮度（曝光量代理指标）。

思路：AE 自动时，环境暗 -> AE 拉长曝光 -> 曝光时间 > 16.67ms -> 相机降帧到 30fps。
如果成立，则「亮帧多掉帧少、暗帧多掉帧多」。
输出：
  1) 逐帧：时间戳、帧间隔、灰度均值、清晰度
  2) 按帧间隔分组（60fps间隔 / 30fps间隔 / 更长）统计亮度分布
  3) 相关系数
"""
import sys
import numpy as np
import cv2


def main(path):
    cap = cv2.VideoCapture(path)
    if not cap.isOpened():
        print("打开失败:", path)
        return 1

    frames = []
    times = []
    while True:
        ok, f = cap.read()
        if not ok:
            break
        g = cv2.cvtColor(f, cv2.COLOR_BGR2GRAY)
        # 下采样降本
        small = cv2.resize(g, (g.shape[1] // 4, g.shape[0] // 4), interpolation=cv2.INTER_AREA)
        lap = cv2.Laplacian(small, cv2.CV_64F).var()
        frames.append((float(g.mean()), float(lap), float(g.std())))
        times.append(cap.get(cv2.CAP_PROP_POS_MSEC) / 1000.0)
    cap.release()

    n = len(frames)
    if n < 5:
        print("帧数太少:", n)
        return 1

    ts = np.array(times)
    dts = np.diff(ts) * 1000.0  # ms
    bright = np.array([f[0] for f in frames])
    sharp = np.array([f[1] for f in frames])
    contrast = np.array([f[2] for f in frames])

    dur = ts[-1] - ts[0]
    print("=" * 68)
    print("文件:", path.split("/")[-1] if "/" in path else path)
    print("分辨率: %dx%d  帧数=%d  时长=%.2fs" % (
        cap.get(cv2.CAP_PROP_FRAME_WIDTH), cap.get(cv2.CAP_PROP_FRAME_HEIGHT), n, dur))
    print("平均帧率: %.3f fps" % (n / dur))
    print("帧间隔: min=%.2f max=%.2f mean=%.2f std=%.3f ms" % (
        dts.min(), dts.max(), dts.mean(), dts.std()))

    # 分组
    g60 = dts < 25.0          # ~60fps 间隔 (16.7ms)
    g30 = (dts >= 25.0) & (dts < 45.0)   # ~30fps 间隔 (33.3ms)
    gslow = dts >= 45.0       # 更长
    print("-" * 68)
    print("间隔分组: 60fps档 %d 帧(%.1f%%)  30fps档 %d 帧(%.1f%%)  >45ms %d 帧(%.1f%%)" % (
        g60.sum(), g60.mean() * 100, g30.sum(), g30.mean() * 100,
        gslow.sum(), gslow.mean() * 100))

    def stat(mask, name):
        if mask.sum() == 0:
            print("  %-12s 无样本" % name)
            return
        # 用亮度代表前一帧（该间隔结束后到达的帧是下一帧）
        idx = np.where(mask)[0]
        prev_b = bright[idx]
        next_b = bright[idx + 1]
        print("  %-12s n=%4d  亮度(前帧) 均值=%.1f 中位=%.1f 最小=%.1f | 清晰度 均值=%.1f | 对比度 均值=%.1f" % (
            name, len(idx), prev_b.mean(), np.median(prev_b), prev_b.min(),
            sharp[idx].mean(), contrast[idx].mean()))

    print("-" * 68)
    print("按间隔分组的画面特征（亮度低 = 场景暗 = AE 需要更长曝光）:")
    stat(g60, "60fps间隔")
    stat(g30, "30fps间隔")
    stat(gslow, ">45ms")

    # 相关性
    def corr(a, b):
        if len(a) < 3:
            return float('nan')
        return float(np.corrcoef(a, b)[0, 1])

    print("-" * 68)
    print("相关系数 corr(帧间隔, 前帧亮度) = %+.4f" % corr(dts, bright[:-1]))
    print("相关系数 corr(帧间隔, 前帧清晰度) = %+.4f" % corr(dts, sharp[:-1]))
    print("相关系数 corr(帧间隔, 前帧对比度) = %+.4f" % corr(dts, contrast[:-1]))

    # 前 10 帧 / 中段 / 后 10 帧，看是否集中在开头（AE 收敛期）
    print("-" * 68)
    print("时间分布（前1/4 中1/4 后1/4 的 60fps 帧占比）:")
    q = n // 4
    for i, (s, e) in enumerate([(0, q), (q, 2 * q), (2 * q, 3 * q), (3 * q, n - 1)]):
        seg = dts[s:e]
        if len(seg) == 0:
            continue
        print("  第%d段 [帧%-4d~%-4d] 60fps占比=%5.1f%%  平均间隔=%.2fms  平均亮度=%.1f" % (
            i + 1, s, e, (seg < 25).mean() * 100, seg.mean(), bright[s:e].mean()))
    print("=" * 68)
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "pulled_ae60.mp4"))
