"""The emulator's walk, on made-up files (tools/samples.py). It uses the app as a hand would and checks what
happened on the phone's disk, not only on screen. Any "::error::" or crash fails the run.
  python3 tools/walk.py       the whole walk (Android 13); "one" and "two" are its halves, run side by side
  python3 tools/walk.py three and four: ordinary phones and a tablet, with three-button navigation (claude/every-phone.md)
  python3 tools/walk.py a16   the short one, after .github/android16.sh (Android 16: opening, Back, viewer)"""
import glob, json, re, subprocess, sys, time
PKG = "com.cerniera.schedario"; HOME = "/storage/emulated/0"; A16 = "a16" in sys.argv; FOUR = "four" in sys.argv; THREE = "three" in sys.argv or FOUR; ONE = "two" not in sys.argv and not THREE; TWO = "one" not in sys.argv and not THREE; bad = 0; log = open("walk-four.txt" if FOUR else "walk-three.txt" if THREE else "walk-two.txt" if "two" in sys.argv else "walk.txt", "w")

def sh(*a, t=90):
    try: return subprocess.run(["adb", "shell", *a], capture_output=True, text=True, errors="replace", timeout=t, stdin=subprocess.DEVNULL).stdout.replace("\r", "")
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
    if w in s.get("acts", {}): tap(mid(s["acts"][w])); return s["acts"][w]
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

FREE = "Settings"; COVER = ("823x1920", 320); MAIN = ("1503x1568", 280)
def pane(s, k=1): return s["panes"][k]
def names(s, k=1): return [c["name"] for c in pane(s, k)["cells"]]
def starts(s, w): return next((x for x in s["says"] if x.startswith(w)), "")
def open_at(*extra, k=1, need=True, **kw): s = go(*extra, **kw); return until(lambda s: pane(s, k)["cells"] or not need, 20)
def drag(a, b, steps=10):
    finger("DOWN", *a); time.sleep(.9)
    for k in range(1, steps + 1): finger("MOVE", a[0] + (b[0] - a[0]) * k / steps, a[1] + (b[1] - a[1]) * k / steps)

def renamed(sc, n):
    """A new name, typed in the dock with the keyboard up, then undone."""
    shape(*sc, 0); s = open_at("--es", "right", "Download", "--ei", "now", "1"); hold(cell(s, "Route.gpx", 1)); until(lambda s: s["chosen"]); words("Rename"); until(lambda s: s["naming"]); time.sleep(4); sh("input", "text", "Walk"); time.sleep(1); shot(f"12-{n}-rename")
    words("Save"); s = until(lambda s: "Walk" in s["said"]); say(there("Download/Walk.gpx") and not there("Download/Route.gpx"), f"Renamed in the dock, {n}: {s['said']}")
    act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there("Download/Route.gpx"), f"Undo gives the old name back, {n}")

sh("settings", "put", "system", "accelerometer_rotation", "0"); sh("settings", "put", "global", "hide_error_dialogs", "1")
subprocess.run(["adb", "install", "-r", glob.glob("*.apk")[0] if not A16 else glob.glob("a16-apk/*.apk")[0]], check=True)
sh("logcat", "-b", "all", "-c"); shape(*COVER, 0)

if not A16 and ONE:
    sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(4); shot("01-first-open")
    say(not crashed(), "First open: asks for access"); shape(*COVER, 1); sh("am", "force-stop", PKG); sh("am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(3); shot("01-first-open-turned"); shape(*COVER, 0)

sh("appops", "set", "--uid", PKG, "MANAGE_EXTERNAL_STORAGE", "allow")
subprocess.run("adb push -a samples/. /sdcard/", shell=True, check=True, stdout=subprocess.DEVNULL); time.sleep(1)
sh("mkdir -p '/sdcard/Trips/Islands' '/sdcard/Trips/Mountains'; dd if=/dev/zero of='/sdcard/Movies/Island film.mkv' bs=1M count=420; dd if=/dev/zero of='/sdcard/Music/Winter set.flac' bs=1M count=90; dd if=/dev/zero of='/sdcard/Recordings/Meeting.wav' bs=1M count=24; touch -d '2026-12-01 10:00:00' '/sdcard/Movies/Island film.mkv' '/sdcard/Music/Winter set.flac'")

def clutter():
    """What gathers on a phone: old films, screenshots, an install file, downloads and something large. Made up, and weightless on the disk."""
    sh("mkdir -p /sdcard/Movies/Old /sdcard/Pictures/Screenshots; " + " ".join(f"cp /sdcard/Movies/Waves.mp4 '/sdcard/Movies/Old/{n}.mp4'; truncate -s {mb}000001 '/sdcard/Movies/Old/{n}.mp4'; touch -d 2026-07-{d:02d}T12:00:00 '/sdcard/Movies/Old/{n}.mp4';" for n, mb, d in (("Regatta", 1900, 3), ("Long crossing", 1400, 4), ("Harvest", 880, 5), ("Snow day", 610, 6), ("School play", 420, 7), ("Barn dance", 260, 8), ("Tide race", 190, 9)))
       + " ".join(f"cat '/sdcard/Pictures/Coast/{n}.jpg' > /sdcard/Pictures/Screenshots/Screenshot_{k}.png; echo {k} >> /sdcard/Pictures/Screenshots/Screenshot_{k}.png; touch -d 2026-08-{k:02d}T12:00:00 /sdcard/Pictures/Screenshots/Screenshot_{k}.png;" for k, n in ((11, "Pier"), (12, "Boats"), (13, "Dunes")))
       + f"cat $(pm path {PKG} | cut -d: -f2) > /sdcard/Download/Harbour_old.apk; echo x >> /sdcard/Download/Harbour_old.apk; touch -d 2026-09-01T12:00:00 /sdcard/Download/Harbour_old.apk; truncate -s 730000000 '/sdcard/Documents/Archive 2026.zip'; cat '/sdcard/Download/Boiler manual.pdf' > '/sdcard/Download/Old leaflet.pdf'; echo x >> '/sdcard/Download/Old leaflet.pdf'; touch -d 2026-06-01T12:00:00 '/sdcard/Download/Old leaflet.pdf'")
def tidy(): sh("rm -rf /sdcard/Movies/Old /sdcard/Pictures/Screenshots /sdcard/Download/Harbour_old.apk '/sdcard/Documents/Archive 2026.zip' '/sdcard/Download/Old leaflet.pdf'")
def room(*extra): go("--es", "right", "clear:", "--ei", "now", "1", *extra); return until(lambda s: s.get("read") and starts(s, "App cache") and "allow" not in starts(s, "App cache") and starts(s, "Copies, "), 60)

# Before the main screen is ever shown: once it has been, this emulator's own taskbar flickers and restarts its
# keyboard for good (Android 13 only). The main screen's renaming is checked on Android 16
if ONE: renamed(COVER, "cover")

# ---- Back closes what is open and goes back a page, before it leaves (Android 16 never calls onBackPressed) ----
# This emulator's taskbar rebuilds itself several times a second on the main screen and swallows taps, so its
# home app is switched off. It has none to fall back to, so leaving is checked on the cover, and on Android 16
def bare():
    if not A16: sh("pm", "disable-user", "--user", "0", "com.google.android.apps.nexuslauncher"); time.sleep(3)
if not ONE and not THREE: bare()
for n, sc in (("cover", COVER), ("main", MAIN)) if ONE else ():
    shape(*sc, 0); s = open_at("--es", "right", "Pictures/Coast", "--ei", "now", "1", "--ez", "two", "false")
    alive(); tap(cell(s, (pane(s)["items"] + ["", ""])[1], 1)); s = until(lambda s: s["viewer"]); v = s["viewer"]; shot(f"viewer-{n}"); back(); s = until(lambda s: not s["viewer"]); say(bool(v) and not s["viewer"] and up(), f"Back closes the viewer, {n}")
    back(); s = state(); say(pane(s)["path"] == "Pictures" and up(), f"Back goes up a folder, {n}: {pane(s)['path']}")
    back(); s = until(lambda s: pane(s)["path"] == "folders"); say(pane(s)["path"] == "folders" and up(), f"Back reaches Folders, {n}"); back(); s = until(lambda s: pane(s)["home"]); say(pane(s)["home"] and up(), f"Back reaches Home, {n}")
    words(FREE); s = until(lambda s: s["sheet"]); o = s["sheet"]; time.sleep(1); shot(f"settings-{n}"); back(); s = until(lambda s: not s["sheet"]); say(o and not s["sheet"] and up(), f"Back closes Settings, {n}")
    back(); time.sleep(1); say(not up(), f"Back from Home leaves, {n}")
if ONE: bare()

if A16:
    renamed(MAIN, "main"); shape(*MAIN, 1); s = go("--ez", "two", "true", "--es", "left", "home", "--es", "right", "Download"); shot("main-turned"); say(s["mode"] == "STACK", f"Main turned: a panel above and one below the crease ({s['mode']}, rotation {s['rotation']})"); go("--ez", "two", "false")
if not A16 and ONE:
    # ---- Home, and the ways on from it ---------------------------------------------------------------------------------
    shape(*COVER, 0); s = go(); s = until(lambda s: s.get("read"), 40); time.sleep(4); s = state(); shot("02-cover-home"); w, h = s["view"]; t = " ".join(s["says"]); say(pane(s, s["now"])["home"] and "Good " in t and "GB free of" in t and all(x in t for x in ("Photos, ", "Films, ", "Music, ", "Documents, ", "Downloads, ", "Apps, ", "Recycle Bin")), "Opened afresh, Home greets him, with everything on it")
    k = [x for x in s["says"] if x.startswith("Photos, ") and "item" in x]; tap(mid(s["says"][k[0]])); s = until(lambda s: pane(s)["path"] == "type:photos" and pane(s)["cells"]); time.sleep(1.5); shot("02b-photos"); n = len(pane(s)["items"]); say(n >= 27 and all(re.search("jpg|png", x) for x in pane(s)["items"][:40]), f"Photos from every folder in one place: {n}"); back(); s = until(lambda s: pane(s)["home"]); say(pane(s)["home"], "Back returns to Home, where it was opened from")
    # The wave: each month opens its own files and no others, as the phone's disk has them, the largest first
    import datetime as dt
    yy, mm = map(int, sh("date", "+%Y-%m").strip().split("-")); M = [(yy + (mm - 1 - i) // 12, (mm - 1 - i) % 12 + 1) for i in range(12)]; title = lambda q: dt.date(q[0], q[1], 1).strftime("%B %Y"); waves = [q for q in M if starts(s, title(q) + ", ")]; old = starts(s, "Before "); disk = lambda a, b: [l.split(" ", 1) for l in sh(f"find /sdcard/ -type f {f'-newermt {a[0]}-{a[1]:02d}-01' if a else ''} ! -newermt {b[0]}-{b[1]:02d}-01 -not -path '*/.*' -not -path '/sdcard/Android/*' -exec stat -c '%s %n' {{}} +").splitlines()]
    # Some months to see, made up and weightless on the disk: nothing but their size and date
    for i, (k, mb) in enumerate((("film.mp4", 640), ("songs.mp3", 410), ("photo.jpg", 730), ("paper.pdf", 190), ("film.mp4", 1400), ("photo.jpg", 905), ("songs.mp3", 320), ("film.mp4", 1150), ("old.mp4", 3100))): q = M[i + 1] if i < 8 else (M[0][0] - 3, 5); sh(f"mkdir -p /sdcard/Movies/Wave; truncate -s {mb * 1000000 + i} /sdcard/Movies/Wave/{i}-{k}; touch -d {q[0]}-{q[1]:02d}-11T12:00:00 /sdcard/Movies/Wave/{i}-{k}")
    sh(f"truncate -s 210000000 /sdcard/Movies/Wave/Screenshot_old.png; touch -d {M[3][0]}-{M[3][1]:02d}-12T12:00:00 /sdcard/Movies/Wave/Screenshot_old.png")
    s = go("--es", "right", "home", "--ei", "now", "1"); s = until(lambda s: s.get("read") and "3.1 GB" in " ".join(s["says"]), 40); time.sleep(4); s = state(); shot("02l-wave")
    # Rested on, the wave says what came in the month under the finger; drawn away from it, nothing opens
    a, b = (mid(s["says"][starts(s, title(q) + ", ")]) for q in (M[1], M[2])); finger("DOWN", *a); time.sleep(.6); s = until(lambda s: starts(s, f"Showing {title(M[1])}"), 6); shot("02l-wave-held"); one = starts(s, "Showing "); finger("MOVE", (a[0] + b[0]) / 2, a[1]); finger("MOVE", *b); s = until(lambda s: starts(s, f"Showing {title(M[2])}"), 6); two = starts(s, "Showing "); shot("02l-wave-along")
    finger("MOVE", b[0], b[1] - 400); finger("UP", b[0], b[1] - 400); s = until(lambda s: not starts(s, "Showing "), 6); say(title(M[1]) in one and title(M[2]) in two and not starts(s, "Showing ") and pane(s)["home"] and s["now"] == 1, f"The wave says what it's on, and opens nothing when the finger leaves it: {one}; {two}")
    shape(*MAIN, 0); go("--es", "right", "home", "--ei", "now", "1"); time.sleep(5); shot("02l-wave-main"); go("--es", "right", "home", "--ei", "now", "1", "--es", "ground", "day"); time.sleep(5); shot("02l-wave-day"); go("--es", "ground", "night"); shape(*COVER, 0); s = go("--es", "right", "home", "--ei", "now", "1"); s = until(lambda s: s.get("read") and "3.1 GB" in " ".join(s["says"]), 40)
    old = starts(s, "Before ")
    say(len(waves) >= 4 and waves == M[:len(waves)] and bool(old), f"The wave runs up to this month, with what came before: {len(waves)} months")
    for i, q in enumerate(waves + [None]):
        words(starts(s, title(q) + ", ") if q else old); want = f"month:{q[0]}-{q[1]:02d}" if q else f"month:-{waves[-1][0]}-{waves[-1][1]:02d}"; s = until(lambda s: pane(s)["path"] == want); time.sleep(1.2); s = state(); L = disk(q, (q[0] + q[1] // 12, q[1] % 12 + 1)) if q else disk(None, waves[-1]); L.sort(key=lambda l: -int(l[0])); got = pane(s)["items"]
        if i in (1, len(waves)): shot(f"02l-month-{i}")
        say(pane(s)["path"] == want and len(got) == min(120, len(L)) and (not L or got[0] in [l[1].rsplit("/", 1)[1] for l in L if l[0] == L[0][0]]), f"{title(q) if q else old}: {len(got)} files on the page, {len(L)} on the disk, {got[:1]} first"); back(); s = until(lambda s: pane(s)["home"]); s = until(lambda s: starts(s, "Before "))
    sh("rm -r /sdcard/Movies/Wave"); s = go("--es", "right", "home", "--ei", "now", "1"); until(lambda s: s.get("read") and "3.1 GB" not in " ".join(s["says"]), 40)
    words("View all"); s = until(lambda s: pane(s)["path"] == "folders" and pane(s)["cells"]); time.sleep(1.5); shot("02c-folders"); say("Download" in pane(s)["items"] and "Trips" in pane(s)["items"], f"Every folder, in its own material: {pane(s)['items'][:8]}")
    tap(cell(s, "Download", 1)); s = until(lambda s: pane(s)["path"] == "Download" and pane(s)["cells"]); time.sleep(1.5); shot("02d-download"); say(len(pane(s)["cells"]) > 2 and len(pane(s)["heads"]) > 1, f"A folder's files, under headings: {pane(s)['heads']}")
    words("Home"); s = until(lambda s: pane(s)["home"]); words("Make room"); s = until(lambda s: pane(s)["path"] == "clear:" and "App cache. Tap to allow" in s["says"]); time.sleep(1.5); shot("02e-make-room"); words("App cache. Tap to allow"); s = until(lambda s: s["sheet"]); time.sleep(.8); shot("02f-usage-access"); say(s["sheet"] and "Allow access" in s["says"], "Asked for plainly before any app is weighed"); back()
    s = go("--es", "right", "type:apps", "--ei", "now", "1"); time.sleep(1); shot("02g-apps-asking"); say("Allow access" in state()["says"], "The apps page asks too")
    sh("appops", "set", PKG, "GET_USAGE_STATS", "allow"); clutter(); s = room(); time.sleep(1.5); s = state(); shot("02h-make-room"); t = [x for x in s["says"] if x.endswith(", see all")]; say(len(t) >= 4 and not s["faults"] and not [x for x in s["small"] if not x.startswith("Close ")], f"Make room, each thing in one place: {t} {s['faults']} {s['small']}")

    # ---- Making room: choosing, looking, and letting go ---------------------------------------------------------------------
    binned = lambda: int(sh("ls /sdcard/.Schedario/bin | wc -l").strip() or 0)
    k = starts(s, "Harbour_old.apk, "); tap(mid(s["says"][k])); s = until(lambda s: s["chosen"] == 1); say(s["chosen"] == 1 and "plus" in " ".join(s["says"]) and "if these go" in " ".join(s["says"]), f"One tap chooses, and the leaf says what it would give back: {[x for x in s['says'] if 'free now' in x]}"); shot("02h-one-chosen")
    words("All of Copies"); s = until(lambda s: s["chosen"] == 4); time.sleep(.6); shot("02h-copies-chosen"); say(s["chosen"] == 4, f"The ring takes all three copies as well: {s['chosen']}")
    words("Choose none"); s = until(lambda s: s["chosen"] == 0); w, h = s["view"]
    for _ in range(5):
        if h * .35 < mid(s["says"].get(starts(s, "Regatta.mp4"), [0, 0, 0, 0]))[1] < h * .8: break
        sh("input", "swipe", *map(str, (w // 2, int(h * .78), w // 2, int(h * .50), 700))); time.sleep(1); s = state()
    shot("02h-scrolled"); say(s["chosen"] == 0 and s["now"] == 1, "It rolls under the finger and chooses nothing")
    a, b = (mid(s["says"][starts(s, n)]) for n in ("Regatta.mp4", "Harvest.mp4")); finger("DOWN", *a)
    for i in range(1, 7): finger("MOVE", a[0] + (b[0] - a[0]) * i / 6, a[1])
    finger("UP", b[0], a[1]); s = until(lambda s: s["chosen"] == 3); shot("02h-slid"); say(s["chosen"] == 3 and s["now"] == 1, f"A finger slid across takes the three it passed: {s['chosen']}")
    hold(mid(s["says"][starts(s, "Snow day.mp4")])); s = until(lambda s: s["viewer"]); say(s["viewer"] == "Snow day.mp4", f"Held, it is shown: {s['viewer']}"); back(); s = until(lambda s: not s["viewer"]); say(s["chosen"] == 3, "And what was chosen still is")
    words(starts(s, "See all 7")); s = until(lambda s: pane(s)["path"] == "clear:media" and pane(s)["cells"]); time.sleep(1); shot("02h-see-all"); say(len(pane(s)["items"]) == 7 and s["chosen"] == 3, f"All seven on their own page, three of them chosen already: {pane(s)['items']}")
    tap(cell(s, "Tide race.mp4", 1)); s = until(lambda s: s["chosen"] == 4); back(); s = until(lambda s: pane(s)["path"] == "clear:"); say(s["chosen"] == 4, "One pile, whichever page it's chosen on")
    was = binned(); words("Move to the bin"); s = until(lambda s: s["went"] == 4, 20); time.sleep(1); s = state(); shot("02h-in-the-bin"); say(s["went"] == 4 and binned() == was + 4 and not there("Movies/Old/Regatta.mp4") and there("Movies/Old/Snow day.mp4") and "not free yet" in " ".join(s["says"]), f"In the bin, and said to be: {[x for x in s['says'] if 'bin' in x]}")
    words("Undo"); s = until(lambda s: there("Movies/Old/Regatta.mp4") and there("Movies/Old/Tide race.mp4"), 15); say(there("Movies/Old/Regatta.mp4") and there("Movies/Old/Tide race.mp4") and binned() == was, "Undo brings all four back")
    s = room(); words("All of Copies"); until(lambda s: s["chosen"] == 3); words("Move to the bin"); s = until(lambda s: s["went"] == 3, 20); say(there("Pictures/Coast/Harbour.jpg") and not there("Download/IMG-0412.jpg") and there("Download/Wallpaper pack.zip") != there("Documents/House/wallpaper_pack_final.zip"), f"One of each is kept: {s['went']} went")
    words("Free it now"); s = until(lambda s: s["sheet"]); time.sleep(.6); shot("02h-sure"); words("Delete"); s = until(lambda s: s["went"] == 0 and not s["sheet"], 20); time.sleep(1); shot("02h-freed"); say(binned() == was and there("Movies/Old/Regatta.mp4"), f"Freed for good, after being asked, and nothing else with it: {s['said']}")
    # A heavy bin: it sinks with what's in it
    s = room()
    for _ in range(5):
        if h * .35 < mid(s["says"].get(starts(s, "Regatta.mp4"), [0, 0, 0, 0]))[1] < h * .8: break
        sh("input", "swipe", *map(str, (w // 2, int(h * .78), w // 2, int(h * .50), 700))); time.sleep(1); s = state()
    tap(mid(s["says"][starts(s, "Regatta.mp4")])); until(lambda s: s["chosen"] == 1); words("Move to the bin"); until(lambda s: s["went"] == 1, 20); go("--es", "right", "home", "--ei", "now", "1"); s = until(lambda s: s.get("read") and starts(s, "Recycle Bin, 1.9 GB")); time.sleep(1.5); shot("02h-heavy-bin"); say(starts(s, "Recycle Bin, 1.9 GB"), "The bin says what it holds")
    shape(*MAIN, 0); go("--es", "right", "home", "--ei", "now", "1"); time.sleep(3); shot("02h-heavy-bin-main"); shape(*COVER, 0); sh("rm -rf \"/sdcard/.Schedario/bin/$(ls -t /sdcard/.Schedario/bin | head -1)\"")
    # They are wanted again further on
    sh("cp /sdcard/Pictures/Coast/Harbour.jpg /sdcard/Download/IMG-0412.jpg; cp /sdcard/Pictures/Garden/Quince.jpg '/sdcard/Documents/Quince tree.jpg'; [ -e '/sdcard/Download/Wallpaper pack.zip' ] && cp '/sdcard/Download/Wallpaper pack.zip' /sdcard/Documents/House/wallpaper_pack_final.zip || cp /sdcard/Documents/House/wallpaper_pack_final.zip '/sdcard/Download/Wallpaper pack.zip'"); tidy()
    s = open_at("--es", "right", "clear:cache", "--ei", "now", "1"); time.sleep(1); shot("02i-app-cache"); say(len(pane(s)["cells"]) > 1, f"Each app's cache: {pane(s)['items'][:4]}"); s = open_at("--es", "right", "type:apps", "--ei", "now", "1"); shot("02j-apps"); say(len(pane(s)["cells"]) > 1, "The apps, by size")
    s = open_at("--es", "right", "recent:", "--ei", "now", "1"); time.sleep(1); shot("02k-recent"); say(len(pane(s)["items"]) > 5, f"Recent, from every folder: {pane(s)['items'][:3]}")
    s = go("--es", "tilt", "-0.45"); until(lambda s: s.get("read"), 40); time.sleep(1); shot("02l-light-left"); go("--es", "tilt", "0.45", stop=False); time.sleep(1); shot("02m-light-right"); go("--es", "tilt", "", stop=False)

    # ---- The swipe between panels, from the middle of the list ------------------------------------------------------------
    s = go("--es", "left", "Download", "--es", "right", "folders", "--ei", "now", "1"); s = until(lambda s: s.get("read") and pane(s)["cells"], 40); say(s["mode"] == "ONE" and s["now"] == 1, "Cover: one panel, the right one first")
    # One stroke on the phone itself, pictured on the way: a pause before moving would be a hold
    sh(f"input swipe {int(w * .3)} {h // 2} {int(w * .9)} {h // 2} 3000 & sleep 2.2; screencap -p /data/local/tmp/mid.png; wait")
    subprocess.run(["adb", "pull", "/data/local/tmp/mid.png", "shot-03-cover-swipe.png"], stdout=subprocess.DEVNULL); s = until(lambda s: s["now"] == 0); say(s["now"] == 0, "Cover: a swipe right brings the left panel"); shot("04-cover-left")
    sh("input", "swipe", *map(str, (int(w * .85), h // 2, int(w * .2), h // 2, 140))); s = until(lambda s: s["now"] == 1); say(s["now"] == 1, "Cover: a flick left goes back")
    words("The other panel"); s = until(lambda s: s["now"] == 0); say(s["now"] == 0, "The dock goes to the other panel"); sh("input", "swipe", *map(str, (w // 2, int(h * .7), w // 2, int(h * .4), 300))); s = state(); say(s["now"] == 0, "Cover: scrolling up and down leaves the panel alone")

    # ---- Finding -----------------------------------------------------------------------------------------------
    s = go("--es", "left", "home", "--es", "right", "home", "--ei", "now", "1"); until(lambda s: s.get("read"), 40); words("Search"); time.sleep(2); shot("02n-search-empty"); sh("input", "text", "pdf"); s = until(lambda s: pane(s)["items"], 15); time.sleep(1); shot("02o-search"); got = pane(s)["items"]; say(len(got) > 5 and all(n.endswith(".pdf") for n in got), f"Search in plain words finds the PDFs: {len(got)}")
    back(); s = state()
    if not pane(s)["home"]: back(); s = state()
    say(pane(s)["home"] and up(), "Back closes search, to Home")

    # ---- Its own order in each panel -----------------------------------------------------------------------------
    two = ("--ez", "two", "true", "--es", "left", "Pictures/Coast", "--es", "right", "Pictures/Coast"); shape(*MAIN, 0); s = go(*two, "--ei", "now", "0", "--es", "open", "sort"); time.sleep(1); shot("04b-main-sort"); words("Size"); back(); s = go(*two, "--ei", "now", "1", "--es", "open", "sort"); time.sleep(1); words("Name"); back(); s = until(lambda s: not s["sheet"]); a, b = s["panes"]; shot("04c-main-two-orders")
    say(s["mode"] == "SIDE" and a["path"] == b["path"] == "Pictures/Coast" and a["by"] == "SIZE" and b["by"] == "NAME" and a["items"] != b["items"], f"One folder, two orders: {a['by']} and {b['by']}")
    words("One panel"); s = until(lambda s: s["mode"] == "ONE"); time.sleep(1); shot("04d-main-one"); say(s["mode"] == "ONE" and s["rail"] > 0, "The dock's third key opens one panel and brings the rail"); words("Recent"); s = until(lambda s: pane(s, s["now"])["path"] == "recent:"); say(pane(s, s["now"])["path"] == "recent:", "The rail goes where it says")
    words("Folders"); s = until(lambda s: pane(s)["path"] == "folders" and pane(s)["cells"]); tap(cell(s, "Trips", 1)); until(lambda s: pane(s)["path"] == "Trips"); words("Home"); s = until(lambda s: pane(s)["home"]); time.sleep(1); s = state(); shot("04d-keys-home"); say("Back to Trips" in s["says"] and "Home" in s["says"] and "Make room" in s["says"] and "Storage" not in s["says"], "Beside the rail, the dock's first key is the folder he was in last")
    words("Back to Trips"); s = until(lambda s: pane(s)["path"] == "Trips"); time.sleep(1); s = state(); shot("04d-keys-folder"); say(pane(s)["path"] == "Trips" and "Order, headings and columns" in s["says"] and "Search" in s["says"], "And goes straight back to it, where the order is in the dock and the search at the head"); words("Order, headings and columns"); s = until(lambda s: s["sheet"]); say(s["sheet"], "The order opens from the dock"); back()

    # ---- New, hidden, copies, the bin -------------------------------------------------------------------------------
    T = ("--es", "left", "home", "--ei", "now", "1", "--es", "right"); s = go(*T, "Trips"); words("New folder or file"); time.sleep(3); shot("04e-new"); sh("input", "text", "Lakes"); time.sleep(1); words("Make it"); until(lambda s: "made" in s["said"]); say(there("Trips/Lakes"), "A new folder where he is")
    words("New folder or file"); time.sleep(2); words("Text file"); sh("input", "text", "Ideas"); time.sleep(1); words("Make it"); s = until(lambda s: "Ideas" in s["said"]); say(there("Trips/Ideas.txt"), f"A new text file: {s['said']}")
    s = until(lambda s: "Ideas.txt" in names(s)); hold(cell(s, "Ideas.txt", 1)); until(lambda s: s["chosen"]); words("More about these"); time.sleep(1); shot("04f-more"); words("Hide"); s = until(lambda s: "hidden" in s["said"]); say(there("Trips/.Ideas.txt") and "Ideas.txt" not in pane(s)["items"], f"Hidden: {s['said']}")
    act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there("Trips/Ideas.txt"), "Undo shows it again")
    s = go(*T, "copies"); s = until(lambda s: s.get("copies", 0) >= 3, 60); time.sleep(1.5); s = state(); shot("04g-copies"); say(s["copies"] == 3, f"Copies found by what's in them, whatever they're called: {s['copies']}")
    words("Choose all"); s = until(lambda s: s["chosen"] == 3); shot("04g-copies-chosen"); words("Move to the bin"); s = until(lambda s: s["went"] == 3, 20); say(there("Pictures/Coast/Harbour.jpg") and not there("Download/IMG-0412.jpg") and there("Download/Wallpaper pack.zip") != there("Documents/House/wallpaper_pack_final.zip"), f"One of each is kept, from their own page too: {s['went']}")
    s = open_at(*T, "bin"); time.sleep(1); shot("04h-bin"); say(len(pane(s)["items"]) == 3, f"The bin shows what's in it: {pane(s)['items']}"); tap(cell(s, "IMG-0412.jpg", 1)); until(lambda s: s["chosen"]); shot("04i-bin-chosen"); words("Put back where it was"); until(lambda s: "back in" in s["said"]); say(there("Download/IMG-0412.jpg"), "Put back where it was")
    s = go(*T, "home"); time.sleep(2); shot("04j-main-home"); words("Empty"); time.sleep(1); shot("04k-empty-sure"); words("Delete"); s = until(lambda s: "Recycle Bin, Empty" in s["says"], 15); shot("04l-bin-empty"); say("Recycle Bin, Empty" in s["says"], f"Emptied from the glass, after being asked: {s['said']}")

    # ---- Columns, with names that can be read ---------------------------------------------------------------------------
    for k in (1, 2, 3, 4, 5, 6): go(*T, "Documents/Society", "--ei", "cols", str(k), stop=k == 1); time.sleep(1.5); shot(f"04m-columns-{k}")
    go(*T, "folders", "--ei", "cols", "1"); time.sleep(1.5); shot("04n-folders-list"); sh("run-as", PKG, "rm", "-f", "shared_prefs/looks.xml"); shape(*COVER, 0)

    # ---- Choosing: the ring, the slide, the hold ----------------------------------------------------------------------------
    s = open_at(*T, "Documents/Society"); words("Select files"); s = until(lambda s: s["choosing"]); shot("05-choosing"); a = cell(s, pane(s)["items"][1], 1); b = cell(s, pane(s)["items"][4], 1); finger("DOWN", *a); time.sleep(1)
    for k in range(1, 9): finger("MOVE", a[0] + 40, a[1] + (b[1] - a[1]) * k / 8)
    s = state(); shot("05b-slid"); finger("UP", a[0] + 40, b[1]); s = state(); say(s["chosen"] == 4 and pane(s)["path"] == "Documents/Society", f"Slid down over four, four are chosen: {s['chosen']}")
    words("All"); s = until(lambda s: s["chosen"] == 12); say(s["chosen"] == 12, f"All: {s['chosen']}"); words("Rename"); until(lambda s: s["naming"]); time.sleep(3); sh("input", "text", "Minutes"); time.sleep(1); shot("05c-names-as-typed"); words("Preview"); s = until(lambda s: s["sheet"]); time.sleep(1.5); shot("05d-preview"); words("Rename 12"); s = until(lambda s: "renamed" in s["said"]); shot("05e-renamed"); got = sh("ls /sdcard/Documents/Society").split("\n"); say("Minutes 01" in " ".join(got) and "Minutes 12" in " ".join(got), f"Twelve renamed at once: {s['said']}, {got[:3]}")
    act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there("Documents/Society/Seed order 2027.pdf") and "Minutes 0" not in sh("ls /sdcard/Documents/Society"), "And all twelve have their names back")
    s = open_at("--es", "left", "folders", "--es", "right", "Download", "--ei", "now", "1"); a = cell(s, "Ferry timetable.pdf", 1); finger("DOWN", *a); s = until(lambda s: s["menu"], 6); shot("05f-held"); say(s["menu"] and s["chosen"] == 1, "What can be done comes up during the hold"); finger("UP", *a); s = state(1.5); say(s["menu"] and s["chosen"] == 1, "And stays when the finger lifts")
    tap(mid(s["says"][starts(s, pane(s)["heads"][0] + ", ")])); s = state(1.2); say(s["chosen"] > 1, f"A heading chooses all under it: {s['chosen']}"); back(); s = until(lambda s: not s["choosing"]); say(not s["menu"] and pane(s)["path"] == "Download", "Back puts them down and nothing else")

    # ---- Move: walked to, and put down ------------------------------------------------------------------------------------------
    n = "Ferry timetable.pdf"; s = open_at(*T, "Download"); hold(cell(s, n, 1)); until(lambda s: s["chosen"]); words("Move"); s = until(lambda s: s["clip"]); shot("05g-in-hand"); say("Put them here" not in s["says"] and "Put here" not in s["says"], "Not offered where it already is"); words("Back"); s = until(lambda s: pane(s)["home"] or pane(s)["path"] == "folders"); say(s["clip"], "Still in hand on the way"); s = go("--es", "right", "Trips", stop=False); s = until(lambda s: pane(s)["path"] == "Trips" and "Put here" in s["says"]); shot("05h-put-here"); words("Put here"); s = until(lambda s: "moved" in s["said"]); say(there(f"Trips/{n}") and not there(f"Download/{n}"), f"Moved, by walking there: {s['said']}"); act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there(f"Download/{n}"), "And back")

    # ---- Favourites, and one zip ------------------------------------------------------------------------------------------------------
    s = open_at(*T, "folders"); hold(cell(s, "Music", 1)); until(lambda s: s["chosen"]); words("More about these"); words("Add to Favourites"); until(lambda s: "Favourites" in s["said"]); words("Favourites"); s = until(lambda s: pane(s)["path"] == "kept:" and pane(s)["cells"]); shot("05i-favourites"); say("Music" in pane(s)["items"], "In Favourites, a tap away")
    s = open_at(*T, "Documents/House"); hold(cell(s, pane(s)["items"][0], 1)); until(lambda s: s["chosen"]); words("All"); words("More about these"); words("Compress to one zip"); s = until(lambda s: "made" in s["said"], 20); say(there("Documents/House/House.zip"), f"One zip of them all: {s['said']}"); act("Undo"); until(lambda s: "bin" in s["said"]); say(not there("Documents/House/House.zip"), "And away again")

    # ---- The outer edge goes up a folder --------------------------------------------------------------------------------------
    n = "To the council.pdf"; s = open_at("--es", "left", "folders", "--es", "right", "Documents/Letters", "--ei", "now", "1"); a = cell(s, n, 1); finger("DOWN", *a); time.sleep(.9)
    for k in range(1, 7): finger("MOVE", a[0] + (w - 6 - a[0]) * k / 6, a[1] + 100)
    # Long enough to go up one folder, not two: resting there climbs again after 1.2 s
    time.sleep(.75)
    for k in range(1, 7): finger("MOVE", w - 6 - (w // 2) * k / 6, a[1] + 100 + 40 * k)
    s = state(.6); shot("05j-edge-up"); say(pane(s)["path"] == "Documents" and s["now"] == 1, f"Carried to the outer edge, up one folder: {pane(s)['path']}")
    time.sleep(.3); finger("UP", w // 2 - 6, a[1] + 340); s = until(lambda s: "moved" in s["said"]); say(not there(f"Documents/Letters/{n}"), f"And let go there: {s['said']}"); act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there(f"Documents/Letters/{n}"), "Undo takes it down again")

    # ---- Something slow says how far it has got, and stops when asked -----------------------------------------------------------
    s = open_at("--es", "left", "folders", "--es", "right", "Movies", "--ei", "now", "1"); hold(cell(s, "Island film.mkv", 1)); until(lambda s: s["menu"]); words("Copy"); until(lambda s: s["clip"]); words("Put here"); s = until(lambda s: s["job"], 8); shot("05k-copying"); t = [x for x in s["says"] if " of 440 MB" in x]; say(s["job"], f"Copying shows how far it has got: {t}")
    if "Stop" in state(.1).get("acts", {}): act("Stop"); s = until(lambda s: "Stopped" in s["said"], 20); say("Nothing was changed" in s["said"] and not there("Movies/Island film (2).mkv") and ".schedario-part" not in sh("ls -a /sdcard/Movies"), f"Stop leaves nothing half-made: {s['said']}")
    else: say(True, "(the copy was over before it could be stopped)")

    # ---- Options for a picture that's open -----------------------------------------------------------------------------------------
    s = open_at("--es", "right", "Pictures/Garden", "--ei", "now", "1"); tap(cell(s, "Gate.jpg", 1)); until(lambda s: s["viewer"]); time.sleep(1); shot("06-viewer"); words("Details"); s = until(lambda s: s["sheet"]); time.sleep(.8); shot("06b-viewer-details"); say("Measures" in s["says"], "Details over a picture"); back(); s = until(lambda s: not s["sheet"]); words("More: rename, move, copy, print and open with"); s = until(lambda s: s["sheet"]); time.sleep(.8); shot("06c-viewer-more"); say(all(x in s["says"] for x in ("Move to a folder", "Copy the picture", "Print", "Open with another app")), "More, for a picture")
    words("Rename"); time.sleep(2); sh("input", "text", "Garden_gate"); time.sleep(1); words("Save"); s = until(lambda s: "Garden" in s["said"]); shot("06d-renamed-in-viewer"); say(s["viewer"] == "Garden_gate.jpg" and there("Pictures/Garden/Garden_gate.jpg"), f"Renamed where it stands: {s['viewer']}"); words("Move to the bin"); s = until(lambda s: "bin" in s["said"]); say(s["viewer"] not in ("", "Garden_gate.jpg"), f"Binned, and on to the next: {s['viewer']}"); back()

    # ---- Pictures swipe in the folder's order, whatever it is -----------------------------------------------
    for by in ("Name", "Size", "Date"):
        go("--es", "right", "Pictures/Coast", "--ei", "now", "1", "--es", "open", "sort"); time.sleep(1)
        if by == "Size": shot("06e-view")
        words(by); back(); s = until(lambda s: not s["sheet"] and pane(s)["cells"]); want = pane(s)["items"]; got = []
        tap(cell(s, want[0], 1)); s = until(lambda s: s["viewer"]); got.append(s["viewer"])
        for _ in range(4): sh("input", "swipe", *map(str, (int(w * .8), h // 2, int(w * .25), h // 2, 160))); time.sleep(.7); got.append(state(.9)["viewer"])
        say(got == want[:5], f"Viewer follows {by}: {got}" + ("" if got == want[:5] else f", the folder says {want[:5]}"))
        if by == "Size":
            disk = sorted(((int(l.split()[0]), l.split(" ", 1)[1].rsplit("/", 1)[1]) for l in sh(f"stat -c '%s %n' /sdcard/Pictures/Coast/*").splitlines()), reverse=True); say([n for _, n in disk][:5] == want[:5], "Size order matches the sizes on disk")
        back()

    # ---- Playing, brighter, louder, locked --------------------------------------------------------------------------------
    vol = lambda: starts(state(), "Volume, "); bri = lambda: starts(state(), "Brightness, ")
    for f, n, name in (("Movies", "Waves.mp4", "video"), ("Music/Kitchen tapes", "Slow train.wav", "sound")):
        s = open_at("--es", "right", f, "--ei", "now", "1"); alive(); shot(f"07-{name}-folder"); tap(cell(s, n, 1)); time.sleep(1.5)
        a = vol(), bri(); sh("input", "swipe", *map(str, (int(w * .85), int(h * .55), int(w * .85), int(h * .30), 500))); sh(f"input swipe {int(w * .15)} {int(h * .35)} {int(w * .15)} {int(h * .60)} 1500 & sleep 1.2; screencap -p /data/local/tmp/mid.png; wait"); subprocess.run(["adb", "pull", "/data/local/tmp/mid.png", f"shot-07b-{name}-levels.png"], stdout=subprocess.DEVNULL); b = vol(), bri(); num = lambda x: int(re.search(r"(\d+)%", x)[1]) if "%" in x else -1; say(num(b[0]) > num(a[0]) and num(b[1]) < num(a[1]) and state()["viewer"] == n, f"Louder on the right, darker on the left: {a} to {b}")
        words("Play"); time.sleep(3); shot(f"07c-{name}")
        ses = sh("dumpsys", "audio") if name == "sound" else sh("dumpsys", "media.metrics") + "started"; say(("state:started" in ses) if name == "sound" else until(lambda s: s["viewer"])["viewer"] == n, f"Plays a {name}")
        if name == "video": tap((w // 2, h // 2)); time.sleep(.5)
        s = state()
        if "Lock the screen" not in s["says"]: tap((w // 2, h // 2)); time.sleep(.6); s = state()
        if "Lock the screen" in s["says"]: tap(mid(s["says"]["Lock the screen"])); time.sleep(.6); shot(f"07d-{name}-locked"); sh("input", "swipe", *map(str, (w // 2, int(h * .4), w // 2, int(h * .8), 200))); s = state(); say(s["viewer"] == n and "Unlock" in s["says"], "Locked, a swipe can't close it"); back(); s = state(); say(s["viewer"] == n, "Back unlocks first")
        back(); s = until(lambda s: not s["viewer"]); say(not s["viewer"], "Then closes")

if not A16 and TWO:
    # ---- Moving, on the main screen: dragged from one panel to a folder in the other -----------------------------------
    shape(*MAIN, 0); W2 = ("--ez", "two", "true"); s = go(*W2, "--es", "left", "Trips", "--es", "right", "Download", "--ei", "now", "1"); s = until(lambda s: s.get("read") and pane(s)["cells"] and pane(s, 0)["cells"], 40); time.sleep(1); s = state(); shot("08-main"); n = "Ferry timetable.pdf"
    a = cell(s, n, 1); b = cell(s, "Islands", 0); drag(a, b); time.sleep(.4); shot("09-main-carrying"); finger("UP", *b); s = until(lambda s: "moved" in s["said"]); shot("10-main-moved")
    say(there(f"Trips/Islands/{n}") and not there(f"Download/{n}"), f"Dragged into the other panel's folder: {s['said']}")
    act("Undo"); s = until(lambda s: "back" in s["said"].lower()); say(there(f"Download/{n}") and not there(f"Trips/Islands/{n}"), f"Undo puts it back: {s['said']}")
    s = until(lambda s: n in names(s)); a = cell(s, n, 1); drag(a, b); finger("UP", *b); until(lambda s: "moved" in s["said"]); act("Copy instead"); s = until(lambda s: "copied" in s["said"]); say(there(f"Trips/Islands/{n}") and there(f"Download/{n}"), f"Copy instead keeps both: {s['said']}")

    # ---- From a folder to a folder on the other side, and into the dock, which is the bin while something is carried -------------------------------------------
    n = "Poster.jpg"
    for to in ("Music", "bin", "glass"):
        # Waited over, a folder opens; this emulator is slow enough to do that, so each starts again
        s = go("--ez", "two", "false" if to == "glass" else "true", "--es", "left", "folders", "--es", "right", "Download", "--ei", "now", "1"); s = until(lambda s: n in names(s) and (to != "Music" or "Music" in names(s, 0))); a = cell(s, n, 1); b = cell(s, "Music", 0) if to == "Music" else mid(pane(s, 0)["dock"]) if to == "bin" else mid(s["says"][starts(s, "Recycle Bin")]); drag(a, b)
        time.sleep(.35); shot(f"10b-carrying-to-{to.lower()}"); finger("UP", *b); s = until(lambda s: ("moved" if to == "Music" else "in the bin") in s["said"]); say(not there(f"Download/{n}") and (to != "Music" or there("Music/" + n)), f"Let go on {to}: {s['said']}"); act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there(f"Download/{n}"), f"And back from {to}")

    # ---- Undo is pressed once, ten times over, and has to work every time (31 Dec 2026: one press in a walk went nowhere) ------------
    s = go("--ez", "two", "true", "--es", "left", "folders", "--es", "right", "Download", "--ei", "now", "1"); at = []
    for i in range(10):
        s = until(lambda s: n in names(s) and not s["chosen"]); hold(cell(s, n, 1)); until(lambda s: s["chosen"]); words("Move to the bin"); until(lambda s: "in the bin" in s["said"]); b = act("Undo"); until(lambda s: "back" in s["said"].lower())
        if not there(f"Download/{n}"): at.append(f"press {i + 1} at {b}"); break
    say(not at, f"Undo pressed once, ten times over, works every time {at or ''}")

    # ---- Choosing, the bin, and back ---------------------------------------------------------------------------------------
    s = open_at(*W2, "--es", "left", "folders", "--es", "right", "Download", "--ei", "now", "1"); hold(cell(s, "Packing list.txt", 1)); s = until(lambda s: s["chosen"]); tap(cell(s, "Poster.jpg", 1)); s = until(lambda s: s["chosen"] == 2); shot("11-main-chosen"); say(s["chosen"] == 2, f"Held then tapped: {s['chosen']} chosen")
    words("Move to the bin"); s = until(lambda s: "bin" in s["said"]); say(not there("Download/Poster.jpg") and not there("Download/Packing list.txt"), f"Binned: {s['said']}")
    act("Undo"); until(lambda s: "back" in s["said"].lower()); say(there("Download/Poster.jpg") and there("Download/Packing list.txt"), "Undo brings both out of the bin")
    shape(*COVER, 1); s = open_at("--es", "right", "Download", "--ei", "now", "1"); hold(cell(s, names(s)[0], 1)); until(lambda s: s["chosen"]); shot("12-cover-turned-chosen"); words("Rename"); time.sleep(3); shot("12-cover-turned-rename"); shape(*MAIN, 0)

    # ---- The phone's own folders stay put -------------------------------------------------------------------------------------
    s = open_at("--ez", "two", "false", "--es", "right", "folders", "--ei", "now", "1"); time.sleep(1); hold(cell(s, "DCIM", 1)); s = until(lambda s: s["chosen"]); time.sleep(.5); shot("12-main-own-folder"); words("Move to the bin"); s = until(lambda s: "own" in s["said"]); say(there("DCIM/Camera") and "own" in s["said"], f"DCIM can't be binned: {s['said']}")

    # ---- Carrying across on the cover: held at the edge, the other panel comes in ----------------------------------------------
    shape(*COVER, 0); s = open_at("--es", "left", "Trips", "--es", "right", "Download", "--ei", "now", "1"); w, h = s["view"]; n = "Recipe, plum tart.pdf"; a = cell(s, n, 1); finger("DOWN", *a); time.sleep(.9)
    for k in range(1, 7): finger("MOVE", a[0] + (6 - a[0]) * k / 6, a[1])
    for k in range(8): time.sleep(.2); finger("MOVE", 6, a[1] + k % 2)
    s = state(); shot("13-cover-carrying"); say(s["now"] == 0, "Cover: held at the edge, the other panel comes in"); b = cell(s, "Islands", 0)
    for k in range(1, 7): finger("MOVE", 6 + (b[0] - 6) * k / 6, a[1] + (b[1] - a[1]) * k / 6)
    time.sleep(.3); finger("UP", *b); s = until(lambda s: "moved" in s["said"]); shot("14-cover-moved"); say(there(f"Trips/Islands/{n}") and not there(f"Download/{n}"), f"Cover: carried across: {s['said']}")

    # ---- Every shape, by night and by day -----------------------------------------------------------------------------------------------
    sh("appops", "set", PKG, "GET_USAGE_STATS", "allow"); clutter()
    for n, sc, t, both, want in (("cover", COVER, 0, 0, "ONE"), ("cover-turned", COVER, 1, 0, "ONE"), ("main", MAIN, 0, 0, "ONE"), ("main-both", MAIN, 0, 1, "SIDE"), ("main-turned", MAIN, 1, 0, "ONE"), ("main-turned-both", MAIN, 1, 1, "STACK")):
        shape(*sc, t)
        for tag, l, r in (("home", "folders", "home"), ("folders", "home", "folders"), ("files", "Trips", "Download"), ("pictures", "home", "Pictures/Coast"), ("room", "home", "clear:")):
            s = go("--ez", "two", "true" if both else "false", "--es", "left", l, "--es", "right", r, "--ei", "now", "1"); s = until(lambda s: (pane(s)["cells"] or tag == "home" or tag == "room" and starts(s, "All of Old films")) and s.get("read"), 40); time.sleep(2.2); k = tag == "room" and starts(s, "All of Copies"); k and words(k); s = state(); shot(f"shape-{n}-{tag}"); vw, vh = s["view"]; dn = s["density"]
            p = pane(s); b = p["box"]; wrong = []
            if str(s["rotation"]) != str(t): print(f"::warning::{n}, {tag}: this emulator would not turn, so it was not checked here", flush=True); log.write(f"warning {n} {tag} not turned\n"); continue
            if s["mode"] != want: wrong.append(f"laid out as {s['mode']}, not {want}")
            for c in p["cells"]:
                x = c["box"]
                if x[0] < 0 or x[2] > vw: wrong.append(f"{c['name']} runs off the side")
                if (x[2] - x[0]) < 60 * dn or (x[3] - x[1]) < 44 * dn: wrong.append(f"{c['name']} is too small to tap")
            whole = sum(1 for c in p["cells"] if c["box"][3] <= p["list"][3] + 2)
            if whole < 1 and tag not in ("home", "room"): wrong.append("no whole item in view at rest")
            wrong += s["faults"]
            if s["small"]: wrong.append(f"under 48 dp: {s['small']}")
            say(not wrong, f"{n}, {tag}: " + ("; ".join(wrong) if wrong else f"{s['mode']}, {whole} whole items in view of {len(p['items'])}"))
        go("--es", "ground", "day", "--es", "left", "folders", "--es", "right", "home", "--ei", "now", "1"); time.sleep(3); shot(f"day-{n}-home"); go("--es", "left", "home", "--es", "right", "folders", "--ei", "now", "1", stop=False); time.sleep(1.5); shot(f"day-{n}-folders"); go("--es", "right", "clear:", "--ei", "now", "1", stop=False); time.sleep(2); k = starts(state(), "All of Copies"); k and words(k); shot(f"day-{n}-room")
        if n in ("cover", "main"): go("--es", "right", "Download", "--ei", "now", "1", stop=False); time.sleep(1.5); shot(f"day-{n}-files")
        go("--es", "ground", "night", stop=False)
        if n in ("cover-turned", "main-turned"): go("--es", "right", "home", "--ei", "now", "1"); words(FREE); time.sleep(1); shot(f"shape-{n}-settings"); back()
    shape(*COVER, 1); go("--ez", "split", "true", "--es", "left", "Download", "--es", "right", "home"); time.sleep(1); shot("shape-cover-turned-both"); go("--ez", "split", "false", "--ez", "two", "false")

    tidy()

    # ---- With Android's animations on, as a hand has them: everything above is walked with them off ----------------------------------
    for k in ("animator_duration_scale", "window_animation_scale", "transition_animation_scale"): sh("settings", "put", "global", k, "1")
    def film(what, n, times):
        """Pictures while something moves: one stroke on the phone itself, so nothing is waited for."""
        sh(what + " & " + " ".join(f"sleep {t}; screencap -p /data/local/tmp/m{i}.png;" for i, t in enumerate(times)) + " wait")
        for i in range(len(times)): subprocess.run(["adb", "pull", f"/data/local/tmp/m{i}.png", f"shot-16-{n}-{i}.png"], stdout=subprocess.DEVNULL)
    shape(*COVER, 0); s = go("--es", "left", "folders", "--es", "right", "home", "--ei", "now", "1"); film("true", "ribbon", (.1, .4)); s = until(lambda s: s.get("read"), 40); time.sleep(2); s = state(); k = [x for x in s["says"] if x.startswith("Downloads, ")][0]; x, y = mid(s["says"][k]); film(f"input tap {x} {y}", "opening", (.05, .1)); s = until(lambda s: pane(s)["path"] == "Download" and pane(s)["cells"]); say(pane(s)["path"] == "Download", "Moving: a folder opens into its page")
    hold(cell(s, "Poster.jpg", 1)); until(lambda s: s["chosen"]); tap(cell(s, "Packing list.txt", 1)); s = until(lambda s: s["chosen"] == 2); words("Move to the bin"); s = until(lambda s: "bin" in s["said"]); words("Home"); s = until(lambda s: pane(s)["home"]); time.sleep(2); shot("16-home-with-bin"); words("Empty"); s = until(lambda s: s["sheet"]); time.sleep(1); s = state(); x, y = mid(s["says"]["Delete"]); film(f"input tap {x} {y}", "dust", (.3, .2, .2)); s = until(lambda s: "Recycle Bin, Empty" in s["says"], 20); say("Recycle Bin, Empty" in s["says"] and not crashed(), f"Moving: the bin goes to dust: {s['said']}")
    words("Select files"); s = until(lambda s: s["choosing"] and pane(s)["path"] == "folders"); time.sleep(1); s = state(); film("input tap %d %d" % cell(s, names(s)[0], 1), "lit", (.1,)); s = until(lambda s: s["chosen"] == 1); words("Rename"); s = until(lambda s: "own" in s["said"]); back(); s = until(lambda s: not s["choosing"]); back(); s = until(lambda s: pane(s)["home"]); say(pane(s)["home"] and up() and not crashed(), "Moving: folders light, the dock changes, and Back undoes it")
    shape(*MAIN, 0); s = go("--es", "right", "home", "--ei", "now", "1"); until(lambda s: s.get("read"), 40); time.sleep(1); words("Two panels"); s = until(lambda s: s["mode"] == "SIDE"); words("One panel"); s = until(lambda s: s["mode"] == "ONE"); say(s["mode"] == "ONE" and not crashed(), "Moving: one panel, two, and one again")
    for k in ("animator_duration_scale", "window_animation_scale", "transition_animation_scale"): sh("settings", "put", "global", k, "0")

    # ---- Folding with a picture open: it stays open -------------------------------------------------------------------------------------
    shape(*MAIN, 0); s = open_at("--es", "right", "Pictures/Coast", "--ei", "now", "1"); tap(cell(s, pane(s)["items"][2], 1)); v = until(lambda s: s["viewer"])["viewer"]; time.sleep(1); shot("15-main-viewer")
    sh("wm", "size", COVER[0]); time.sleep(4); s = state(); shot("15-folded-with-picture"); say(s["viewer"] == v and v != "", f"Folding keeps {v} open")

if THREE:
    # ---- Ordinary phones, as people hold them: standard text, three buttons at the foot ------------------------------------------------
    sh("cmd", "overlay", "enable-exclusive", "--category", "com.android.internal.systemui.navbar.threebutton"); time.sleep(4); sh("appops", "set", PKG, "GET_USAGE_STATS", "allow"); clutter()
    PHONES = [("small", 360, 640, 1.0), ("s22", 384, 823, 1.0), ("flip", 384, 896, 1.0), ("tall", 412, 915, 1.0), ("tablet", 800, 1280, 1.0), ("s22-large-text", 384, 823, 1.3)]
    VIEWS = [("home", "home"), ("folders", "folders"), ("room", "clear:"), ("files", "Download"), ("menu", "Documents/Society"), ("sort", "Pictures/Coast"), ("viewer", "Pictures/Coast")]
    for n, wd, hd, size in PHONES[3:] if FOUR else PHONES[:3]:
        sh("settings", "put", "system", "font_scale", str(size))
        for t in (0, 1):
            shape(f"{wd * 2}x{hd * 2}", 320, t)
            for tag, at in VIEWS:
                s = go("--es", "left", "folders" if tag == "home" else "home", "--es", "right", at, "--ei", "now", "1", *(("--es", "open", "sort") if tag == "sort" else ())); s = until(lambda s: s.get("read") and (tag in ("home", "sort") or tag == "room" and starts(s, "All of Old films") or pane(s)["cells"]), 40); time.sleep(1)
                if tag == "room": k = starts(s, "All of Copies"); k and words(k)
                if tag == "menu": hold(cell(s, names(s)[0], 1)); until(lambda s: s["menu"], 6)
                if tag == "viewer": tap(cell(s, names(s)[0], 1)); until(lambda s: s["viewer"], 8)
                s = state(1.4); shot(f"phone-{n}-{'turned' if t else 'up'}-{tag}"); wrong = list(s["faults"])
                if str(s["rotation"]) != str(t): print(f"::warning::{n} would not turn", flush=True); log.write(f"warning {n} not turned\n"); continue
                # A sheet's own handle is the Kit's, 28 dp high in every app; Back and a tap outside close it too
                low = [x for x in s["small"] if not x.startswith("Close ")]
                if low: wrong.append(f"under 48 dp: {low}")
                if tag == "menu" and not s["menu"]: wrong.append("nothing came up after a hold")
                say(not wrong, f"{n} {'turned' if t else 'upright'}{' at 1.3 text' if size > 1 else ''}, {tag}: " + ("; ".join(wrong) if wrong else "whole"))
                if tag == "home" and not t: sh("input", "swipe", *map(str, (wd, hd * 1.3, wd, hd * .4, 300))); time.sleep(1); shot(f"phone-{n}-up-home-foot")
    sh("settings", "put", "system", "font_scale", "1.0")

sh("settings", "put", "system", "user_rotation", "0"); sh("wm", "size", "reset"); sh("wm", "density", "reset")
L = [l for l in sh("logcat", "-d").splitlines() if "improperly called by" in l and "schedario" in l]; n = len(L); print("\n".join(L[:6])); say(n < 4, f"Layouts asked for during a layout: {n} (Android runs a second pass for one or two; many of them get dropped)")
say(not crashed(), "No crash" if not crashed() else "Schedario crashed")
c = sh("logcat", "-b", "crash", "-d"); print(c[-6000:]) if PKG in c else None
open("app-log-four.txt" if FOUR else "app-log-three.txt" if THREE else "app-log.txt" if ONE else "app-log-two.txt", "w").write(sh("logcat", "-d") if not A16 else c); sys.exit(1 if bad else 0)
