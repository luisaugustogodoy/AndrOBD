#!/usr/bin/env python3
"""
Drive the app in a running emulator like a user and take screenshots.

Usage: ui_screens.py <output dir>

Writes <name>.png for every step and log.txt with the measured positions of the main views and
the resumed activity after every step. Never fails on a missing view: a problem is logged, so
that the screenshots of the steps before and after are still produced.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.fr3ts0n.ecu.gui.androbd"
OUT = sys.argv[1] if len(sys.argv) > 1 else "screens"
os.makedirs(OUT, exist_ok=True)
LOG = open(os.path.join(OUT, "log.txt"), "w")


def log(text=""):
    print(text, flush=True)
    LOG.write(text + "\n")
    LOG.flush()


def adb(*args, timeout=90):
    try:
        r = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
        return r.stdout.decode("utf-8", "replace")
    except subprocess.TimeoutExpired:
        log("adb timeout: " + " ".join(args))
        return ""


def shot(name):
    try:
        r = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=90)
        with open(os.path.join(OUT, name + ".png"), "wb") as f:
            f.write(r.stdout)
    except subprocess.TimeoutExpired:
        log("screenshot timeout: " + name)


def nodes():
    """all views of the screen as dicts (uiautomator dump), empty list if the dump fails"""
    for _ in range(4):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        xml = adb("shell", "cat", "/sdcard/ui.xml")
        start = xml.find("<?xml")
        if start < 0:
            start = xml.find("<hierarchy")
        if start >= 0:
            try:
                root = ET.fromstring(xml[start:])
            except ET.ParseError:
                time.sleep(2)
                continue
            result = []
            for n in root.iter("node"):
                m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
                if not m:
                    continue
                l, t, r, b = map(int, m.groups())
                result.append({"id": n.get("resource-id", ""), "text": n.get("text", ""),
                               "pkg": n.get("package", ""), "cls": n.get("class", ""),
                               "desc": n.get("content-desc", ""),
                               "l": l, "t": t, "r": r, "b": b})
            return result
        time.sleep(2)
    return []


def find(all_nodes, view_id=None, text=None):
    for n in all_nodes:
        if view_id and n["id"].endswith(":id/" + view_id):
            return n
        if text and n["text"] == text:
            return n
    return None


def tap(node):
    x = (node["l"] + node["r"]) // 2
    y = (node["t"] + node["b"]) // 2
    adb("shell", "input", "tap", str(x), str(y))


def describe(step):
    """log what is on the screen: resumed activity and the position of the main views"""
    log("")
    log("== " + step)
    top = adb("shell", "dumpsys", "activity", "activities")
    for line in top.splitlines():
        if "topResumedActivity" in line or "mResumedActivity" in line:
            log("   " + line.strip())
            break
    all_nodes = nodes()
    for view in ("home_root", "home_tile_dashboard", "home_tile_settings", "home_elm_state",
                 "home_connection_toggle", "action_bar", "action_bar_container", "list"):
        n = find(all_nodes, view_id=view)
        if n:
            log("   %-24s top=%-5d bottom=%-5d (left=%d right=%d)" % (view, n["t"], n["b"], n["l"], n["r"]))
    for n in all_nodes:
        if n["pkg"] == "com.android.systemui" and ("navigation" in n["id"] or "status_bar" in n["id"]):
            log("   systemui %-30s top=%-5d bottom=%-5d" % (n["id"].split("/")[-1], n["t"], n["b"]))
    return all_nodes


def dismiss_system_dialogs():
    """
    The emulator of the CI is slow: Android shows "<app> isn't responding" for apps which are
    only slow (e.g. the launcher). Press "Wait" so that the dialog does not cover the app. A
    dialog about AndrOBD itself is logged, it would be a real problem of the app.

    :return: True if a dialog was closed
    """
    all_nodes = nodes()
    wait = find(all_nodes, view_id="aerr_wait")
    if not wait:
        return False
    title = " / ".join(n["text"] for n in all_nodes if n["text"].endswith("isn't responding")
                       or n["text"].endswith("keeps stopping"))
    log("!! system dialog: %s" % (title or "?"))
    shot("system_dialog_%d" % int(time.time()))
    tap(wait)
    time.sleep(2)
    return True


def step(name, wait=2.0):
    time.sleep(wait)
    for _ in range(3):
        if not dismiss_system_dialogs():
            break
    shot(name)
    return describe(name)


def click(view_id, text=None):
    dismiss_system_dialogs()
    n = find(nodes(), view_id=view_id, text=text)
    if not n:
        log("!! view not found: " + (view_id or text))
        return False
    tap(n)
    return True


def allow_permission_dialogs():
    for i in range(8):
        if dismiss_system_dialogs():
            continue
        all_nodes = nodes()
        n = (find(all_nodes, view_id="permission_allow_button")
             or find(all_nodes, view_id="permission_allow_foreground_only_button")
             or find(all_nodes, text="Allow") or find(all_nodes, text="While using the app"))
        if not n:
            return
        log("-- permission dialog %d: tapping '%s'" % (i + 1, n["text"]))
        shot("permission_dialog_%d" % (i + 1))
        tap(n)
        time.sleep(2)


def choose_demo_ecu():
    """the demo asks which ECU to simulate: take the first CAN engine ECU"""
    time.sleep(2)
    for n in nodes():
        if n["text"].startswith("0x7E8"):
            log("-- ECU dialog: tapping '%s'" % n["text"])
            shot("ecu_dialog")
            tap(n)
            time.sleep(3)
            return
    log("!! no ECU dialog after the demo button")


def open_overflow_menu_and_tap(text):
    """open the three-dot menu of the toolbar and tap an entry"""
    dismiss_system_dialogs()
    more = next((n for n in nodes() if n["desc"] == "More options"), None)
    if not more:
        log("!! no overflow menu button")
        return False
    tap(more)
    time.sleep(2)
    shot("menu_open")
    entry = find(nodes(), text=text)
    if not entry:
        log("!! menu entry not found: " + text)
        adb("shell", "input", "keyevent", "KEYCODE_BACK")
        return False
    tap(entry)
    return True


def main():
    log("screen: " + adb("shell", "wm", "size").strip() + " / " + adb("shell", "wm", "density").strip())
    log("android: " + adb("shell", "getprop", "ro.build.version.release").strip()
        + " sdk " + adb("shell", "getprop", "ro.build.version.sdk").strip())
    apks = [os.path.join(dp, f) for dp, _, fs in os.walk("androbd/build/outputs/apk/debug")
            for f in fs if f.endswith(".apk")]
    log("apk: " + str(apks))
    log(adb("install", "-r", apks[0]).strip())

    # let the system settle after the boot, the first apps start slowly
    time.sleep(30)
    dismiss_system_dialogs()

    # first start: NO permission granted yet
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
    step("01_first_start", wait=10)
    allow_permission_dialogs()
    step("02_home", wait=5)
    log("process alive: " + adb("shell", "pidof", PKG).strip())

    click("home_demo")
    choose_demo_ecu()
    step("03_home_demo", wait=3)

    # dashboard and back
    click("home_tile_dashboard")
    step("04_dashboard", wait=6)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    step("05_after_back_from_dashboard", wait=3)

    # settings and back
    click("home_tile_settings")
    step("06_settings", wait=4)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    step("07_after_back_from_settings", wait=3)

    # a list service and back
    click("home_tile_live_data")
    step("08_live_data", wait=4)
    # the vehicle needs some time to answer: the list of valid sensors fills up
    step("08b_live_data_later", wait=15)
    if open_overflow_menu_and_tap("Show all sensors"):
        step("08c_show_all_sensors", wait=3)
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    step("09_after_back_from_live_data", wait=3)

    # leaving the app with the home key must work
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    time.sleep(2)
    top = adb("shell", "dumpsys", "activity", "activities")
    log("")
    log("after HOME key: " + next((l.strip() for l in top.splitlines() if "topResumedActivity" in l), "?"))
    log("exit info: " + adb("shell", "dumpsys", "activity", "exit-info", PKG)[:1500])


if __name__ == "__main__":
    main()
