"""Pixel 7 上自动完成一次录制，并拉回视频做帧率/清晰度核验。

用法：
    python verify_fps.py record   <秒数>     # 录一段并拉回
    python verify_fps.py analyze  <文件>     # 分析帧率与清晰度

依赖 adb 在 PATH 中。设备需已解锁并停留在 App 取景界面。
"""
import os
import re
import subprocess
import sys
import time

PKG = "com.kuaizi.zoetropecam"
ACT = "com.kuaizi.zoetrope.MainActivity"
ADB = ["adb"]


def sh(*args, **kw):
    return subprocess.run(ADB + list(args), capture_output=True, text=True, **kw)


def shell(cmd):
    return sh("shell", cmd).stdout


def ui_nodes():
    """返回 [(文本, 中心x, 中心y), ...]"""
    # 必须用 exec-out：adb shell 会把 uiautomator 的输出搅乱（带 \r 与提示行）
    out = subprocess.run(ADB + ["exec-out", "uiautomator", "dump", "/dev/tty"],
                         capture_output=True, text=True).stdout
    nodes = []
    for m in re.finditer(r"<node[^>]*>", out):
        tag = m.group(0)
        t = re.search(r'text="([^"]*)"', tag)
        d = re.search(r'content-desc="([^"]*)"', tag)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"', tag)
        lbl = (t.group(1) if t else "") or (d.group(1) if d else "")
        if lbl.strip() and b:
            x1, y1, x2, y2 = map(int, b.groups())
            nodes.append((lbl, (x1 + x2) // 2, (y1 + y2) // 2))
    return nodes


def find(label, exact=False, tries=4):
    """在 UI 层级里找控件。uiautomator 偶尔会返回空（拿不到 idle 状态），故重试。"""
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
            print("  屏幕已解锁，当前焦点:", focus.strip()[:90])
            return True
        time.sleep(2)
    return False


def record(seconds=6, tag="fps"):
    if not wait_unlock():
        print("设备仍处于锁屏，无法自动录制")
        return False

    # 确保 App 在前台
    sh("shell", f"am start -n {PKG}/{ACT}")
    time.sleep(6)

    before = shell("ls -t /sdcard/Movies/动画胶相机/ 2>/dev/null | head -20")
    files_before = set(re.findall(r"[\w\-]+\.mp4", before))

    btn = find("拍摄")
    if not btn:
        print("找不到拍摄按钮，当前控件：")
        for lbl, x, y in ui_nodes()[:25]:
            print(f"   {lbl[:26]:<28} ({x},{y})")
        return False
    print(f"  拍摄按钮 @ {btn}")
    sh("shell", f"input tap {btn[0]} {btn[1]}")
    time.sleep(seconds)

    stop = find("停止") or find("完成")
    if stop:
        sh("shell", f"input tap {stop[0]} {stop[1]}")
    else:
        sh("shell", f"input tap {btn[0]} {btn[1]}")
    time.sleep(4)

    after = shell("ls -t /sdcard/Movies/动画胶相机/ 2>/dev/null | head -20")
    files_after = set(re.findall(r"[\w\-]+\.mp4", after))
    new = files_after - files_before
    if not new:
        print("没有新文件产生")
        return False
    name = sorted(new)[0]
    print(f"  新文件: {name}")
    sh("pull", f"/sdcard/Movies/动画胶相机/{name}", f"pulled_{tag}.mp4")
    print(f"  已拉回 pulled_{tag}.mp4")
    return True


if __name__ == "__main__":
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(0)
    if sys.argv[1] == "record":
        secs = int(sys.argv[2]) if len(sys.argv) > 2 else 6
        tag = sys.argv[3] if len(sys.argv) > 3 else "fps"
        ok = record(secs, tag)
        sys.exit(0 if ok else 1)
    elif sys.argv[1] == "analyze":
        path = sys.argv[2]
        import cv2
        import numpy as np
        cap = cv2.VideoCapture(path)
        fps = cap.get(cv2.CAP_PROP_FPS)
        w = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
        h = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
        n = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
        size = os.path.getsize(path)
        print(f"{path}")
        print(f"  {w}x{h}  fps={fps:.3f}  帧数={n}  时长={n/fps:.2f}s  {size/1024/1024:.2f}MB")
        print(f"  码率 {size*8/(n/fps)/1000:.0f} kbps")
        ts = []
        while True:
            if not cap.grab():
                break
            ts.append(cap.get(cv2.CAP_PROP_POS_MSEC))
        d = np.diff(np.array(ts))
        print(f"  帧间隔 min={d.min():.2f} max={d.max():.2f} std={d.std():.3f} ms")
        laps = []
        while True:
            ok, fr = cap.read()
            if not ok:
                break
            g = cv2.cvtColor(fr, cv2.COLOR_BGR2GRAY)
            laps.append(cv2.Laplacian(g, cv2.CV_64F).var())
        laps = np.array(laps)
        print(f"  清晰度均值={laps.mean():.1f}")
