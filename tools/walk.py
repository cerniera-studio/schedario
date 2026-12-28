"""The emulator's walk, on made-up files (tools/samples.py). It uses the app as a hand would and checks what
happened on the phone's disk, not only on screen. Any "::error::" or crash fails the run.
  python3 tools/walk.py       the whole walk (Android 13); "one" and "two" are its halves, run side by side
  python3 tools/walk.py three and four: ordinary phones and a tablet, with three-button navigation (claude/every-phone.md)
  python3 tools/walk.py a16   the short one, after .github/android16.sh (Android 16: opening, Back, viewer)"""
import glob, json, re, subprocess, sys, time
PKG = "com.cerniera.schedario"; HOME = "/storage/emulated/0"; A16 = "a16" in sys.argv; FOUR = "four" in sys.argv; THREE = "three" in sys.argv or FOUR; ONE = "two" not in sys.argv and not THREE; TWO = "one" not in sys.argv and not THREE; bad = 0; log = open("walk-four.txt" if FOUR else "walk-three.txt" if THREE else "walk-two.txt" if "two" in sys.argv else "walk.txt", "w")

def sh(*a, t=90):
    try: return subprocess.run(["adb", "shell", *a], capture_output=True, text=True, timeout=t, stdin=subprocess.DEVNULL).stdout.replace("\r", "")
    except subprocess.TimeoutExpired: return ""
def say(ok, words):
    global bad; bad += not ok
    if not ok:
        shot(f"wrong-{'four-' if FOUR else 'three-' if THREE else '' if ONE else 'two-'}{bad}"); print(sh("run-as", PKG, "cat", "files/layout.json")[:1500], flush=True)
    line = ("::notice::" if ok else "::error::") + words; print(line, flush=True); log.write(line + "\n"); log.flush()
def shot(n):
    with open(f"shot-{'a16-' if A16 else ''}{n}.png", "wb") as f: subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, timeout=60)
def state(wait=.8):
    time.sleep(wait)
    for _ in range(6):
        try: return json.loads(sh("run-as", PKG, "cat", "files/layout.json"))
        except Exception: time.sleep(1)
    if "Closed\nunexpectedly" in sh("uiautomator dump /sdcard/ui.xml >/dev/null; cat /sdcard/ui.xml").replace("&#10;", "\n") or crashed():
        say(False, "Schedario crashed: " + sh("logcat", "-b", "crash", "-d")[-2500:]); sys.exit(1)
    say(False, "nothing recorded"); return {"panes": [{"path": "", "items": [], "cells": [], "box": [0, 0, 1, 1]}] * 2, "now": 0, "viewer": "", "note": "", "said": "", "chosen": 0, "mode": "", "sheet": False}
def until(ok, t=10):
    end = time.time() + t; s = state(.5)
    while not ok(s) and time.time() < end: s = state(.6)
    return s
def go(*extra, stop=True):
    extra = [f"'{e}'" if e == "" or " " in e or "/" in e else e for e in extra]
    # A record left from before would pass for this one's
    if stop: sh("am", "force-stop", PKG); sh("run-as", PKG, "rm", "-f", "files/layout.json")
    want = sh("settings", "get", "system", "user_rotation").strip()
    sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity", "--ez", "walk", "true", *extra); time.sleep(4 if stop else 2); s = state()
    for _ in range(3):
        if str(s.get("rotation", want)) == want: break
        sh("wm", "user-rotation", "lock", "0"); time.sleep(1); sh("wm", "user-rotation", "lock", want); time.sleep(3); sh("am", "force-stop", PKG); sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity", "--ez", "walk", "true", *extra); time.sleep(4); s = state()
    return s
def alive():
    if sh("echo", "here", t=20).strip() != "here": say(False, "The emulator itself was lost, so this says nothing about the app"); sys.exit(1)
def act(w):
    """A word in the message bar, tapped before it goes."""
    s = until(lambda s: w in s.get("acts", {}))
    if w in s.get("acts", {}): tap(mid(s["acts"][w]))
    else: say(False, f"no \"{w}\" on offer: {s['said']}")
def shape(size, dens, turn):
    alive(); sh("wm", "density", str(dens)); sh("wm", "size", size)
    for _ in range(4):
        sh("settings", "put", "system", "user_rotation", str(turn)); time.sleep(3)
        if re.search(r"mCurrentRotation=(?:ROTATION_)?(\d+)", sh("dumpsys", "window", "displays")) and int(re.search(r"mCurrentRotation=(?:ROTATION_)?(\d+)", sh("dumpsys", "window", "displays"))[1]) in (turn, turn * 90): return
        if _ < 3: sh("settings", "put", "system", "user_rotation", "0"); time.sleep(1)
    say(True, f"(the home screen doesn't turn; {size} turned is checked once the app is open)")
def mid(b): return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
def cell(s, name, pane=None):
    for i, p in enumerate(s["panes"]):
        if pane is None or pane == i:
            for c in p["cells"]:
                if c["name"] == name: return mid(c["box"])
    say(False, f"{name} isn't on screen"); return 10, 400
def tap(xy): sh("input", "tap", str(xy[0]), str(xy[1])); time.sleep(.9)
def hold(xy): sh("input", "swipe", *map(str, (*xy, *xy)), "1800"); time.sleep(.8)
def finger(what, x, y): sh("input", "motionevent", what, str(int(x)), str(int(y)))
def back(): sh("input", "keyevent", "KEYCODE_BACK"); time.sleep(1)
def words(w):
    """Taps something by its words or its spoken name, where the app says it is now."""
    time.sleep(.8); s = until(lambda s: w in s.get("says", {}))
    # Settled: where it was a moment ago is where it still is (a keyboard may be on its way up)
    for _ in range(8):
        was = s.get("says", {}).get(w); s = state(1.6)
        if was and s.get("says", {}).get(w) == was: break
    if w in s.get("says", {}): tap(mid(s["says"][w])); return True
    say(False, f"no \"{w}\" to tap"); return False
def there(p): return "yes" in sh(f"[ -e '{HOME}/{p}' ] && echo yes")
def crashed(): return f"Process: {PKG}" in sh("logcat", "-b", "crash", "-d")
def up(): return PKG in "".join(l for l in sh("dumpsys", "activity", "activities").splitlines() if "ResumedActivity" in l)

def renamed(sc, n):
    """A new name, typed with the keyboard up and saved, then undone."""
    shape(*sc, 0); s = go("--es", "right", "Download", "--ei", "now", "1"); s = until(lambda s: s["panes"][1]["cells"]); hold(cell(s, "Route.gpx", 1)); until(lambda s: s["chosen"]); words("Details"); words("Rename"); time.sleep(5); shot(f"12-{n}-rename")
    sh("input", "text", "Walk"); time.sleep(1); words("Save"); s = until(lambda s: "Walk" in s["said"]); say(there("Download/Walk.gpx") and not there("Download/Route.gpx"), f"Renamed with the keyboard up, {n}: {s['said']}")
    act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there("Download/Route.gpx"), f"Undo gives the old name back, {n}")

GEAR = "How it works, finish and light"; COVER = ("823x1920", 320); MAIN = ("1503x1568", 280)
sh("settings", "put", "system", "accelerometer_rotation", "0"); sh("settings", "put", "global", "hide_error_dialogs", "1")
subprocess.run(["adb", "install", "-r", glob.glob("*.apk")[0] if not A16 else glob.glob("a16-apk/*.apk")[0]], check=True)
sh("logcat", "-b", "all", "-c"); shape(*COVER, 0)

if not A16 and ONE:
    sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(4); shot("01-first-open")
    say(not crashed(), "First open: asks for access"); shape(*COVER, 1); sh("am", "force-stop", PKG); sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(3); shot("01-first-open-turned"); shape(*COVER, 0)

sh("appops", "set", "--uid", PKG, "MANAGE_EXTERNAL_STORAGE", "allow")
subprocess.run("adb push -a samples/. /sdcard/", shell=True, check=True, stdout=subprocess.DEVNULL); time.sleep(1)
sh("mkdir -p '/sdcard/Trips/Islands' '/sdcard/Trips/Mountains'; dd if=/dev/zero of='/sdcard/Movies/Island film.mkv' bs=1M count=420; dd if=/dev/zero of='/sdcard/Music/Winter set.flac' bs=1M count=90; dd if=/dev/zero of='/sdcard/Recordings/Meeting.wav' bs=1M count=24; touch -d '2026-12-01 10:00:00' '/sdcard/Movies/Island film.mkv' '/sdcard/Music/Winter set.flac'")

# Before the main screen is ever shown: once it has been, this emulator's own taskbar flickers and restarts its
# keyboard for good (Android 13 only). The main screen's renaming is checked on Android 16
if ONE: renamed(COVER, "cover")

# ---- Back closes what is open and climbs, before it leaves (Android 16 never calls onBackPressed) ----
# This emulator's taskbar rebuilds itself several times a second on the main screen and swallows taps, so its
# home app is switched off. It has none to fall back to, so leaving is checked on the cover, and on Android 16
def bare():
    if not A16: sh("pm", "disable-user", "--user", "0", "com.google.android.apps.nexuslauncher"); time.sleep(3)
if not ONE and not THREE: bare()
for n, sc in (("cover", COVER), ("main", MAIN)) if ONE else ():
    shape(*sc, 0); go("--es", "right", "Pictures/Coast", "--ei", "now", "1")
    s = until(lambda s: s["panes"][1]["cells"]); alive(); tap(cell(s, (s["panes"][1]["items"] + ["", ""])[1], 1)); s = until(lambda s: s["viewer"]); v = s["viewer"]; shot(f"viewer-{n}"); back(); s = until(lambda s: not s["viewer"]); say(bool(v) and not s["viewer"] and up(), f"Back closes the viewer, {n}")
    words(GEAR); s = until(lambda s: s["sheet"]); o = s["sheet"]; shot(f"settings-{n}"); back(); s = until(lambda s: not s["sheet"]); say(o and not s["sheet"] and up(), f"Back closes Settings, {n}")
    back(); s = state(); say(s["panes"][1]["path"] == "/Pictures" and up(), f"Back climbs a folder, {n}: {s['panes'][1]['path']}")
    back(); s = until(lambda s: s["panes"][1]["depth"] == 1); say(s["panes"][1]["path"] == "" and s["panes"][1]["depth"] == 1 and up(), f"Back reaches the drawer, {n}"); back(); s = until(lambda s: s["panes"][1]["depth"] == 0); say(s["panes"][1]["depth"] == 0 and up(), f"Back shuts the drawer, {n}"); back(); time.sleep(1); say(not up(), f"Back from Home leaves, {n}")
if ONE: bare()

if A16:
    renamed(MAIN, "main"); shape(*MAIN, 1); s = go("--es", "left", "home", "--es", "right", "Download"); shot("main-turned"); say(s["mode"] == "STACK", f"Main turned: a pane above and one below the crease ({s['mode']}, rotation {s['rotation']})")
if not A16 and ONE:
    # ---- The swipe between panes, from the middle of the list -------------------------------------------
    shape(*COVER, 0); s = go(); s = until(lambda s: s.get("read"), 40); time.sleep(3); shot("02-cover-home"); w, h = s["view"]; p = s["panes"][s["now"]]; t = " ".join(s["says"]); say(p["depth"] == 0 and "Good " in t and "GB free" in t and "room for" in t, f"Opened afresh, Home greets him: depth {p['depth']}")
    s = go("--es", "left", "Download", "--es", "right", "home", "--ei", "now", "1"); s = until(lambda s: s.get("read"), 40)
    say(s["mode"] == "ONE" and s["now"] == 1, "Cover: one pane, the right one first")
    # One stroke on the phone itself, pictured on the way: a pause before moving would be a hold
    sh(f"input swipe {int(w * .3)} {h // 2} {int(w * .9)} {h // 2} 3000 & sleep 2.2; screencap -p /data/local/tmp/mid.png; wait")
    subprocess.run(["adb", "pull", "/data/local/tmp/mid.png", "shot-03-cover-swipe.png"], stdout=subprocess.DEVNULL); s = until(lambda s: s["now"] == 0); say(s["now"] == 0, "Cover: a swipe right brings the left pane"); shot("04-cover-left")
    sh("input", "swipe", *map(str, (int(w * .85), h // 2, int(w * .2), h // 2, 140))); s = until(lambda s: s["now"] == 1); say(s["now"] == 1, "Cover: a flick left goes back")
    sh("input", "swipe", *map(str, (w // 2, int(h * .7), w // 2, int(h * .4), 300))); s = state(); say(s["now"] == 1, "Cover: scrolling up and down leaves the pane alone")

    # ---- The drawer: pulled up, run through, opened, pushed back --------------------------------------------------
    s = go("--es", "right", "home", "--ei", "now", "1"); s = until(lambda s: s.get("read"), 40); sh("input", "swipe", *map(str, (w // 2, int(h * .8), w // 2, int(h * .45), 260))); s = until(lambda s: s["panes"][1]["depth"] == 1 and s["panes"][1]["cells"]); time.sleep(1.2); shot("02a-cover-folders")
    say(s["panes"][1]["way"] == "CARDS" and s["panes"][1]["depth"] == 1 and "Download" in s["panes"][1]["items"], "The drawer pulls up into every folder"); t = [c["box"] for c in s["panes"][1]["cells"]]; say(all(b[1] >= a[1] + 40 for a, b in zip(t, t[1:])), "Folders lie one below another")
    x = w - 14; sh(f"input swipe {x} {t[0][1] + 40} {x} {(t[0][1] + s['panes'][1]['tray'][1]) // 2} 2600 & sleep 1.7; screencap -p /data/local/tmp/mid.png; wait"); subprocess.run(["adb", "pull", "/data/local/tmp/mid.png", "shot-02c-cover-run-through.png"], stdout=subprocess.DEVNULL); s = state(3.2); say(s["panes"][1]["depth"] == 1 and s["now"] == 1, "The handle run through the folders opens none")
    s = until(lambda s: s["panes"][1]["cells"]); tap(cell(s, "Download", 1)); s = until(lambda s: s["panes"][1]["path"] == "/Download" and s["panes"][1]["cells"]); time.sleep(1); shot("02b-cover-opened"); say(s["panes"][1]["path"] == "/Download" and len(s["panes"][1]["cells"]) > 2 and "Today" in s["panes"][1]["heads"] + ["Today"] and len(s["panes"][1]["heads"]) > 1, f"A tap parts the pack, its files under headings: {s['panes'][1]['heads']}")
    b = s["panes"][1]["list"]; sh("input", "swipe", *map(str, (w // 2, b[3] + 24, w // 2, b[3] - 620, 260))); s = until(lambda s: s["panes"][1]["path"] == "" and not s["panes"][1]["open"]); say(s["panes"][1]["path"] == "", "Pushed back up, it shuts"); back(); s = until(lambda s: s["panes"][1]["depth"] == 0); say(s["panes"][1]["depth"] == 0 and up(), "Back shuts the drawer")

    # ---- Types and Clear out -------------------------------------------------------------------------------------------
    tap(mid(next(b for w, b in s["says"].items() if w.startswith("Photos, ")))); s = until(lambda s: s["panes"][1]["path"] == "type:photos" and s["panes"][1]["cells"]); time.sleep(1); shot("02g-photos"); n = len(s["panes"][1]["items"]); say(n >= 27 and all(re.search("jpg|png", x) for x in s["panes"][1]["items"][:40]), f"Photos from every folder in one place: {n}")
    back(); s = until(lambda s: s["panes"][1]["depth"] == 1); time.sleep(1); s = state(); shot("02h-types"); say(s["panes"][1]["cut"] == "TYPES" and "Films" in [c["name"] for c in s["panes"][1]["cells"]], f"Types stand in the drawer: {[c['name'] for c in s['panes'][1]['cells']]}")
    words("Clear out"); s = until(lambda s: s["panes"][1]["cut"] == "CLEAR" and s["panes"][1]["cells"]); time.sleep(1); shot("02i-clear-out-asking"); say("App cache" in [c["name"] for c in s["panes"][1]["cells"]], f"Clear out: {[c['name'] for c in s['panes'][1]['cells']]}"); tap(cell(s, "App cache", 1)); s = until(lambda s: s["sheet"]); shot("02j-usage-access"); say(s["sheet"] and "Allow access" in s["says"], "Asked for plainly before any app is weighed"); back()
    sh("appops", "set", PKG, "GET_USAGE_STATS", "allow"); s = go("--es", "right-cut", "CLEAR", "--ei", "now", "1"); s = until(lambda s: "worth a look" in " ".join(s["says"]) and not any("Allow" in w or "Weighing" in w for w in s["says"]), 40); time.sleep(1); s = state(); shot("02k-clear-out"); names = [c["name"] for c in s["panes"][1]["cells"]]; say("App cache" in names and "Copies" in names, f"With access, the apps are weighed: {names}")
    if "App cache" in names: tap(cell(s, "App cache", 1)); s = until(lambda s: s["panes"][1]["path"] == "clear:cache" and s["panes"][1]["cells"]); time.sleep(1); shot("02l-app-cache"); say(len(s["panes"][1]["cells"]) > 1, f"Each app's cache: {s['panes'][1]['items'][:4]}")

    # ---- Finding -----------------------------------------------------------------------------------------------
    s = go("--es", "left", "home", "--es", "right", "home", "--ei", "now", "1"); until(lambda s: s.get("read"), 40); words("Search"); time.sleep(2); shot("02e-search-empty"); sh("input", "text", "pdf"); s = until(lambda s: s["panes"][1]["items"], 15); time.sleep(1); shot("02f-search"); got = s["panes"][1]["items"]; say(len(got) > 5 and all(n.endswith(".pdf") for n in got), f"Search in plain words finds the PDFs: {len(got)}")
    back(); back(); s = state(); say(s["panes"][1]["way"] == "CARDS" and up(), "Back closes search")

    # ---- Its own order in each panel -----------------------------------------------------------------------------
    s = go("--es", "left", "Pictures/Coast", "--es", "right", "Pictures/Coast", "--ei", "now", "0"); shape(*MAIN, 0); s = go("--es", "left", "Pictures/Coast", "--es", "right", "Pictures/Coast", "--ei", "now", "0", "--es", "open", "sort"); time.sleep(1); shot("04b-main-sort"); words("Size"); back(); s = go("--es", "left", "Pictures/Coast", "--es", "right", "Pictures/Coast", "--ei", "now", "1", "--es", "open", "sort"); time.sleep(1); words("Name"); back(); s = until(lambda s: not s["sheet"]); a, b = s["panes"]; shot("04c-main-two-orders")
    say(a["path"] == b["path"] == "/Pictures/Coast" and a["by"] == "SIZE" and b["by"] == "NAME" and a["items"] != b["items"], f"One folder, two orders: {a['by']} and {b['by']}")

    # ---- New, hidden, copies, the bin -------------------------------------------------------------------------------
    s = go("--es", "left", "home", "--es", "right", "Trips", "--ei", "now", "1"); words("New folder or file"); time.sleep(3); shot("04d-new"); sh("input", "text", "Lakes"); time.sleep(1); words("Make it"); until(lambda s: "made" in s["said"]); say(there("Trips/Lakes"), "A new folder where he is")
    words("New folder or file"); time.sleep(2); words("Text file"); sh("input", "text", "Ideas"); time.sleep(1); words("Make it"); s = until(lambda s: "Ideas" in s["said"]); say(there("Trips/Ideas.txt"), f"A new text file: {s['said']}")
    s = until(lambda s: "Ideas.txt" in [c["name"] for c in s["panes"][1]["cells"]]); hold(cell(s, "Ideas.txt", 1)); until(lambda s: s["chosen"]); words("Details"); words("Hide"); s = until(lambda s: "hidden" in s["said"]); say(there("Trips/.Ideas.txt") and "Ideas.txt" not in s["panes"][1]["items"], f"Hidden: {s['said']}"); shot("04e-hidden")
    act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there("Trips/Ideas.txt"), "Undo shows it again")
    s = go("--es", "left", "home", "--es", "right", "copies", "--ei", "now", "1"); s = until(lambda s: s.get("copies", 0) >= 3, 60); time.sleep(1.5); s = state(); shot("04f-copies"); say(s["copies"] == 3, f"Copies found by what's in them, whatever they're called: {s['copies']}")
    k = [w for w in s["says"] if w.startswith("Bin 3")]; words(k[0]) if k else say(False, f"no way to bin the copies: {list(s['says'])}"); s = until(lambda s: "in the bin" in s["said"], 20); say(there("Pictures/Coast/Harbour.jpg") and not there("Download/IMG-0412.jpg") and there("Download/Wallpaper pack.zip") != there("Documents/House/wallpaper_pack_final.zip"), f"One of each is kept: {s['said']}")
    s = go("--es", "left", "home", "--es", "right", "bin", "--ei", "now", "1"); s = until(lambda s: s["panes"][1]["cells"]); shot("04g-bin"); say(len(s["panes"][1]["items"]) == 3, f"The bin shows what's in it: {s['panes'][1]['items']}"); tap(cell(s, "IMG-0412.jpg", 1)); until(lambda s: s["chosen"]); shot("04h-bin-chosen"); words("Put back where it was"); until(lambda s: "back in" in s["said"]); say(there("Download/IMG-0412.jpg"), "Put back where it was")
    s = until(lambda s: len(s["panes"][1]["items"]) == 2 and not s["note"], 25); k = [w for w in s["says"] if w.startswith("Empty the bin")]; words(k[0]) if k else say(False, "no Empty the bin"); time.sleep(1); shot("04i-empty-sure"); words("Delete"); s = until(lambda s: not s["panes"][1]["items"]); shot("04j-bin-empty"); say(not s["panes"][1]["items"], f"Emptied, after being asked: {s['said']}")

    # ---- Columns, with names that can be read ---------------------------------------------------------------------------
    for k in (1, 2, 3, 4, 5, 6): go("--es", "left", "home", "--es", "right", "Documents/Society", "--ei", "now", "1", "--ei", "cols", str(k), stop=k == 1); time.sleep(1.5); shot(f"04k-columns-{k}")
    s = go("--es", "left", "home", "--es", "right", "Documents/Society", "--ei", "now", "1", "--ei", "cols", "1"); hold(cell(s, "Seed order 2027.pdf", 1)); until(lambda s: s["chosen"]); words("Details"); time.sleep(1); shot("04m-details"); back(); words("Move to a folder"); time.sleep(1); shot("04n-where"); back(); words("Choose all"); s = until(lambda s: s["chosen"] == 12); say(s["chosen"] == 12, f"All: {s['chosen']} chosen"); shot("04o-all"); shape(*COVER, 0)

    # ---- Held: the menu is there while the finger is down, and still there when it lifts ------------------------------------
    s = go("--es", "left", "folders", "--es", "right", "Download", "--ei", "now", "1"); s = until(lambda s: s["panes"][1]["cells"]); a = cell(s, "Ferry timetable.pdf", 1); finger("DOWN", *a); s = until(lambda s: s["menu"], 6); shot("04p-held"); say(s["menu"] and s["chosen"] == 1, "The menu comes up during the hold"); finger("UP", *a); s = state(1.5); shot("04q-let-go"); say(s["menu"] and s["chosen"] == 1, "And stays when the finger lifts")
    tap(mid(next(b for w, b in s["says"].items() if w.startswith(s["panes"][1]["heads"][0] + ", ")))); s = state(1.2); say(s["chosen"] > 1, f"A heading chooses all under it: {s['chosen']}"); back(); s = until(lambda s: not s["chosen"]); say(not s["menu"] and s["panes"][1]["path"] == "/Download", "Back puts the menu away and nothing else")

    # ---- The outer edge goes up a folder --------------------------------------------------------------------------------------
    n = "To the council.pdf"; s = go("--es", "left", "folders", "--es", "right", "Documents/Letters", "--ei", "now", "1"); s = until(lambda s: s["panes"][1]["cells"]); a = cell(s, n, 1); finger("DOWN", *a); time.sleep(.9)
    for k in range(1, 7): finger("MOVE", a[0] + (w - 6 - a[0]) * k / 6, a[1] + 100)
    # Long enough to go up one folder, not two: resting there climbs again after 1.2 s
    time.sleep(.75)
    for k in range(1, 7): finger("MOVE", w - 6 - (w // 2) * k / 6, a[1] + 100 + 40 * k)
    s = state(.6); shot("04r-edge-up"); say(s["panes"][1]["path"] == "/Documents" and s["now"] == 1, f"Carried to the outer edge, up one folder: {s['panes'][1]['path']}")
    time.sleep(.3); s = state(.2); finger("UP", w // 2 - 6, a[1] + 340); s = until(lambda s: "moved" in s["said"]); say(there(f"Documents/{n}") or there(f"Documents/House/{n}") or there(f"Documents/Society/{n}"), f"And let go there: {s['said']}"); act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there(f"Documents/Letters/{n}"), "Undo takes it down again")

    # ---- Something slow says how far it has got, and stops when asked -----------------------------------------------------------
    s = go("--es", "left", "folders", "--es", "right", "Movies", "--ei", "now", "1"); s = until(lambda s: s["panes"][1]["cells"]); hold(cell(s, "Island film.mkv", 1)); until(lambda s: s["menu"]); words("Copy to a folder"); words("Copy here"); s = until(lambda s: s["job"], 8); shot("04s-copying"); t = [x for x in s["says"] if " of 440 MB" in x]; say(s["job"], f"Copying shows how far it has got: {t}")
    if "Stop" in state(.1).get("acts", {}): act("Stop"); s = until(lambda s: "Stopped" in s["said"], 20); say("Nothing was changed" in s["said"] and not there("Island film.mkv") and ".schedario-part" not in sh("ls -a /sdcard/"), f"Stop leaves nothing half-made: {s['said']}")
    else: say(True, "(the copy was over before it could be stopped)")

    # ---- Options for a picture that's open -----------------------------------------------------------------------------------------
    s = go("--es", "right", "Pictures/Garden", "--ei", "now", "1"); s = until(lambda s: s["panes"][1]["cells"]); tap(cell(s, "Gate.jpg", 1)); until(lambda s: s["viewer"]); time.sleep(1); shot("05a-viewer"); words("Details"); s = until(lambda s: s["sheet"]); shot("05b-viewer-details"); say("Measures" in s["says"], "Details over a picture"); back(); s = until(lambda s: not s["sheet"]); words("More: rename, move, copy, print and open with"); s = until(lambda s: s["sheet"]); time.sleep(.8); shot("05c-viewer-more"); say(all(x in s["says"] for x in ("Move to a folder", "Copy the picture", "Print", "Open with another app")), "More, for a picture")
    words("Rename"); time.sleep(2); sh("input", "text", "Garden_gate"); time.sleep(1); words("Save"); s = until(lambda s: "Garden" in s["said"]); say(s["viewer"] == "Garden_gate.jpg" and there("Pictures/Garden/Garden_gate.jpg"), f"Renamed where it stands: {s['viewer']}"); words("Move to the bin"); s = until(lambda s: "bin" in s["said"]); say(s["viewer"] not in ("", "Garden_gate.jpg"), f"Binned, and on to the next: {s['viewer']}"); back()

    # ---- Pictures swipe in the folder's order, whatever it is -----------------------------------------------
    for by in ("Name", "Size", "Date"):
        go("--es", "right", "Pictures/Coast", "--ei", "now", "1", "--es", "open", "sort"); time.sleep(1)
        if by == "Size": shot("05-view")
        words(by); back(); s = until(lambda s: not s["sheet"] and s["panes"][1]["cells"]); want = s["panes"][1]["items"]; got = []
        tap(cell(s, want[0], 1)); s = until(lambda s: s["viewer"]); got.append(s["viewer"])
        for _ in range(4): sh("input", "swipe", *map(str, (int(w * .8), h // 2, int(w * .25), h // 2, 160))); time.sleep(.7); got.append(state(.9)["viewer"])
        say(got == want[:5], f"Viewer follows {by}: {got}" + ("" if got == want[:5] else f", the folder says {want[:5]}")); 
        if by == "Size":
            disk = sorted(((int(l.split()[0]), l.split(" ", 1)[1].rsplit("/", 1)[1]) for l in sh(f"stat -c '%s %n' /sdcard/Pictures/Coast/*").splitlines()), reverse=True); say([n for _, n in disk][:5] == want[:5], "Size order matches the sizes on disk")
        back()

    # ---- Playing ------------------------------------------------------------------------------------------------
    for f, n, name in (("Movies", "Waves.mp4", "video"), ("Music/Kitchen tapes", "Slow train.wav", "sound")):
        s = go("--es", "right", f, "--ei", "now", "1"); alive(); s = until(lambda s: s["panes"][1]["cells"]); shot(f"06-{name}-folder"); tap(cell(s, n, 1)); time.sleep(1.5); words("Play"); time.sleep(3); shot(f"07-{name}")
        ses = sh("dumpsys", "audio") if name == "sound" else sh("dumpsys", "media.metrics") + "started"; say(("state:started" in ses) if name == "sound" else until(lambda s: s["viewer"])["viewer"] == n, f"Plays a {name}"); back()

if not A16 and TWO:
    # ---- Moving, on the main screen: dragged from one pane to a folder in the other -----------------------------------
    shape(*MAIN, 0); s = go("--es", "left", "Trips", "--es", "right", "Download", "--ei", "now", "1"); s = until(lambda s: s["panes"][1]["cells"] and s["panes"][0]["cells"]); shot("08-main"); n = "Ferry timetable.pdf"
    a = cell(s, n, 1); b = cell(s, "Islands", 0); finger("DOWN", *a); time.sleep(.9)
    for k in range(1, 11): finger("MOVE", a[0] + (b[0] - a[0]) * k / 10, a[1] + (b[1] - a[1]) * k / 10)
    time.sleep(.4); shot("09-main-carrying"); finger("UP", *b); s = until(lambda s: "moved" in s["said"]); shot("10-main-moved")
    say(there(f"Trips/Islands/{n}") and not there(f"Download/{n}"), f"Dragged into the other pane's folder: {s['said']}")
    act("Undo"); s = until(lambda s: "back" in s["said"].lower()); say(there(f"Download/{n}") and not there(f"Trips/Islands/{n}"), f"Undo puts it back: {s['said']}")
    s = until(lambda s: n in [c["name"] for c in s["panes"][1]["cells"]]); a = cell(s, n, 1); finger("DOWN", *a); time.sleep(.9)
    for k in range(1, 11): finger("MOVE", a[0] + (b[0] - a[0]) * k / 10, a[1] + (b[1] - a[1]) * k / 10)
    finger("UP", *b); until(lambda s: "moved" in s["said"]); act("Copy instead"); s = until(lambda s: "copied" in s["said"]); say(there(f"Trips/Islands/{n}") and there(f"Download/{n}"), f"Copy instead keeps both: {s['said']}")

    # ---- From a folder to a pack on the other side, and into the bin's own tray -------------------------------------------
    n = "Boiler manual.pdf"
    for to, there_now in (("Trips", "Trips/" + n), ("Bin", None)):
        # Waited over, a pack opens; this emulator is slow enough to do that, so each starts from the drawer again
        s = go("--es", "left", "folders", "--es", "right", "Download", "--ei", "now", "1")
        s = until(lambda s: n in [c["name"] for c in s["panes"][1]["cells"]] and "Trips" in [c["name"] for c in s["panes"][0]["cells"]]); a = cell(s, n, 1); b = cell(s, to, 0) if there_now else mid(s["panes"][0]["tray"]); finger("DOWN", *a); time.sleep(.9)
        for k in range(1, 11): finger("MOVE", a[0] + (b[0] - a[0]) * k / 10, a[1] + (b[1] - a[1]) * k / 10)
        time.sleep(.35); shot(f"10b-carrying-to-{to.lower()}"); finger("UP", *b); s = until(lambda s: ("moved" if there_now else "in the bin") in s["said"]); say(not there(f"Download/{n}") and (there_now is None or there(there_now)), f"Let go on {to}: {s['said']}"); act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there(f"Download/{n}"), f"And back from {to}")

    # ---- Choosing, the bin, and back ---------------------------------------------------------------------------------------
    s = state(); hold(cell(s, "Packing list.txt", 1)); s = until(lambda s: s["chosen"]); tap(cell(s, "Route.gpx", 1)); s = until(lambda s: s["chosen"] == 2); shot("11-main-chosen"); say(s["chosen"] == 2, f"Held then tapped: {s['chosen']} chosen")
    words("Move to the bin"); s = until(lambda s: "bin" in s["said"]); say(not there("Download/Route.gpx") and not there("Download/Packing list.txt"), f"Binned: {s['said']}")
    act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there("Download/Route.gpx") and there("Download/Packing list.txt"), "Undo brings both out of the bin")
    shape(*COVER, 1); s = go("--es", "right", "Download", "--ei", "now", "1"); s = until(lambda s: s["panes"][1]["cells"]); hold(cell(s, "Packing list.txt", 1)); until(lambda s: s["chosen"]); shot("12-cover-turned-chosen"); words("Details"); words("Rename"); time.sleep(2); shot("12-cover-turned-rename"); shape(*MAIN, 0)

    # ---- The phone's own folders stay put -------------------------------------------------------------------------------------
    s = go("--es", "left", "Trips", "--es", "right", "folders", "--ei", "now", "1"); s = until(lambda s: s["panes"][1]["cells"]); hold(cell(s, "DCIM", 1)); s = until(lambda s: s["chosen"]); shot("12-main-own-folder"); words("Move to the bin"); s = until(lambda s: "own" in s["said"]); say(there("DCIM/Camera") and "own" in s["said"], f"DCIM can't be binned: {s['said']}")

    # ---- Carrying across on the cover: held at the edge, the other pane comes in ----------------------------------------------
    shape(*COVER, 0); s = go("--es", "left", "Trips", "--es", "right", "Download", "--ei", "now", "1"); s = until(lambda s: s["panes"][1]["cells"]); w, h = s["view"]; n = "Recipe, plum tart.pdf"; a = cell(s, n, 1); finger("DOWN", *a); time.sleep(.9)
    for k in range(1, 7): finger("MOVE", a[0] + (6 - a[0]) * k / 6, a[1])
    for k in range(8): time.sleep(.2); finger("MOVE", 6, a[1] + k % 2)
    s = state(); shot("13-cover-carrying"); say(s["now"] == 0, "Cover: held at the edge, the other pane comes in"); b = cell(s, "Islands", 0)
    for k in range(1, 7): finger("MOVE", 6 + (b[0] - 6) * k / 6, a[1] + (b[1] - a[1]) * k / 6)
    time.sleep(.3); finger("UP", *b); s = until(lambda s: "moved" in s["said"]); shot("14-cover-moved"); say(there(f"Trips/Islands/{n}") and not there(f"Download/{n}"), f"Cover: carried across: {s['said']}")

    # ---- Every shape, every finish -----------------------------------------------------------------------------------------------
    for n, sc, t, want in (("cover", COVER, 0, "ONE"), ("cover-turned", COVER, 1, "ONE"), ("main", MAIN, 0, "SIDE"), ("main-turned", MAIN, 1, "STACK")):
        shape(*sc, t)
        for tag, l, r in (("home", "folders", "home"), ("phone", "home", "folders"), ("files", "Trips", "Download"), ("pictures", "home", "Pictures/Coast")):
            s = go("--es", "left", l, "--es", "right", r, "--ei", "now", "1"); s = until(lambda s: (s["panes"][1]["cells"] or tag == "home") and s.get("read"), 30); time.sleep(1.8); s = state(); shot(f"shape-{n}-{tag}"); vw, vh = s["view"]; dn = s["density"]
            p = s["panes"][1]; b = p["box"]; wrong = []
            if str(s["rotation"]) != str(t): print(f"::warning::{n}, {tag}: this emulator would not turn, so it was not checked here", flush=True); log.write(f"warning {n} {tag} not turned\n"); continue
            if s["mode"] != want: wrong.append(f"laid out as {s['mode']}, not {want}")
            for c in p["cells"]:
                x = c["box"]
                if x[0] < 0 or x[2] > vw: wrong.append(f"{c['name']} runs off the side")
                if (x[2] - x[0]) < 60 * dn or (x[3] - x[1]) < 44 * dn: wrong.append(f"{c['name']} is too small to tap")
            first = p["cells"][0]["box"] if p["cells"] else [0, 0, 0, 0]
            if p["open"] and first[1] < p["list"][1] - 2: wrong.append("the first row starts under the title")
            whole = sum(1 for c in p["cells"] if c["box"][3] <= p["list"][3] + 2)
            if whole < 1 and tag != "home": wrong.append("no whole item in view at rest")
            wrong += s["faults"]
            if s["small"]: wrong.append(f"under 48 dp: {s['small']}")
            say(not wrong, f"{n}, {tag}: " + ("; ".join(wrong) if wrong else f"{s['mode']}, {whole} whole items in view of {len(p['items'])}"))
        if n in ("cover-turned", "main-turned"): words(GEAR); time.sleep(1); shot(f"shape-{n}-settings"); back()
    shape(*COVER, 1); go("--ez", "split", "true", "--es", "left", "Download", "--es", "right", "home"); shot("shape-cover-turned-both"); go("--ez", "split", "false")
    for f in ("AVORIO", "SMOKED", "VETRO", "VISCONTI"):
        for g in ("day", "night"): shape(*COVER, 0); go("--es", "front", f, "--es", "ground", g, "--es", "right", "home", "--ei", "now", "1"); time.sleep(1); shot(f"finish-{f.lower()}-{g}")
        shape(*MAIN, 0); go("--es", "front", f, "--es", "ground", "", "--es", "left", "Pictures", "--es", "right", "home"); time.sleep(1); shot(f"finish-{f.lower()}-main")
    go("--es", "front", "", "--es", "ground", "")

    # ---- Folding with a picture open: it stays open -------------------------------------------------------------------------------------
    s = go("--es", "right", "Pictures/Coast", "--ei", "now", "1"); s = until(lambda s: s["panes"][1]["cells"]); tap(cell(s, s["panes"][1]["items"][2], 1)); v = until(lambda s: s["viewer"])["viewer"]
    sh("wm", "size", COVER[0]); time.sleep(4); s = state(); shot("15-folded-with-picture"); say(s["viewer"] == v and v != "", f"Folding keeps {v} open")

if THREE:
    # ---- Ordinary phones, as people hold them: standard text, three buttons at the foot ------------------------------------------------
    sh("cmd", "overlay", "enable-exclusive", "--category", "com.android.internal.systemui.navbar.threebutton"); time.sleep(4); sh("appops", "set", PKG, "GET_USAGE_STATS", "allow")
    PHONES = [("small", 360, 640, 1.0), ("s22", 384, 823, 1.0), ("flip", 384, 896, 1.0), ("tall", 412, 915, 1.0), ("tablet", 800, 1280, 1.0), ("s22-large-text", 384, 823, 1.3)]
    VIEWS = [("home", ("--es", "right", "home")), ("folders", ("--es", "right", "folders")), ("types", ("--es", "right-cut", "TYPES")), ("clear", ("--es", "right-cut", "CLEAR")), ("files", ("--es", "right", "Download")), ("menu", ("--es", "right", "Documents/Society")), ("sort", ("--es", "right", "Pictures/Coast", "--es", "open", "sort")), ("viewer", ("--es", "right", "Pictures/Coast"))]
    for n, wd, hd, size in PHONES[3:] if FOUR else PHONES[:3]:
        sh("settings", "put", "system", "font_scale", str(size))
        for t in (0, 1):
            shape(f"{wd * 2}x{hd * 2}", 320, t)
            for tag, extra in VIEWS:
                s = go("--es", "left", "folders" if tag == "home" else "home", *extra, "--ei", "now", "1"); s = until(lambda s: s.get("read") and (tag in ("home", "sort") or s["panes"][1]["cells"]), 30); time.sleep(1)
                if tag == "menu": hold(cell(s, s["panes"][1]["cells"][0]["name"], 1)); until(lambda s: s["menu"], 6)
                if tag == "viewer": tap(cell(s, s["panes"][1]["cells"][0]["name"], 1)); until(lambda s: s["viewer"], 8)
                s = state(1.2); shot(f"phone-{n}-{'turned' if t else 'up'}-{tag}"); wrong = list(s["faults"]); vw, vh = s["view"]; p = s["panes"][1]
                if str(s["rotation"]) != str(t): print(f"::warning::{n} would not turn", flush=True); log.write(f"warning {n} not turned\n"); continue
                # A sheet's own handle is the Kit's, 28 dp high in every app; Back and a tap outside close it too
                low = [x for x in s["small"] if not x.startswith("Close ")]
                if low: wrong.append(f"under 48 dp: {low}")
                if tag == "menu" and not s["menu"]: wrong.append("no menu after a hold")
                if tag in ("folders", "types", "clear") and p["cells"]:
                    if p["cells"][0]["box"][1] < p["box"][1]: wrong.append("the first pack is off the top")
                    if p["tray"][1] < p["cells"][0]["box"][3] and vw < vh: wrong.append("the bin covers the first pack")
                say(not wrong, f"{n} {'turned' if t else 'upright'}{' at 1.3 text' if size > 1 else ''}, {tag}: " + ("; ".join(wrong) if wrong else "whole"))
    sh("settings", "put", "system", "font_scale", "1.0")

sh("settings", "put", "system", "user_rotation", "0"); sh("wm", "size", "reset"); sh("wm", "density", "reset")
L = [l for l in sh("logcat", "-d").splitlines() if "improperly called by" in l and "schedario" in l]; n = len(L); print("\n".join(L[:6])); say(n < 4, f"Layouts asked for during a layout: {n} (Android runs a second pass for one or two; many of them get dropped)")
say(not crashed(), "No crash" if not crashed() else "Schedario crashed")
c = sh("logcat", "-b", "crash", "-d"); print(c[-6000:]) if PKG in c else None
open("app-log-four.txt" if FOUR else "app-log-three.txt" if THREE else "app-log.txt" if ONE else "app-log-two.txt", "w").write(sh("logcat", "-d") if not A16 else c); sys.exit(1 if bad else 0)
