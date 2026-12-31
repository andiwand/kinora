#!/usr/bin/env python3
"""Takes the raw store pictures of the real apps on an emulator, with made-up data.

Usage:
  ANDROID_SERIAL=emulator-5554 capture.py phone OUT
  ANDROID_SERIAL=emulator-5556 capture.py watch OUT

Installs the debug builds, which must be there (./gradlew assembleDebug), fills them with the
invented person of DemoReceiver and walks through the scenes. It writes OUT/<scene>.png. It refuses
anything that is not an emulator, because a real device holds real health data. See
screenshots/README.md.
"""

import argparse
import os
import re
import subprocess
import sys
import time
from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "at.stefl.kinora"
ZONE = "America/New_York"
# The invented person runs here (DemoLoop), so the sun stands right.
PLACE = ("-73.9683", "40.7823")
# In the afternoon, when the day has something to show and the sun is still up.
TIME = (15, 42)
SERIAL = os.environ.get("ANDROID_SERIAL", "")


def adb(*command, binary=False, check=True):
    done = subprocess.run(["adb", "-s", SERIAL, *command], capture_output=True, timeout=180)
    if check and done.returncode != 0:
        sys.exit(f"adb {' '.join(command)}: {done.stderr.decode().strip()}")
    return done.stdout if binary else done.stdout.decode()


def shell(*command, check=True):
    return adb("shell", *command, check=check)


def nodes():
    """Everything on the screen with a text: (text, middle x, middle y)."""
    for _ in range(5):
        shell("uiautomator", "dump", "/sdcard/window.xml", check=False)
        tree = shell("cat", "/sdcard/window.xml", check=False)
        if "<hierarchy" in tree:
            break
        time.sleep(1)
    found = []
    for node in re.findall(r"<node [^>]*>", tree):
        bounds = re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', node)
        left, top, right, bottom = map(int, bounds.groups())
        for name in re.findall(r'(?:text|content-desc)="([^"]+)"', node):
            found.append((name, (left + right) // 2, (top + bottom) // 2))
    return found


def find(text, seconds=30, ends=False):
    """Waits for a text that begins so, or ends so. Fails when it does not come, so no wrong picture is kept."""
    until = time.time() + seconds
    while time.time() < until:
        for node in nodes():
            if node[0].endswith(text) if ends else node[0].startswith(text):
                return node
        time.sleep(1)
    sys.exit(f"not on the screen: {text!r}; there is: {[name for name, _, _ in nodes()]}")


def tap(text):
    _, x, y = find(text)
    shell("input", "tap", str(x), str(y))
    time.sleep(2)


def back():
    shell("input", "keyevent", "BACK")
    time.sleep(1.5)


def scroll(by):
    """Up by so many pixels, slowly at the end, so that it does not go on by itself."""
    shell("input", "swipe", "300", "1700", "300", str(1700 - by), "1500")
    time.sleep(1.5)


def install(module):
    apks = list((ROOT / "android" / module / "build/outputs/apk/debug").glob("*.apk"))
    if len(apks) != 1:
        sys.exit(f"{module}: build the debug APK first")
    adb("install", "-r", "-g", str(apks[0]))


def clock(hour, minute):
    """Today at this time. Today, because the map comes over a connection that checks the date."""
    now = datetime.now(ZoneInfo(ZONE)).replace(hour=hour, minute=minute, second=0, microsecond=0)
    shell("settings", "put", "global", "auto_time", "0")
    shell("settings", "put", "global", "auto_time_zone", "0")
    shell("cmd", "alarm", "set-timezone", ZONE)
    shell("cmd", "alarm", "set-time", str(int(now.timestamp() * 1000)))


def quiet_bar():
    """A status bar without this emulator's notifications."""
    shell("settings", "put", "global", "sysui_demo_allowed", "1")
    # The round corner of the drawn phone would cut it.
    shell("settings", "put", "secure", "icon_blacklist", "clock")
    demo = ("am", "broadcast", "-a", "com.android.systemui.demo", "-e", "command")
    shell(*demo, "enter")
    shell(*demo, "battery", "-e", "level", "100", "-e", "plugged", "false")
    shell(*demo, "network", "-e", "wifi", "show", "-e", "level", "4", "-e", "fully", "true")
    shell(*demo, "network", "-e", "mobile", "hide")
    shell(*demo, "notifications", "-e", "visible", "false")


def demo_data():
    adb("logcat", "-c")
    shell("am", "broadcast", "-a", f"{PACKAGE}.DEMO", "-n", f"{PACKAGE}/{PACKAGE}.shared.DemoReceiver")
    for _ in range(120):
        if "demo data ready" in adb("logcat", "-d", "-s", "Kinora:I"):
            return
        time.sleep(2)
    sys.exit("the made-up data did not get ready")


def picture(out, name):
    out.mkdir(parents=True, exist_ok=True)
    (out / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))
    print(f"took {name}")


def prepare(module):
    clock(*TIME)
    adb("emu", "geo", "fix", *PLACE)
    # From the start: what an earlier run left is not in the pictures.
    adb("uninstall", PACKAGE, check=False)
    install(module)
    demo_data()


def phone(out):
    prepare("phone")
    quiet_bar()
    shell("am", "start", "-n", f"{PACKAGE}/.MainActivity")
    find("Readiness")
    time.sleep(3)
    picture(out, "01-day")

    tap("Readiness")
    find("Last night")
    picture(out, "05-readiness")
    back()

    tap("Sleep")
    find("Last 7 nights")
    picture(out, "04-sleep")
    tap("Body")
    find("Resting heart")
    picture(out, "07-body")
    tap("Training")
    find("Fitness and fatigue")
    picture(out, "06-training")

    _, height = map(int, re.findall(r"(\d+)x(\d+)", shell("wm", "size"))[-1])
    for _ in range(12):
        # Not under the bar at the bottom, which would take the tap.
        runs = [node for node in nodes() if node[0] == "Morning run" and node[2] < height * 0.75]
        if runs:
            break
        scroll(600)
    else:
        sys.exit("no run in the list")
    shell("input", "tap", str(runs[0][1]), str(runs[0][2]))
    find("training load")
    # The map comes from the internet.
    time.sleep(15)
    picture(out, "03-route")

    # The debug build has a page that shows a run without running.
    shell("am", "start", "-n", f"{PACKAGE}/.PreviewActivity", "--es", "sport", "RUN", "--ez", "usual", "true")
    find("Pause")
    picture(out, "02-live")


def watch(out):
    prepare("wear")
    shell("svc", "power", "stayon", "true")
    shell("input", "keyevent", "KEYCODE_WAKEUP")
    shell("am", "start", "-n", f"{PACKAGE}/.wear.MainActivity")
    find("steps", seconds=60)
    time.sleep(3)
    picture(out, "04-day")
    for _ in range(3):
        width, height = map(int, re.findall(r"(\d+)x(\d+)", shell("wm", "size"))[-1])
        middle = str(height // 2)
        shell("input", "swipe", str(int(width * 0.85)), middle, str(int(width * 0.15)), middle, "300")
        time.sleep(2.5)
    # How long the invented night is depends on the date.
    find(" deep", ends=True)
    picture(out, "05-night")
    for name, page, text in (
        ("01-run", 0, "per km"),
        ("02-heart", 2, "average"),
        ("03-route", 3, "m height"),
    ):
        shell(
            "am", "start", "-S", "-n", f"{PACKAGE}/.wear.PreviewActivity",
            "--es", "sport", "RUN", "--ei", "page", str(page), "--ez", "usual", "true",
        )  # fmt: skip
        find(text)
        time.sleep(1)
        picture(out, name)


def main():
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("device", choices=("phone", "watch"))
    parser.add_argument("out", type=Path)
    args = parser.parse_args()
    if not SERIAL.startswith("emulator-"):
        sys.exit("set ANDROID_SERIAL to an emulator")
    {"phone": phone, "watch": watch}[args.device](args.out)


if __name__ == "__main__":
    main()
