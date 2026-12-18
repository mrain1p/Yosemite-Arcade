# Station-only delay: press Down/Up with SendInput and watch the cursor on the station's own screen (no streaming).
# python localbase.py <n> <gap_s> <x0> <y0> <x1> <y1> <out>
import ctypes, time, sys, statistics
from ctypes import wintypes
from PIL import ImageGrab
n, gap = int(sys.argv[1]), float(sys.argv[2]); box = tuple(map(int, sys.argv[3:7])); out = sys.argv[7]
class KI(ctypes.Structure): _fields_ = [('wVk', wintypes.WORD), ('wScan', wintypes.WORD), ('dwFlags', wintypes.DWORD), ('time', wintypes.DWORD), ('dwExtraInfo', ctypes.c_size_t)]
class INP(ctypes.Structure): _fields_ = [('type', wintypes.DWORD), ('ki', KI), ('pad', ctypes.c_ubyte * 8)]
def key(vk, sc, up):
    i = INP(1, KI(vk, sc, 1 | (2 if up else 0), 0, 0)); ctypes.windll.user32.SendInput(1, ctypes.byref(i), ctypes.sizeof(i))
def mean():
    im = ImageGrab.grab(bbox=box, all_screens=True).convert('L'); h = im.histogram(); return sum(i * c for i, c in enumerate(h)) / max(1, sum(h))
u = ctypes.windll.user32
u.SetProcessDPIAware()
ImageGrab.grab(bbox=box, all_screens=True).save(out + '.png')
hw = u.FindWindowW('RetroArch', None)
if hw:
    u.keybd_event(0x12, 0, 0, 0); u.ShowWindow(hw, 3); u.SetForegroundWindow(hw); u.keybd_event(0x12, 0, 2, 0); time.sleep(1.0)
res = []
for k in range(n):
    vk, sc = (0x28, 0x50) if k % 2 == 0 else (0x26, 0x48)
    base = statistics.mean(mean() for _ in range(3))
    t = time.perf_counter(); key(vk, sc, False)
    hit = None
    while time.perf_counter() - t < 1.0:
        if abs(mean() - base) > 10: hit = (time.perf_counter() - t) * 1000; break
    time.sleep(0.1); key(vk, sc, True)
    if hit is not None: res.append(round(hit))
    time.sleep(max(0.0, gap - (time.perf_counter() - t)))
with open(out, 'w') as f:
    f.write('delays ms: %s\n' % res)
    if res: s = sorted(res); f.write('n=%d median %d p10 %d p90 %d\n' % (len(s), statistics.median(s), s[len(s)//10], s[len(s)*9//10]))
