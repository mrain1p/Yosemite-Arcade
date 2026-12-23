"""Reads a run made by sound.sh: ear.pcm (what the device played, 48 kHz mono, by Ear.java), ear.txt (the wall clock of
its first sample) and press.txt (when each press went out). Prints press to the first sound after it."""
import sys, os, statistics as st, datetime
import numpy as np
d = sys.argv[1]
x = np.abs(np.fromfile(f'{d}/ear.pcm', '<i2').astype(np.float32))
t = {l.rsplit(' ', 1)[0]: float(l.rsplit(' ', 1)[1]) for l in open(f'{d}/ear.txt') if l.strip()}
start = t['first sample by read'] if os.environ.get('CLOCK') == 'read' or np.isnan(t['first sample by stamp']) else t['first sample by stamp']
day = datetime.datetime.fromtimestamp(start / 1000)
ms = []
for l in open(f'{d}/press.txt'):
    h = datetime.datetime.strptime(l.strip(), '%H:%M:%S.%f')
    ms.append(day.replace(hour=h.hour, minute=h.minute, second=h.second, microsecond=h.microsecond).timestamp() * 1000 - start)
env = x[:len(x) // 48 * 48].reshape(-1, 48).max(1)      # loudest sample of each millisecond
loud = max(np.median(env) * 6, env.max() * 0.05, 8)     # over the background, under a quiet menu blip
out, early, none = [], 0, 0
for p in ms:
    p = int(round(p))
    if p < 20 or p + 700 > len(env): continue
    if env[p - 20:p].max() > loud: early += 1; continue   # still ringing from before: can't tell
    hit = np.nonzero(env[p:p + 700] > loud)[0]
    if len(hit): out.append(int(hit[0]))
    else: none += 1
s = sorted(out)
print(f"clocks: stamp - read {t['first sample by stamp'] - t['first sample by read']:.0f} ms; loudest {env.max():.0f}, counts above {loud:.0f}; still ringing {early}, silent {none}")
print('sound delays ms:', out)
print(f'sound n={len(s)} median {st.median(s):.0f} ms, p10 {s[len(s)//10]} p90 {s[len(s)*9//10]}' if s else 'no sound found')
