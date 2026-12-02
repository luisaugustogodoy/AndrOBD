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


BAR_IDS = ("action_bar_container", "action_mode_bar", "action_context_bar")


def _uiautomator_nodes():
    adb("shell", "rm", "-f", "/sdcard/ui.xml")
    out = adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    if "dumped" not in out:
        return None
    xml = adb("shell", "cat", "/sdcard/ui.xml")
    start = xml.find("<?xml")
    if start < 0:
        start = xml.find("<hierarchy")
    if start < 0:
        return None
    try:
        root = ET.fromstring(xml[start:])
    except ET.ParseError:
        return None
    result = []

    def walk(el, in_bar):
        for n in el.findall("node"):
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
            rid = n.get("resource-id", "")
            bar = in_bar or any(rid.endswith(":id/" + i) for i in BAR_IDS)
            if m:
                l, t, r, b = map(int, m.groups())
                result.append({"id": rid, "text": n.get("text", ""),
                               "desc": n.get("content-desc", ""), "pkg": n.get("package", ""),
                               "cls": n.get("class", ""), "checked": n.get("checked", ""),
                               "in_bar": bar, "leaf": len(n.findall("node")) == 0,
                               "l": l, "t": t, "r": r, "b": b})
            walk(n, bar)
    walk(root, False)
    return result


FALLBACK_LOGGED = set()


def _dumpsys_nodes():
    """
    View tree of the top activity from 'dumpsys activity top': works while the screen changes
    all the time (uiautomator needs an idle screen). Only ids, classes and positions, no texts.
    """
    out = adb("shell", "dumpsys", "activity", "top")
    lines = out.splitlines()
    # the section of our activity (the output can list several activities)
    ours = [i for i, l in enumerate(lines) if l.lstrip().startswith("ACTIVITY ") and PKG in l]
    first = ours[-1] if ours else 0
    starts = [i for i, l in enumerate(lines) if "View Hierarchy:" in l and i > first]
    if not starts:
        log("   !! no view hierarchy in dumpsys activity top")
        return []
    start = starts[0]
    pat = re.compile(r"^(\s*)([\w.$]+)\{[0-9a-f]+ ([VIG])\S* \S+ (-?\d+),(-?\d+)-(-?\d+),(-?\d+)(?: #[0-9a-f]+ (\S+))?")
    stack = []          # (indent, abs_left, abs_top, visible, in_bar)
    result = []
    base = len(lines[start]) - len(lines[start].lstrip())
    for line in lines[start + 1:]:
        if line.strip() and len(line) - len(line.lstrip()) <= base:
            break
        m = pat.match(line)
        if not m:
            continue
        indent = len(m.group(1))
        while stack and stack[-1][0] >= indent:
            stack.pop()
        pl, pt, pvis, pbar = (stack[-1][1], stack[-1][2], stack[-1][3], stack[-1][4]) if stack else (0, 0, True, False)
        l, t, r, b = (int(m.group(i)) for i in range(4, 8))
        rid = (m.group(8) or "").rstrip("}")
        vis = pvis and m.group(3) == "V"
        bar = pbar or any(rid.endswith(":id/" + i) for i in BAR_IDS)
        stack.append((indent, pl + l, pt + t, vis, bar))
        if vis:
            result.append({"id": rid, "text": "", "desc": "", "pkg": PKG, "cls": m.group(2),
                           "checked": "", "in_bar": bar, "leaf": False,
                           "l": pl + l, "t": pt + t, "r": pl + r, "b": pt + b})
    ids = sorted({n["id"].split("/")[-1] for n in result if ":id/" in n["id"]})
    key = lines[first].strip()[:120] if ours else "?"
    if key not in FALLBACK_LOGGED:
        FALLBACK_LOGGED.add(key)
        log("   dumpsys section: " + key)
        log("   dumpsys ids: " + ", ".join(ids)[:900])
        for line in lines[start:start + 12]:
            log("      " + line[:180])
    if not any(":id/" in n["id"] for n in result):
        log("   !! dumpsys view tree not understood, first lines:")
        for line in lines[start:start + 25]:
            log("      " + line[:200])
    return result


def nodes():
    """all views of the screen as dicts; uiautomator, or the view tree of dumpsys if the screen is never idle"""
    result = _uiautomator_nodes()
    if result is not None:
        return result
    log("   (screen never idle: view tree from dumpsys)")
    return _dumpsys_nodes()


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


NAV_LOGGED = [False]


def nav_bar_rect():
    """position of the navigation bar (bottom in portrait, at the side in landscape)"""
    out = adb("shell", "dumpsys", "window")
    best = None
    for line in out.splitlines():
        if "navigationBars" not in line:
            continue
        m = re.search(r"[fF]rame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", line)
        if m:
            l, t, r, b = map(int, m.groups())
            if r > l and b > t and "mVisible=false" not in line and "visible=false" not in line:
                best = (l, t, r, b)
                if not NAV_LOGGED[0]:
                    log("   nav bar from: " + line.strip()[:200])
                    NAV_LOGGED[0] = True
                break
    if best is None:
        log("   !! navigation bar position not found")
    return best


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
        else:
            # another app (the launcher of the slow emulator): close it, it comes back by itself
            close = find(all_nodes, view_id="aerr_close")
            tap(close or wait)
        time.sleep(2)


TRACE_DONE = [False]


def anr_trace():
    """the stack of the main thread at the freeze (Android writes it to /data/anr)"""
    if TRACE_DONE[0]:
        return
    TRACE_DONE[0] = True
    adb("root")
    time.sleep(5)
    adb("wait-for-device", timeout=60)
    files = [f for f in adb("shell", "ls", "-t", "/data/anr").split() if f.startswith("anr")]
    log("   ANR files: " + " ".join(files[:5]))
    if not files:
        return
    text = adb("shell", "cat", "/data/anr/" + files[0], timeout=120)
    with open(os.path.join(OUT, "anr_trace.txt"), "w") as f:
        f.write(text)
    m = re.search(r'\n"main".*?\n\n', text, re.S)
    log("   main thread at the freeze:")
    for line in (m.group(0) if m else text[:3000]).splitlines()[:60]:
        log("      " + line)
    # the other threads which hold or wait for a lock
    for block in re.findall(r'\n"[^"]+".*?\n\n', text, re.S):
        if ("waiting to lock" in block or "locked <" in block) and "fr3ts0n" in block:
            for line in block.splitlines()[:25]:
                log("      " + line)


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
        anr_trace()
    top = top_activity()
    check("no crash report screen", "CrashReport" not in top, top)
    return top


def overlaps(n, rect):
    l, t, r, b = rect
    return n["l"] < r - 2 and n["r"] > l + 2 and n["t"] < b - 2 and n["b"] > t + 2


def layout(all_nodes, ids, texts=True):
    """
    Nothing of the app under the toolbar or the navigation bar: the given views and every text
    (labels, values) of the content.
    """
    bar = next((n for n in all_nodes if n["pkg"] == PKG and any(n["id"].endswith(":id/" + i) for i in BAR_IDS[:1])), None)
    bar_rect = (bar["l"], bar["t"], bar["r"], bar["b"]) if bar else None
    nav = nav_bar_rect()
    bad = []
    for n in all_nodes:
        if n["pkg"] != PKG or n["in_bar"]:
            continue
        named = any(n["id"].endswith(":id/" + i) for i in ids)
        if not named and not (texts and n["leaf"] and n["text"].strip()):
            continue
        if bar_rect and overlaps(n, bar_rect):
            bad.append("%s '%s' under the toolbar (%d..%d, toolbar ends %d)"
                       % (n["id"].split("/")[-1], n["text"][:20], n["t"], n["b"], bar_rect[3]))
        if nav and overlaps(n, nav):
            bad.append("%s '%s' under the nav bar (%d,%d-%d,%d, nav %s)"
                       % (n["id"].split("/")[-1], n["text"][:20], n["l"], n["t"], n["r"], n["b"], nav))
    check("nothing under toolbar or nav bar", not bad, " ; ".join(bad[:5]))


def step(name, wait=2.0, expect=None, views=(), layout_ids=None, texts=True):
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
        "nav_panel", "nav_settings", "home_connection_toggle", "home_demo", "panel_gauge_1",
        "dash_grid", "dash_choose", "dash_settings", "ff_selector")
    if PKG in top:
        layout(all_nodes, ids, texts)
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
    n = find(all_nodes, view_id="nav_panel")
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
    direct = (find(all_nodes, desc=entry) or find(all_nodes, text=entry)
              or (find(all_nodes, view_id="obd_services") if entry == "OBD Services" else None))
    if direct and direct["pkg"] == PKG and direct["t"] < 400:
        tap(direct)
    else:
        more = find(all_nodes, desc="More options")
        if more:
            tap(more)
        else:
            adb("shell", "input", "keyevent", "KEYCODE_MENU")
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
    for i in range(12):
        dismiss_system_dialogs()
        top = top_activity()
        if "permissioncontroller" not in top:
            if i > 0 or PKG in top:
                break
            time.sleep(3)
            continue
        all_nodes = nodes()
        n = (find(all_nodes, view_id="permission_allow_button")
             or find(all_nodes, view_id="permission_allow_foreground_only_button")
             or find(all_nodes, text="Allow"))
        if not n:
            time.sleep(3)
            continue
        STEP_NO[0] += 1
        shot("%02d_permission_dialog" % STEP_NO[0])
        log("   permission dialog: tapping " + (n["text"] or n["id"]))
        tap(n)
        time.sleep(3)
    step("home_first_start", wait=4, expect="MainActivity", views=("nav_panel", "home_demo"))


def part_offline_tiles():
    ensure_home()
    tap_by(view_id="nav_engine")
    step("offline_live_data_stays_home", expect="MainActivity", views=("nav_panel",))
    tap_by(view_id="nav_diagnosis")
    step("offline_trouble_codes_stays_home", expect="MainActivity", views=("nav_panel",))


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
    if toggle and toggle["text"].lower() == "disconnect":
        tap(toggle)
        time.sleep(3)
    step("after_start_cancelled", expect="MainActivity", views=("nav_panel",))


def part_demo():
    ensure_home()
    tap_by(view_id="home_demo", wait=3)
    n = find(nodes(), prefix="0x7E8")
    STEP_NO[0] += 1
    shot("%02d_demo_ecu_dialog" % STEP_NO[0])
    check("demo asks for the ECU", n is not None)
    if n:
        tap(n)
    all_nodes = step("home_demo_running", wait=5, expect="MainActivity", views=("nav_panel",))
    elm = elm_state(all_nodes)
    check("ELM line says Demo", elm == "Demo", elm)


def tap_xy(x, y, wait=2.0):
    adb("shell", "input", "tap", str(int(x)), str(int(y)))
    time.sleep(wait)


def dash_button(view_id, column):
    """button of the dashboard by id, or by its place (bottom row, 3 columns) if the screen cannot be read"""
    if tap_by(view_id=view_id, wait=2, required=False):
        return
    nav = nav_bar_rect() or (0, 2274, 1080, 2400)
    log("   tapping %s by its place" % view_id)
    tap_xy(1080 * (column * 2 + 1) / 6, nav[1] - 66, wait=2)


def panel_log():
    """
    Last state line of the panel. While data comes in, the panel changes all the time and
    uiautomator (which waits for a quiet screen) cannot read it; the app logs it every 5 s.
    """
    time.sleep(6)
    out = adb("shell", "logcat", "-d", "-s", "AndrOBD.panel:I")
    lines = [l for l in out.splitlines() if "panel: title=" in l]
    line = "title=" + lines[-1].split("panel: title=", 1)[1] if lines else ""
    log("   " + line[:400])
    fields = {}
    for part in line.split(" | "):
        if "=" in part:
            k, v = part.split("=", 1)
            fields[k.strip()] = v.strip()
    return fields


def elm_state(all_nodes):
    """text of the connection state: from the screen, or from the log of the panel"""
    n = find(all_nodes, view_id="home_elm_state")
    if n and n["text"]:
        return n["text"]
    return panel_log().get("elm", "")


def menu_from_engine(entry, submenu=None):
    """
    The menu is in the toolbar of the lists (the panel has none). Open it from the list of the
    trouble codes: the engine list changes all the time and cannot be read by uiautomator.
    """
    ensure_home()
    tap_by(view_id="nav_diagnosis", wait=5)
    return overflow(entry, submenu)


def tiles_with_numbers(all_nodes):
    values = [n["text"] for n in all_nodes if n["id"].endswith(":id/panel_tile_value")]
    return values, [v for v in values if re.search(r"\d", v)]


def panel_checks(name, title):
    all_nodes = step(name, wait=4, expect="MainActivity", views=("nav_panel", "panel_tiles"))
    state = panel_log()
    check("panel title " + title, state.get("title") == title, state.get("title", "no panel log"))
    tiles = [t.strip() for t in state.get("tiles", "").split(",") if t.strip()]
    with_numbers = [t for t in tiles if re.search(r"\d", t.split(" ", 1)[-1])]
    check("tiles show values", len(tiles) > 0 and len(with_numbers) >= len(tiles) // 2,
          state.get("tiles", ""))
    log("   gauges: " + state.get("gauges", "") + " / status: " + state.get("status", ""))
    return all_nodes, state


def part_panel():
    ensure_home()
    panel_checks("panel_civic_demo", "Civic 1.8 LXS")
    # long press on a tile: choose another value
    tile = find(nodes(), view_id="panel_tiles")
    if check("a tile to long press", tile is not None):
        tile = {"l": tile["l"], "r": (tile["l"] + tile["r"]) // 2, "t": tile["t"], "b": tile["t"] + 150}
        long_press(tile)
        time.sleep(2)
        step("panel_choose_value_dialog", layout_ids=())
        back()
    # status line: sensor check
    tap_by(view_id="panel_status_line", wait=3)
    step("sensor_check_civic", layout_ids=())
    back()
    # charts of the main values
    tap_by(view_id="nav_charts", wait=4)
    step("panel_charts", wait=6, expect="ChartActivity")
    back()
    step("back_from_charts_is_panel", expect="MainActivity", views=("nav_panel",))


def part_tiguan():
    """the vehicle of the friend: VW Tiguan 2.0 TSI, turbo"""
    ensure_home()
    tap_by(view_id="nav_settings", wait=3)
    tap_by(text="Vehicle", wait=2)
    step("vehicle_choice", layout_ids=())
    tap_by(prefix="VW Tiguan", wait=2)
    back()
    all_nodes, state = panel_checks("panel_tiguan_demo", "Tiguan 2.0 TSI")
    for wanted in ("rail_pressure", "stft", "ltft", "coolant", "battery"):
        check("Tiguan tile " + wanted, wanted + " " in state.get("tiles", ""), state.get("tiles", ""))
    gauges = state.get("gauges", "")
    check("boost gauge with a value", re.search(r"boost -?\d", gauges) is not None, gauges)
    rotate(True)
    panel_checks("panel_tiguan_landscape", "Tiguan 2.0 TSI")
    rotate(False)
    step("panel_tiguan_portrait_again", wait=4, expect="MainActivity", views=("nav_panel",))
    # misfire counts per cylinder (the demo has them, cylinder 3 misfires)
    tap_by(view_id="nav_misfire", wait=3)
    all_nodes = step("misfire_screen", wait=12, expect="MainActivity")
    out = adb("shell", "logcat", "-d", "-s", "AndrOBD.misfire:I")
    lines = [l.split(" misfire: ", 1)[1] for l in out.splitlines() if " misfire: " in l]
    last = lines[-1] if lines else ""
    log("   " + last[:500])
    check("misfire counts read (Mode 06)", last.startswith("SUPPORTED"), last[:200])
    check("misfire count of cylinder 3 listed", "Cylinder 3" in last, last[:400])
    back()
    step("back_from_misfire_is_panel", expect="MainActivity", views=("nav_panel",))
    tap_by(view_id="panel_status_line", wait=3)
    all_nodes = step("sensor_check_tiguan", layout_ids=())
    texts = " | ".join(n["text"] for n in all_nodes if n["text"])
    check("sensor check lists the boost sensors", "MAP, PID 0B" in texts and "PID 33" in texts, texts[:500])
    back()


ACTION_IDS = {"Chart": "chart_selected", "Dashboard": "dashboard_selected",
              "Head Up Display": "hud_selected", "Filter selected": "filter_selected"}


def selection_action(action):
    """long press two sensors of the list and run an action of the selection"""
    rows = first_list_items(2)
    if len(rows) < 2:
        # rows by their place: the first two rows below the toolbar
        log("   selecting the first two rows by their place")
        rows = [{"l": 0, "r": 1080, "t": 330, "b": 470}, {"l": 0, "r": 1080, "t": 480, "b": 620}]
    long_press(rows[0])
    time.sleep(2)
    tap(rows[1])
    time.sleep(2)
    STEP_NO[0] += 1
    shot("%02d_selection_for_%s" % (STEP_NO[0], action.replace(" ", "_")))
    item = find(nodes(), view_id=ACTION_IDS[action])
    if item:
        tap(item)
        time.sleep(2)
        return True
    # the 4 icons of the selection bar, right aligned: chart, dashboard, HUD, filter
    order = ["Chart", "Dashboard", "Head Up Display", "Filter selected"]
    log("   tapping '%s' by its place in the selection bar" % action)
    tap_xy(1080 - 63 - (3 - order.index(action)) * 126, 216, wait=2)
    return True


def part_live_data():
    ensure_home()
    tap_by(view_id="nav_engine", wait=3)
    step("live_data_list", wait=15, expect="MainActivity")
    for action, expect, name in (("Chart", "ChartActivity", "chart"),
                                 ("Dashboard", "DashBoardActivity", "gauges"),
                                 ("Head Up Display", "DashBoardActivity", "head_up_display")):
        if selection_action(action):
            step(name, wait=6, expect=expect)
            back()
            step("back_from_" + name, expect="MainActivity")
            # the selection stays open after the chart etc.: close it for the next action
            back()
            if is_home():
                tap_by(view_id="nav_engine", wait=5)
    if selection_action("Filter selected"):
        all_nodes = step("filtered_list", wait=3, expect="MainActivity")
        back()
    # show all sensors on and off
    if overflow("Show all sensors"):
        step("show_all_sensors_on", wait=3, expect="MainActivity")
        overflow("Show all sensors")
        step("show_all_sensors_off", wait=3, expect="MainActivity")
    rotate(True)
    step("live_data_landscape", wait=5, expect="MainActivity")
    rotate(False)
    step("live_data_portrait_again", wait=5, expect="MainActivity")
    ensure_home()
    step("back_from_live_data_is_home", expect="MainActivity", views=("nav_panel",))


def part_all_sensors_and_codes():
    ensure_home()
    tap_by(view_id="nav_diagnosis", wait=3)
    step("trouble_codes", wait=8, expect="MainActivity")
    back()
    step("back_from_trouble_codes", expect="MainActivity", views=("nav_panel",))


def part_obd_services():
    for entry, name, extra in (("OBD Vehicle Info", "vehicle_info", None),
                               ("OBD Data", "obd_data", None),
                               ("OBD Freeze Frames", "freeze_frames", None),
                               ("OBD test control", "test_control", "tid"),
                               ("OBD fault codes", "fault_codes", None),
                               ("Clear fault codes", "clear_codes_dialog", "dialog")):
        if not menu_from_engine("OBD Services", entry):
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
    if menu_from_engine("Day/Night view mode"):
        step("night_mode_engine_list", wait=8, expect="MainActivity", layout_ids=())
        ensure_home()
        all_nodes = step("night_mode", wait=3, expect="MainActivity", views=("nav_panel",))
        elm = elm_state(all_nodes)
        check("demo keeps running after day/night", elm == "Demo", elm)
        check("no ECU question after day/night", find(all_nodes, prefix="Select ECU") is None)
        ensure_home()
        tap_by(view_id="nav_engine", wait=3)
        overflow("Day/Night view mode")
        step("day_mode_again_in_live_data", wait=8, expect="MainActivity", layout_ids=())
        ensure_home()
        all_nodes = step("day_mode_home", wait=2, expect="MainActivity", views=("nav_panel",))
        elm = elm_state(all_nodes)
        check("demo keeps running after the second switch", elm == "Demo", elm)
    if menu_from_engine("Save measurement"):
        step("save_measurement", wait=5)
        if PKG not in top_activity():
            back()
    ensure_home()
    if menu_from_engine("Plugin manager"):
        step("plugin_manager", wait=4, expect="MainActivity")
        back()
    ensure_home()
    if menu_from_engine("Settings"):
        step("settings_from_menu", wait=3, expect="Settings")
        back()
    ensure_home()
    step("back_from_menu_settings", expect="MainActivity", views=("nav_panel",))


def part_settings():
    ensure_home()
    tap_by(view_id="nav_settings", wait=3)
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
        # the list scrolls behind the transparent navigation bar: what counts is the end
        step("settings_" + slug, wait=3, expect="Settings", texts=False)
        for _ in range(4):
            adb("shell", "input", "swipe", "540", "1900", "540", "500", "300")
            time.sleep(1)
        all_nodes = step("settings_" + slug + "_end", wait=2, expect="Settings", texts=False)
        nav = nav_bar_rect()
        textual = [n for n in all_nodes if n["pkg"] == PKG and n["leaf"] and n["text"].strip()]
        if nav and textual:
            last = max(textual, key=lambda n: n["b"])
            check("last entry above the nav bar", last["b"] <= nav[1] + 2,
                  "'%s' ends %d, nav bar starts %d" % (last["text"][:30], last["b"], nav[1]))
        for _ in range(4):
            adb("shell", "input", "swipe", "540", "500", "540", "1900", "300")
        time.sleep(1)
        if page == "OBD options":
            texts = [n["text"] for n in nodes()]
            check("adapter type is not DEMO after opening the settings", "DEMO" not in texts,
                  " | ".join(t for t in texts if t)[:300])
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
    step("back_from_settings_with_arrow", expect="MainActivity", views=("nav_panel",))


def part_rotation_home():
    ensure_home()
    rotate(True)
    step("home_landscape", wait=5, expect="MainActivity", views=("nav_panel",))
    rotate(False)
    step("home_portrait_again", wait=5, expect="MainActivity", views=("nav_panel",))


def part_leave_and_return():
    ensure_home()
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    time.sleep(3)
    check("home key leaves the app", PKG not in top_activity(), top_activity())
    launch()
    all_nodes = step("returned_to_app", wait=3, expect="MainActivity", views=("nav_panel",))
    elm = elm_state(all_nodes)
    check("demo still running after return", elm == "Demo", elm)


def part_stop():
    ensure_home()
    all_nodes = nodes()
    toggle = find(all_nodes, view_id="home_connection_toggle")
    elm = elm_state(all_nodes)
    check("demo running before Disconnect", elm == "Demo", elm)
    if toggle:
        tap(toggle)
    all_nodes = step("stopped", wait=4, expect="MainActivity", views=("nav_panel",))
    elm = elm_state(all_nodes)
    check("ELM line says Disconnected", elm == "Disconnected", elm)


def part_start_uses_bluetooth():
    ensure_home()
    tap_by(view_id="home_connection_toggle", wait=4)
    step("start_after_settings", wait=3, expect="BtDeviceList")
    for _ in range(2):
        if is_home():
            break
        back()
    ensure_home()
    toggle = find(nodes(), view_id="home_connection_toggle")
    if toggle and toggle["text"].lower() == "disconnect":
        tap(toggle)
        time.sleep(3)


def part_reset_and_load():
    if menu_from_engine("Reset last pre-selections"):
        step("after_reset_preselections", wait=6, expect="MainActivity", views=("nav_panel",))
    ensure_home()
    if menu_from_engine("Load measurement"):
        step("load_measurement_picker", wait=5)
        back()
        step("after_load_cancelled", wait=3, expect="MainActivity")
    ensure_home()


def part_cold_start():
    adb("shell", "am", "force-stop", PKG)
    time.sleep(2)
    launch()
    step("cold_start", wait=6, expect="MainActivity", views=("nav_panel", "home_demo"))
    # the app asks to press back a second time to exit
    back()
    back()
    time.sleep(2)
    check("back twice on the home screen leaves the app", PKG not in top_activity(), top_activity())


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
    time.sleep(60)
    dismiss_system_dialogs()
    adb("shell", "input", "keyevent", "KEYCODE_HOME")
    time.sleep(5)
    dismiss_system_dialogs()
    adb("shell", "logcat", "-c")
    adb("shell", "logcat", "-b", "crash", "-c")

    for name, fn in (("first start", part_first_start),
                     ("tiles while offline", part_offline_tiles),
                     ("start without adapter", part_start_bluetooth),
                     ("demo", part_demo),
                     ("panel", part_panel),
                     ("tiguan", part_tiguan),
                     ("live data", part_live_data),
                     ("all sensors and codes", part_all_sensors_and_codes),
                     ("OBD services menu", part_obd_services),
                     ("menu entries", part_menu_entries),
                     ("settings", part_settings),
                     ("rotation", part_rotation_home),
                     ("leave and return", part_leave_and_return),
                     ("stop", part_stop),
                     ("start uses bluetooth", part_start_uses_bluetooth),
                     ("reset and load", part_reset_and_load),
                     ("cold start", part_cold_start)):
        run(name, fn)
    rotate(False)
    write_report()


if __name__ == "__main__":
    main()
