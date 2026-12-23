"""lagread.py <run dir> <crop w:h:x:y>
Reads a run made by lag.sh: lag.mp4 (the TV's own screen, 640x360, each frame stamped with the TV's clock by
screenrecord --bugreport), pts.txt (each frame's time in the video) and press.txt (the TV clock at each press).

1. The video's start on the TV clock: the stamp is read on 20 frames spread over the run (digit pictures in
   digits.npz) and the median of (stamp - frame time) is taken, so one misread can't move it. Their spread is printed.
2. Where the menu cursor is, frame by frame, from the brightness of one crop over the upper of two menu rows: two
   levels, split halfway (UPPER_BRIGHT=0 when the upper row is the darker one).
3. Odd presses move the cursor down, even ones up. A press's delay is the time to the first frame with the cursor on
   its target row. A press whose cursor was already there (the one before it was lost) is skipped.
Prints the delays, median, p10 and p90, and appends a line to results.txt beside this script.
The delay is to the frame in the recording, which a device shows a little later: SCREEN_LEAD=<ms> (measured per
device with cal/calrun.sh) adds an "on screen" figure."""
import sys, os, subprocess, statistics, datetime
import numpy as np
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__))
run, crop = sys.argv[1], sys.argv[2]
mp4 = os.path.join(run, 'lag.mp4')
def secs(t):
    h, m, s = t.split(':'); return int(h) * 3600 + int(m) * 60 + float(s)
pts = [float(x.split(',')[0]) for x in open(os.path.join(run, 'pts.txt')) if x.strip()]

# 1. the clock
tpl = dict(np.load(os.path.join(HERE, 'digits.npz')))
CELLS, W, Y0, Y1 = [1, 17, 39, 54, 77, 92, 115, 130, 145], 15, 8, 35
# The stamp's letters grow with the recording: read at the size the digit pictures were made at (a 640-wide one).
vw, vh = map(int, subprocess.check_output(['ffprobe', '-v', 'error', '-select_streams', 'v:0', '-show_entries',
                                           'stream=width,height', '-of', 'csv=p=0', mp4]).decode().strip().split(',')[:2])
k = 640.0 / max(vw, vh)
raw = subprocess.check_output(['ffmpeg', '-v', 'quiet', '-i', mp4, '-fps_mode', 'passthrough', '-vf',
                               f'crop=min(iw\\,{int(300 / k)}):{int(24 / k)}:0:0,scale={int(2 * k * min(vw, int(300 / k)))}:48:flags=bicubic,pad=600:48,format=gray',
                               '-f', 'rawvideo', '-'])
stamps = np.frombuffer(raw, np.uint8).reshape(-1, 48, 600).astype(np.float32)
n = min(len(stamps), len(pts))
cands = []
for i in np.linspace(5, n - 5, 20).astype(int):
    a = stamps[i][Y0:Y1]
    d = ''.join(min(tpl, key=lambda k: min(np.abs(a[:, x + s:x + s + W] - tpl[k]).mean() for s in (-2, -1, 0, 1, 2) if x + s >= 0))
                for x in CELLS)  # a digit may sit a pixel or two off its cell
    cands.append(secs(f'{d[0:2]}:{d[2:4]}:{d[4:6]}.{d[6:9]}') - (pts[i] - pts[0]))
t0 = statistics.median(cands)
agree = sum(abs(c - t0) < 0.010 for c in cands)
if agree < int(os.environ.get('AGREE', 12)): sys.exit(f'clock stamps disagree ({agree}/20 within 10 ms): check the stamp crop, or retrain digits.npz')
# A digit misread the same way on every frame (text of the app under the stamp) moves the clock by whole minutes:
# the presses all fall inside the recording, so snap the minutes to theirs. Seconds and milliseconds stay as read.
first = [l.strip() for l in open(os.path.join(run, 'press.txt')) if l.strip()][0][:12]
off = secs(first) - t0
if abs(off) > 30: t0 += round(off / 60) * 60

# 2. the cursor
w, h, x, y = map(int, crop.split(':'))
raw = subprocess.check_output(['ffmpeg', '-v', 'quiet', '-i', mp4, '-fps_mode', 'passthrough', '-vf',
                               f'crop={w}:{h}:{x}:{y},format=gray', '-f', 'rawvideo', '-'])
fr = np.frombuffer(raw, np.uint8).reshape(-1, h, w).astype(np.float32)
m = np.array([fr[i].mean() for i in range(n)])
lo, hi = np.percentile(m, 10), np.percentile(m, 90); cut = (lo + hi) / 2
up = m > cut if os.environ.get('UPPER_BRIGHT', '1') == '1' else m < cut
wall = [t0 + p - pts[0] for p in pts[:n]]

# 3. the presses
presses = [secs(l.strip()[:12]) for l in open(os.path.join(run, 'press.txt')) if l.strip()]
out, lost = [], 0
for k, p in enumerate(presses):
    want_up = k % 2 == 1
    before = [i for i in range(n) if wall[i] <= p]
    if not before: continue
    if up[before[-1]] == want_up: lost += 1; continue
    hit = next((i for i in range(before[-1] + 1, n) if up[i] == want_up), None)
    if hit is not None: out.append(round((wall[hit] - p) * 1000))
print(f'clock: {agree}/20 stamps agree; cursor levels {lo:.0f}/{hi:.0f}; presses {len(presses)}, skipped {lost}')
print('delays ms:', out)
if out:
    s = sorted(out)
    line = f'n={len(s)} median {statistics.median(s):.0f} ms, p10 {s[len(s)//10]} p90 {s[len(s)*9//10]}'
    print(line)
    lead = float(os.environ.get('SCREEN_LEAD', 0))   # ms the recording shows a frame before the screen does (cal/calrun.sh)
    if lead: line += f'; on screen {statistics.median(s) + lead:.0f} ms (recording leads the screen by {lead:g})'; print(line.split('; ')[1])
    with open(os.path.join(HERE, 'results.txt'), 'a') as f:
        f.write(f'{datetime.date.today()} {os.path.basename(os.path.normpath(run))}: {line}\n')
