#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""60fps 瓶颈定位：矩阵对照实验。

核心思路：把「相机侧真实出帧速率」和「成片帧率」分开测。
  · 相机侧出帧速率 —— 读 dumpsys media.camera 里每条流的 Frames produced 增量
  · 成片帧率       —— 拉回 mp4 逐帧统计 PTS
两者对比即可判定掉帧发生在相机侧还是编码/封装侧。

用法:
    python matrix_test.py <配置名> [秒数]
    python matrix_test.py list
"""
import os
import re
import subprocess
import sys
import time

PKG = "com.kuaizi.zoetropecam"
ACT = "com.kuaizi.zoetrope.MainActivity"
SP = "/data/data/com.kuaizi.zoetropecam/shared_prefs/zoetrope.xml"
ADB = ["adb"]

# 配置表：名字 -> prefs 覆盖项
# target_fps: 30=锁相走马灯档，60=连续动画档（K_FPS 的键名是 "target_fps"）
# v60 / v30 是**正式逻辑**（探针已全部移除），用于回归验证。
CONFIGS = {
    "v60": {"target_fps": 60},
    "v30": {"target_fps": 30},
}

# 需要从 prefs 里彻底抹掉的旧探针键
STALE_PROBE_KEYS = [
    "probe_res", "probe_dump", "probe_q_uhd", "probe_noanalysis", "probe_ae_on",
    "probe_ae_priority", "probe_preview_fps", "probe_preview_size", "probe_bitrate",
    "probe_res_fixed",
]


def thermal():
    """读设备热状态（3=SEVERE 会触发相机帧率节流）。"""
    st = shell("dumpsys thermalservice | grep -m1 'Thermal Status'")
    m = re.search(r"Thermal Status:\s*(\d+)", st)
    return int(m.group(1)) if m else -1


def cool_down(seconds=45):
    """让设备降温，避免上一轮测试的余热污染下一轮数据。"""
    print(f"  冷却 {seconds}s（当前热状态 {thermal()}）...")
    time.sleep(seconds)
    print(f"  冷却后热状态 {thermal()}")


def sh(*args, **kw):
    return subprocess.run(ADB + list(args), capture_output=True, text=True, **kw)


def shell(cmd):
    return sh("shell", cmd).stdout


def ui_nodes():
    out = subprocess.run(ADB + ["exec-out", "uiautomator", "dump", "/dev/tty"],
                         capture_output=True, text=True).stdout
    nodes = []
    for m in re.finditer(r"<node[^>]*>", out):
        tag = m.group(0)
        t = re.search(r'text="([^"]*)"', tag)
        d = re.search(r'content-desc="([^"]*)"', tag)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
        lbl = (t.group(1) if t else "") or (d.group(1) if d else "")
        if lbl.strip() and b:
            x1, y1, x2, y2 = map(int, b.groups())
            nodes.append((lbl, (x1 + x2) // 2, (y1 + y2) // 2))
    return nodes


def find(label, exact=False, tries=4):
    for _ in range(tries):
        nodes = ui_nodes()
        for lbl, x, y in nodes:
            if (lbl == label) if exact else (label in lbl):
                return x, y
        time.sleep(1.5)
    return None


def wait_unlock():
    for _ in range(60):
        focus = shell("dumpsys window | grep mCurrentFocus")
        if "NotificationShade" not in focus and "Keyguard" not in focus:
            return True
        time.sleep(2)
    return False


def read_prefs():
    """读回设备上的 prefs XML 文本。"""
    r = subprocess.run(ADB + ["exec-out", "run-as", PKG, "cat", SP],
                       capture_output=True, text=True)
    return r.stdout


def write_prefs(props):
    """覆盖 prefs 里的若干键（其余键保留）。"""
    txt = read_prefs()
    if "<map>" not in txt:
        txt = ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n</map>")
    body = txt.split("<map>", 1)[1].rsplit("</map>", 1)[0]

    def set_or_replace(body, key, tag, val):
        pat = re.compile(r"\s*<%s name=\"%s\"[^/]*/>" % (tag, re.escape(key)))
        line = '    <%s name="%s" value="%s" />' % (tag, key, val)
        if pat.search(body):
            return pat.sub("\n" + line, body)
        return body.rstrip() + "\n" + line + "\n  "

    for k, v in props.items():
        if isinstance(v, bool):
            # SharedPreferences 的 XML 只认小写 true/false，写成 "True" 会被解析成字符串
            body = set_or_replace(body, k, "boolean", "true" if v else "false")
        else:
            body = set_or_replace(body, k, "int", str(v))

    # 抹掉已废弃的探针键，避免残留值干扰正式逻辑
    for k in STALE_PROBE_KEYS:
        body = re.sub(r"\s*<(boolean|int) name=\"%s\"[^/]*/>" % re.escape(k), "", body)

    new_xml = ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>"
               + body + "\n</map>")
    tmp = os.path.join(os.path.dirname(os.path.abspath(__file__)), "_prefs_tmp.xml")
    with open(tmp, "w", encoding="utf-8") as f:
        f.write(new_xml)
    sh("shell", "am force-stop " + PKG)
    # 注意：adb shell 会把参数重新拼成命令行，引号必须保留，
    # 否则 `sh -c cat > file` 会被设备 shell 拆开、写入静默失败。
    with open(tmp, "rb") as f:
        subprocess.run(ADB + ["shell", f"run-as {PKG} sh -c 'cat > {SP}'"],
                       stdin=f, capture_output=True)
    os.remove(tmp)
    # 回读校验：写不进去就直接报错，别让一次「假配置」污染整个结论
    back = read_prefs()
    missing = [k for k in props
               if ('name="%s"' % k) not in back]
    if missing:
        raise RuntimeError("prefs 写入失败，缺失: %s\n当前内容:\n%s" % (missing, back))
    return new_xml


def parse_ae():
    """从 dumpsys 读当前生效的 AE 模式与 AE 帧率区间。"""
    d = shell("dumpsys media.camera")
    ae = re.search(r"android\.control\.aeMode \(10003\): byte\[1\]\s*\n\s*\[(\w+)\s*\]", d)
    fps = re.search(r"android\.control\.aeTargetFpsRange \(10005\): int32\[2\]\s*\n\s*\[\s*(\d+)\s+(\d+)\s*\]", d)
    aem = ae.group(1) if ae else "?"
    f = f"[{fps.group(1)},{fps.group(2)}]" if fps else "?"
    return aem, f


def parse_streams():
    """从 dumpsys media.camera 解析每条流的 Frames produced 与 last timestamp。

    关键：last timestamp 是相机出帧的单调时钟（ns），
    与 Frames produced 一起就能算出**相机侧**的真实帧率：
        帧间隔 = Δlast_timestamp / Δproduced
    这能把「相机没交够帧」和「编码器丢帧」彻底分开。
    """
    d = shell("dumpsys media.camera")
    out = []
    for m in re.finditer(
            r"Stream\[(\d+)\]: Output\s*\n\s*Consumer name: ([^\n]+)\n(.*?)(?=\n\s*Stream\[|\n\s*Camera3 Buffer Manager)",
            d, re.S):
        idx, consumer, blk = m.group(1), m.group(2).strip(), m.group(3)
        dims = re.search(r"Dims: (\d+) x (\d+), format (0x[0-9a-fA-F]+)", blk)
        prod = re.search(r"Frames produced: (\d+), last timestamp: (\d+) ns", blk)
        if prod:
            out.append({
                "idx": int(idx),
                "consumer": consumer,
                "dims": f"{dims.group(1)}x{dims.group(2)}" if dims else "?",
                "fmt": dims.group(3) if dims else "?",
                "produced": int(prod.group(1)),
                "last_ts": int(prod.group(2)),
            })
    return out


def camera_fps(before, after):
    """用 (Δproduced, Δlast_timestamp) 算相机侧真实帧率。"""
    rows = []
    for sb, sa in zip(before, after):
        dp = sa["produced"] - sb["produced"]
        dt = sa["last_ts"] - sb["last_ts"]
        if dp > 0 and dt > 0:
            interval_ms = dt / dp / 1e6
            rows.append((sa, dp, interval_ms, 1000.0 / interval_ms))
    return rows


def record(tag, seconds=8):
    if not wait_unlock():
        print("设备仍处于锁屏")
        return None
    sh("shell", f"am start -n {PKG}/{ACT}")
    time.sleep(7)

    btn = find("拍摄")
    if not btn:
        print("找不到拍摄按钮；当前控件：")
        for lbl, x, y in ui_nodes()[:25]:
            print(f"   {lbl[:26]:<28} ({x},{y})")
        return None

    before_files = set(re.findall(r"[\w\-]+\.mp4",
                                   shell("ls -t /sdcard/Movies/动画胶相机/ 2>/dev/null")))
    ae_m, ae_f = parse_ae()
    print(f"  生效 AE: mode={ae_m}  aeTargetFpsRange={ae_f}   热状态={thermal()}")
    s_before = parse_streams()
    t_before = time.time()

    print(f"  拍摄按钮 @ {btn}")
    sh("shell", f"input tap {btn[0]} {btn[1]}")
    time.sleep(1.5)                 # 等录制真正起来
    s_rec = parse_streams()          # 录制中快照 A
    time.sleep(seconds - 1.5 - 1.0)
    s_pre_stop = parse_streams()     # 停止前快照 B（间隔≈录制时长）
    stop = find("停止") or find("完成")
    if stop:
        sh("shell", f"input tap {stop[0]} {stop[1]}")
    else:
        sh("shell", f"input tap {btn[0]} {btn[1]}")
    time.sleep(5)

    s_after = parse_streams()
    t_after = time.time()
    wall = t_after - t_before

    after_files = set(re.findall(r"[\w\-]+\.mp4",
                                  shell("ls -t /sdcard/Movies/动画胶相机/ 2>/dev/null")))
    new = after_files - before_files
    if not new:
        print("  没有新文件产生")
        return None
    name = sorted(new)[0]
    sh("pull", f"/sdcard/Movies/动画胶相机/{name}", f"pulled_{tag}.mp4")

    print(f"\n  === 相机侧真实出帧（快照A→B，录制期间）===")
    for sa, dp, iv, fps in camera_fps(s_rec, s_pre_stop):
        print(f"    流{sa['idx']} {sa['dims']} fmt={sa['fmt']} "
              f"{sa['consumer'][:22]:<22} {dp:4d} 帧 / 平均间隔 {iv:6.2f}ms → {fps:6.2f} fps")
    print(f"\n  === 相机侧出帧（快照B→停止后，含收尾）===")
    for sa, dp, iv, fps in camera_fps(s_pre_stop, s_after):
        print(f"    流{sa['idx']} {sa['dims']} {dp:4d} 帧 / 平均间隔 {iv:6.2f}ms → {fps:6.2f} fps")
    print(f"    （本机墙钟窗口 {wall:.2f}s）")

    return f"pulled_{tag}.mp4"


def analyze(path):
    import cv2
    import numpy as np
    cap = cv2.VideoCapture(path)
    w = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
    h = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
    cap_fps = cap.get(cv2.CAP_PROP_FPS)
    ts = []
    while True:
        if not cap.grab():
            break
        ts.append(cap.get(cv2.CAP_PROP_POS_MSEC))
    cap.release()
    if len(ts) < 3:
        print("  成片帧数不足")
        return
    ts = np.array(ts)
    d = np.diff(ts)
    # 绝对时间戳在部分 MP4 上不可靠（会跳变），时长用相邻差值之和还原
    dur = float(d.sum()) / 1000.0
    size = os.path.getsize(path)
    print(f"  === 成片 ===")
    print(f"    {w}x{h}  帧数={len(ts)}  时长≈{dur:.2f}s  fps≈{(len(ts)-1)/dur:.3f}"
          f"  (容器标称 fps={cap_fps:.3f})")
    print(f"    帧间隔 min={d.min():.2f} max={d.max():.2f} std={d.std():.3f} ms"
          f"   码率={size*8/dur/1000:.0f} kbps")
    bins = {"~16.7ms(60fps)": (d < 25).sum(),
            "~33ms(30fps)": ((d >= 25) & (d < 45)).sum(),
            "45-60ms": ((d >= 45) & (d < 60)).sum(),
            ">60ms": (d >= 60).sum()}
    n = len(d)
    print("    间隔分布: " + "  ".join(
        f"{k}={v}({v/n*100:.1f}%)" for k, v in bins.items()))


if __name__ == "__main__":
    if len(sys.argv) < 2 or sys.argv[1] == "list":
        print("可用配置:")
        for k, v in CONFIGS.items():
            print(f"  {k:<16} {v}")
        sys.exit(0)
    name = sys.argv[1]
    if name not in CONFIGS:
        print("未知配置:", name)
        sys.exit(1)
    secs = int(sys.argv[2]) if len(sys.argv) > 2 else 8
    cool = int(sys.argv[3]) if len(sys.argv) > 3 else 45
    print(f"===== 配置 {name} =====")
    print("  prefs:", CONFIGS[name])
    cool_down(cool)
    write_prefs(CONFIGS[name])
    p = record(name, secs)
    if p:
        analyze(p)
    print("  结束时热状态 =", thermal())
