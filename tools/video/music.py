#!/usr/bin/env python3
"""Writes the video's music, tools/video/music.wav: 64 seconds, original, made here from nothing but maths.

    python tools/video/music.py          (needs numpy)

No samples, no loops and no one else's tune, so there is nothing to license. 120 beats a minute: a beat is half a
second, a bar two seconds, and the film's moments (film.template.html) sit on beats. The sounds follow the picture:
a note as each player dot appears, a rise and a hit as the logo forms, a chime when a friend joins, and one chord
left ringing under the name at the end. The same on every run.
"""
import os, wave
import numpy as np

SR, END, BEAT, BAR = 44100, 64.0, 0.5, 2.0
INS = [(10, 4), (23.4, 6), (37.3, 4)]          # the same added scenes as film.template.html: the film waits there


def M(t):                                      # the video's clock -> the film's
    for c, l in INS:
        if t <= c:
            break
        t = c if t < c + l else t - l
    return t


def R(m):                                      # the film's clock -> the video's
    return m + sum(l for c, l in INS if c < m)

N = int(SR * END)
rng = np.random.default_rng(7)
BUS = {k: np.zeros((N, 2)) for k in ['pad', 'bass', 'arp', 'lead', 'kick', 'drums', 'fx']}
NOTES = {n: i for i, n in enumerate(['C', 'C#', 'D', 'D#', 'E', 'F', 'F#', 'G', 'G#', 'A', 'A#', 'B'])}


def hz(name):
    return 440.0 * 2 ** ((NOTES[name[:-1]] + 12 * (int(name[-1]) - 4) - 9) / 12)


def put(bus, sig, at, vol=1.0, pan=0.0):
    i = int(at * SR)
    if i >= N or i < 0:
        return
    sig = sig[:N - i] * vol
    BUS[bus][i:i + len(sig), 0] += sig * min(1.0, 1 - pan)
    BUS[bus][i:i + len(sig), 1] += sig * min(1.0, 1 + pan)


def flt(x, lo=None, hi=None, order=2):
    """Keep what lies between lo and hi (Hz), with gentle slopes."""
    X = np.fft.rfft(x, axis=0)
    f = np.fft.rfftfreq(len(x), 1 / SR)
    g = np.ones_like(f)
    if hi:
        g *= 1 / np.sqrt(1 + (f / hi) ** (2 * order))
    if lo:
        g *= 1 / np.sqrt(1 + (lo / np.maximum(f, 1e-6)) ** (2 * order))
    return np.fft.irfft(X * (g if x.ndim == 1 else g[:, None]), len(x), axis=0)


def env(n, a=0.005, r=0.05, decay=0.0, sus=1.0):
    e = np.ones(n)
    if decay:
        e = sus + (1 - sus) * np.exp(-np.arange(n) / (SR * decay))
    na, nr = min(n, max(1, int(SR * a))), min(n, max(1, int(SR * r)))
    e[:na] *= np.linspace(0, 1, na)
    e[n - nr:] *= np.linspace(1, 0, nr)
    return e


def tt(dur):
    return np.arange(int(SR * dur)) / SR


def saw(f, dur, ph=0.0):
    return 2 * ((f * tt(dur) + ph) % 1) - 1


def supersaw(f, dur, voices=5, spread=0.012):
    out = np.zeros((int(SR * dur), 2))
    for k in range(voices):
        d = (k - (voices - 1) / 2) / max(1, (voices - 1) / 2)
        s = saw(f * (1 + d * spread), dur, rng.random())
        out[:, 0] += s * (1 - 0.7 * max(0, d))
        out[:, 1] += s * (1 + 0.7 * min(0, d))
    return out / voices


def bell(f, dur, bright=0.35):
    t = tt(dur)
    return (np.sin(2 * np.pi * f * t) + bright * np.sin(2 * np.pi * f * 2.01 * t) * np.exp(-t / 0.12) + 0.15 * np.sin(2 * np.pi * f * 3 * t) * np.exp(-t / 0.05)) * np.exp(-t / (dur / 4))


def kick(at, vol=1.0):
    t = tt(0.34)
    s = np.sin(2 * np.pi * (46 * t + (95 / 30) * (1 - np.exp(-30 * t)))) * np.exp(-t / 0.11)
    s[:200] += rng.uniform(-1, 1, 200) * np.linspace(0.5, 0, 200)
    put('kick', s * env(len(s), 0.001, 0.03), at, vol)
    KICKS.append((at, vol))


def snare(at, vol=1.0):
    t = tt(0.26)
    s = flt(rng.uniform(-1, 1, len(t)), 900, 7000) * np.exp(-t / 0.075) + 0.6 * np.sin(2 * np.pi * (190 * t + 20 * np.exp(-t * 40))) * np.exp(-t / 0.05)
    put('drums', s, at, vol * 0.8)


def hat(at, vol=1.0, open_=False, pan=0.2):
    t = tt(0.22 if open_ else 0.06)
    put('drums', flt(rng.uniform(-1, 1, len(t)), 6500, None, 3) * np.exp(-t / (0.07 if open_ else 0.018)), at, vol * 0.55, pan)


def pluck(f, at, vol, pan, bright):
    t = tt(0.34)
    x = saw(f, 0.34, rng.random()) * 0.6 + np.sign(np.sin(2 * np.pi * f * t)) * 0.4
    lo, hi_ = flt(x, None, 700), flt(x, None, 1200 + 5200 * bright)
    put('arp', (lo + (hi_ - lo) * np.exp(-t / 0.06)) * np.exp(-t / 0.13) * env(len(t), 0.002, 0.03), at, vol, pan)


def lead(f, at, dur, vol=1.0):
    t = tt(dur)
    vib = 1 + 0.004 * np.sin(2 * np.pi * 5.6 * t) * np.clip((t - 0.15) / 0.2, 0, 1)
    ph = np.cumsum(f * vib) / SR
    x = (2 * np.abs(2 * (ph % 1) - 1) - 1) * 0.65 + flt(2 * (ph % 1) - 1, None, 3200) * 0.35
    put('lead', x * env(len(t), 0.012, 0.09, 0.35, 0.72), at, vol)


def riser(a, b, vol=1.0):
    t = tt(b - a)
    u = t / (b - a)
    x = flt(rng.uniform(-1, 1, len(t)), 500, None)
    sw = np.sin(2 * np.pi * np.cumsum(180 * 2 ** (u * 2.2)) / SR) * 0.25
    put('fx', (x * 0.6 + sw) * u ** 2.2 * env(len(t), 0.01, 0.02), a, vol)


def impact(at, vol=1.0):
    t = tt(2.6)
    boom = np.sin(2 * np.pi * (38 * t + (70 / 9) * (1 - np.exp(-9 * t)))) * np.exp(-t / 0.55)
    put('fx', boom + flt(rng.uniform(-1, 1, len(t)), 300, 9000) * np.exp(-t / 0.35) * 0.5, at, vol)


KICKS = []
CH = {'Am': ('A', ['A', 'C', 'E']), 'F': ('F', ['F', 'A', 'C']), 'C': ('C', ['C', 'E', 'G']), 'G': ('G', ['G', 'B', 'D'])}
PROG = ['Am', 'F', 'C', 'G'] * 7 + ['Am', 'F', 'G', 'C']                    # 32 bars; the last holds the home chord
MEL = [[('E5', 0, 2), ('A5', 2, 2), ('G5', 4, 1), ('E5', 5, 3)],
       [('F5', 0, 2), ('A5', 2, 2), ('C6', 4, 2), ('A5', 6, 2)],
       [('G5', 0, 2), ('E5', 2, 2), ('G5', 4, 2), ('C6', 6, 2)],
       [('B5', 0, 2), ('D6', 2, 2), ('B5', 4, 1), ('G5', 5, 3)],
       [('E5', 0, 1), ('A5', 1, 1), ('C6', 2, 2), ('B5', 4, 1), ('A5', 5, 3)],
       [('A5', 0, 2), ('C6', 2, 2), ('F6', 4, 2), ('E6', 6, 2)],
       [('E6', 0, 3), ('C6', 3, 1), ('G5', 4, 2), ('C6', 6, 2)],
       [('D6', 0, 2), ('B5', 2, 2), ('G5', 4, 2), ('B5', 6, 2)]]


def octv(note, base):                      # put a chord tone in the octave that keeps voices close together
    return note + str(base + (1 if NOTES[note] < NOTES['E'] else 0))


for bar, name in enumerate(PROG):
    t0 = bar * BAR
    root, tones = CH[name]
    last = bar >= 31
    tm = M(t0)
    dur = BAR + 0.5 if not last else END - t0
    # pad: a soft wide chord, one per bar
    if dur:
        for nn in [root + '2'] + [octv(x, 3) for x in tones] + [octv(tones[0], 4)]:
            s = supersaw(hz(nn), dur)
            e = env(len(s), 0.35 if not last else 0.02, 0.45 if not last else 2.5)
            i = int(t0 * SR)
            BUS['pad'][i:i + len(s)] += (s * e[:, None])[:N - i]
    if last:
        continue
    quiet, game, build = 38 <= tm < 44, 16 <= tm < 38, 44 <= tm < 48
    # the running notes: chord tones, sixteen to a bar, left and right in turn
    seq = [octv(tones[0], 4), octv(tones[1], 4), octv(tones[2], 4), octv(tones[0], 5), octv(tones[1], 5), octv(tones[0], 5), octv(tones[2], 4), octv(tones[1], 4)]
    for k in range(16):
        t = t0 + k * BEAT / 4
        if t < 4 and k % 2:
            continue
        level = 1.0 if t < 6 else 0.7 if tm < 16 else 0.75 if quiet else 1.0
        pluck(hz(seq[k % 8]), t, level * (1.0 if k % 4 == 0 else 0.7), -0.55 if k % 2 else 0.55, 0.15 if t < 6 else 0.45 if tm < 16 else 0.3 if quiet else 0.8)
    if t0 < 6:
        continue
    # bass
    for k in range(8):
        t = t0 + k * BEAT / 2
        if quiet and k not in (0, 3, 6):
            continue
        f = hz(root + '1') * (2 if k % 4 == 3 else 1) * (2 if root in ('A', 'G', 'F') and False else 1)
        n = BEAT / 2 * (0.9 if not quiet else 1.6)
        x = flt(saw(f, n) * 0.7 + np.sin(2 * np.pi * f * tt(n)) * 0.8, None, 420)
        put('bass', x * env(len(x), 0.004, 0.04, 0.25, 0.6), t)
    # drums
    for b in range(4):
        t = t0 + b * BEAT
        if not quiet:
            kick(t, 1.0 if b in (0, 2) else 0.85)
        elif b == 0:
            kick(t, 0.8)
        if (game or build) and b in (1, 3):
            snare(t, 1.0)
        elif 12 <= tm < 16 and b in (1, 3):
            snare(t, 0.45)
    for k in range(16 if (game or build) else 8):
        step = BEAT / 4 if (game or build) else BEAT / 2
        if quiet and k % 2:
            continue
        hat(t0 + k * step, (1.0 if k % (2 if step < 0.2 else 1) == (1 if step > 0.2 else 2) else 0.55) * (0.6 if quiet else 1), open_=(game and k == 14))
    # the tune
    if 24 <= tm < 38 or build:
        for nn, k, ln in MEL[bar % 8]:
            lead(hz(nn), t0 + k * BEAT / 2, ln * BEAT / 2 * 0.96, 1.0)

# sounds that belong to moments on screen
for i, nn in enumerate(['E5', 'G5', 'A5', 'C6']):                      # the four player dots
    put('fx', bell(hz(nn), 0.9), 0.5 + i * 0.5, 0.95, (i - 1.5) * 0.3)
riser(2.4, 3.95, 0.5)
impact(3.95, 1.0)                                                      # the logo is whole
for at, a, b in [(R(18.5), 'E6', 'A6'), (R(25.5), 'G6', 'C7'), (R(27.0), 'A6', 'E7')]:   # a friend joins
    put('fx', bell(hz(a), 0.5), at, 0.32, -0.3)
    put('fx', bell(hz(b), 0.8), at + 0.11, 0.32, 0.3)
for i, nn in enumerate(['C6', 'E6', 'G6', 'C7']):                      # four seats fill
    put('fx', bell(hz(nn), 0.6), R(28) + i * 0.5, 0.3, (i - 1.5) * 0.35)
for i, nn in enumerate(['A5', 'C6', 'E6', 'G6', 'A6']):                # one real controller face after another
    put('fx', bell(hz(nn), 0.7), 28 + i, 0.34, (i % 2 - 0.5) * 0.6)
riser(R(45.0), R(47.98), 0.75)
for k in range(16):                                                    # a roll into the close
    snare(R(47) + k * BEAT / 8, 0.35 + 0.045 * k)
impact(R(48.0), 1.0)
kick(R(48.0), 1.0)
for i, nn in enumerate(['C5', 'E5', 'G5', 'C6', 'E6', 'G6', 'C7']):
    put('fx', bell(hz(nn), 2.4), R(48.0) + i * 0.09, 0.3, (i % 2 - 0.5) * 0.9)

# balance: each part to a known level, the chords and bass duck under the kick, a room around everything
duck = np.ones(N)
for at, vol in KICKS:
    i = int(at * SR)
    n = min(N - i, int(SR * 0.3))
    duck[i:i + n] = np.minimum(duck[i:i + n], 1 - 0.6 * vol * np.exp(-np.arange(n) / (SR * 0.085)))
BUS['pad'] = flt(BUS['pad'], 120, 2600)
ramp = np.interp(np.arange(N) / SR, [0, 4, 6, R(16), R(38), R(44), R(48), END], [1.7, 2.0, 0.8, 0.85, 0.85, 1.0, 1.1, 1.1])
LEVEL = {'pad': 0.26, 'bass': 0.42, 'arp': 0.2, 'lead': 0.27, 'kick': 0.8, 'drums': 0.36, 'fx': 0.5}
for k in BUS:
    BUS[k] *= LEVEL[k] / np.max(np.abs(BUS[k]))
BUS['pad'] *= (duck * ramp)[:, None]
BUS['bass'] *= duck[:, None]
BUS['arp'] *= (0.5 + 0.5 * duck)[:, None]
for k, taps in [('lead', [(0.375, 0.34), (0.75, 0.16), (1.125, 0.07)]), ('arp', [(0.375, 0.25), (0.75, 0.1)])]:     # echoes, crossing sides
    dry = BUS[k].copy()
    for n, (d, g) in enumerate(taps):
        j = int(d * SR)
        BUS[k][j:] += (dry[:-j, ::-1] if n % 2 == 0 else dry[:-j]) * g
send = BUS['lead'] * 0.4 + BUS['arp'] * 0.35 + BUS['pad'] * 0.3 + BUS['drums'] * 0.16 + BUS['fx'] * 0.6
ir_n = int(SR * 2.4)
ir = rng.normal(0, 1, (ir_n, 2)) * np.exp(-np.arange(ir_n) / (SR * 0.55))[:, None]
ir = flt(ir, 250, 6500)
L = N + ir_n
wet = np.fft.irfft(np.fft.rfft(send, L, axis=0) * np.fft.rfft(ir, L, axis=0), L, axis=0)[:N]
wet *= 0.2 * np.max(np.abs(send)) / np.max(np.abs(wet))
mix = sum(BUS.values()) + wet
mix = flt(mix, 28, 17000)
mix = np.tanh(mix * 1.5) / np.tanh(1.5)
mix[:int(SR * 0.02)] *= np.linspace(0, 1, int(SR * 0.02))[:, None]
mix[-int(SR * 0.8):] *= np.linspace(1, 0, int(SR * 0.8))[:, None] ** 1.5
mix *= 0.55 / np.max(np.abs(mix))                 # about -14 LUFS, the usual level for video on the web
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'music.wav')
with wave.open(out, 'wb') as w:
    w.setnchannels(2)
    w.setsampwidth(2)
    w.setframerate(SR)
    w.writeframes((mix * 32767).astype('<i2').tobytes())
print('music.wav: %.0f s' % END)
