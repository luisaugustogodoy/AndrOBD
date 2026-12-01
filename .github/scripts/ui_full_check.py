#!/usr/bin/env python3
"""
Use every screen of AndrOBD in a running emulator like a user and check it.

Usage: ui_full_check.py <output dir>

For every step:
  - a screenshot <nn>_<name>.png
  - checks: no crash of the app, no "isn't responding" of the app, the expected screen is shown,
    main views neither under the toolbar nor under the navigation bar
Results: report.md (table PASS/FAIL), log.txt (details). Never stops at a problem: every step is
tried, so that one run shows all problems.
"""
import os
import re
import subprocess
import sys
import time
import traceback
import xml.etree.ElementTree as ET

PKG = "com.fr3ts0n.ecu.gui.androbd"
OUT = sys.argv[1] if len(sys.argv) > 1 else "screens"
os.makedirs(OUT, exist_ok=True)
LOG = open(os.path.join(OUT, "log.txt"), "w")
RESULTS = []          # (step, check, ok, detail)
STEP_NO = [0]
CURRENT = ["start"]


# ---------------------------------------------------------------- basics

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


def check(name, ok, detail=""):
    RESULTS.append((CURRENT[0], name, bool(ok), detail))
    log("   [%s] %s %s" % ("PASS" if ok else "FAIL", name, detail))
    return ok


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
                               "desc": n.get("content-desc", ""), "pkg": n.get("package", ""),
                               "cls": n.get("class", ""), "checked": n.get("checked", ""),
                               "l": l, "t": t, "r": r, "b": b})
            return result
        time.sleep(2)
    return []


def find(all_nodes, view_id=None, text=None, desc=None, prefix=None):
    for n in all_nodes:
        if view_id and n["id"].endswith(":id/" + view_id):
            return n
        if text and n["text"] == text:
            return n
        if desc and n["desc"] == desc:
            return n
        if prefix and n["text"].startswith(prefix):
            return n
    return None


def tap(node):
    adb("shell", "input", "tap", str((node["l"] + node["r"]) // 2), str((node["t"] + node["b"]) // 2))


def long_press(node):
    x, y = (node["l"] + node["r"]) // 2, (node["t"] + node["b"]) // 2
    adb("shell", "input", "swipe", str(x), str(y), str(x), str(y), "1200")


def back():
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(2)


def top_activity():
    out = adb("shell", "dumpsys", "activity", "activities")
    for line in out.splitlines():
        if "topResumedActivity" in line or "mResumedActivity" in line:
            m = re.search(r"u0 (\S+)/(\S+)", line)
            if m:
                return m.group(1) + "/" + m.group(2)
            return line.strip()
    return "?"


def nav_bar_top(all_nodes):
    out = adb("shell", "dumpsys", "window", "windows")
    block = re.split(r"\n\s*Window #", out)
    for b in block:
        if "NavigationBar" in b.split("\n", 1)[0]:
            m = re.search(r"[fF]rame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]", b)
            if m and int(m.group(2)) > 0:
                return int(m.group(2))
    for n in all_nodes:
        if n["pkg"] == "com.android.systemui" and "navigation_bar" in n["id"]:
            return n["t"]
    size = re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size"))
    return int(size.group(2)) if size else 99999


def tap_by(view_id=None, text=None, desc=None, prefix=None, wait=1.0, required=True):
    dismiss_system_dialogs()
    n = find(nodes(), view_id=view_id, text=text, desc=desc, prefix=prefix)
    if not n:
        if required:
            check("found " + str(view_id or text or desc or prefix), False, "view not on screen")
        return False
    tap(n)
    time.sleep(wait)
    return True


# ---------------------------------------------------------------- system dialogs and health

ANR_SEEN = [0]


def dismiss_system_dialogs():
    """
    The CI emulator is slow: Android shows "<app> isn't responding" for apps which are only slow.
    Press "Wait". If the dialog is about AndrOBD it is a failure of the app.
    """
    for _ in range(3):
        all_nodes = nodes()
        wait = find(all_nodes, view_id="aerr_wait")
        if not wait:
            return
        title = " / ".join(n["text"] for n in all_nodes
                           if "isn't responding" in n["text"] or "keeps stopping" in n["text"])
        log("   system dialog: " + title)
        if "AndrOBD" in title:
            check("no 'isn't responding' dialog of AndrOBD", False, title)
            STEP_NO[0] += 1
            shot("%02d_anr_dialog" % STEP_NO[0])
        tap(wait)
        time.sleep(2)


def health():
    """no crash and no ANR of the app since the last check, crash screen not shown"""
    crash = adb("shell", "logcat", "-b", "crash", "-d")
    mine = [l for l in crash.splitlines() if PKG in l or "FATAL EXCEPTION" in l or "Caused by" in l
            or l.strip().startswith("at com.fr3ts0n")]
    check("no crash", not mine, (" | ".join(mine[:12]))[:1500])
    if mine:
        log(crash[-6000:])
    adb("shell", "logcat", "-b", "crash", "-c")
    events = adb("shell", "logcat", "-d", "-b", "main,system", "-s", "ActivityManager:E")
    anrs = [l for l in events.splitlines() if "ANR in " + PKG in l]
    if len(anrs) > ANR_SEEN[0]:
        check("no ANR", False, anrs[-1][:300])
        ANR_SEEN[0] = len(anrs)
    top = top_activity()
    check("no crash report screen", "CrashReport" not in top, top)
    return top


def layout(all_nodes, ids):
    """the given views of the app are below the toolbar and above the navigation bar"""
    bar = find(all_nodes, view_id="action_bar_container")
    bar_bottom = bar["b"] if bar and bar["pkg"] == PKG else 0
    nav_top = nav_bar_top(all_nodes)
    seen = 0
    for view_id in ids:
        n = find(all_nodes, view_id=view_id)
        if not n or n["pkg"] != PKG:
            continue
        seen += 1
        under_bar = bar_bottom and n["t"] < bar_bottom - 2
        under_nav = n["b"] > nav_top + 2
        check("layout of %s" % view_id, not (under_bar or under_nav),
              "top=%d bottom=%d toolbar ends %d, nav bar starts %d" % (n["t"], n["b"], bar_bottom, nav_top))
    return seen


def step(name, wait=2.0, expect=None, views=(), layout_ids=None):
    """
    Screenshot and checks of the current screen.
    expect: part of the name of the activity which must be on top (None: no check)
    views: view ids which must be on screen
    """
    CURRENT[0] = name
    STEP_NO[0] += 1
    log("")
    log("== %02d %s" % (STEP_NO[0], name))
    time.sleep(wait)
    dismiss_system_dialogs()
    shot("%02d_%s" % (STEP_NO[0], name))
    top = health()
    log("   top: " + top)
    if expect:
        check("screen " + expect, expect in top, top)
    all_nodes = nodes()
    for v in views:
        check("shows " + v, find(all_nodes, view_id=v) is not None)
    ids = layout_ids if layout_ids is not None else (
        "home_tile_dashboard", "home_tile_settings", "home_connection_toggle", "home_demo", "list",
        "dash_grid", "dash_choose", "dash_settings", "ff_selector")
    if PKG in top:
        layout(all_nodes, ids)
    return all_nodes


def run(name, fn):
    """one part of the walk; an exception is a failed check, the walk goes on"""
    CURRENT[0] = name
    log("")
    log("######## " + name)
    try:
        fn()
    except Exception as e:
        check("script part " + name, False, repr(e))
        log(traceback.format_exc())


# ---------------------------------------------------------------- navigation

def is_home(all_nodes=None):
    all_nodes = all_nodes if all_nodes is not None else nodes()
    n = find(all_nodes, view_id="home_tile_dashboard")
    return n is not None and n["pkg"] == PKG


def launch():
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")
    time.sleep(6)


def ensure_home():
    for _ in range(7):
        dismiss_system_dialogs()
        all_nodes = nodes()
        if is_home(all_nodes):
            return True
        top = top_activity()
        if PKG not in top:
            if "launcher" in top.lower():
                launch()
                continue
        back()
    ok = is_home()
    if not ok:
        check("back to home screen", False, top_activity())
    return ok


def overflow(entry, submenu=None):
    """open the three dot menu (or the toolbar icon) and tap an entry (of a submenu)"""
    dismiss_system_dialogs()
    all_nodes = nodes()
    direct = find(all_nodes, desc=entry) or find(all_nodes, text=entry)
    if direct and direct["pkg"] == PKG and direct["t"] < 400:
        tap(direct)
    else:
        more = find(all_nodes, desc="More options")
        if not more:
            check("menu button", False, "no 'More options'")
            return False
        tap(more)
        time.sleep(2)
        n = find(nodes(), text=entry)
        if not n:
            check("menu entry " + entry, False, "not in the menu")
            back()
            return False
        tap(n)
    time.sleep(2)
    if submenu:
        n = find(nodes(), text=submenu)
        if not n:
            check("menu entry " + submenu, False, "not in the submenu")
            back()
            return False
        tap(n)
        time.sleep(2)
    return True


def answer_dialog(*texts):
    all_nodes = nodes()
    for t in texts:
        n = find(all_nodes, text=t) or find(all_nodes, text=t.upper())
        if n:
            tap(n)
            time.sleep(2)
            return t
    back()
    return None


def rotate(landscape):
    adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
    adb("shell", "settings", "put", "system", "user_rotation", "1" if landscape else "0")
    time.sleep(4)


def first_list_items(count=2):
    all_nodes = nodes()
    lst = find(all_nodes, view_id="list")
    if not lst:
        return []
    items = [n for n in all_nodes if n["pkg"] == PKG and n["cls"].endswith("LinearLayout")
             and n["t"] >= lst["t"] and n["b"] <= lst["b"] and n["b"] - n["t"] > 60
             and n["r"] - n["l"] > (lst["r"] - lst["l"]) * 0.8]
    # the outer rows only (an item can contain layouts)
    rows = []
    for n in sorted(items, key=lambda n: (n["t"], -(n["b"] - n["t"]))):
        if not rows or n["t"] >= rows[-1]["b"] - 2:
            rows.append(n)
    return rows[:count]


# ---------------------------------------------------------------- the walk

def part_first_start():
    launch()
    for i in range(8):
        dismiss_system_dialogs()
        all_nodes = nodes()
        n = (find(all_nodes, view_id="permission_allow_button")
             or find(all_nodes, view_id="permission_allow_foreground_only_button")
             or find(all_nodes, text="Allow"))
        if not n:
            break
        STEP_NO[0] += 1
        shot("%02d_permission_dialog" % STEP_NO[0])
        log("   permission dialog: tapping " + n["text"])
        tap(n)
        time.sleep(3)
    step("home_first_start", wait=4, expect="MainActivity", views=("home_tile_dashboard", "home_demo"))


def part_offline_tiles():
    ensure_home()
    tap_by(view_id="home_tile_live_data")
    step("offline_live_data_stays_home", expect="MainActivity", views=("home_tile_dashboard",))
    tap_by(view_id="home_tile_trouble_codes")
    step("offline_trouble_codes_stays_home", expect="MainActivity", views=("home_tile_dashboard",))


def part_start_bluetooth():
    ensure_home()
    tap_by(view_id="home_connection_toggle", wait=3)
    nodes_now = step("start_bluetooth_no_adapter", wait=3)
    log("   texts: " + " | ".join(n["text"] for n in nodes_now if n["text"])[:600])
    # leave whatever came up (device list, enable bluetooth dialog)
    for _ in range(3):
        if is_home():
            break
        back()
    ensure_home()
    toggle = find(nodes(), view_id="home_connection_toggle")
    if toggle and toggle["text"].lower() == "stop":
        tap(toggle)
        time.sleep(3)
    step("after_start_cancelled", expect="MainActivity", views=("home_tile_dashboard",))


def part_demo():
    ensure_home()
    tap_by(view_id="home_demo", wait=3)
    n = find(nodes(), prefix="0x7E8")
    STEP_NO[0] += 1
    shot("%02d_demo_ecu_dialog" % STEP_NO[0])
    check("demo asks for the ECU", n is not None)
    if n:
        tap(n)
    all_nodes = step("home_demo_running", wait=5, expect="MainActivity", views=("home_tile_dashboard",))
    elm = find(all_nodes, view_id="home_elm_state")
    check("ELM line says Demo", elm is not None and elm["text"] == "Demo", elm["text"] if elm else "")


def part_tiles_dashboard():
    ensure_home()
    tap_by(view_id="home_tile_dashboard", wait=3)
    all_nodes = step("tiles_dashboard", wait=10, expect="TilesDashboard", views=("dash_grid", "dash_choose"))
    log("   texts: " + " | ".join(n["text"] for n in all_nodes if n["text"])[:800])
    tap_by(view_id="dash_choose", wait=2)
    step("dashboard_choose_values_dialog", layout_ids=())
    answer_dialog("Cancel")
    tap_by(view_id="dash_reset_trip", wait=2)
    step("dashboard_after_reset_trip", expect="TilesDashboard")
    tap_by(view_id="dash_settings", wait=3)
    step("dashboard_settings", expect="Settings")
    back()
    step("dashboard_back_from_settings", expect="TilesDashboard")
    rotate(True)
    step("dashboard_landscape", wait=4, expect="TilesDashboard", views=("dash_grid",))
    rotate(False)
    step("dashboard_portrait_again", wait=4, expect="TilesDashboard", views=("dash_grid",))
    back()
    step("back_from_dashboard_is_home", expect="MainActivity", views=("home_tile_dashboard",))


def selection_action(action):
    """long press two sensors of the list and run an action of the selection"""
    rows = first_list_items(2)
    if len(rows) < 2:
        check("two sensors to select for " + action, False, "%d rows" % len(rows))
        return False
    long_press(rows[0])
    time.sleep(2)
    tap(rows[1])
    time.sleep(2)
    STEP_NO[0] += 1
    shot("%02d_selection_for_%s" % (STEP_NO[0], action.replace(" ", "_")))
    return overflow(action)


def part_live_data():
    ensure_home()
    tap_by(view_id="home_tile_live_data", wait=3)
    step("live_data_list", wait=15, expect="MainActivity", views=("list",))
    for action, expect, name in (("Chart", "ChartActivity", "chart"),
                                 ("Dashboard", "DashBoardActivity", "gauges"),
                                 ("Head Up Display", "DashBoardActivity", "head_up_display")):
        if selection_action(action):
            step(name, wait=6, expect=expect)
            back()
            step("back_from_" + name, expect="MainActivity", views=("list",))
    if selection_action("Filter selected"):
        all_nodes = step("filtered_list", wait=3, expect="MainActivity", views=("list",))
        back()
    # show all sensors on and off
    if overflow("Show all sensors"):
        step("show_all_sensors_on", wait=3, expect="MainActivity", views=("list",))
        overflow("Show all sensors")
        step("show_all_sensors_off", wait=3, expect="MainActivity", views=("list",))
    rotate(True)
    step("live_data_landscape", wait=5, expect="MainActivity", views=("list",))
    rotate(False)
    step("live_data_portrait_again", wait=5, expect="MainActivity")
    ensure_home()
    step("back_from_live_data_is_home", expect="MainActivity", views=("home_tile_dashboard",))


def part_all_sensors_and_codes():
    ensure_home()
    tap_by(view_id="home_tile_all_sensors", wait=3)
    step("all_sensors", wait=8, expect="MainActivity", views=("list",))
    back()
    step("back_from_all_sensors", expect="MainActivity", views=("home_tile_dashboard",))
    tap_by(view_id="home_tile_trouble_codes", wait=3)
    step("trouble_codes", wait=8, expect="MainActivity", views=("list",))
    back()
    step("back_from_trouble_codes", expect="MainActivity", views=("home_tile_dashboard",))


def part_obd_services():
    for entry, name, extra in (("OBD Vehicle Info", "vehicle_info", None),
                               ("OBD Data", "obd_data", None),
                               ("OBD Freeze Frames", "freeze_frames", None),
                               ("OBD test control", "test_control", "tid"),
                               ("OBD fault codes", "fault_codes", None),
                               ("Clear fault codes", "clear_codes_dialog", "dialog"),
                               ("NO service", "no_service", None)):
        ensure_home()
        if not overflow("OBD Services", entry):
            continue
        all_nodes = step(name, wait=6, expect="MainActivity")
        log("   texts: " + " | ".join(n["text"] for n in all_nodes if n["text"])[:500])
        if extra == "dialog":
            answered = answer_dialog("Cancel", "No")
            step("clear_codes_cancelled", expect="MainActivity")
        elif extra == "tid":
            rows = first_list_items(1)
            if rows:
                tap(rows[0])
                time.sleep(2)
                step("test_control_confirm", layout_ids=())
                answer_dialog("Cancel", "No")
    ensure_home()


def part_menu_entries():
    ensure_home()
    if overflow("Day/Night view mode"):
        step("night_mode", wait=5, expect="MainActivity", views=("home_tile_dashboard",))
        ensure_home()
        overflow("Day/Night view mode")
        step("day_mode_again", wait=5, expect="MainActivity", views=("home_tile_dashboard",))
    ensure_home()
    if overflow("Save measurement"):
        step("save_measurement", wait=5)
        if PKG not in top_activity():
            back()
    ensure_home()
    if overflow("Plugin manager"):
        step("plugin_manager", wait=4, expect="MainActivity")
        back()
    ensure_home()
    if overflow("Settings"):
        step("settings_from_menu", wait=3, expect="Settings")
        back()
    step("back_from_menu_settings", expect="MainActivity", views=("home_tile_dashboard",))


def part_settings():
    ensure_home()
    tap_by(view_id="home_tile_settings", wait=3)
    step("settings", wait=2, expect="Settings")
    for page, inner in (("Common settings", None),
                        ("OBD options", "Items for display"),
                        ("CSV export options", None),
                        ("Dashboard, fuel and battery", None),
                        ("Development options", None)):
        n = find(nodes(), text=page) or find(nodes(), text=page + " ")
        if not n:
            # pages further down: scroll
            adb("shell", "input", "swipe", "540", "1800", "540", "700", "400")
            time.sleep(2)
            n = find(nodes(), text=page) or find(nodes(), text=page.strip())
        if not check("settings page " + page, n is not None):
            continue
        tap(n)
        slug = re.sub(r"[^a-z]+", "_", page.lower()).strip("_")
        step("settings_" + slug, wait=3, expect="Settings")
        if inner:
            m = find(nodes(), text=inner)
            if m:
                tap(m)
                time.sleep(2)
                step("settings_" + slug + "_dialog", layout_ids=())
                answer_dialog("Cancel")
        back()
        step("settings_back_from_" + slug, expect="Settings")
        adb("shell", "input", "swipe", "540", "700", "540", "1800", "400")
        time.sleep(1)
    up = find(nodes(), desc="Navigate up")
    check("settings has a back arrow", up is not None)
    if up:
        tap(up)
        time.sleep(3)
    step("back_from_settings_with_arrow", expect="MainActivity", views=("home_tile_dashboard",))


def part_rotation_home():
    ensure_home()
    rotate(True)
    step("home_landscape", wait=5, expect="MainActivity", views=("home_tile_dashboard",))
    rotate(False)
    step("home_portrait_again", wait=5, expect="MainActivity", views=("home_tile_dashboard",))


def part_leave_and_return():
    ensure_home()
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    time.sleep(3)
    check("home key leaves the app", PKG not in top_activity(), top_activity())
    launch()
    all_nodes = step("returned_to_app", wait=3, expect="MainActivity", views=("home_tile_dashboard",))
    elm = find(all_nodes, view_id="home_elm_state")
    check("demo still running after return", elm is not None and elm["text"] == "Demo",
          elm["text"] if elm else "")


def part_stop():
    ensure_home()
    toggle = find(nodes(), view_id="home_connection_toggle")
    check("Stop button while demo", toggle is not None and toggle["text"].lower() == "stop",
          toggle["text"] if toggle else "")
    if toggle:
        tap(toggle)
    all_nodes = step("stopped", wait=4, expect="MainActivity", views=("home_tile_dashboard",))
    elm = find(all_nodes, view_id="home_elm_state")
    check("ELM line says Disconnected", elm is not None and elm["text"] == "Disconnected",
          elm["text"] if elm else "")


def part_reset_and_load():
    ensure_home()
    if overflow("Reset last pre-selections"):
        step("after_reset_preselections", wait=6, expect="MainActivity", views=("home_tile_dashboard",))
    ensure_home()
    if overflow("Load measurement"):
        step("load_measurement_picker", wait=5)
        back()
        step("after_load_cancelled", wait=3, expect="MainActivity")
    ensure_home()


def part_cold_start():
    adb("shell", "am", "force-stop", PKG)
    time.sleep(2)
    launch()
    step("cold_start", wait=6, expect="MainActivity", views=("home_tile_dashboard", "home_demo"))
    back()
    time.sleep(2)
    check("back on the home screen leaves the app", PKG not in top_activity(), top_activity())


def write_report():
    fails = [r for r in RESULTS if not r[2]]
    with open(os.path.join(OUT, "report.md"), "w") as f:
        f.write("# AndrOBD emulator check\n\n%d checks, %d failed\n\n" % (len(RESULTS), len(fails)))
        f.write("## Failed\n\n")
        for s, c, ok, d in fails:
            f.write("- **%s** / %s: %s\n" % (s, c, d.replace("\n", " ")[:600]))
        f.write("\n## All\n\n| step | check | result | detail |\n|---|---|---|---|\n")
        for s, c, ok, d in RESULTS:
            f.write("| %s | %s | %s | %s |\n" % (s, c, "PASS" if ok else "FAIL",
                                                 d.replace("|", "/").replace("\n", " ")[:200]))
    log("")
    log("SUMMARY: %d checks, %d failed" % (len(RESULTS), len(fails)))
    for s, c, ok, d in fails:
        log("  FAIL %s / %s: %s" % (s, c, d[:300]))


def main():
    log("screen: " + adb("shell", "wm", "size").strip() + " / " + adb("shell", "wm", "density").strip())
    log("android: " + adb("shell", "getprop", "ro.build.version.release").strip())
    apks = [os.path.join(dp, f) for dp, _, fs in os.walk("androbd/build/outputs/apk/debug")
            for f in fs if f.endswith(".apk")]
    log(adb("install", "-r", apks[0]).strip())
    # the system needs some time after the boot
    time.sleep(30)
    dismiss_system_dialogs()
    adb("shell", "logcat", "-c")
    adb("shell", "logcat", "-b", "crash", "-c")

    for name, fn in (("first start", part_first_start),
                     ("tiles while offline", part_offline_tiles),
                     ("start without adapter", part_start_bluetooth),
                     ("demo", part_demo),
                     ("tile dashboard", part_tiles_dashboard),
                     ("live data", part_live_data),
                     ("all sensors and codes", part_all_sensors_and_codes),
                     ("OBD services menu", part_obd_services),
                     ("menu entries", part_menu_entries),
                     ("settings", part_settings),
                     ("rotation", part_rotation_home),
                     ("leave and return", part_leave_and_return),
                     ("stop", part_stop),
                     ("reset and load", part_reset_and_load),
                     ("cold start", part_cold_start)):
        run(name, fn)
    rotate(False)
    write_report()


if __name__ == "__main__":
    main()
