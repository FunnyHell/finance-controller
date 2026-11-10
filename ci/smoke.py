#!/usr/bin/env python3
"""Drives the installed debug build on an emulator and fails on any crash.

Usage: smoke.py <output-dir>
Taps are resolved by visible text through `uiautomator dump`, so the script does not depend on
screen size and works for both the phone and the tablet layout.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PACKAGE = "com.financecontroller"
OUT = Path(sys.argv[1] if len(sys.argv) > 1 else "smoke-output")
OUT.mkdir(parents=True, exist_ok=True)
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


def adb(*args, check=True, capture=True):
    result = subprocess.run(["adb", *args], capture_output=capture, text=True)
    if check and result.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {result.stderr}")
    return result.stdout if capture else ""


def dump():
    for _ in range(5):
        adb("shell", "uiautomator", "dump", "/sdcard/window.xml", check=False)
        xml = adb("exec-out", "cat", "/sdcard/window.xml", check=False)
        if xml.strip().startswith("<?xml"):
            try:
                return ET.fromstring(xml)
            except ET.ParseError:
                pass
        time.sleep(1)
    raise RuntimeError("could not dump the UI hierarchy")


def nodes(label):
    found = []
    for node in dump().iter("node"):
        text = node.get("text") or ""
        # A clickable row merges its children into one node: "Title, subtitle, amount".
        if text == label or node.get("content-desc") == label or text.split(", ")[0] == label:
            match = BOUNDS.match(node.get("bounds", ""))
            if match:
                left, top, right, bottom = map(int, match.groups())
                found.append(((left + right) // 2, (top + bottom) // 2))
    return found


def texts():
    return [node.get("text") for node in dump().iter("node") if node.get("text")]


def tap(label, pick="last", required=True, wait=1.2):
    matches = nodes(label)
    if not matches:
        if required:
            shot("failure")
            raise RuntimeError(f"'{label}' is not on screen; visible: {texts()}")
        return False
    matches.sort(key=lambda point: point[1])
    x, y = matches[-1] if pick == "last" else matches[0]
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(wait)
    return True


def shot(name):
    data = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout
    (OUT / f"{name}.png").write_bytes(data)
    with (OUT / "screens.log").open("a") as log:
        log.write(f"{name}: {texts()}\n")


def reveal(label, anchor):
    """Scrolls a horizontal chip row (located by a visible sibling) until [label] shows up."""
    for _ in range(4):
        if nodes(label):
            return
        anchors = nodes(anchor)
        if not anchors:
            return
        x, y = anchors[0]
        adb("shell", "input", "swipe", str(x), str(y), str(max(x - 500, 10)), str(y), "300")
        time.sleep(1)


def assert_alive(stage):
    log = adb("logcat", "-d", "-s", "AndroidRuntime:E", check=False)
    (OUT / "crash-log.txt").write_text(log)
    if "FATAL EXCEPTION" in log and PACKAGE in log:
        shot("crash")
        raise RuntimeError(f"app crashed during: {stage}\n{log[-6000:]}")
    if not adb("shell", "pidof", PACKAGE, check=False).strip():
        raise RuntimeError(f"app process is gone after: {stage}")


def expect(fragment, stage):
    visible = texts()
    if not any(fragment in text for text in visible):
        shot("failure")
        raise RuntimeError(f"expected '{fragment}' after {stage}; visible: {visible}")


def main():
    adb("logcat", "-c", check=False)
    adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
    time.sleep(8)
    assert_alive("launch")
    shot("01-home")
    expect("Safe to spend today", "launch")

    tablet = bool(nodes("Dashboard"))
    tap("More")
    assert_alive("open More")
    shot("02-more")
    # The seeded accounts come from the encrypted database.
    expect("Savings", "open More")

    tap("Dashboard" if tablet else "Home")
    tap("+ Expense", pick="first")
    assert_alive("open quick entry")
    for key in ["Digit 4", "Digit 5", "Digit 0", "Plus", "Digit 5", "Digit 0"]:
        tap(key, wait=0.4)
    tap("Groceries", required=False)
    tap("Impulse / emotional spend", required=False)
    shot("03-quick-entry")
    expect("= 500", "keypad arithmetic")
    tap("Save")
    time.sleep(2)
    assert_alive("save expense")
    shot("04-after-expense")

    tap("+ Income", pick="first")
    for key in ["Digit 9", "Digit 0", "Digit 0", "Digit 0"]:
        tap(key, wait=0.4)
    tap("Save")
    time.sleep(2)
    assert_alive("save income")
    shot("05-after-income")
    expect("8\u00a0500", "logging 500 out and 9000 in")

    if tablet:
        shot("06-dashboard-flow")
        for chip in ["Debt planner", "Bills & income", "Audit", "Money flow"]:
            tap(chip, pick="first")
            assert_alive(f"tablet tab {chip}")
            shot("07-tab-" + chip.lower().replace(" ", "-").replace("&", "and"))
    else:
        tap("Flow")
        time.sleep(2)
        assert_alive("open Sankey")
        shot("06-flow")
        expect("Money flow", "open Sankey")

    tap("Plan")
    assert_alive("open Plan")
    shot("08-plan")
    if not tablet:
        for chip in ["Tutoring", "Debts", "Runway", "Audit"]:
            reveal(chip, "Debts")
            tap(chip, pick="first")
            assert_alive(f"plan tab {chip}")
            shot("09-plan-" + chip.lower())

    tap("More")
    assert_alive("return to More")
    shot("10-more-final")
    print("smoke test passed; screenshots in", OUT)


if __name__ == "__main__":
    main()
