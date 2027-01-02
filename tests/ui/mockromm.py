"""A pretend RomM server with a made-up library, for the UI tests. No real server behind it, nothing to install.

    python tests/ui/mockromm.py [port]        (default 8098; on an emulator its address is http://10.0.2.2:8098)

It answers the parts of RomM's API the app uses, in RomM's own shapes: every answer starts from the blanked shape
in tests/ui/shapes/ (recorded from a real RomM by shapes.py) and is filled with invented consoles' games. So a field
RomM sends is a field this sends; contract.py checks the shapes against a real RomM.

Signing in: any name with the password "arcade" (anything else is refused, as RomM refuses a wrong password),
or "Approve with a code", accepted at once. The signed-in person is the name typed.

For the tests (never part of RomM):
    GET  /__mock/log            every request since the last clear: [{"method", "path", "user"}]
    POST /__mock/clear          forget the log
    POST /__mock/set  {...}     change how it behaves until the next reset:
                                  "down": true        every API call fails with 503
                                  "expired": true     the sign-in stops working (401), as an expired one does
                                  "version": "5.4.1"  what the heartbeat says
                                  "slow_ms": 1500     every API answer waits this long
                                  "stranger": true    another RomM at this address: other consoles, other covers
                                  "hidden": true      the heartbeat names no consoles without a sign-in (RomM 5.6)
    POST /__mock/reset          behaviour and log as at the start
"""
import base64, copy, hashlib, json, os, re, struct, sys, threading, time, zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit, parse_qs

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import shapes  # noqa: E402
import mockroom  # noqa: E402

PASSWORD = "arcade"
VERSION = "5.5.0"
NOW = "2026-12-01T12:00:00+00:00"

# slug -> (id, RomM's name for it, family, how many games)
CONSOLES = {"nes": (10, "Nintendo Entertainment System", "Nintendo", 14), "snes": (11, "Super Nintendo Entertainment System", "Nintendo", 12),
            "gba": (12, "Game Boy Advance", "Nintendo", 9), "psx": (13, "PlayStation", "Sony", 7)}
FIRST = ["Amber", "Boulder", "Cobalt", "Dusk", "Ember", "Fern", "Granite", "Hollow", "Indigo", "Juniper", "Kite", "Lantern",
         "Meadow", "Nimbus", "Otter", "Pebble", "Quill", "Ridge", "Sequoia", "Tundra", "Umber", "Velvet", "Willow", "Zephyr"]
SECOND = ["Run", "Quest", "Rally", "Odyssey", "Kingdom", "Circuit", "Trail", "Tactics", "Garden", "Voyage", "Dash", "Legends"]
GENRES = ["Platform", "Racing", "Puzzle", "Adventure", "Role-playing (RPG)", "Sport"]

STATE = {}
LOG, LOCK = [], threading.Lock()


def reset():
    STATE.clear()
    STATE.update({"down": False, "expired": False, "version": VERSION, "slow_ms": 0, "stranger": False, "hidden": False, "stream": "", "proxy": False, "room": False, "favorites": {}, "codes": {}, "revoked": set(), "devices": {}})
    with LOCK:
        del LOG[:]
    mockroom.reset()


def shape(name):
    return copy.deepcopy(shapes.load(name))


def item(name):
    """The blanked shape of one item of a list answer."""
    s = shape(name)
    s = s["items"] if isinstance(s, dict) and "items" in s else s
    return s[0]


def build_library():
    plats, games, rid = [], [], 100
    for slug, (pid, name, family, count) in CONSOLES.items():
        p = item("platforms")
        p.update({"id": pid, "slug": slug, "fs_slug": slug, "igdb_slug": slug, "name": name, "display_name": name, "custom_name": "",
                  "family_name": family, "family_slug": family.lower(), "category": "Console", "rom_count": count,
                  "is_identified": True, "created_at": NOW, "updated_at": NOW, "url_logo": "", "url": ""})
        plats.append(p)
        for i in range(count):
            rid += 1
            h = int(hashlib.md5(("%s%d" % (slug, i)).encode()).hexdigest(), 16)
            title = "%s %s" % (FIRST[h % len(FIRST)], SECOND[(h >> 8) % len(SECOND)]) + ("" if i < len(FIRST) else " II")
            g = item("roms")
            g.update({"id": rid, "platform_id": pid, "platform_slug": slug, "platform_fs_slug": slug, "platform_display_name": name,
                      "platform_custom_name": "", "name": title, "name_sort_key": title.lower(), "slug": title.lower().replace(" ", "-"),
                      "fs_name": title + " (USA)." + slug, "fs_name_no_ext": title + " (USA)", "fs_name_no_tags": title, "fs_extension": slug,
                      "fs_path": "roms/" + slug, "fs_size_bytes": 262144 + (h % 9) * 65536, "full_path": "roms/%s/%s (USA).%s" % (slug, title, slug),
                      "summary": "A made-up game for the tests: %s on the %s." % (title, name), "regions": ["USA"], "languages": ["En"],
                      "tags": [], "path_cover_small": "roms/%d/%d/cover/small.png" % (pid, rid), "path_cover_large": "roms/%d/%d/cover/big.png" % (pid, rid),
                      "url_cover": "", "merged_screenshots": ["roms/%d/%d/screenshots/0.png" % (pid, rid), "roms/%d/%d/screenshots/1.png" % (pid, rid)],
                      "has_file_on_disk": True, "has_simple_single_file": True, "is_identified": True, "created_at": NOW, "updated_at": NOW,
                      "youtube_video_id": None, "path_manual": None, "sibling_roms": [], "files": [], "alternative_names": []})
            g["metadatum"].update({"rom_id": rid, "genres": [GENRES[h % len(GENRES)]], "franchises": [], "collections": [], "companies": ["Pebble Works"],
                                   "publishers": ["Pebble Works"], "developers": ["Pebble Works"], "game_modes": ["Single player"], "age_ratings": [],
                                   "player_count": "1-2" if h % 3 == 0 else "1", "first_release_date": 631152000000 + (h % 3000) * 86400000,
                                   "average_rating": 60 + h % 35})
            g["rom_user"] = None
            games.append(g)
    return plats, games


PLAYED = (101, 116)   # the two games every person has played: one NES, one SNES
PLATFORMS, GAMES = build_library()
BY_ID = {g["id"]: g for g in GAMES}


def png(seed, w=240, h=320):
    """A small plain picture with two bands, coloured by seed: no picture library needed."""
    d = hashlib.md5(str(seed).encode()).digest()
    a, b = bytes(d[0:3]), bytes([255 - d[3], 255 - d[4], 255 - d[5]])
    rows = b"".join(b"\x00" + (a if y < h * 2 // 3 else b) * w for y in range(h))
    def chunk(t, c): return struct.pack(">I", len(c)) + t + c + struct.pack(">I", zlib.crc32(t + c) & 0xffffffff)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows, 6)) + chunk(b"IEND", b"")


PICS = {}


def user(name):
    u = shape("user")
    u.update({"id": 7, "username": name, "enabled": True, "role": "user", "has_password": True, "avatar_path": "", "created_at": NOW, "updated_at": NOW,
              "last_login": NOW, "last_active": NOW, "oauth_scopes": ["me.read", "me.write", "roms.read", "platforms.read", "assets.read", "assets.write",
                                                                       "roms.user.read", "roms.user.write", "collections.read", "collections.write", "devices.read", "devices.write"]})
    return u


def personal(g, name):
    """A game as that person sees it: their favourite mark and when they last played it."""
    g = copy.deepcopy(g)
    ru = shape("rom")["rom_user"]
    ru.update({"id": g["id"], "rom_id": g["id"], "user_id": 7, "created_at": NOW, "updated_at": NOW, "is_main_sibling": True,
               "last_played": "2026-11-30T20:00:00+00:00" if g["id"] in PLAYED else None})
    g["rom_user"] = ru
    return g


def favorites(name):
    return STATE["favorites"].setdefault(name, [103])


def page(games, q, name):
    limit = int((q.get("limit") or ["50"])[0] or 50)
    offset = int((q.get("offset") or ["0"])[0] or 0)
    p = shape("roms")
    p.update({"items": [personal(g, name) for g in games[offset:offset + limit]], "total": len(games), "limit": limit, "offset": offset,
              "char_index": {}, "rom_id_index": [g["id"] for g in games]})
    return p


def roms(q, name):
    games = list(GAMES)
    ids = [int(x) for v in q.get("platform_ids", []) for x in v.split(",") if x.strip().isdigit()]
    if ids:
        games = [g for g in games if g["platform_id"] in ids]
    only = [int(x) for v in q.get("rom_ids", []) for x in v.split(",") if x.strip().isdigit()]
    if only:
        games = [g for g in games if g["id"] in only]
    term = (q.get("search_term") or [""])[0].strip().lower()
    if term:
        games = [g for g in games if term in g["name"].lower()]
    if (q.get("favorite") or [""])[0] == "true" or q.get("collection_id"):
        games = [g for g in games if g["id"] in favorites(name)]
    for key, field in (("genres", "genres"), ("genre", "genres")):
        want = [x for v in q.get(key, []) for x in v.split(",") if x]
        if want:
            games = [g for g in games if set(want) & set(g["metadatum"][field])]
    order, way = (q.get("order_by") or ["name"])[0], (q.get("order_dir") or ["asc"])[0]
    if order == "last_played" or (q.get("last_played") or [""])[0] == "true":
        games = [g for g in games if g["id"] in PLAYED]
    if order == "last_played":
        pass
    elif order in ("created_at", "id"):
        games.sort(key=lambda g: g["id"])
    else:
        games.sort(key=lambda g: g["name_sort_key"])
    if way == "desc":
        games.reverse()
    return page(games, q, name)


def collections(name):
    c = item("collections")
    ids = favorites(name)
    c.update({"id": 1, "name": "Favorites", "description": "", "rom_ids": ids, "rom_count": len(ids), "is_favorite": True, "is_public": False,
              "user_id": 7, "owner_username": name, "created_at": NOW, "updated_at": NOW, "url_cover": "",
              "path_covers_small": [BY_ID[i]["path_cover_small"] for i in ids if i in BY_ID], "path_covers_large": [BY_ID[i]["path_cover_large"] for i in ids if i in BY_ID]})
    return [c]


def heartbeat(name=None):
    h = shape("heartbeat")
    h["SYSTEM"].update({"VERSION": STATE["version"], "SHOW_SETUP_WIZARD": False})
    plats = ["amiga", "atari2600", "colecovision", "msx"] if STATE.get("stranger") else list(CONSOLES)
    if STATE.get("hidden") and not name:
        plats = []
    h["FILESYSTEM"].update({"FS_PLATFORMS": plats, "FS_PLATFORM_SLUGS": {s: s for s in plats}})
    h["EMULATION"].update({"DISABLE_EMULATOR_JS": True, "DISABLE_RUFFLE_RS": True})
    h["FRONTEND"].update({"DISABLE_USERPASS_LOGIN": False})
    h["OIDC"].update({"ENABLED": False})
    return h


class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def who(self):
        """The signed-in name, from the sign-in token or the website's cookie; None when there is none."""
        if STATE["expired"]:
            return None
        a = self.headers.get("Authorization", "")
        if a.startswith("Bearer mock-token-"):
            return None if a[len("Bearer "):] in STATE.get("revoked", ()) else a[len("Bearer mock-token-"):]
        m = re.search(r"romm_session=mock-session-([^;]+)", self.headers.get("Cookie", ""))
        return m.group(1) if m else None

    def room(self):
        """The hangout room on this pretend server: off, on, or "refuse"; "room_at" (port -> mode) sets one server's."""
        return STATE.get("room_at", {}).get(self.server.server_address[1], STATE["room"])

    def reply(self, code, body, kind="application/json", cookie=None):
        if isinstance(body, (dict, list)):
            body = json.dumps(body).encode()
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        if cookie:
            self.send_header("Set-Cookie", cookie)
        self.end_headers()
        self.wfile.write(body)

    def handle_any(self):
        n = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(n) if n else b""
        u = urlsplit(self.path)
        p, q, m = u.path, parse_qs(u.query, keep_blank_values=True), self.command
        try:
            body = json.loads(raw) if raw[:1] in (b"{", b"[") else {}
        except ValueError:
            body = {}

        # ---- the tests' own switches --------------------------------------------------------------------
        if p == "/__mock/log":
            with LOCK:
                return self.reply(200, list(LOG))
        if p == "/__mock/clear":
            with LOCK:
                del LOG[:]
            return self.reply(200, {})
        if p == "/__mock/reset":
            reset()
            return self.reply(200, {})
        if p == "/__mock/set":
            STATE.update({k: v for k, v in body.items() if k in ("down", "expired", "version", "slow_ms", "stranger", "hidden", "stream", "proxy", "room")})
            return self.reply(200, {k: STATE[k] for k in ("down", "expired", "version", "slow_ms", "stranger", "hidden", "stream", "proxy", "room")})

        name = self.who()
        with LOCK:
            LOG.append({"method": m, "path": self.path, "user": name})

        # ---- pictures: any picture path gets a small drawn one ---------------------------------------------
        if re.search(r"\.(png|jpg|jpeg|webp|svg|ico)$", p):
            k = ("other " if STATE["stranger"] else "") + p
            if k not in PICS:
                wide = "screenshots" in p
                PICS[k] = png(k, 320 if wide else 240, 240 if wide else 320)
            return self.reply(200, PICS[k], "image/png")
        if not p.startswith("/api/"):
            if self.room() and p.startswith("/netplay/socket.io"):
                return mockroom.serve(self)   # the hangout room, with Sam in it (mockroom.py)
            if "socket.io" in p or p.startswith("/ws") or p.startswith("/netplay"):
                return self.reply(404, {"detail": "Not Found"})
            # a proxy in front of the stream seats (STATE proxy) answers a seat's path itself: no game's token, 401.
            # Without one this is RomM's own port, which answers every path it doesn't know with its website.
            if STATE["proxy"] and re.match(r"/streaming\d*/", p):
                return self.reply(401, b"Unauthorized", "text/plain")
            # RomM's website: one small page, so the website view has something to show
            return self.reply(200, b"<!doctype html><html><head><title>RomM</title></head><body><div id=\"app\">Pretend RomM</div></body></html>", "text/html")

        if STATE["slow_ms"]:
            time.sleep(STATE["slow_ms"] / 1000.0)
        if STATE["down"]:
            return self.reply(503, {"detail": "The pretend server is switched to down"})
        if p == "/api/heartbeat":
            return self.reply(200, heartbeat(name))

        # ---- signing in -----------------------------------------------------------------------------------
        if p == "/api/login" and m == "POST":
            try:
                typed, pw = base64.b64decode(self.headers.get("Authorization", "")[6:]).decode().split(":", 1)
            except Exception:
                typed, pw = "", ""
            if not typed or pw != PASSWORD:
                return self.reply(401, {"detail": "Incorrect username or password"})
            return self.reply(200, {"msg": "Successfully logged in"}, cookie="romm_session=mock-session-%s; Path=/; HttpOnly" % typed)
        if p == "/api/auth/device/init" and m == "POST":
            n = len(STATE["codes"]) + 1
            code = {"device_code": "mock-device-%d" % n, "user_code": "MOCK-%04d" % n, "approved": None, "ask": body}
            STATE["codes"][code["device_code"]] = code
            return self.reply(201, {"device_code": code["device_code"], "user_code": code["user_code"], "verification_path": "/pair/device",
                                    "verification_path_complete": "/pair/device?user_code=" + code["user_code"], "expires_in": 600, "interval": 2})
        if p == "/api/auth/device/token" and m == "POST":
            code = STATE["codes"].get(body.get("device_code"))
            if not code:
                return self.reply(404, {"detail": "Unknown device code"})
            # approved by the person who typed a password; a code nobody approved is taken as "sam" at once
            who = code["approved"] or "sam"
            STATE["revoked"].discard("mock-token-" + who)  # a new sign-in's token is good again
            STATE["devices"][code["ask"].get("client_device_identifier", "")] = who
            return self.reply(200, {"access_token": "mock-token-" + who, "token_type": "bearer", "device_id": "mock-device", "expires_in": 31536000,
                                    "scopes": user(who)["oauth_scopes"]})
        if p == "/api/logout":
            return self.reply(200, {"msg": "Successfully logged out"}, cookie="romm_session=; Path=/; Max-Age=0")

        if name is None:
            return self.reply(401 if not STATE["expired"] else 401, {"detail": "Not authenticated"})

        m_pending = re.match(r"/api/auth/device/pending/(.+)$", p)
        if m_pending:
            code = next((c for c in STATE["codes"].values() if c["user_code"] == m_pending.group(1)), None)
            if not code:
                return self.reply(404, {"detail": "Unknown code"})
            ask = code["ask"]
            return self.reply(200, {"allowed_scopes": user(name)["oauth_scopes"], "requested_scopes": ask.get("requested_scopes", []), "client": ask.get("client", ""),
                                    "client_device_identifier": ask.get("client_device_identifier", ""), "client_version": ask.get("client_version", ""),
                                    "name": ask.get("name", ""), "platform": ask.get("platform", ""), "expires_at": NOW})
        if p == "/api/auth/device/approve" and m == "POST":
            code = next((c for c in STATE["codes"].values() if c["user_code"] == body.get("user_code")), None)
            if not code:
                return self.reply(404, {"detail": "Unknown code"})
            code["approved"] = name
            return self.reply(200, {"device_id": "mock-device", "device_name": body.get("device_name", "")})

        # ---- this person's devices and tokens (signing out revokes them) --------------------------------------
        if p == "/api/devices" and m == "GET":
            return self.reply(200, [{"id": "mock-device-" + name, "user_id": user(name)["id"], "name": "Yosemite Arcade", "client_device_identifier": ident}
                                    for ident, who in STATE["devices"].items() if who == name])
        if p == "/api/client-tokens" and m == "GET":
            return self.reply(200, [{"id": 1, "name": "Yosemite Arcade", "scopes": [], "expires_at": None, "last_used_at": NOW, "created_at": NOW,
                                     "user_id": user(name)["id"], "device_id": "mock-device-" + name}])
        if re.match(r"/api/client-tokens/\d+$", p) and m == "DELETE":
            a = self.headers.get("Authorization", "")
            if a.startswith("Bearer "):
                STATE["revoked"].add(a[len("Bearer "):])
            return self.reply(204, b"")

        # ---- the library ----------------------------------------------------------------------------------
        if p == "/api/users/me":
            return self.reply(200, user(name))
        if p == "/api/users":
            return self.reply(200, [user(name)])
        if p == "/api/platforms":
            return self.reply(200, PLATFORMS)
        mp = re.match(r"/api/platforms/(\d+)$", p)
        if mp:
            hit = [x for x in PLATFORMS if x["id"] == int(mp.group(1))]
            return self.reply(200, hit[0]) if hit else self.reply(404, {"detail": "Platform not found"})
        if p == "/api/roms" and m == "GET":
            return self.reply(200, roms(q, name))
        if p == "/api/roms/filter-values":
            f = shape("filter_values")
            f.update({"genres": sorted(GENRES), "player_counts": ["1", "1-2"], "regions": ["USA"], "platforms": [x["id"] for x in PLATFORMS]})
            return self.reply(200, f)
        if re.match(r"/api/roms/\d+/similar$", p):
            return self.reply(200, [])
        mr = re.match(r"/api/roms/(\d+)$", p)
        if mr and m == "GET":
            g = BY_ID.get(int(mr.group(1)))
            if not g:
                return self.reply(404, {"detail": "Rom not found"})
            full = shape("rom")
            full.update(personal(g, name))
            full.update({"all_user_saves": [], "all_user_states": [], "all_user_screenshots": [], "all_user_notes": [], "files": []})
            return self.reply(200, full)
        if p == "/api/stats":
            s = shape("stats")
            s.update({"PLATFORMS": len(PLATFORMS), "ROMS": len(GAMES)})
            return self.reply(200, s)
        if p == "/api/config":
            return self.reply(200, shape("config"))
        if p == "/api/collections" and m == "GET":
            return self.reply(200, collections(name))
        if re.match(r"/api/collections/\d+/roms$", p) and m in ("POST", "DELETE"):
            # a heart on a game: RomM adds or takes the ids it is sent
            mine = favorites(name)
            for i in body.get("rom_ids", []):
                if m == "POST" and i not in mine:
                    mine.append(i)
                if m == "DELETE" and i in mine:
                    mine.remove(i)
            return self.reply(200, collections(name)[0])
        if p == "/api/collections" and m == "POST":
            return self.reply(200, collections(name)[0])
        mc = re.match(r"/api/collections/(\d+)$", p)
        if mc and m == "GET":
            return self.reply(200, collections(name)[0])
        if p.startswith("/api/collections/"):
            return self.reply(200, [])
        if p == "/api/streaming/config":
            s = shape("streaming_config")
            s.update({"enabled": False, "containers": [], "emulator_labels": {}})
            if STATE["stream"]:  # one stream seat for the PlayStation (no pictures: a game starts and never gets past it)
                s.update({"enabled": True, "containers": [{"platform": "psx", "label": "psx-1", "emulator": "duckstation",
                                                           "container": "psx-1", "capabilities": {}}], "emulator_labels": {"psx": "DuckStation"}})
            return self.reply(200, s)
        # ---- streaming (STATE stream: "" none; "starting" the game starts for ever; "refused" RomM stops accepting
        # this device after the claim) ----
        if STATE["stream"] and p.startswith("/api/streaming/states/"):
            return self.reply(200, {"native": [], "pickable": []})
        if STATE["stream"] and m == "POST" and p == "/api/streaming/sessions":
            return self.reply(202, {"claimed_at": "2026-12-16T12:00:00Z", "container": "psx-1", "label": "psx-1",
                                    "platform": "psx", "rom_name": "game"})
        if STATE["stream"] and m == "GET" and re.match(r"/api/streaming/sessions/[^/]+/status", p):
            if STATE["stream"] == "refused":
                return self.reply(401, {"detail": "Not authenticated"})
            return self.reply(200, {"status": "starting", "host": None, "extraction_phase": "extracting", "termination": None})
        if STATE["stream"] and m == "GET" and p == "/api/streaming/sessions":
            return self.reply(200, {"sessions": []})
        if STATE["stream"] and m == "DELETE" and p.startswith("/api/streaming/sessions"):
            return self.reply(200, {})
        if p == "/api/recommendations":
            return self.reply(200, [])
        if p.startswith("/api/netplay/list"):
            return self.reply(200, mockroom.listing(self.room()) if self.room() else {})
        if m == "GET" and re.match(r"/api/(saves|states|notifications|activity|play-sessions|streaming/sessions|firmware|screenshots)", p):
            return self.reply(200, [])
        if m == "GET":
            return self.reply(404, {"detail": "Not Found"})
        return self.reply(200, {})

    do_GET = do_POST = do_PUT = do_DELETE = do_PATCH = handle_any


reset()

if __name__ == "__main__":
    PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8098
    print("Pretend RomM on port %d: %d consoles, %d made-up games (password: %s)" % (PORT, len(PLATFORMS), len(GAMES), PASSWORD), flush=True)
    ThreadingHTTPServer(("0.0.0.0", PORT), H).serve_forever()
