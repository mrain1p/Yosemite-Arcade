#!/usr/bin/env python3
"""Press to picture on the server alone, no streaming: a key press on the X display (:5, see latxorg.sh) until that
screen's own pixels change. Runs inside the test container.
  DISPLAY=:5 python3 seatprobe.py <x> <y> <w> <h> <presses> [keyA keyB]     (keys default Down Up)
The box must change brightness on both presses. SEE=<n>: how big a change counts (default 3 of 255); the first line
says how much the box moves on its own, SEE must be above that. The key goes through X, not a pad: compare settings with it, not apps."""
import ctypes as C, os, random, statistics as st, sys, time
x, y, w, h, n = map(int, sys.argv[1:6]); names = sys.argv[6:8] or ["Down", "Up"]
X = C.CDLL("libX11.so.6"); T = C.CDLL("libXtst.so.6")
X.XOpenDisplay.restype = C.c_void_p; X.XGetImage.restype = C.c_void_p; X.XStringToKeysym.restype = C.c_ulong
X.XDefaultRootWindow.restype = C.c_ulong; X.XDefaultRootWindow.argtypes = [C.c_void_p]
X.XGetImage.argtypes = [C.c_void_p, C.c_ulong] + [C.c_int] * 2 + [C.c_uint] * 2 + [C.c_ulong, C.c_int]
X.XKeysymToKeycode.argtypes = [C.c_void_p, C.c_ulong]; X.XDestroyImage.argtypes = [C.c_void_p]
X.XSync.argtypes = [C.c_void_p, C.c_int]; T.XTestFakeKeyEvent.argtypes = [C.c_void_p, C.c_uint, C.c_int, C.c_ulong]
d = X.XOpenDisplay(None); root = X.XDefaultRootWindow(d)
codes = [X.XKeysymToKeycode(d, X.XStringToKeysym(k.encode())) & 255 for k in names]
def level():
    im = X.XGetImage(d, root, x, y, w, h, 0xffffffff, 2)
    data = C.c_void_p.from_address(im + 16).value; stride = C.c_int.from_address(im + 44).value
    v = sum(C.string_at(data, stride * h)) / (w * h * 3); X.XDestroyImage(im); return v
def key(c, down): T.XTestFakeKeyEvent(d, c, down, 0); X.XSync(d, 0)
see = float(os.environ.get("SEE", 3)); out, miss, polls = [], 0, []
for c in codes:  # how lively is the box with nothing pressed, at each of the two positions
    v = []; t0 = time.monotonic()
    while time.monotonic() - t0 < 1: v.append(level()); time.sleep(0.01)
    print(f"box brightness at rest {min(v):.1f}-{max(v):.1f}"); key(c, 1); time.sleep(0.07); key(c, 0); time.sleep(0.5)
for i in range(n):
    time.sleep(0.45 + random.random() * 0.1)
    base = level(); c = codes[i % 2]; t0 = time.monotonic(); key(c, 1); hit = None; up = False; k = 0
    while (t := time.monotonic()) - t0 < 0.5:
        k += 1
        if not up and t - t0 > 0.07: key(c, 0); up = True
        if abs(level() - base) > see: hit = (time.monotonic() - t0) * 1000; break
    if not up: time.sleep(max(0, 0.07 - (time.monotonic() - t0))); key(c, 0)
    if hit: out.append(hit); polls.append(hit / k)
    else: miss += 1
s = sorted(out)
print(f"n={len(s)} missed={miss} median {st.median(s):.0f} ms, p10 {s[len(s)//10]:.0f} p90 {s[len(s)*9//10]:.0f}, one look every {st.median(polls):.1f} ms" if s else "nothing changed")
