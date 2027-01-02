"""What the UI tests are written with: a device driven over adb, and the pretend RomM running beside the tests.

A test never sleeps for a fixed time and never looks at pixels. It presses (a TV's remote keys, a phone's taps),
then waits until the screen SAYS something (uiautomator's text of the window in front) or the pretend server SAW
something (its request log). So a slow emulator makes a test slower, not wrong.
"""
import json, os, re, subprocess, sys, threading, time
import xml.etree.ElementTree as ET
from http.server import ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import mockromm  # noqa: E402

PKG = "com.yosemite.arcade"
for _o in (sys.stdout, sys.stderr):   # a Windows console is not UTF-8 by itself; the app's text is
    try: _o.reconfigure(encoding="utf-8", errors="replace")
    except Exception: pass
OUT = os.path.join(HERE, "out")
ADB = os.environ.get("ADB", "adb")


class Failed(Exception):
    pass


class Mock:
    """The pretend RomM, in this process: its switches and its log are read directly."""

    def __init__(self, port=8098):
        self.port = port
        self.server = ThreadingHTTPServer(("0.0.0.0", port), mockromm.H)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    address = property(lambda self: "10.0.2.2:%d" % self.port)   # this PC, as an emulator reaches it

    def reset(self):
        mockromm.reset()

    def set(self, **how):
        mockromm.STATE.update(how)

    def clear(self):
        with mockromm.LOCK:
            del mockromm.LOG[:]

    def seen(self, part, method=None):
        """The requests so far whose path contains part."""
        with mockromm.LOCK:
            return [r for r in mockromm.LOG if part in r["path"] and (method is None or r["method"] == method)]


class Node:
    def __init__(self, el, parent):
        a = el.attrib
        self.text = a.get("text", "") or a.get("content-desc", "")
        self.focused = a.get("focused") == "true"
        self.checked = a.get("checked") == "true"
        self.clickable = a.get("clickable") == "true"
        self.cls = a.get("class", "")
        m = re.match(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", a.get("bounds", ""))
        self.box = tuple(int(x) for x in m.groups()) if m else (0, 0, 0, 0)
        self.parent, self.kids = parent, []

    @property
    def mid(self):
        return ((self.box[0] + self.box[2]) // 2, (self.box[1] + self.box[3]) // 2)

    def all(self):
        yield self
        for k in self.kids:
            for n in k.all():
                yield n

    def words(self):
        return " | ".join(n.text for n in self.all() if n.text)

    def tappable(self):
        """It, or what it sits in, takes a tap (a button's words are a child of the button)."""
        n = self
        while n is not None:
            if n.clickable:
                return True
            n = n.parent
        return False

    def inside(self, other):
        return self.box[0] >= other.box[0] and self.box[1] >= other.box[1] and self.box[2] <= other.box[2] and self.box[3] <= other.box[3]


class Screen:
    def __init__(self, xml):
        self.nodes = []
        try:
            root = ET.fromstring(xml)
        except ET.ParseError:
            root = None

        def walk(el, parent):
            n = Node(el, parent)
            if parent:
                parent.kids.append(n)
            self.nodes.append(n)
            for c in el:
                walk(c, n)
        if root is not None:
            for c in root:
                walk(c, None)
        self.texts = [n.text for n in self.nodes if n.text]

    def has(self, text):
        return any(text.lower() in t.lower() for t in self.texts)

    def find(self, text, exact=False, tap=False):
        t = text.lower()
        hits = [n for n in self.nodes if n.text and (n.text.lower() == t if exact else t in n.text.lower())]
        if not hits:
            return None
        # the shortest text that holds it: "Search" the tab, not "Search again" the link. For a tap, of those the
        # one that takes taps, and the lowest: "Sign in" the button, not "Sign in" the heading above the form
        if tap:
            return min(hits, key=lambda n: (len(n.text), not n.tappable(), -n.box[1]))
        return min(hits, key=lambda n: len(n.text))

    @property
    def focus(self):
        f = [n for n in self.nodes if n.focused]
        return f[-1] if f else None

    def focus_words(self):
        f = self.focus
        return f.words() if f else ""


def door(extras):
    """The debug test hooks (extras) come in by DebugStart, the door only adb can open; a plain start by StartActivity."""
    return ".DebugStart" if extras else ".StartActivity"


class Device:
    """One emulator or device. kind: "tv" (remote keys) or "phone" (taps)."""

    def __init__(self, serial, kind=None):
        self.serial = serial
        self.ended = set()   # process numbers of the app that the tests stopped themselves (stop, start)
        feats = self.sh("pm list features")
        self.kind = kind or ("tv" if "leanback" in feats else "phone")
        if self.kind == "phone":
            # Android's one-time "Viewing full screen · Got it" tip covers a game the first time one fills the screen,
            # and takes the Back meant for the game: on a fresh emulator (GitHub's) the game-start tests saw only it.
            # A player sees it once; marking it seen keeps it out of the tests.
            self.sh("settings put secure immersive_mode_confirmations confirmed")

    def adb(self, *args, timeout=60, binary=False):
        r = subprocess.run([ADB, "-s", self.serial] + list(args), capture_output=True, timeout=timeout)
        return r.stdout if binary else r.stdout.decode("utf-8", "replace").replace("\r", "")

    def sh(self, cmd, timeout=60):
        return self.adb("shell", cmd, timeout=timeout)

    # ---- the app ------------------------------------------------------------------------------------------
    def fresh(self):
        """The app as just installed: nothing saved, not running."""
        self.stop()
        self.sh("pm clear " + PKG)
        # Android can't read a screen as text while something on it moves without end (the sign-in screen's
        # waiting dot), so the device's animations are switched off for the tests
        for k in ("animator_duration_scale", "transition_animation_scale", "window_animation_scale"):
            self.sh("settings put global %s 0" % k)
        # (what a fresh install would ask for while a test types: answered up front)
        for p in ("POST_NOTIFICATIONS", "RECORD_AUDIO", "CAMERA", "BLUETOOTH_CONNECT"):
            self.sh("pm grant %s android.permission.%s" % (PKG, p))

    def display0(self):
        """am start's "--display 0 " (see start); Android 7 doesn't know the option and starts nothing with it."""
        if self.sdk is None:
            self.sdk = int(self.sh("getprop ro.build.version.sdk").strip() or 0)
        return "--display 0 " if self.sdk >= 26 else ""

    sdk = None

    def start(self, *extras):
        """Starts the app and sees that it stayed up. After a wipe, Android removes the app's old task a moment
        late ("Destroy timeout of remove-task") and kills whatever of the app runs then, the new start included:
        the screen stays black. That is Android's, not the app's, so a start that died is made once more."""
        saw, before = "", self.deaths()
        for attempt in range(3):
            # --display 0: on some boots GitHub's phone emulator has a second display and Android starts the app
            # there; the launcher then keeps the main display and its focus, and every test fails on "not in front"
            self.sh("am start %s-a android.intent.action.MAIN -n %s/%s %s" % (self.display0(), PKG, door(extras), " ".join(extras)))
            # (a slow emulator, GitHub's, takes longer than a PC's to draw the first screen: a start cut short and
            # made again never gets there)
            end, pid = time.time() + 30, ""
            while time.time() < end and not (pid and PKG in self.front()):
                time.sleep(0.5)
                pid = self.sh("pidof " + PKG).strip()
            time.sleep(1.5)
            # up, and in front: a TV's home screen sometimes puts a card of its own over an app just started
            if pid and self.sh("pidof " + PKG).strip() == pid and PKG in self.front():
                self.ended = (self.ended | (self.deaths() - before)) - {pid}   # (the starts Android killed after a wipe, as said above)
                return
            if pid and self.sh("pidof " + PKG).strip() == pid and self.unstick(extras):
                self.ended = (self.ended | (self.deaths() - before)) - {pid}
                return
            saw = "in front: %s; the app %s; %s" % (self.front() or "nothing",
                                                   "runs" if self.sh("pidof " + PKG).strip() else "does not run", self.stuck())
            self.stop()
            time.sleep(2)
        died = [l for l in self.crashes() if "has died" not in l]
        raise Failed("the app would not stay up after three starts (%s)%s" % (saw, "\n      " + died[0][:300] if died else ""))

    def unstick(self, extras=()):
        """The app is up and shown (Android logs "Displayed" for it) but another window has the main display's
        focus. Seen on GitHub's phone emulator when a boot has a second display and the app landed there (start()
        now names display 0). That is the emulator's, not the app's, so the focus is asked back, gentlest way first,
        and the run says which way worked, with the focus and display facts. False: nothing did (or the app's screen
        is not the resumed one, which is another matter)."""
        if PKG not in self.sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity'"):
            return False
        facts = " | ".join(l.strip() for l in self.sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'").split("\n") if l.strip())
        start = "am start %s-a android.intent.action.MAIN -n %s/%s %s" % (self.display0(), PKG, door(extras), " ".join(extras))
        shows = self.sh("dumpsys display | grep -oE 'DisplayDeviceInfo\\{\"[^\"]*\"' | sort -u").replace("\n", ", ")
        facts += " | displays: " + shows
        ways = (("starting it once more", [start]),
                ("waking the screen", ["input keyevent KEYCODE_WAKEUP", "wm dismiss-keyguard", start]),
                ("going Home and starting it again", ["input keyevent KEYCODE_HOME", "sleep 2", start]),
                ("restarting the launcher", ["am force-stop " + self.front().split("/")[0], "sleep 4", start]))
        for name, cmds in ways:
            for c in cmds:
                if PKG not in c.split(" ")[-1] or c == start:   # (never stop the app itself here)
                    self.sh(c)
            end = time.time() + 10
            while time.time() < end:
                if PKG in self.front():
                    print("      (note: the app was shown but the focus stayed elsewhere; %s gave it the focus. %s)" % (name, facts[:400]), flush=True)
                    return True
                time.sleep(0.5)
        print("      (note: the app was shown but never got the focus, whatever was tried. %s)" % facts[:400], flush=True)
        return False

    def stuck(self):
        """Why a started app is not in front: is its screen the resumed one, and where is its main thread? (The
        thread's place needs root, which an emulator without Google Play gives; a phone emulator on a busy machine
        sometimes never draws a first frame, its main thread waiting on the emulator's graphics.)"""
        resumed = PKG in self.sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity'")
        where = ""
        try:
            pid = self.sh("pidof " + PKG).strip()
            if pid:
                self.adb("root", timeout=20)
                time.sleep(2)
                self.sh("rm -f /data/anr/*; kill -3 %s" % pid)
                time.sleep(3)
                dump = self.sh("cat /data/anr/* 2>/dev/null", timeout=30)
                at = dump.find('"main" prio')
                block = dump[at:].split("\n\n")[0] if at >= 0 else ""   # (the main thread's own lines: a blank line ends them)
                frames = [l.strip() for l in block.split("\n") if l.strip().startswith(("at ", "native: #"))]
                app = [f for f in frames if PKG in f]
                idle = bool(frames) and "epoll" in frames[0] and not app
                where = "; its main thread is " + ("idle, waiting for work" if idle else "at: " + " < ".join(
                    (app[:3] or frames[:1]) + [f for f in frames if "HardwareRenderer" in f][:1]))
        except Exception as e:
            where = "; (its main thread could not be read: %s)" % e
        return ("its screen is the resumed one, but has drawn nothing" if resumed else "its screen is not the resumed one") + where

    def stop(self):
        # (Android now and then logs this as "has died", the words it uses for a crash: remember whom we stopped)
        self.ended |= set(re.findall(r"^\s*(\d+)\s", self.sh("ps -A -o PID,NAME | grep " + PKG), re.M))
        self.sh("am force-stop " + PKG)

    def deaths(self):
        """The process numbers of the app that Android's log says died, since the log was last cleared."""
        out = self.sh("logcat -d -s ActivityManager:I", timeout=30)
        return {m.group(1) for l in out.split("\n") if PKG in l for m in [re.search(r"\(pid (\d+)\) has died", l)] if m}

    def front(self):
        m = re.search(r"mCurrentFocus=Window\{\S+ \S+ ([^}\s]+)", self.sh("dumpsys window | grep mCurrentFocus"))
        return m.group(1) if m else ""

    def crashes(self):
        """Lines of Android's log that say the app died, since the log was last cleared; not the processes the test
        itself stopped (stop) nor a start Android killed after a wipe (start)."""
        out = self.sh("logcat -d -s AndroidRuntime:E ActivityManager:I", timeout=30)
        def ours(l):
            m = re.search(r"\(pid (\d+)\) has died", l)
            return bool(m) and m.group(1) in self.ended
        return [l for l in out.split("\n") if ("FATAL EXCEPTION" in l) or (PKG in l and "has died" in l and not ours(l)) or ("ANR in " + PKG) in l]

    def clear_log(self):
        self.sh("logcat -c")

    # ---- reading the screen -------------------------------------------------------------------------------
    def screen(self):
        for _ in range(4):
            # (one trip to the device: read, print, remove)
            xml = self.sh("uiautomator dump /sdcard/ui-test.xml >/dev/null 2>&1; cat /sdcard/ui-test.xml 2>/dev/null; rm -f /sdcard/ui-test.xml", timeout=60)
            if "<hierarchy" in xml:
                return Screen(xml[xml.index("<?xml") if "<?xml" in xml else xml.index("<hierarchy"):])
            time.sleep(0.7)   # (a screen that is still moving can't be read: ask again)
        return Screen("")

    def wait(self, text, secs=30, gone=False):
        """Until the screen shows text (or, gone, no longer shows it). Returns that screen."""
        end = time.time() + secs
        while True:
            s = self.screen()
            if s.has(text) != gone:
                return s
            if time.time() > end:
                raise Failed("%s %r after %d s. The screen says: %s" % ("still shows" if gone else "never showed", text, secs, " | ".join(s.texts)[:700]))
            time.sleep(0.5)

    def wait_front(self, activity, secs=30):
        end = time.time() + secs
        while activity not in self.front():
            if time.time() > end:
                raise Failed("%s never came to the front (in front: %s)" % (activity, self.front()))
            time.sleep(0.4)

    def until(self, what, test, secs=30):
        """Until test() is true: for what the pretend server must have seen."""
        end = time.time() + secs
        while True:
            got = test()
            if got:
                return got
            if time.time() > end:
                raise Failed("never happened within %d s: %s" % (secs, what))
            time.sleep(0.4)

    # ---- pressing -----------------------------------------------------------------------------------------
    def key(self, *names):
        for n in names:
            if PKG not in self.front():   # never a key into the launcher or a system dialog
                raise Failed("the app is not in front (%s): no key pressed" % self.front())
            self.sh("input keyevent KEYCODE_" + n)
            time.sleep(0.35)

    def type(self, text):
        self.sh("input text '%s'" % text.replace(" ", "%s").replace("'", ""))
        time.sleep(0.4)

    def fields(self):
        """The boxes to type in, top to bottom."""
        return sorted((n for n in self.screen().nodes if "EditText" in n.cls), key=lambda n: n.box[1])

    def clear_field(self):
        """Empties the box the cursor is in."""
        self.sh("input keyevent KEYCODE_MOVE_END; input keyevent " + " ".join(["KEYCODE_DEL"] * 24))
        time.sleep(0.3)

    def tap(self, node):
        x, y = node.mid
        self.sh("input tap %d %d" % (x, y))
        time.sleep(0.5)

    def focus(self, text, exact=False, pick=None):
        """TV: moves the focus onto the item that shows text, by the remote's arrows. Returns the screen.
        pick(screen) may choose the item itself, for words that are on the screen more than once."""
        dead, before = {}, None   # dead[place]: the keys that moved nothing there, or led away from the target
        for _ in range(45):
            s = self.screen()
            target, f = (pick(s) if pick else s.find(text, exact)), s.focus
            if target is None:
                raise Failed("%r is not on the screen to move to. The screen says: %s" % (text, " | ".join(s.texts)[:600]))
            if f is not None and (target.inside(f) or f.inside(target) or target is f):
                return s
            if f is None:
                self.key("DPAD_DOWN")
                continue
            dx, dy = target.mid[0] - f.mid[0], target.mid[1] - f.mid[1]
            far = abs(dx) + abs(dy)
            here = (f.box, f.words())   # (a list that scrolls keeps the focus in one place: its words change)
            if before is not None and (here == before[0] or far > before[2] + 20):
                dead.setdefault(before[0], set()).add(before[1])
            down, right = ("DPAD_DOWN" if dy > 0 else "DPAD_UP"), ("DPAD_RIGHT" if dx > 0 else "DPAD_LEFT")
            away = {"DPAD_DOWN": "DPAD_UP", "DPAD_UP": "DPAD_DOWN", "DPAD_RIGHT": "DPAD_LEFT", "DPAD_LEFT": "DPAD_RIGHT"}
            # rows first: across only once the row is right (a row remembers its own item). A key that got
            # nowhere from a place is not pressed there again: the other way next, then a step around
            order = [down, right] if abs(dy) > max(40, (f.box[3] - f.box[1]) // 2) else [right, down]
            order += [away[order[1]], away[order[0]]]
            k = next((x for x in order if x not in dead.get(here, ())), None)
            if k is None:
                break
            before = (here, k, far)
            self.key(k)
        raise Failed("the focus never reached %r (it is on: %s)" % (text, self.screen().focus_words()[:200]))

    def choose(self, text, exact=False, pick=None):
        """Presses the item that shows text: OK on it with a remote, a tap by finger."""
        if self.kind == "tv":
            self.focus(text, exact, pick)
            self.key("DPAD_CENTER")
        else:
            s = self.screen()
            n = pick(s) if pick else s.find(text, exact, tap=True)
            if n is None:
                raise Failed("%r is not on the screen to tap. The screen says: %s" % (text, " | ".join(s.texts)[:600]))
            self.tap(n)

    def back(self):
        self.key("BACK")

    def shot(self, name):
        os.makedirs(OUT, exist_ok=True)
        with open(os.path.join(OUT, name + ".png"), "wb") as f:
            f.write(self.adb("exec-out", "screencap", "-p", binary=True))
        # and what the device logged during the test (cleared at its start): the app's own lines and Android's about it
        try:
            with open(os.path.join(OUT, name + ".log"), "w", encoding="utf-8", errors="replace") as f:
                f.write(self.sh("logcat -d -v time", timeout=60)[-400000:])
        except Exception:
            pass


# ---- running tests -------------------------------------------------------------------------------------------

TESTS = []


def test(*kinds):
    """Marks a UI test. kinds: the devices it is for ("tv", "phone"); none means both."""
    def mark(fn):
        TESTS.append((fn, kinds or ("tv", "phone")))
        return fn
    return mark


def run(device, mock, only=None):
    failed, ran = [], 0
    for fn, kinds in TESTS:
        if device.kind not in kinds or (only and not any(o in fn.__name__ for o in only)):
            continue
        ran += 1
        device.clear_log()
        t0 = time.time()
        try:
            fn(device, mock)
            died = device.crashes()
            if died:
                raise Failed("the app crashed during it: " + died[0][:300])
            print("ok    %s  (%d s)" % (fn.__name__, time.time() - t0), flush=True)
        except Failed as e:
            device.shot("FAILED-%s-%s" % (device.kind, fn.__name__))
            failed.append(fn.__name__)
            print("FAIL  %s  (%d s)\n      %s" % (fn.__name__, time.time() - t0, e), flush=True)
    return ran, failed
