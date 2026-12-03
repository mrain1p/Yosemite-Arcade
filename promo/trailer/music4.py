"""58 second version (draft 2) of the original 120 bpm synth track for the Arcade TV trailer, plus the app's own UI sounds."""
import numpy as np, wave, sys, os
RAW = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'res', 'raw')

SR = 44100
DUR = 58.0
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
    k = int(max(0, t - 3.5) // 4) % 4
    return PROG[k]


G0 = 4.5          # groove starts (bars of 2 s from here; chords change every 4 s)
ACT2, ACT3, BREAK, END = 18.0, 34.0, 52.0, 52.5
def chord_at(t):
    return PROG[int(max(0, t - G0) // 4) % 4]

# --- intro 0-4: swelling pad, arpeggio, riser ---------------------------------------------
for m in [57, 60, 64, 69]:
    s = sum(osc('saw', note(m), 4.1, d) for d in (-.004, .004)) * .5
    e = np.minimum(1, np.arange(len(s)) / SR / 3.0) * np.exp(-np.maximum(0, np.arange(len(s)) / SR - 3.8) * 20)
    add(lowpass(s * e, 1400), 0.0, .05)
arp = [69, 72, 76, 81, 76, 72]
for i in range(int(G0 / .125)):
    t = i * .125
    s = osc('pulse', note(arp[i % 6] + 12), .12) * env(int(.12 * SR), d=.05)
    add(s, t, .03 + .05 * t / G0, pan=(.4 if i % 2 else -.4))
add(riser(3.4), 0.6, .5)
add(boom(), 0.1, .55); add(kick(), 0.1, .6)

# --- groove 4-51, building by act -------------------------------------------------------------
b = 0; t = G0
while t < BREAK - 1e-6:
    bar_beat = b % 4
    act = 1 if t < ACT2 else 2 if t < ACT3 else 3
    add(kick(), t, .8 if act == 1 else .9)
    if act >= 2 and bar_beat in (1, 3): add(snare(), t, .55)
    if act == 1 and bar_beat == 3 and t >= 7: add(snare(), t, .25)
    add(hat(), t + .25, .55 if act == 1 else .7, pan=.3)
    if act >= 2: add(hat(), t, .35, pan=-.3)
    if act >= 2 and b % 8 == 7: add(hat(True), t + .25, .6, pan=.2)
    if act == 3: add(hat(), t + .125, .25, pan=-.2); add(hat(), t + .375, .25, pan=.2)
    root, tri = chord_at(t)
    for h, oc in ((0, 0), (.25, 12)):
        n = int(.22 * SR)
        s = (osc('saw', note(root - 12 + oc), .22) * .6 + osc('sq', note(root - 24 + oc), .22) * .4) * env(n, a=.003, d=.12, s=.3, rel=.03, hold=.18)
        add(lowpass(s, 700 if act == 1 else 900), t + h, .3)
    for q in range(4):
        m = tri[(b * 4 + q) % 3] + 24
        s = osc('pulse', note(m), .11) * env(int(.11 * SR), d=.06)
        add(s, t + q * .125, (.035, .06, .07)[act - 1], pan=(.35 if q % 2 else -.35))
    t += BEAT; b += 1

# drum fills into act 2 and act 3, and a short break before the end card
for fill in (ACT2 - .5, ACT3 - .5):
    for i in range(4): add(snare(), fill + i * .125, .3 + i * .1)
add(riser(1.6), ACT2 - 1.6, .3); add(riser(1.6), ACT3 - 1.6, .35); add(riser(1.4), END - 1.4, .45)

# pads
k = 0; tt = G0
while tt < BREAK:
    root, tri = PROG[k % 4]; d = min(4.0, BREAK - tt)
    for m in tri:
        s = sum(osc('saw', note(m + 12), d, dd) for dd in (-.005, .005)) * .5
        e = env(len(s), a=.08, d=2.0, s=.6, rel=.2, hold=d - .2)
        add(lowpass(s * e, 1800), tt, .035)
    tt += 4; k += 1

# hook melody: once softly in act 2, then throughout act 3
MEL = [(0, 76, .5), (.5, 74, .25), (.75, 72, .25), (1.0, 74, .5), (1.5, 69, 1.0), (2.5, 72, .25), (2.75, 74, .25), (3.0, 76, .75)]
for base, g in ((24.5, .6), (28.5, .6), (36.5, 1.0), (40.5, 1.0), (44.5, 1.0), (48.5, 1.0)):
    for off, m, d in MEL:
        if base + off >= BREAK: continue
        n = int(d * SR)
        s = osc('sq', note(m), d) * env(n, a=.005, d=.25, s=.5, rel=.05, hold=d - .04)
        s2 = osc('sq', note(m), d, .003) * env(n, a=.005, d=.25, s=.5, rel=.05, hold=d - .04)
        add(s, base + off, .055 * g, pan=-.15); add(s2, base + off + .012, .045 * g, pan=.15)

# crashes: big ones on the acts, light ones on the other cuts
for c in (G0, ACT2, ACT3): add(crash(), c, .95)
for c in (7.5, 11, 14, 25, 30, 37, 41.5, 45.5, 48.5): add(crash(), c, .35)

# --- end card 52-60 ---------------------------------------------------------------------------
add(boom(), END, .7); add(kick(), END, 1.0); add(crash(), END, 1.0)
for m in [45, 57, 60, 64, 69, 76]:
    s = sum(osc('saw', note(m), 7.0, d) for d in (-.006, 0, .006)) / 3
    e = env(len(s), a=.01, d=1.6, s=.35, rel=1.2, hold=5.5)
    add(lowpass(s * e, 2200), END, .06)
for i, m in enumerate([81, 76, 72, 69, 64, 60]):
    s = osc('pulse', note(m + 12), .2) * env(int(.2 * SR), d=.1)
    add(s, END + i * .125, .05, pan=(-.4 if i % 2 else .4))
for i in range(int(4 / .25)):  # soft arpeggio tail under the end card
    root, tri = PROG[0]
    s = osc('pulse', note(tri[i % 3] + 24), .2) * env(int(.2 * SR), d=.1)
    add(s, END + 1.0 + i * .25, .025 * (1 - i / 16), pan=(-.3 if i % 2 else .3))

# --- the app's own UI sounds --------------------------------------------------------------------
def load(p):
    with wave.open(p) as w: return np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16) / 32768.0
MOVE = load(os.path.join(RAW, 'nav_move.wav')); SEL = load(os.path.join(RAW, 'nav_select.wav'))
for tt in (0.9, 1.6, 2.3, 8.8, 9.4, 10.0, 22.8, 23.3, 31.6, 32.2, 32.8, 42.4, 43.1, 43.8): add(MOVE, tt, .8)
for tt in (6.6, 18.4, 22.1, 25.6, 26.3, 27.0, 27.7, 36.0, 38.2, 38.8, 39.4, 40.0, 50.85): add(SEL, tt, .9)

def whoosh():
    n = int(.6 * SR); tt = np.arange(n) / SR
    x = rng.normal(0, 1, n); out = np.zeros(n); s = 0.0
    for i in range(n):
        c = 400 + 5000 * np.sin(np.pi * tt[i] / .6); a = np.exp(-2 * np.pi * c / SR)
        s = (1 - a) * x[i] + a * s; out[i] = s
    return out * np.sin(np.pi * tt / .6) ** 2 * .5
W = whoosh()
for c in (7.5, 11, 14, 25, 30, 37, 41.5, 45.5, 48.5): add(W, c - .45, .3)

# --- reverb, pump, master -------------------------------------------------------------------------
def reverb(x, delays, fb=.78, mix=.18):
    out = np.zeros_like(x)
    for d in delays:
        y = x.copy()
        for i in range(d, len(y), d): y[i:i + d] += y[i - d:i][: len(y[i:i + d])] * fb
        out += y
    return x + out / len(delays) * mix
L = reverb(L, (1557, 1617, 1491, 1422)); R = reverb(R, (1617, 1557, 1422, 1491))
tt = np.arange(N) / SR
duck = np.ones(N); m = (tt >= G0) & (tt < BREAK)
ph = ((tt - G0) % BEAT) / BEAT
duck[m] = .75 + .25 * np.minimum(1, ph[m] * 3)
L *= duck; R *= duck
fade = np.clip((DUR - tt) / 1.8, 0, 1); L *= fade; R *= fade
mx = max(np.abs(L).max(), np.abs(R).max())
L = np.tanh(L / mx * 1.6) / np.tanh(1.6); R = np.tanh(R / mx * 1.6) / np.tanh(1.6)
st = (np.stack([L, R], 1) * 0.89 * 32767).astype(np.int16)
with wave.open(sys.argv[1] if len(sys.argv) > 1 else 'music4.wav', 'wb') as w:
    w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes(st.tobytes())
print('ok')
