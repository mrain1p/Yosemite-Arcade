"""A stand-in RomM server with a made-up library, for screenshots that show nobody's real games.

It sits in front of a real RomM server, only ever READS from it (GET), and rewrites what comes back:
every game gets an invented name, description, studio and a drawn cover and screenshots; consoles get
neutral names and a drawn icon; the signed-in user becomes "sam"; who is playing, messages and other
users are empty. Changes (POST / PUT / DELETE) are answered here and never reach the real server.
The app signs in with "Approve with a code" (accepted at once), or on a first run, which offers no code, with any
made-up name and password typed on the device.

    set ROMM_URL=http://your-server:port
    set ROMM_TOKEN_FILE=path\\to\\a\\token.txt      (a bearer token of any ordinary account)
    python tests/device/demolib.py [port]          (default 8099)

On an emulator the address to type on the welcome screen is http://10.0.2.2:8099.
Needs Pillow. Look at every picture before publishing it: anything this does not know to rewrite shows as it is.
"""
import colorsys, hashlib, io, json, os, random, re, sys, threading, urllib.error, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from PIL import Image, ImageDraw, ImageFilter, ImageFont

UP = os.environ.get("ROMM_URL", "").rstrip("/")
TOKEN = open(os.environ["ROMM_TOKEN_FILE"]).read().strip() if os.environ.get("ROMM_TOKEN_FILE") else ""
PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8099

# The consoles the made-up library has: RomM's slug -> (a made-up slug, a name that is nobody's trademark).
# Others are left out. The app makes its short tags from the slug and the name it is given ("PKT", "POCKET"),
# so both are chosen not to spell a real console's initials either.
CONSOLES = {
    "nes": ("b8", "8-Bit"), "snes": ("b16", "16-Bit"), "genesis": ("nova", "Nova"), "n64": ("vtx", "Vertex"),
    "psx": ("d32", "Disc 32"), "ngc": ("orb", "Orbit"), "gb": ("pkt", "Pocket"), "gba": ("pkp", "Pocket Plus"),
    "nds": ("fold", "Fold"), "dos": ("pc", "Home PC"), "amiga": ("spc", "Studio PC"), "arcade": ("cab", "Cabinet"),
}
SEAT = "Game station"   # what a stream seat is called instead of its emulator's name
WIDE = {"n64", "snes"}
SQUARE = {"gb", "gba", "psx"}
MADE_UP = {v[0] for v in CONSOLES.values()}
SCALE = 60           # a library of tens of thousands of games is shown as one of a few hundred

FIRST = {
    "A": ["Amber", "Alpine", "Acorn", "Aurora"], "B": ["Boulder", "Bramble", "Breeze", "Brass"],
    "C": ["Cobalt", "Cedar", "Comet", "Clockwork"], "D": ["Dusk", "Dapple", "Dynamo", "Driftwood"],
    "E": ["Ember", "Elm", "Evergreen", "Eddy"], "F": ["Fern", "Frost", "Flint", "Firefly"],
    "G": ["Granite", "Glacier", "Gale", "Gizmo"], "H": ["Hollow", "Harbor", "Hazel", "Honeycomb"],
    "I": ["Indigo", "Ivy", "Icicle", "Inkwell"], "J": ["Juniper", "Jade", "Jigsaw", "Jetstream"],
    "K": ["Kite", "Kelp", "Kindle", "Knapsack"], "L": ["Lantern", "Lichen", "Lagoon", "Lumen"],
    "M": ["Meadow", "Marmot", "Moss", "Moonlit"], "N": ["Nimbus", "Nettle", "Nutmeg", "Northwind"],
    "O": ["Otter", "Opal", "Orchard", "Overlook"], "P": ["Pebble", "Pine", "Prism", "Pepper"],
    "Q": ["Quill", "Quartz", "Quince"], "R": ["Ridge", "Raven", "Rust", "Ripple"],
    "S": ["Sequoia", "Saffron", "Summit", "Starlit"], "T": ["Tundra", "Thistle", "Timber", "Tinker"],
    "U": ["Umber", "Upland", "Underbrush"], "V": ["Velvet", "Vapor", "Violet", "Vista"],
    "W": ["Willow", "Wander", "Whistle", "Wildflower"], "X": ["Xylo", "Xenon"],
    "Y": ["Yonder", "Yarrow", "Yodel"], "Z": ["Zephyr", "Zigzag", "Zinc"],
}
SECOND = ["Run", "Quest", "Rally", "Odyssey", "Kingdom", "Circuit", "Trail", "Tactics", "Garden", "Voyage", "Dash",
          "Legends", "Workshop", "Expedition", "Climbers", "Rapids", "Racers", "Explorers", "Squadron", "Harvest",
          "Tales", "Brigade", "Courier", "Puzzle", "Pinball", "Golf", "Derby", "Outpost", "Caverns", "Keepers",
          "Drifters", "Academy", "Islands", "Express", "Patrol"]
TAIL = ["", "", "", "", "", "", " II", " III", " Deluxe", " DX", " Turbo", ": The Lost Map", ": Night Shift", " '97"]
STUDIOS = ["Pebble Works", "Juniper Softworks", "Lantern Bay Games", "Granite Peak Studio", "Otter Byte",
           "Tall Pine Interactive", "Moss & Gear"]
PLACES = ["the high meadows", "a valley of waterfalls", "the old granite quarry", "a forest of giant trees",
          "the lantern caves", "a town that floats above the clouds"]
THINGS = ["acorns", "lanterns", "map pieces", "brass gears", "trail badges", "comet shards"]
FOES = ["grumpy marmots", "a clockwork owl", "the fog", "rival racers", "a very large trout", "mischievous crows"]
KINDS = ["platform adventure", "racing game", "puzzle game", "role-playing adventure", "arcade game", "strategy game"]


def rnd(rom_id, salt=""):
    return random.Random(int(hashlib.md5(("%s:%s" % (rom_id, salt)).encode()).hexdigest()[:12], 16))


def title(rom_id):
    r = rnd(rom_id, "t")
    return r.choice(FIRST[r.choice(sorted(FIRST))]) + " " + r.choice(SECOND) + r.choice(TAIL)


def blurb(rom_id):
    r = rnd(rom_id, "b")
    return ("A %s set in %s. Collect %s, get past %s and reach the summit before nightfall. "
            "This is a made-up game, shown for demonstration only." % (r.choice(KINDS), r.choice(PLACES), r.choice(THINGS), r.choice(FOES)))


def studio(rom_id):
    return rnd(rom_id, "s").choice(STUDIOS)


# ---- rewriting what RomM answers -----------------------------------------------------------------------

PLATFORM_SLUG = {}   # RomM's platform id -> slug, for picture paths
NAMES = {}           # rom id -> made-up title (so a picture knows the title it goes with)


def is_rom(o):
    return "platform_slug" in o and ("fs_name" in o or "name" in o) and "id" in o


def is_platform(o):
    return "slug" in o and "rom_count" in o


def fake_rom(o):
    rid, slug, pid = o["id"], o.get("platform_slug"), o.get("platform_id")
    if pid is not None and slug:
        PLATFORM_SLUG[pid] = slug
    name = title(rid)
    NAMES[rid] = name
    file = re.sub(r"[^A-Za-z0-9]+", "-", name).strip("-").lower()
    put = lambda k, v: o.__setitem__(k, v) if k in o else None
    put("name", name); put("name_sort_key", name.lower()); put("slug", file); put("summary", blurb(rid))
    put("alternative_names", []); put("youtube_video_id", ""); put("url_cover", ""); put("url_manual", None)
    put("fs_name", file + ".bin"); put("fs_name_no_tags", file); put("fs_name_no_ext", file); put("fs_extension", "bin")
    fslug, cname = CONSOLES[slug]
    put("fs_path", "library/" + fslug); put("full_path", "library/%s/%s.bin" % (fslug, file))
    put("tags", []); put("revision", None); put("has_manual", False); put("path_manual", None); put("path_video", None)
    put("has_soundtrack", False); put("has_notes", False); put("title_id", None)
    for k in ("crc_hash", "md5_hash", "sha1_hash", "ra_hash"):
        put(k, "")
    for k in list(o):
        if k.endswith("_id") and k not in ("platform_id",) and k != "id":
            o[k] = None
        if k.endswith("_metadata"):
            o[k] = {} if isinstance(o[k], dict) else None
    put("platform_display_name", cname); put("platform_custom_name", ""); put("platform_name", cname)
    put("platform_slug", fslug); put("platform_fs_slug", fslug)
    base = "/assets/romm/resources/roms/%s/%s" % (pid, rid)
    put("path_cover_small", base + "/cover/small.png?ts=demo"); put("path_cover_large", base + "/cover/big.png?ts=demo")
    put("merged_screenshots", [base + "/screenshots/%d.png" % i for i in range(3)])
    put("screenshot_path", None)
    m = o.get("metadatum")
    if isinstance(m, dict):
        for k in ("franchises", "collections"):
            if k in m: m[k] = []
        for k in ("companies", "publishers", "developers"):
            if k in m: m[k] = [studio(rid)]
    if isinstance(o.get("files"), list):
        o["files"] = []
    if isinstance(o.get("sibling_roms"), list):
        o["sibling_roms"] = []


def fake_platform(o):
    PLATFORM_SLUG[o["id"]] = o["slug"]
    fslug, n = CONSOLES[o["slug"]]
    for k in ("name", "display_name", "family_name"):
        if k in o: o[k] = n
    for k in ("slug", "fs_slug", "igdb_slug", "moby_slug", "libretro_slug", "hltb_slug", "family_slug"):
        if k in o: o[k] = fslug
    o["rom_count"] = max(6, o["rom_count"] // SCALE)
    for k in ("custom_name", "description", "url", "abbreviation"):
        if k in o: o[k] = ""
    if "alternative_names" in o: o["alternative_names"] = []
    if "url_logo" in o: o["url_logo"] = ""
    if "firmware" in o: o["firmware"] = []
    if "firmware_count" in o: o["firmware_count"] = 0


def walk(o):
    """Rewrites in place; returns False for something the made-up library leaves out."""
    if isinstance(o, list):
        o[:] = [x for x in o if walk(x)]
        return True
    if not isinstance(o, dict):
        return True
    if is_rom(o):
        if o.get("platform_slug") in MADE_UP:        # already rewritten
            return True
        if o.get("platform_slug") not in CONSOLES:
            return False
        fake_rom(o)
    elif is_platform(o):
        if o["slug"] in MADE_UP:
            return True
        if o["slug"] not in CONSOLES:
            return False
        fake_platform(o)
    elif "username" in o:
        o["username"] = "sam"
        for k in ("email", "avatar_path", "ra_username"):
            if k in o: o[k] = ""
    elif "seed_rom_id" in o and isinstance(o.get("rom"), dict):          # a recommendation and its reason
        rid = o["rom"].get("id")
        o["seed_rom_name"] = title(o["seed_rom_id"])
        for why in o.get("reasons") or []:
            if isinstance(why, dict) and why.get("facet") in ("franchise", "collection"):
                why["value"] = title(rid).split()[0]
            elif isinstance(why, dict) and why.get("facet") in ("developer", "publisher", "company"):
                why["value"] = studio(rid)
    elif isinstance(o.get("rom_ids"), list) and "name" in o:               # a collection: fewer games
        o["rom_ids"] = o["rom_ids"][:max(4, len(o["rom_ids"]) // SCALE)]
        if "rom_count" in o: o["rom_count"] = len(o["rom_ids"])
    elif "platform" in o and "emulator" in o and "host" in o:              # a stream seat's console
        if o["platform"] in MADE_UP:
            return True
        if o["platform"] not in CONSOLES:
            return False
        o["platform"] = CONSOLES[o["platform"]][0]
        if "label" in o: o["label"] = SEAT
    if isinstance(o.get("items"), list) and isinstance(o.get("total"), int):   # a page of games
        walk(o["items"])
        o["total"] = max(len(o["items"]), o["total"] // SCALE)
        if "char_index" in o: o["char_index"] = {}
        if isinstance(o.get("rom_id_index"), list): o["rom_id_index"] = o["rom_id_index"][:o["total"]]
    if isinstance(o.get("emulator_labels"), dict):
        o["emulator_labels"] = {k: SEAT for k in o["emulator_labels"]}
    if "ROMS" in o and "PLATFORMS" in o:                                    # RomM's totals
        o["ROMS"] //= SCALE; o["PLATFORMS"] = len(CONSOLES) - 1
        if "TOTAL_FILESIZE_BYTES" in o: o["TOTAL_FILESIZE_BYTES"] //= SCALE
    for k, v in list(o.items()):
        if isinstance(v, (dict, list)) and not walk(v):
            o[k] = None
    return True


EMPTY = ("/api/activity", "/api/notifications", "/api/users?", "/api/netplay/", "/api/streaming/sessions/joinable",
         "/api/collections/smart", "/api/collections/virtual?type=franchise")


def rewrite(path, body):
    try:
        data = json.loads(body)
    except ValueError:
        return body
    walk(data)
    if isinstance(data, dict) and isinstance(data.get("items"), list) and ("order_by=name" in path or "order_by=" not in path):
        data["items"].sort(key=lambda r: str(r.get("name", "")).lower() if isinstance(r, dict) else "")
    return json.dumps(data).encode()


# ---- drawing -------------------------------------------------------------------------------------------

FONTS = ["C:/Windows/Fonts/ariblk.ttf", "C:/Windows/Fonts/impact.ttf", "C:/Windows/Fonts/seguibl.ttf",
         "C:/Windows/Fonts/georgiab.ttf", "C:/Windows/Fonts/bahnschrift.ttf"]
SMALL = "C:/Windows/Fonts/segoeuib.ttf"


def font(path, size):
    try:
        return ImageFont.truetype(path, size)
    except OSError:
        return ImageFont.load_default()


def hsv(h, s, v):
    return tuple(int(c * 255) for c in colorsys.hsv_to_rgb(h % 1.0, s, v))


def gradient(w, h, top, bottom):
    img = Image.new("RGB", (1, h))
    for y in range(h):
        t = y / max(1, h - 1)
        img.putpixel((0, y), tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)))
    return img.resize((w, h))


def sprite(r, cell, colour, shade):
    """A small symmetric creature, the way old games drew them."""
    half, rows = 4, 8
    grid = [[r.random() < (.62 if 1 < y < 6 else .4) for _ in range(half)] for y in range(rows)]
    img = Image.new("RGBA", (half * 2 * cell, rows * cell), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    for y in range(rows):
        for x in range(half):
            if grid[y][x]:
                c = shade if (x + y) % 3 == 0 else colour
                for xx in (half - 1 - x, half + x):
                    d.rectangle([xx * cell, y * cell, xx * cell + cell - 1, y * cell + cell - 1], fill=c)
    eye = (255, 255, 255, 255)
    d.rectangle([(half - 2) * cell, 2 * cell, (half - 1) * cell - 1, 3 * cell - 1], fill=eye)
    d.rectangle([(half + 1) * cell, 2 * cell, (half + 2) * cell - 1, 3 * cell - 1], fill=eye)
    return img


def ridge(d, r, w, h, base, rough, colour):
    pts, x = [(0, h)], 0
    while x <= w:
        pts.append((x, base - r.random() * rough))
        x += w / 7.0
    pts += [(w, base - r.random() * rough), (w, h)]
    d.polygon(pts, fill=colour)


def wrap(d, text, f, width):
    lines, line = [], ""
    for word in text.split():
        t = (line + " " + word).strip()
        if d.textlength(t, font=f) <= width or not line:
            line = t
        else:
            lines.append(line); line = word
    return lines + [line]


def cover(rom_id, slug):
    r = rnd(rom_id, "c")
    h = 840
    w = int(h * (1.37 if slug in WIDE else 1.0 if slug in SQUARE else 5 / 7.0))
    hue = r.random()
    kind = r.randrange(4)
    img = gradient(w, h, hsv(hue, .75, .95), hsv(hue + .12, .85, .35))
    d = ImageDraw.Draw(img, "RGBA")
    if kind in (0, 3):                                   # a mountain evening
        d.ellipse([w * .58, h * .2, w * .58 + h * .22, h * .42], fill=hsv(hue + .5, .35, 1) + (235,))
        for _ in range(40):
            x, y = r.random() * w, r.random() * h * .45
            d.rectangle([x, y, x + 3, y + 3], fill=(255, 255, 255, 150))
        ridge(d, r, w, h, h * .62, h * .2, hsv(hue + .08, .6, .5))
        ridge(d, r, w, h, h * .78, h * .16, hsv(hue + .1, .7, .32))
        ridge(d, r, w, h, h * .93, h * .1, hsv(hue + .12, .8, .18))
    elif kind == 1:                                      # rays
        cx, cy = w / 2, h * .62
        for i in range(24):
            if i % 2:
                a0, a1 = i * 15, i * 15 + 15
                d.pieslice([cx - h, cy - h, cx + h, cy + h], a0, a1, fill=(255, 255, 255, 38))
    else:                                                # tiles
        s = w // 7 + 1
        for yy in range(0, h, s):
            for xx in range(0, w, s):
                if r.random() < .5:
                    d.rectangle([xx, yy, xx + s - 6, yy + s - 6], fill=hsv(hue + r.random() * .2, .6, .9) + (70,))
    name = NAMES.get(rom_id) or title(rom_id)
    size = int(h * .135)
    path = FONTS[r.randrange(len(FONTS))]
    while True:
        f = font(path, size)
        lines = wrap(d, name.upper() if r.random() < .5 else name, f, w * .86)
        if (len(lines) <= 3 and all(d.textlength(l, font=f) <= w * .9 for l in lines)) or size < 40:
            break
        size -= 6
    y = h * .07
    room = h * .9 - (y + len(lines) * size * 1.08) - h * .04       # between the title and the studio's strip
    cell = int(min(h / (22 if kind in (0, 3) else 19), room / 8))
    sp = sprite(r, cell, hsv(hue + .45, .75, 1) + (255,), hsv(hue + .5, .9, .7) + (255,))
    shadow = Image.new("RGBA", sp.size, (0, 0, 0, 0)); shadow.paste((0, 0, 0, 110), mask=sp.split()[3])
    sx, sy = (w - sp.width) // 2, int(h * .9 - sp.height - (h * .03 if kind in (0, 3) else room - sp.height) / 2)
    img.paste(shadow, (sx + cell // 2, sy + cell // 2), shadow)
    img.paste(sp, (sx, sy), sp)
    d = ImageDraw.Draw(img, "RGBA")
    for line in lines:
        x = (w - d.textlength(line, font=f)) / 2
        d.text((x, y), line, font=f, fill=(255, 255, 255, 255), stroke_width=max(4, size // 9), stroke_fill=hsv(hue + .12, .9, .16) + (255,))
        y += size * 1.08
    d.rectangle([0, h - h * .075, w, h], fill=(0, 0, 0, 120))
    fs = font(SMALL, int(h * .034))
    d.text((w * .05, h - h * .06), studio(rom_id).upper(), font=fs, fill=(255, 255, 255, 220))
    return img


def shot(rom_id, n):
    """A picture of the made-up game being played."""
    r = rnd(rom_id, "g%d" % n)
    w, h, t = 320, 240, 16
    hue = rnd(rom_id, "c").random()
    img = gradient(w, h, hsv(hue + .55, .45, .95), hsv(hue + .5, .3, 1))
    d = ImageDraw.Draw(img, "RGBA")
    ridge(d, r, w, h, h * .7, 50, hsv(hue + .08, .35, .8))
    ground, dark = hsv(hue + .25, .6, .55), hsv(hue + .25, .7, .35)
    tops = []
    x, level = 0, h - 3 * t
    while x < w:
        if r.random() < .25:
            level = min(h - 2 * t, max(h - 6 * t, level + r.choice([-t, t])))
        if r.random() > .1:
            d.rectangle([x, level, x + t - 1, h], fill=ground)
            d.rectangle([x, level, x + t - 1, level + 3], fill=hsv(hue + .3, .7, .8))
            d.rectangle([x, level + t, x + t - 1, level + t], fill=dark)
            tops.append((x, level))
        x += t
    for _ in range(3):
        px, py = r.randrange(2, w // t - 5) * t, r.randrange(4, 8) * t
        d.rectangle([px, py, px + 3 * t - 1, py + 7], fill=dark)
        d.ellipse([px + t, py - 14, px + t + 9, py - 5], fill=(255, 210, 60, 255))
    hero = sprite(rnd(rom_id, "c"), 3, hsv(hue + .45, .75, 1) + (255,), hsv(hue + .5, .9, .7) + (255,))
    foe = sprite(rnd(rom_id, "f"), 2, (240, 90, 110, 255), (170, 40, 70, 255))
    if tops:
        hx, hy = tops[len(tops) // 4]
        img.paste(hero, (hx, hy - hero.height), hero)
        for i in (2, 3):
            fx, fy = tops[min(len(tops) - 1, len(tops) * i // 4 + n)]
            img.paste(foe, (fx, fy - foe.height), foe)
    d = ImageDraw.Draw(img, "RGBA")
    d.rectangle([0, 0, w, 15], fill=(0, 0, 0, 140))
    fh = font("C:/Windows/Fonts/consolab.ttf", 11)
    d.text((6, 2), "SCORE %06d" % (r.randrange(10, 900) * 100), font=fh, fill=(255, 255, 255, 255))
    d.text((w - 96, 2), "LIVES x%d  %d-%d" % (r.randrange(1, 5), r.randrange(1, 9), r.randrange(1, 5)), font=fh, fill=(255, 255, 255, 255))
    return img.resize((w * 3, h * 3), Image.NEAREST)


def icon(slug):
    r = rnd(slug, "i")
    hue = r.random()
    img = Image.new("RGBA", (256, 256), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle([24, 64, 232, 192], 44, fill=hsv(hue, .55, .95) + (255,))
    d.rectangle([62, 116, 122, 140], fill=(255, 255, 255, 255)); d.rectangle([80, 98, 104, 158], fill=(255, 255, 255, 255))
    d.ellipse([150, 108, 178, 136], fill=(255, 255, 255, 255)); d.ellipse([182, 122, 210, 150], fill=(255, 255, 255, 255))
    return img


def fetch(path):
    q = urllib.request.Request(UP + path, headers={"Authorization": "Bearer " + TOKEN, "Accept": "application/json"})
    with urllib.request.urlopen(q, timeout=120) as r:
        return r.read(), r.headers.get("Content-Type", "application/json"), r.status


MIX = {}


def mixed(skip, n):
    """n games taken across the consoles, so a row shows more than one console. Read once, then kept."""
    if not MIX:
        plats = [p for p in json.loads(fetch("/api/platforms")[0]) if p.get("slug") in CONSOLES]
        for p in sorted(plats, key=lambda p: -p["rom_count"]):
            page = json.loads(fetch("/api/roms?platform_ids=%d&limit=6&offset=40&order_by=name&order_dir=asc" % p["id"])[0])
            MIX[p["slug"]] = page.get("items", [])
    out, i = [], skip
    order = ["ngc", "snes", "gb", "n64", "psx", "nes", "gba", "genesis", "nds", "dos", "amiga"]
    while len(out) < n and i < skip + 60:
        games = MIX.get(order[i % len(order)], [])
        k = i // len(order)
        if k < len(games):
            out.append(json.loads(json.dumps(games[k])))
        i += 1
    return out


def played(n, path=""):
    import datetime
    now = datetime.datetime.now(datetime.timezone.utc)
    games = mixed(0, n)
    one = re.search(r"platform_ids=(\d+)", path)
    if one:                                            # one console's own "continue playing"
        games = json.loads(json.dumps(MIX.get(PLATFORM_SLUG.get(int(one.group(1)), ""), [])[:5]))
    for i, g in enumerate(games):
        u = g.get("rom_user") if isinstance(g.get("rom_user"), dict) else {}
        u["last_played"] = (now - datetime.timedelta(hours=3 + i * 19)).isoformat()
        g["rom_user"] = u
    return games


def page(games):
    walk(games)
    return json.dumps({"items": games, "total": len(games), "limit": max(1, len(games)), "offset": 0,
                       "char_index": {}, "rom_id_index": [g["id"] for g in games]}).encode()


CACHE, LOCK = {}, threading.Lock()


def png(key, make):
    with LOCK:
        if key not in CACHE:
            b = io.BytesIO(); make().save(b, "PNG"); CACHE[key] = b.getvalue()
        return CACHE[key]


# ---- the server ----------------------------------------------------------------------------------------

class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def reply(self, code, body, kind="application/json"):
        if isinstance(body, (dict, list)):
            body = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        p = self.path
        m = re.search(r"/roms/(\d+)/(\d+)/cover/", p)
        if m:
            pid, rid = int(m.group(1)), int(m.group(2))
            return self.reply(200, png(("c", rid), lambda: cover(rid, PLATFORM_SLUG.get(pid, ""))), "image/png")
        m = re.search(r"/roms/(\d+)/(\d+)/screenshots/(\d+)", p)
        if m:
            rid, n = int(m.group(2)), int(m.group(3))
            return self.reply(200, png(("s", rid, n), lambda: shot(rid, n)), "image/png")
        m = re.match(r"/assets/platforms/([^.?]+)", p)
        if m:
            return self.reply(200, png(("i", m.group(1)), lambda: icon(m.group(1))), "image/png")
        if "socket.io" in p or p.startswith("/assets/romm/"):
            return self.reply(404, b"{}")
        if any(p.startswith(e) for e in EMPTY):
            return self.reply(200, [])
        try:
            if p.startswith("/api/roms?") and "offset=" not in p.replace("offset=0", ""):
                if "last_played" in p:
                    return self.reply(200, page(played(8, p)))
                if "favorite=true" in p:
                    return self.reply(200, page(mixed(22, 6)))
                if "order_by=created_at" in p:
                    return self.reply(200, page(mixed(11, 11)))
            body, kind, code = fetch(p)
        except urllib.error.HTTPError as e:
            return self.reply(e.code, e.read() or b"{}")
        except Exception as e:  # the real server is slow or away
            return self.reply(502, {"detail": str(e)})
        if "json" in kind:
            body = rewrite(p, body)
        print("GET", p[:110], code, len(body), flush=True)
        self.reply(code, body, kind)

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        if n:
            self.rfile.read(n)
        p = self.path
        print(self.command, p[:110], "(answered here)", flush=True)
        if p.startswith("/api/auth/device/init"):
            return self.reply(200, {"device_code": "demo-device", "user_code": "DEMO-1234", "verification_path": "/pair/device",
                                    "verification_path_complete": "/pair/device?user_code=DEMO-1234", "expires_in": 600, "interval": 3})
        if p.startswith("/api/auth/device/token"):
            return self.reply(200, {"access_token": "demo-token", "token_type": "bearer"})
        if p.startswith("/api/login"):
            # any made-up name and password: the first run offers no code (a phone page or typed sign-in only)
            body = b'{"msg": "Successfully logged in"}'
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Set-Cookie", "romm_session=demo-session; Path=/; HttpOnly")
            self.end_headers()
            self.wfile.write(body)
            return
        if p.startswith("/api/token"):
            return self.reply(401, {"detail": "The demo library signs in with a code or a made-up password only"})
        self.reply(200, {})

    do_PUT = do_DELETE = do_PATCH = do_POST


if __name__ == "__main__":
    if not UP or not TOKEN:
        sys.exit("Set ROMM_URL and ROMM_TOKEN_FILE first (see the top of this file).")
    print("Made-up library on port %d, reading from the server in ROMM_URL" % PORT, flush=True)
    ThreadingHTTPServer(("0.0.0.0", PORT), H).serve_forever()
