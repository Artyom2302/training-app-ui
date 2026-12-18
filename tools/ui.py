#!/usr/bin/env python
"""Drives the app on the emulator through uiautomator: says what is on the screen and taps by text.

    python -I tools/ui.py texts                 everything visible, with its bounds
    python -I tools/ui.py tap "Текст"           the centre of the node with exactly this text
    python -I tools/ui.py tapsub "часть текста"  the first node whose text contains this
    python -I tools/ui.py wait "Текст" 40       waits up to N seconds (30 by default) for the text
    python -I tools/ui.py shot name             screenshot into debug_dumps/_ui/name.png
    python -I tools/ui.py xy 540 1200           a tap at a point
    python -I tools/ui.py back                  the system "back" button

    ADB=/path/to/adb python -I tools/ui.py texts

A node that is below the fold is not in the dump: scroll first. The emulator is slow, so every
command takes a second or two.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

sys.stdout.reconfigure(encoding="utf-8")

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "debug_dumps", "_ui")
os.makedirs(OUT, exist_ok=True)
UI_XML = os.path.join(OUT, "ui.xml")


def find_adb():
    if os.environ.get("ADB"):
        return os.environ["ADB"]
    sdk = os.path.join(os.environ.get("LOCALAPPDATA", ""), "Android", "Sdk", "platform-tools", "adb.exe")
    return sdk if os.path.isfile(sdk) else "adb"


ADB = find_adb()


def adb(*args, binary=False):
    r = subprocess.run([ADB, "-e", *args], capture_output=True)
    return r.stdout if binary else r.stdout.decode("utf-8", "replace")


def dump():
    adb("shell", "rm", "-f", "/sdcard/ui.xml")
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    adb("pull", "/sdcard/ui.xml", UI_XML)
    try:
        return ET.parse(UI_XML).getroot()
    except ET.ParseError:
        return None


def nodes():
    root = dump()
    return [] if root is None else [(n.get("text") or n.get("content-desc") or "", n.get("bounds")) for n in root.iter("node")]


def center(bounds):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", bounds))
    return (x1 + x2) // 2, (y1 + y2) // 2


def find(text, exact=True):
    for label, bounds in nodes():
        if bounds and ((exact and label == text) or (not exact and text in label)):
            return bounds
    return None


def tap(x, y):
    adb("shell", "input", "tap", str(x), str(y))


def main():
    args = sys.argv[1:]
    command = args[0] if args else "texts"
    if command == "texts":
        for label, bounds in nodes():
            if label:
                print(bounds, label.replace("\n", " / "))
    elif command in ("tap", "tapsub"):
        bounds = find(args[1], exact=(command == "tap"))
        if bounds is None:
            print("NOT FOUND:", args[1])
            return 1
        tap(*center(bounds))
    elif command == "wait":
        limit = int(args[2]) if len(args) > 2 else 30
        end = time.time() + limit
        found = False
        while time.time() < end:
            if find(args[1]):
                found = True
                break
            time.sleep(1.5)
        print(("found: " if found else "TIMEOUT: ") + args[1])
        if not found:
            return 1
    elif command == "shot":
        data = adb("exec-out", "screencap", "-p", binary=True)
        path = os.path.join(OUT, args[1] + ".png")
        with open(path, "wb") as f:
            f.write(data)
        print(path)
    elif command == "back":
        adb("shell", "input", "keyevent", "4")
    elif command == "xy":
        tap(args[1], args[2])
    else:
        print(__doc__)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
