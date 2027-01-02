"""Makes the Docker RomM ready for contract.py: its first account, two made-up games, one scan.

    python tests/ui/contract/setup.py http://localhost:8080 name password

The games are files of zeros with invented names, made here; nothing real. The scan is asked for the way RomM's own
website asks (its socket, long-polling), with no metadata sources, so RomM lists the files under their names.
"""
import base64, json, os, sys, time, urllib.error, urllib.request
from http.cookiejar import CookieJar

HERE = os.path.dirname(os.path.abspath(__file__))


def files():
    for slug, names in (("gba", ["Pebble Quest (USA).gba", "Meadow Rally (USA).gba"]), ("snes", ["Juniper Kingdom (USA).sfc"])):
        d = os.path.join(HERE, "library", "roms", slug)
        os.makedirs(d, exist_ok=True)
        for n in names:
            with open(os.path.join(d, n), "wb") as f:
                f.write(bytes(4096))


def main(base, name, password):
    jar = CookieJar()
    http = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))

    def call(method, path, body=None, auth=None, raw=None, kind="application/json"):
        h = {"Accept": "application/json"}
        data = raw
        if body is not None:
            data, h["Content-Type"] = json.dumps(body).encode(), kind
        elif raw is not None:
            h["Content-Type"] = kind
        if auth:
            h["Authorization"] = auth
        for c in jar:
            if c.name == "romm_csrftoken":
                h["x-csrftoken"] = c.value
        q = urllib.request.Request(base + path, data=data if data is not None else (b"" if method != "GET" else None), headers=h, method=method)
        try:
            with http.open(q, timeout=60) as r:
                return r.status, r.read().decode("utf-8", "replace")
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode("utf-8", "replace")
        except Exception as e:
            return 0, str(e)

    for i in range(90):                         # RomM takes a while to come up (its database, its migrations)
        code, text = call("GET", "/api/heartbeat")
        if code == 200:
            break
        time.sleep(4)
    else:
        sys.exit("RomM never answered its heartbeat: %s %s" % (code, text[:200]))
    print("RomM", json.loads(text)["SYSTEM"]["VERSION"], "is up")

    code, text = call("POST", "/api/users", {"username": name, "password": password, "email": name + "@example.com", "role": "admin"})
    print("first account:", code, text[:160])
    if code not in (200, 201):
        sys.exit("could not make the first account")
    basic = base64.b64encode(("%s:%s" % (name, password)).encode()).decode()
    code, text = call("POST", "/api/login", auth="Basic " + basic)
    if code != 200:
        sys.exit("could not sign in: %s %s" % (code, text[:200]))

    # ---- one scan, over RomM's socket by long-polling (Engine.IO 4) -------------------------------------------
    sock = "/ws/socket.io/?EIO=4&transport=polling"
    code, text = call("GET", sock)
    if code != 200 or not text.startswith("0"):
        sys.exit("RomM's socket didn't open: %s %s" % (code, text[:200]))
    sid = "&sid=" + json.loads(text[1:])["sid"]
    print("socket open:", call("POST", sock + sid, raw=b"40", kind="text/plain;charset=UTF-8")[0], call("GET", sock + sid)[1][:80])
    scan = ["scan", {"platforms": [], "type": "quick", "roms_ids": [], "apis": []}]
    print("scan asked:", call("POST", sock + sid, raw=("42" + json.dumps(scan)).encode(), kind="text/plain;charset=UTF-8")[0])
    for i in range(60):
        code, text = call("GET", sock + sid)    # keeps the socket alive and shows the scan's own messages
        if code == 200 and text.strip() == "2":
            call("POST", sock + sid, raw=b"3", kind="text/plain;charset=UTF-8")
        elif code == 200:
            print("  socket:", text[:160].replace("\n", " "))
        code, stats = call("GET", "/api/stats")
        n = json.loads(stats).get("ROMS", 0) if code == 200 else 0
        if n >= 3 or "scan:done" in text:
            break
        time.sleep(2)
    print("games after the scan:", n)
    if n < 3:
        sys.exit("the scan listed %d of the 3 made-up games" % n)

    # ---- a cover for each game (two drawn bands): RomM has none without a metadata source --------------------
    sys.path.insert(0, os.path.dirname(HERE))
    from mockromm import png
    code, text = call("GET", "/api/roms?limit=10")
    for g in json.loads(text)["items"]:
        mark = "----contract"
        raw = ("--%s\r\nContent-Disposition: form-data; name=\"artwork\"; filename=\"c.png\"\r\nContent-Type: image/png\r\n\r\n" % mark).encode() + png(g["id"]) + ("\r\n--%s--\r\n" % mark).encode()
        print("cover for game %d:" % g["id"], call("PUT", "/api/roms/%d" % g["id"], raw=raw, kind="multipart/form-data; boundary=" + mark)[0])


if __name__ == "__main__":
    if len(sys.argv) == 2 and sys.argv[1] == "files":
        files()
    else:
        main(sys.argv[1].rstrip("/"), sys.argv[2], sys.argv[3])
