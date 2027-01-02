"""The contract: what Yosemite Arcade needs from a RomM server, asked of a server over HTTP.

    python tests/ui/contract.py                              the pretend server (mockromm.py), started here
    python tests/ui/contract.py http://host:port name pw     a real RomM, signed in as name / pw

The same checks run against both, so the pretend server the UI tests use can't promise the app something a real RomM
doesn't give. Against a real RomM it runs in GitHub Actions on RomM 5.4.1 and 5.5.x in Docker (.github/workflows/
contract.yml, tests/ui/contract/): a new, empty server made for the run, never anyone's own.

Two kinds of line:
    MUST   a field or answer the app can't work without. One missing fails the run.
    drift  a field recorded from RomM (tests/ui/shapes/) that this server doesn't send, or sends as another kind.
           Printed, never a failure: older and newer RomM differ in fields the app doesn't need.

It signs in the way the app does (password, then the device's own sign-in approved with it), reads, makes one
Favorites collection and puts one game in and out of it. Nothing else is written.
"""
import base64, json, os, sys, threading, urllib.error, urllib.request
from http.cookiejar import CookieJar

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import shapes  # noqa: E402

FAILED, DRIFT, CHECKED = [], [], [0]


class Server:
    def __init__(self, base):
        self.base = base.rstrip("/")
        self.jar = CookieJar()
        self.http = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(self.jar))
        self.token = None

    def call(self, method, path, body=None, auth=None, form=None):
        h = {"Accept": "application/json"}
        data = None
        if body is not None:
            data, h["Content-Type"] = json.dumps(body).encode(), "application/json"
        if form is not None:
            mark = "----contract"
            data = b"".join(("--%s\r\nContent-Disposition: form-data; name=\"%s\"\r\n\r\n%s\r\n" % (mark, k, v)).encode() for k, v in form.items()) + ("--%s--\r\n" % mark).encode()
            h["Content-Type"] = "multipart/form-data; boundary=" + mark
        if auth:
            h["Authorization"] = auth
        elif self.token:
            h["Authorization"] = "Bearer " + self.token
        for c in self.jar:                      # RomM wants its CSRF cookie back as a header on a change
            if c.name == "romm_csrftoken":
                h["x-csrftoken"] = c.value
        q = urllib.request.Request(self.base + path, data=data if data is not None else (b"" if method != "GET" else None), headers=h, method=method)
        try:
            with self.http.open(q, timeout=60) as r:
                raw, code = r.read(), r.status
        except urllib.error.HTTPError as e:
            raw, code = e.read(), e.code
        try:
            return code, json.loads(raw) if raw else None
        except ValueError:
            return code, None


def must(ok, what):
    CHECKED[0] += 1
    if not ok:
        FAILED.append(what)
        print("  MUST FAILED: " + what)
    return ok


def need(obj, where, fields):
    """obj has each field, of that kind. fields: {"name": str, "id": int, "list": list, "any": None}"""
    if not must(isinstance(obj, dict), "%s is not an object (%s)" % (where, type(obj).__name__)):
        return
    for f, kind in fields.items():
        if not must(f in obj, "%s has no %s" % (where, f)):
            continue
        if kind is not None and obj[f] is not None:
            must(isinstance(obj[f], kind), "%s.%s is %s, the app reads it as %s" % (where, f, type(obj[f]).__name__, kind.__name__))


def drift(name, got):
    """Fields of the recorded shape that this server's answer lacks or has as another kind."""
    want, have = shapes.keys(shapes.load(name)), shapes.keys(shapes.blank(got))
    for k, kind in sorted(want.items()):
        if kind in ("null", "map", "list"):
            continue
        if k not in have:
            # (a parent that is empty or null here says nothing about its fields)
            if any(p in have and have[p] in ("null", "list", "map") for p in parents(k)):
                continue
            DRIFT.append("%s: no %s" % (name, k))
        elif have[k] not in (kind, "null"):
            DRIFT.append("%s: %s is %s, recorded as %s" % (name, k, have[k], kind))


def parents(k):
    out, parts = [], k.replace("[]", ".[]").split(".")
    for i in range(1, len(parts)):
        p = ".".join(parts[:i]).replace(".[]", "[]")
        out += [p, p + "[]"]
    return out


def run(base, name, password):
    s = Server(base)
    print("Contract against %s" % base)

    # ---- before signing in ------------------------------------------------------------------------------
    code, hb = s.call("GET", "/api/heartbeat")
    must(code == 200, "the heartbeat answers without a sign-in (got %s)" % code)
    need(hb, "heartbeat", {"SYSTEM": dict, "FILESYSTEM": dict})
    need((hb or {}).get("SYSTEM"), "heartbeat.SYSTEM", {"VERSION": str})
    need((hb or {}).get("FILESYSTEM"), "heartbeat.FILESYSTEM", {"FS_PLATFORMS": list})
    version = ((hb or {}).get("SYSTEM") or {}).get("VERSION", "?")
    print("  RomM %s" % version)
    drift("heartbeat", hb)
    code, _ = s.call("GET", "/api/users/me")
    must(code in (401, 403), "who-am-I is refused without a sign-in (got %s): the app tells signed out from this" % code)

    # ---- signing in, as the app does --------------------------------------------------------------------
    wrong = base64.b64encode(("%s:%s" % (name, password + "-wrong")).encode()).decode()
    code, _ = s.call("POST", "/api/login", auth="Basic " + wrong)
    must(code in (401, 403), "a wrong password is refused (got %s)" % code)
    right = base64.b64encode(("%s:%s" % (name, password)).encode()).decode()
    code, _ = s.call("POST", "/api/login", auth="Basic " + right)
    must(code == 200, "the right name and password sign in (got %s)" % code)
    must(any(c.name == "romm_session" for c in s.jar), "signing in sets the romm_session cookie the website view uses")
    ask = {"client": "Yosemite Arcade", "client_device_identifier": "contract-test", "client_version": "0", "name": "Contract test", "platform": "android",
           "requested_scopes": ["me.read", "me.write", "roms.read", "platforms.read", "assets.read", "assets.write", "roms.user.read", "roms.user.write",
                                "collections.read", "collections.write"]}
    code, init = s.call("POST", "/api/auth/device/init", ask)
    must(code in (200, 201), "a device can ask for its own sign-in (got %s)" % code)
    need(init, "device init", {"device_code": str, "user_code": str})
    init = init or {}
    code, pend = s.call("GET", "/api/auth/device/pending/%s" % init.get("user_code"))
    must(code == 200, "the signed-in person can read the device's request (got %s)" % code)
    need(pend, "device pending", {"allowed_scopes": list})
    code, _ = s.call("POST", "/api/auth/device/approve", {"user_code": init.get("user_code"), "approved_scopes": (pend or {}).get("allowed_scopes") or ask["requested_scopes"]})
    must(code == 200, "the signed-in person can approve the device (got %s)" % code)
    code, tok = s.call("POST", "/api/auth/device/token", {"device_code": init.get("device_code")})
    must(code == 200, "an approved device gets its token (got %s)" % code)
    need(tok, "device token", {"access_token": str})
    s.jar.clear()                               # from here on: the device's own token only, as a TV after its first run
    s.token = (tok or {}).get("access_token")

    # ---- reading ----------------------------------------------------------------------------------------
    code, me = s.call("GET", "/api/users/me")
    must(code == 200, "the device's token answers who-am-I (got %s)" % code)
    need(me, "user", {"id": int, "username": str, "role": str, "oauth_scopes": list})
    drift("user", me)
    code, plats = s.call("GET", "/api/platforms")
    must(code == 200 and isinstance(plats, list), "the consoles list is a list (got %s)" % code)
    games = None
    if plats:
        need(plats[0], "platform", {"id": int, "slug": str, "fs_slug": str, "name": str, "display_name": str, "rom_count": int})
        drift("platforms", plats)
    code, page = s.call("GET", "/api/roms?limit=2&offset=0&order_by=name&order_dir=asc")
    must(code == 200, "the games list answers (got %s)" % code)
    need(page, "games page", {"items": list, "total": int})
    games = (page or {}).get("items") or []
    if games:
        g = games[0]
        need(g, "game in a list", {"id": int, "name": str, "platform_id": int, "platform_slug": str, "platform_display_name": str, "fs_name": str,
                                    "fs_name_no_ext": str, "fs_size_bytes": int, "summary": None, "path_cover_small": None, "path_cover_large": None,
                                    "regions": list, "languages": list, "metadatum": None, "rom_user": None})
        drift("roms", page)
        code, one = s.call("GET", "/api/roms/%d" % g["id"])
        must(code == 200, "one game answers by its id (got %s)" % code)
        need(one, "game", {"id": int, "name": str, "platform_id": int, "files": list, "merged_screenshots": list})
        drift("rom", one)
        # a server is told from another by its covers, asked for without a sign-in (Witness; RomM 5.6 names no consoles then)
        cover = (g.get("path_cover_small") or "").split("?")[0]
        must(bool(cover), "a game with a cover says where its small one is")
        try:
            path = cover if cover.startswith("/assets/") else "/assets/romm/resources/" + cover.lstrip("/")
            with urllib.request.urlopen(s.base + urllib.request.quote(path), timeout=30) as r:
                kind = r.headers.get("Content-Type", "")
        except urllib.error.HTTPError as e:
            kind = "answer %d" % e.code
        must(kind.startswith("image/"), "a cover is served without a sign-in (got %s)" % kind)
        code, found = s.call("GET", "/api/roms?search_term=%s&limit=5" % urllib.request.quote(g["name"][:4]))
        must(code == 200 and any(x["id"] == g["id"] for x in (found or {}).get("items", [])), "searching a game's first letters finds it")
        code, none = s.call("GET", "/api/roms?search_term=zzqqzzqq&limit=5")
        must(code == 200 and (none or {}).get("items") == [], "a search that matches nothing answers with an empty page")
        code, by = s.call("GET", "/api/roms?platform_ids=%d&limit=5" % g["platform_id"])
        must(code == 200 and (by or {}).get("items") and all(x["platform_id"] == g["platform_id"] for x in by["items"]), "platform_ids narrows the list to that console")
        code, saves = s.call("GET", "/api/saves?rom_id=%d" % g["id"])
        must(code == 200 and isinstance(saves, list), "a game's saves are a list (got %s)" % code)
        code, states = s.call("GET", "/api/states?rom_id=%d" % g["id"])
        must(code == 200 and isinstance(states, list), "a game's save states are a list (got %s)" % code)
    code, missing = s.call("GET", "/api/roms/999999999")
    must(code == 404, "a game that doesn't exist is a 404 (got %s)" % code)
    code, stats = s.call("GET", "/api/stats")
    must(code == 200, "the server's counts answer (got %s)" % code)
    need(stats, "stats", {"PLATFORMS": int, "ROMS": int})
    code, cfg = s.call("GET", "/api/config")
    must(code == 200 and isinstance(cfg, dict), "the server's config answers (got %s)" % code)
    code, cols = s.call("GET", "/api/collections")
    must(code == 200 and isinstance(cols, list), "collections are a list (got %s)" % code)

    # ---- a heart, as the app sets one --------------------------------------------------------------------
    fav = next((c for c in cols or [] if c.get("is_favorite")), None)
    if fav is None:
        code, fav = s.call("POST", "/api/collections?is_favorite=true&is_public=false", form={"name": "Favorites", "description": ""})
        must(code in (200, 201), "a first heart can make the Favorites collection (got %s)" % code)
    need(fav, "favorites collection", {"id": int, "is_favorite": bool, "rom_ids": list})
    if games and fav:
        gid = games[0]["id"]
        code, _ = s.call("POST", "/api/collections/%d/roms" % fav["id"], {"rom_ids": [gid]})
        must(code == 200, "a heart adds the game to Favorites (got %s)" % code)
        code, cols = s.call("GET", "/api/collections")
        must(any(c.get("is_favorite") and gid in c.get("rom_ids", []) for c in cols or []), "the hearted game is in Favorites when read back")
        code, _ = s.call("DELETE", "/api/collections/%d/roms" % fav["id"], {"rom_ids": [gid]})
        must(code == 200, "taking the heart off removes the game (got %s)" % code)
        code, cols = s.call("GET", "/api/collections")
        must(not any(c.get("is_favorite") and gid in c.get("rom_ids", []) for c in cols or []), "the game is out of Favorites when read back")

    print("  %d checks, %d failed, %d drift lines%s" % (CHECKED[0], len(FAILED), len(DRIFT), "" if games else "   (NO GAMES on this server: the game checks did not run)"))
    for line in DRIFT:
        print("  drift  " + line)
    return games


if __name__ == "__main__":
    if len(sys.argv) >= 4:
        games = run(sys.argv[1], sys.argv[2], sys.argv[3])
        need_games = "--games" in sys.argv
    else:
        import mockromm
        from http.server import ThreadingHTTPServer
        srv = ThreadingHTTPServer(("127.0.0.1", 0), mockromm.H)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        games = run("http://127.0.0.1:%d" % srv.server_address[1], "sam", mockromm.PASSWORD)
        need_games = True
    if need_games and not games:
        FAILED.append("no games to check")
    if FAILED:
        print("CONTRACT FAILED: %d" % len(FAILED))
        sys.exit(1)
    print("CONTRACT OK (%d checks)" % CHECKED[0])
