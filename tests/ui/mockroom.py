"""The pretend RomM's hangout room: RomM's netplay socket (socket.io over a websocket), with one other person in it.

The app keeps a room on RomM's netplay socket ("the hangout", Hangout.java) where everyone with Yosemite Arcade open
says "here", sends messages and runs parties. This plays RomM's part (list the room, let the app join, relay its
messages) and one other person's: Alex, on another device, who says "here", and joins a party he is invited to.

What the app sent is kept in HEARD, so a test can wait for it; say() has Alex send the app something.
Only what the app uses is spoken: engine.io open / ping / pong, socket.io connect, events with and without an answer.
"""
import base64, hashlib, json, os, re, struct, threading, time, uuid

GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
NAME = "Yosemite Arcade hangout · "     # Hangout.NAME: the room the app looks for
ROOM, PASSWORD = "arcadetv-pretend-room", "pretend"
YOUNGER = ROOM + "-younger"             # a second hangout, opened later (its id sorts after ROOM's)
ALEX = {"name": "Alex", "key": "Alex#pretend", "sid": "sid-alex"}

_v = re.search(r'VERSION = "([^"]+)"', open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "java",
                                                       "com", "yosemite", "arcade", "BuildInfo.java"), encoding="utf-8").read())
VERSION = _v.group(1) if _v else "0.0.0"   # Alex runs the same version as the app

LOCK = threading.Lock()
CONNS = []      # the app's open connections
HEARD = []      # what the app sent: {"to": sid or "*", "type": ..., "body": {...}}
JOINS = True    # Alex joins a party he is invited to
JOINED = []     # the rooms the app asked to join, in order
OPENED = []     # the rooms the app asked to open


def reset():
    global JOINS
    JOINS = True
    with LOCK:
        del HEARD[:]
        del JOINED[:]
        del OPENED[:]
        for c in list(CONNS):
            c.close()
        del CONNS[:]


def listing(mode=True):
    """RomM's /api/netplay/list: the one room. mode "refuse": none, and RomM won't let this sign-in open one (it opens
    rooms only for its website sign-in): Play together then asks for that sign-in."""
    if mode == "refuse":
        return {}
    # RomM 5.6 lets 16 players into a room and leaves a full room out of this list (seen on 5.6.0-alpha.1):
    # "full": the room is there, full, and not listed; "younger": the same, and a second, younger one is listed
    if mode == "full":
        return {}
    if mode == "younger":
        return {YOUNGER: {"room_name": NAME + PASSWORD, "game_id": "0", "current": 1, "max": 16}}
    return {ROOM: {"room_name": NAME + PASSWORD, "game_id": "0", "current": len(CONNS) + 1, "max": 200}}


def heard(kind, to_alex=None):
    with LOCK:
        return [h for h in HEARD if h["type"] == kind and (to_alex is None or (h["to"] == ALEX["sid"]) == to_alex)]


def say(kind, body=None):
    """Alex sends this to the app, privately (RomM names Alex as the sender)."""
    for c in list(CONNS):
        c.from_alex(kind, body or {})


def users():
    u = {ALEX["key"]: {"socketId": ALEX["sid"], "player_name": ALEX["name"]}}
    for c in list(CONNS):
        if c.key:
            u[c.key] = {"socketId": c.sid, "player_name": c.name}
    return u


class Conn:
    def __init__(self, h):
        self.h, self.sid, self.key, self.name, self.open = h, "sid-app-" + uuid.uuid4().hex[:8], "", "", True
        self.wlock = threading.Lock()

    # ---- the websocket ------------------------------------------------------------------------------------------
    def send(self, text):
        data = text.encode("utf-8")
        n = len(data)
        head = b"\x81" + (bytes([n]) if n < 126 else b"\x7e" + struct.pack(">H", n) if n < 65536 else b"\x7f" + struct.pack(">Q", n))
        try:
            with self.wlock:
                self.h.wfile.write(head + data)
                self.h.wfile.flush()
        except Exception:
            self.open = False

    def read(self):
        r = self.h.rfile
        b = r.read(2)
        if len(b) < 2:
            return None
        op, n, masked = b[0] & 0x0F, b[1] & 0x7F, b[1] & 0x80
        if n == 126:
            n = struct.unpack(">H", r.read(2))[0]
        elif n == 127:
            n = struct.unpack(">Q", r.read(8))[0]
        mask = r.read(4) if masked else b"\0\0\0\0"
        data = bytes(x ^ mask[i % 4] for i, x in enumerate(r.read(n)))
        if op == 8:
            return None
        if op == 9:
            with self.wlock:
                self.h.wfile.write(b"\x8a" + bytes([len(data)]) + data)
            return ""
        return data.decode("utf-8", "replace") if op in (1, 0) else ""

    def close(self):
        self.open = False
        try:
            self.h.connection.close()
        except Exception:
            pass

    # ---- socket.io ----------------------------------------------------------------------------------------------
    def run(self):
        self.send("0" + json.dumps({"sid": self.sid, "upgrades": [], "pingInterval": 25000, "pingTimeout": 20000, "maxPayload": 1000000}))
        threading.Thread(target=self.beat, daemon=True).start()
        while self.open:
            t = self.read()
            if t is None:
                break
            if t:
                self.text(t)
        self.open = False
        with LOCK:
            if self in CONNS:
                CONNS.remove(self)

    def beat(self):
        """RomM pings every 25 s; Alex says "here" every minute (else the app counts him gone after 2.5)."""
        n = 0
        while self.open:
            time.sleep(5)
            n += 1
            if n % 4 == 0:
                self.send("2")
            if n % 10 == 0 and self.key:
                self.from_alex("here", here(False))

    def text(self, t):
        if t == "3":
            return
        if t.startswith("40"):
            self.send("40" + json.dumps({"sid": self.sid}))
            return
        if not t.startswith("42"):
            return
        m = re.match(r"42(\d*)(.*)", t, re.S)
        ack, a = m.group(1), json.loads(m.group(2))
        ev, data = a[0], (a[1] if len(a) > 1 else None)
        if ev == "join-room":
            x = (data or {}).get("extra", {})
            JOINED.append(x.get("sessionid", ""))
            if self.h.room() == "full":          # (RomM's words for it)
                self.send("43" + ack + json.dumps(["Room is full"]))
                return
            if self.h.room() == "refuse":        # (no room on this server: one the app kept from before is gone)
                self.send("43" + ack + json.dumps(["Room not found"]))
                return
            self.key, self.name = x.get("userid", ""), x.get("player_name", "")
            with LOCK:
                if self not in CONNS:
                    CONNS.append(self)
            self.send("43" + ack + json.dumps([None, users()]))
            self.from_alex("here", here(True))
            return
        if ev == "open-room":
            OPENED.append(((data or {}).get("extra") or {}).get("sessionid", ""))
        if ack:   # anything else that waits for an answer: open-room (refused, as RomM does for a token sign-in)
            self.send("43" + ack + json.dumps(["Not allowed to open a room"]))
            return
        if ev == "data-message" and isinstance(data, dict):
            self.heard("*", data)
            if data.get("type") == "here" and data.get("ask"):
                self.from_alex("here", here(False))
        elif ev == "webrtc-signal" and isinstance(data, dict) and isinstance(data.get("offer"), dict):
            body = data["offer"]
            self.heard(data.get("target", ""), body)
            if data.get("target") == ALEX["sid"]:
                self.to_alex(body)

    def heard(self, to, body):
        with LOCK:
            HEARD.append({"to": to, "type": body.get("type", ""), "body": body})

    # ---- Alex --------------------------------------------------------------------------------------------------
    def to_alex(self, m):
        kind = m.get("type")
        if kind == "here" and m.get("ask"):
            self.from_alex("here", here(False))
        elif kind == "party-invite" and JOINS:
            pid = m.get("pid", "")
            threading.Timer(1.0, lambda: self.from_alex("party-join", {"pid": pid})).start()

    def from_alex(self, kind, body):
        if not self.open:
            return
        m = dict(body)
        m.update({"arcade": 1, "id": uuid.uuid4().hex[:10], "type": kind, "from": ALEX["name"], "fromKey": ALEX["key"],
                  "at": int(time.time() * 1000), "to": [self.name] if kind != "here" else "*"})
        self.send("42" + json.dumps(["webrtc-signal", {"sender": ALEX["sid"], "offer": m}]))


def here(ask):
    return {"ask": ask, "hidden": False, "v": VERSION, "beats": True, "got": True}


def serve(h):
    """The request is RomM's netplay socket: answer the websocket handshake, then speak socket.io until it closes."""
    k = h.headers.get("Sec-WebSocket-Key", "")
    h.protocol_version = "HTTP/1.1"   # (an HTTP/1.0 status line is refused by a websocket client)
    h.send_response(101, "Switching Protocols")
    h.send_header("Upgrade", "websocket")
    h.send_header("Connection", "Upgrade")
    h.send_header("Sec-WebSocket-Accept", base64.b64encode(hashlib.sha1((k + GUID).encode()).digest()).decode())
    h.end_headers()
    h.wfile.flush()
    h.close_connection = True
    try:
        Conn(h).run()
    except Exception as e:   # (said, not hidden: a test that waits on the room then says why it never came)
        print("pretend room: connection ended: %r" % e, flush=True)
