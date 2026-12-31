#!/usr/bin/env python3
"""Walk the launcher UI on a running device and screenshot every new screen.

Depth-first: dump the window with uiautomator, tap each clickable element, and
when the tap opens a new screen (activity, fragment, or dialog) save a
screenshot, explore it, then press Back to return. Destructive, network-login,
and game-launching controls are skipped by label. Coverage is limited to what
is reachable by tapping; text-entry dialogs are opened but not filled in.

usage: explore_ui.py <package> <out_dir>
env:   MAX_SCREENS (default 80), MAX_DEPTH (default 4), MAX_SECONDS (default 1200)
"""
import hashlib
import os
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

SKIP = re.compile(
    r"delete|remove|logout|log out|sign ?out|uninstall|install|reset|clear|format|purge|"
    r"exit|quit|log ?in|sign ?in|play|launch|start|download|import|export|share|rename|"
    r"donate|discord|telegram|update|microsoft|ely\.by|https?://|bind|accept|agree",
    re.I,
)
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


def parse_bounds(text):
    m = BOUNDS.fullmatch(text or "")
    if not m:
        return None
    x1, y1, x2, y2 = map(int, m.groups())
    return (x1, y1, x2, y2)


def clickables(root):
    """Return (label, center_x, center_y, bounds) for enabled clickable nodes."""
    out = []
    seen = set()
    for node in root.iter("node"):
        if node.get("clickable") != "true" or node.get("enabled") != "true":
            continue
        bounds = parse_bounds(node.get("bounds"))
        if bounds is None:
            continue
        x1, y1, x2, y2 = bounds
        if x2 <= x1 or y2 <= y1:
            continue
        label = (node.get("text") or node.get("content-desc") or "").strip()
        if SKIP.search(label):
            continue
        ident = (label, bounds)
        if ident in seen:
            continue
        seen.add(ident)
        out.append((label, (x1 + x2) // 2, (y1 + y2) // 2, bounds))
    return out


def screen_key(root, resumed):
    parts = []
    for node in root.iter("node"):
        text = (node.get("text") or node.get("content-desc") or "").strip()
        rid = node.get("resource-id") or ""
        if text or rid:
            parts.append(f"{text}|{rid}")
    digest = hashlib.sha1("\n".join(sorted(parts)).encode("utf-8", "replace")).hexdigest()
    return f"{resumed}|{digest}"


def safe_name(text):
    s = re.sub(r"[^A-Za-z0-9]+", "-", text).strip("-")
    return s[:40] or "screen"


class Explorer:
    def __init__(self, pkg, out_dir):
        self.pkg = pkg
        self.out = pathlib.Path(out_dir)
        self.out.mkdir(parents=True, exist_ok=True)
        self.max_screens = int(os.environ.get("MAX_SCREENS", "80"))
        self.max_depth = int(os.environ.get("MAX_DEPTH", "4"))
        self.deadline = time.time() + int(os.environ.get("MAX_SECONDS", "1200"))
        self.index = []
        self.shots = 0

    # ---- adb helpers ----
    def adb(self, *args, binary=False):
        r = subprocess.run(["adb", *args], stdin=subprocess.DEVNULL,
                           stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=60)
        return r.stdout if binary else r.stdout.decode("utf-8", "replace")

    def tap(self, x, y):
        self.adb("shell", "input", "tap", str(x), str(y))

    def back(self):
        self.adb("shell", "input", "keyevent", "4")
        time.sleep(1.2)

    def resumed(self):
        out = self.adb("shell", "dumpsys", "activity", "activities")
        for line in out.splitlines():
            if "mResumedActivity" in line:
                return line.strip()
        return ""

    def dump(self):
        for _ in range(3):
            self.adb("shell", "uiautomator", "dump", "/sdcard/hl_window.xml")
            data = self.adb("exec-out", "cat", "/sdcard/hl_window.xml", binary=True)
            try:
                return ET.fromstring(data)
            except ET.ParseError:
                time.sleep(1)
        raise RuntimeError("uiautomator dump failed")

    def shot(self, label):
        self.shots += 1
        name = f"ui-{self.shots:03d}-{safe_name(label)}.png"
        data = self.adb("exec-out", "screencap", "-p", binary=True)
        (self.out / name).write_bytes(data)
        self.index.append(f"{name}\t{label}")
        print(f"captured {name}", flush=True)

    def relaunch(self):
        self.adb("shell", "monkey", "-p", self.pkg, "-c", "android.intent.category.LAUNCHER", "1")
        time.sleep(4)

    # ---- exploration ----
    def explore(self, root, depth, seen):
        here = screen_key(root, self.resumed())
        tried = set()
        for label, cx, cy, _ in clickables(root):
            if time.time() > self.deadline or self.shots >= self.max_screens:
                return
            if depth >= self.max_depth:
                return
            if (label, cx, cy) in tried:
                continue
            tried.add((label, cx, cy))
            self.tap(cx, cy)
            time.sleep(1.5)
            try:
                child = self.dump()
            except RuntimeError:
                self.relaunch()
                return
            if self.pkg not in {n.get("package") for n in child.iter("node")}:
                # tap left the app (browser, system settings): come back
                self.back()
                continue
            child_key = screen_key(child, self.resumed())
            if child_key == here:
                continue  # tap changed nothing
            if child_key not in seen:
                seen.add(child_key)
                self.shot(label or "untitled")
                self.explore(child, depth + 1, seen)
            self.back()
            try:
                now = screen_key(self.dump(), self.resumed())
            except RuntimeError:
                self.relaunch()
                return
            if now != here:
                # could not return to this screen; stop exploring it
                return

    def run(self):
        self.relaunch()
        root = self.dump()
        seen = {screen_key(root, self.resumed())}
        self.explore(root, 0, seen)
        (self.out / "ui-index.txt").write_text("\n".join(self.index) + "\n")
        print(f"explored {self.shots} screens", flush=True)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    Explorer(sys.argv[1], sys.argv[2]).run()
