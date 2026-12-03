"""Version 2 of the original 120 bpm synthwave/chiptune bed for the Arcade TV trailer, plus the app's own UI sounds."""
import numpy as np, wave, sys, os
RAW = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'res', 'raw')

SR = 44100
DUR = 31.0
N = int(SR * DUR)
BEAT = 0.5
L = np.zeros(N); R = np.zeros(N)
rng = np.random.default_rng(7)

def note(m): return 440.0 * 2 ** ((m - 69) / 12)

def add(sig, t, gain=1.0, pan=0.0):
    i = int(t * SR)
    if i >= N: return
    sig = sig[: N - i] * gain
    L[i:i + len(sig)] += sig * (1 - max(0, pan))
    R[i:i + len(sig)] += sig * (1 + min(0, pan))

def env(n, a=0.005, d=0.1, s=0.0, rel=0.05, hold=None):
    t = np.arange(n) / SR
    e = np.where(t < a, t / a, 1.0)
    if hold is None: hold = n / SR
    dec = s + (1 - s) * np.exp(-(t - a) / max(d, 1e-4))
    e = np.where(t < a, e, dec)
    e = np.where(t > hold, e * np.exp(-(t - hold) / rel), e)
    return e

def osc(kind, f, dur, detune=0.0):
    t = np.arange(int(dur * SR)) / SR
    ph = (f * (1 + detune)) * t
    if kind == 'sq': return np.sign(np.sin(2 * np.pi * ph)) * .6 + .4 * np.sign(np.sin(2 * np.pi * ph + .9))
    if kind == 'pulse': return np.where((ph % 1) < .25, 1.0, -1.0)
    if kind == 'saw': return 2 * (ph % 1) - 1
    if kind == 'tri': return 2 * np.abs(2 * (ph % 1) - 1) - 1
    return np.sin(2 * np.pi * ph)

def lowpass(x, cut):
    a = np.exp(-2 * np.pi * cut / SR); y = np.zeros_like(x); s = 0.0
    # vectorised one-pole via lfilter-like recursion in chunks
    for i in range(len(x)):
        s = (1 - a) * x[i] + a * s; y[i] = s
    return y

def kick(g=1.0):
    n = int(.35 * SR); t = np.arange(n) / SR
    f = 50 + 110 * np.exp(-t * 35)
    s = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 9)
    s[:200] += rng.normal(0, .3, 200) * np.linspace(1, 0, 200)
    return s * g

def snare():
    n = int(.25 * SR); t = np.arange(n) / SR
    noise = rng.normal(0, 1, n)
    noise = noise - np.concatenate([[0], noise[:-1]]) * .6
    return (noise * np.exp(-t * 18) * .5 + np.sin(2 * np.pi * 190 * t) * np.exp(-t * 25) * .5)

def hat(open_=False):
    n = int((.18 if open_ else .05) * SR); t = np.arange(n) / SR
    x = rng.normal(0, 1, n); x = x - np.concatenate([[0], x[:-1]])
    return x * np.exp(-t * (14 if open_ else 70)) * .25

def crash():
    n = int(1.8 * SR); t = np.arange(n) / SR
    x = rng.normal(0, 1, n); x = x - np.concatenate([[0], x[:-1]]) * .9
    return x * np.exp(-t * 2.2) * .22

def riser(dur):
    n = int(dur * SR); t = np.arange(n) / SR
    x = rng.normal(0, 1, n)
    out = np.zeros(n); s = 0.0
    for i in range(n):  # sweeping lowpass
        c = 300 + 9000 * (t[i] / dur) ** 2; a = np.exp(-2 * np.pi * c / SR)
        s = (1 - a) * x[i] + a * s; out[i] = s
    return out * (t / dur) ** 2 * .7

def boom():
    n = int(2.5 * SR); t = np.arange(n) / SR
    f = 35 + 60 * np.exp(-t * 6)
    return np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t * 1.6)

# chords: Am F C G (two bars each = 4 s). Root midi notes.
PROG = [(57, [57, 60, 64]), (53, [53, 57, 60]), (48, [55, 60, 64]), (55, [55, 59, 62])]
def chord_at(t):
    k = int(max(0, t - 3.0) // 4) % 4
    return PROG[k]

# --- intro 0-3.5: swelling pad + arpeggio + riser ----------------------------------------
for m in [57, 60, 64, 69]:
    s = sum(osc('saw', note(m), 3.1, d) for d in (-.004, .004)) * .5
    e = np.minimum(1, np.arange(len(s)) / SR / 2.5) * np.exp(-np.maximum(0, np.arange(len(s)) / SR - 2.8) * 20)
    add(lowpass(s * e, 1400), 0.0, .05)
arp = [69, 72, 76, 81, 76, 72]
for i in range(int(3.0 / .125)):
    t = i * .125; m = arp[i % len(arp)]
    s = osc('pulse', note(m + 12), .12) * env(int(.12 * SR), d=.05)
    add(s, t, .03 + .05 * t / 3.0, pan=(.4 if i % 2 else -.4))
add(riser(2.6), 0.4, .5)
add(boom(), 0.1, .55)
add(kick(), 0.1, .6)

# --- main groove 3.5-26.5 ---------------------------------------------------------------
start, end = 3.0, 27.0
b = 0
t = start
while t < end - 1e-6:
    beat_in_bar = b % 4
    add(kick(), t, .9)
    if beat_in_bar in (1, 3): add(snare(), t, .55)
    add(hat(), t + .25, .7, pan=.3)
    add(hat(), t, .35, pan=-.3)
    if b % 8 == 7: add(hat(True), t + .25, .6, pan=.2)
    root, tri = chord_at(t)
    # offbeat-pumping bass (8ths, octave jumps)
    for h, oc in ((0, 0), (.25, 12)):
        n = int(.22 * SR)
        s = (osc('saw', note(root - 12 + oc), .22) * .6 + osc('sq', note(root - 24 + oc), .22) * .4) * env(n, a=.003, d=.12, s=.3, rel=.03, hold=.18)
        add(lowpass(s, 900), t + h, .32)
    # chiptune arpeggio lead (16ths) from scene 3 on, a softer one before
    for q in range(4):
        tt = t + q * .125
        m = tri[(b * 4 + q) % 3] + 24
        s = osc('pulse', note(m), .11) * env(int(.11 * SR), d=.06)
        add(s, tt, .045 if t < 7 else .065, pan=(.35 if q % 2 else -.35))
    t += BEAT; b += 1

# pad chords under the groove
for k in range(int((end - start) / 4) + 1):
    tt = start + k * 4
    if tt >= end: break
    root, tri = PROG[k % 4]
    d = min(4.0, end - tt)
    for m in tri:
        s = sum(osc('saw', note(m + 12), d, dd) for dd in (-.005, .005)) * .5
        e = env(len(s), a=.08, d=2.0, s=.6, rel=.2, hold=d - .2)
        add(lowpass(s * e, 1800), tt, .035)

# hook melody (square lead) during scenes 4-6, a simple memorable riff
MEL = [(0, 76, .5), (.5, 74, .25), (.75, 72, .25), (1.0, 74, .5), (1.5, 69, 1.0), (2.5, 72, .25), (2.75, 74, .25), (3.0, 76, .75)]
for base in (15.0, 19.0, 23.0):
    for off, m, d in MEL:
        if base + off >= 27.0: continue
        n = int(d * SR)
        s = osc('sq', note(m), d) * env(n, a=.005, d=.25, s=.5, rel=.05, hold=d - .04)
        s2 = osc('sq', note(m), d, .003) * env(n, a=.005, d=.25, s=.5, rel=.05, hold=d - .04)
        add(s, base + off, .055, pan=-.15); add(s2, base + off + .012, .045, pan=.15)

# crashes on the scene cuts
for c in (3.0, 7.0, 10.0, 14.5, 19.5, 24.0): add(crash(), c, .9)
# riser into the end card + short break
add(riser(1.4), 26.1, .45)

# --- end card 27-31: big hit, sustained Am chord, fade -------------------------------------
add(boom(), 27.5, .7); add(kick(), 27.5, 1.0); add(crash(), 27.5, 1.0)
for m in [45, 57, 60, 64, 69, 76]:
    s = sum(osc('saw', note(m), 4.0, d) for d in (-.006, 0, .006)) / 3
    e = env(len(s), a=.01, d=1.2, s=.35, rel=.8, hold=3.2)
    add(lowpass(s * e, 2200), 27.5, .06)
for i, m in enumerate([81, 76, 72, 69, 64, 60]):
    s = osc('pulse', note(m + 12), .2) * env(int(.2 * SR), d=.1)
    add(s, 27.5 + i * .125, .05, pan=(-.4 if i % 2 else .4))

# --- app UI sounds (Arcade TV's own res/raw) ----------------------------------------------
def load(p):
    with wave.open(p) as w: return np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16) / 32768.0
MOVE = load(os.path.join(RAW, 'nav_move.wav'))
SEL = load(os.path.join(RAW, 'nav_select.wav'))
for tt in (11.6, 12.3, 13.0, 20.4, 20.95, 21.5, 22.05): add(MOVE, tt, .8)
for tt in (3.5, 10.7, 15.6, 16.2, 16.8, 17.4, 25.0, 26.2): add(SEL, tt, .9)

# whooshes into each scene
def whoosh():
    n = int(.6 * SR); t = np.arange(n) / SR
    x = rng.normal(0, 1, n); out = np.zeros(n); s = 0.0
    for i in range(n):
        c = 400 + 5000 * np.sin(np.pi * t[i] / .6); a = np.exp(-2 * np.pi * c / SR)
        s = (1 - a) * x[i] + a * s; out[i] = s
    return out * np.sin(np.pi * t / .6) ** 2 * .5
for c in (7.0, 10.0, 14.5, 19.5, 24.0): add(whoosh(), c - .45, .35)

# --- simple stereo reverb + master ---------------------------------------------------------
def reverb(x, delays=(1557, 1617, 1491, 1422), fb=.78, mix=.18):
    out = np.zeros_like(x)
    for d in delays:
        y = x.copy()
        for i in range(d, len(y), d):  # block feedback comb
            y[i:i + d] += y[i - d:i][: len(y[i:i + d])] * fb
        out += y
    return x + out / len(delays) * mix
L = reverb(L, (1557, 1617, 1491, 1422)); R = reverb(R, (1617, 1557, 1422, 1491))
# gentle sidechain pump on the groove (ducks pads/bass after each kick)
tt = np.arange(N) / SR
duck = np.ones(N)
m = (tt >= 3.0) & (tt < 27.0)
ph = ((tt - 3.0) % BEAT) / BEAT
duck[m] = .75 + .25 * np.minimum(1, ph[m] * 3)
L *= duck; R *= duck
fade = np.clip((31.0 - tt) / 1.4, 0, 1)
L *= fade; R *= fade
mx = max(np.abs(L).max(), np.abs(R).max())
L = np.tanh(L / mx * 1.6) / np.tanh(1.6); R = np.tanh(R / mx * 1.6) / np.tanh(1.6)
st = (np.stack([L, R], 1) * 0.89 * 32767).astype(np.int16)
with wave.open(sys.argv[1] if len(sys.argv) > 1 else 'music.wav', 'wb') as w:
    w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes(st.tobytes())
print('ok')
