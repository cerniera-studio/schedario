"""Makes a phone's worth of made-up files for the emulator. Nothing here is anyone's: the repo is public,
so no real file, folder name or screenshot is ever put in it."""
import math, os, random, struct, time, wave
from PIL import Image, ImageDraw, ImageFilter
random.seed(4); ROOT = "samples"; NOW = time.time(); DAY = 86400

def put(path, days):
    t = NOW - days * DAY; os.utime(path, (t, t))
def place(*p):
    d = os.path.join(ROOT, *p[:-1]); os.makedirs(d, exist_ok=True); return os.path.join(d, p[-1])
def mix(a, b, k): return tuple(int(x + (y - x) * k) for x, y in zip(a, b))

def scene(w, h, sky, low, hills, sun, seed):
    r = random.Random(seed); S = 2; im = Image.new("RGB", (w // S, h // S)); d = ImageDraw.Draw(im); W, H = im.size
    for y in range(H): d.line([(0, y), (W, y)], fill=mix(sky, low, min(1, y / (H * .62))))
    if sun:
        g = Image.new("L", im.size, 0); q = ImageDraw.Draw(g); sx, sy, sr = W * r.uniform(.25, .75), H * r.uniform(.2, .45), min(W, H) * .07
        q.ellipse([sx - sr * 3, sy - sr * 3, sx + sr * 3, sy + sr * 3], fill=90); g = g.filter(ImageFilter.GaussianBlur(sr)); im.paste(Image.new("RGB", im.size, sun), (0, 0), g); d = ImageDraw.Draw(im); d.ellipse([sx - sr, sy - sr, sx + sr, sy + sr], fill=sun)
    for k in range(4):
        base = H * (.5 + k * .13); a, b, c = r.uniform(1.2, 3), r.uniform(3, 7), r.uniform(0, 6)
        pts = [(x, base + math.sin(x / W * a * 3 + c) * H * .05 + math.sin(x / W * b * 3 + c * 2) * H * .018) for x in range(0, W + 6, 6)]
        d.polygon(pts + [(W, H), (0, H)], fill=mix(low, hills, .35 + k * .21))
    return im.resize((w, h), Image.LANCZOS)

LOOKS = [((92, 142, 178), (240, 214, 180), (38, 62, 70), (255, 240, 205)), ((40, 48, 88), (226, 132, 104), (30, 26, 46), (255, 214, 160)), ((150, 186, 196), (232, 236, 224), (70, 98, 80), None),
         ((24, 32, 56), (96, 108, 142), (12, 18, 30), (236, 238, 230)), ((214, 178, 132), (250, 232, 200), (128, 82, 54), (255, 250, 230)), ((104, 150, 128), (222, 226, 196), (36, 66, 54), None)]
# Names, dates and sizes deliberately disagree, so each order is a different walk
def pictures(folder, names, start):
    n = len(names)
    for k, name in enumerate(names):
        w, h = [(1600, 1200), (1200, 1600), (1920, 1080), (1400, 1400)][k % 4]; p = place(*folder, name)
        scene(w, h, *LOOKS[(k + start) % len(LOOKS)], seed=k + start * 31).save(p, quality=[60, 95, 78, 88][(k * 7) % 4]); put(p, ((k * 5) % n) * 3.3 + 1 + start)

pictures(("Pictures", "Coast"), ["Harbour.jpg", "Cliff path.jpg", "Low tide.jpg", "Pier.jpg", "Lighthouse.jpg", "Dunes.jpg", "Boats.jpg", "Sea wall.jpg", "Rock pool.jpg", "Evening.jpg", "Marram.jpg", "Shingle.jpg"], 0)
pictures(("Pictures", "Garden"), ["First frost.jpg", "Quince.jpg", "Gate.jpg", "Bench.jpg", "Orchard.jpg"], 2)
pictures(("DCIM", "Camera"), [f"2026{m:02d}{d:02d}_{h:02d}1500.jpg" for m, d, h in [(12, 20, 9), (12, 18, 16), (12, 11, 12), (11, 30, 8), (11, 22, 15), (10, 9, 17), (9, 3, 11), (8, 14, 19)]], 4)
pictures(("Download",), ["Map of the estuary.jpg", "Poster.jpg"], 1)

def text(path, words, days, size=0):
    p = place(*path); body = words.encode() + b"\n"; 
    with open(p, "wb") as f: f.write(body + b" " * max(0, size - len(body)))
    put(p, days)
def pdf(path, words, days):
    objs = ["<</Type/Catalog/Pages 2 0 R>>", "<</Type/Pages/Kids[3 0 R]/Count 1>>", "<</Type/Page/Parent 2 0 R/MediaBox[0 0 420 595]/Contents 4 0 R/Resources<</Font<</F1 5 0 R>>>>>>"]
    st = f"BT /F1 24 Tf 40 520 Td ({words}) Tj ET"; objs += [f"<</Length {len(st)}>>stream\n{st}\nendstream", "<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>"]
    o = b"%PDF-1.4\n"; at = []
    for i, x in enumerate(objs): at.append(len(o)); o += f"{i+1} 0 obj{x}endobj\n".encode()
    s = len(o); o += f"xref\n0 {len(objs)+1}\n0000000000 65535 f \n".encode() + b"".join(f"{a:010d} 00000 n \n".encode() for a in at) + f"trailer<</Size {len(objs)+1}/Root 1 0 R>>startxref\n{s}\n%%EOF".encode()
    p = place(*path); open(p, "wb").write(o); put(p, days)

pdf(("Download", "Boiler manual.pdf"), "Boiler manual", 12); pdf(("Download", "Ferry timetable.pdf"), "Ferry timetable", 2); pdf(("Download", "Recipe, plum tart.pdf"), "Plum tart", 6)
text(("Download", "Packing list.txt"), "Boots, map, flask", 3); text(("Download", "Wallpaper pack.zip"), "PK", 20, 4_200_000); text(("Download", "Route.gpx"), "<gpx/>", 9, 18_000)
pdf(("Documents", "House", "Survey.pdf"), "Survey", 40); pdf(("Documents", "House", "Paint colours.pdf"), "Paint colours", 21); text(("Documents", "House", "Measurements.csv"), "room,width\nhall,2.1", 18)
pdf(("Documents", "Letters", "To the council.pdf"), "To the council", 30); text(("Documents", "Notes.txt"), "Ring about the gate", 5); text(("Documents", "Reading.txt"), "Three to start with", 8)
text(("Recordings", "Voice 1.txt"), "", 50)

def tune(path, notes, days):
    p = place(*path); w = wave.open(p, "wb"); w.setparams((1, 2, 22050, 0, "NONE", "")); out = bytearray()
    for n in notes:
        f = 220 * 2 ** (n / 12)
        for i in range(22050 // 2): out += struct.pack("<h", int(6000 * math.sin(2 * math.pi * f * i / 22050) * math.exp(-i / 9000)))
    w.writeframes(bytes(out)); w.close(); put(p, days)
for k, n in enumerate(["Morning", "Slow train", "Two rivers", "Lamplight"]): tune(("Music", "Kitchen tapes", n + ".wav"), [((i * (k + 3)) % 12) for i in range(16 + k * 6)], 60 - k * 9)

if os.system("which ffmpeg > /dev/null") == 0:
    for k, (n, src) in enumerate([("Waves", "gradients=s=1280x720:d=8:c0=#20405a:c1=#e8c8a0:speed=0.05"), ("Walk home", "gradients=s=720x1280:d=6:c0=#302038:c1=#d88060:speed=0.05")]):
        p = place("Movies", n + ".mp4"); os.system(f'ffmpeg -loglevel error -y -f lavfi -i "{src}:r=24" -c:v libx264 -profile:v baseline -pix_fmt yuv420p "{p}"'); put(p, 7 + k * 4)
# Kept twice, under other names and in other folders: what the copies page is for
import shutil
for a, b, days in ((("Pictures", "Coast", "Harbour.jpg"), ("Download", "IMG-0412.jpg"), 0.4), (("Pictures", "Garden", "Quince.jpg"), ("Documents", "Quince tree.jpg"), 2), (("Download", "Wallpaper pack.zip"), ("Documents", "House", "wallpaper_pack_final.zip"), 1)):
    shutil.copy(place(*a), place(*b)); put(place(*b), days)
text(("Documents", ".Old draft.txt"), "Not this one", 90)
# Long names, as real documents have, for reading at every column step
for k, n in enumerate(["Minutes_of_the_allotment_society_2026-11-04.docx", "Minutes_of_the_allotment_society_2026-10-07.docx", "Quarterly rota, spring to summer.xlsx", "Letter_to_the_harbour_office_v3_final.docx", "Seed order 2027.pdf", "Water-butt-fitting-instructions.pdf", "Bus times.csv", "Notes on slate roofs.txt", "Ferry_booking_reference_HJ-0092.pdf", "Map licence.txt", "Shed plan (second attempt).pdf", "Bird list.xlsx"]):
    (pdf if n.endswith("pdf") else text)(("Documents", "Society", n), n.split(".")[0], 2 + k * 6)
print(sum(len(f) for _, _, f in os.walk(ROOT)), "files made")
