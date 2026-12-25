#!/usr/bin/env python3
"""Writes the video's music, tools/video/music.wav: 50 seconds of original chiptune, made here from nothing but maths.

    python tools/video/music.py          (needs numpy)

No samples, no loops and no one else's tune are used, so there is nothing to license. 120 beats a minute: a beat is
half a second, a bar two seconds, and the video's cuts (build_video.py) sit on beats. The same on every run.
"""
import os, wave
import numpy as np

SR, END, BEAT = 44100, 50.0, 0.5
N = int(SR * END)
L, R = np.zeros(N), np.zeros(N)
rng = np.random.default_rng(7)

NOTES = {n: i for i, n in enumerate(['C', 'C#', 'D', 'D#', 'E', 'F', 'F#', 'G', 'G#', 'A', 'A#', 'B'])}


def hz(name):
    return 440.0 * 2 ** ((NOTES[name[:-1]] + 12 * (int(name[-1]) - 4) - 9) / 12)


def env(n, attack=0.004, release=0.04, decay=0.0):
    e = np.ones(n)
    a, r = min(n, int(SR * attack)), min(n, int(SR * release))
    e[:a] = np.linspace(0, 1, a)
    if decay:
        e *= np.exp(-np.arange(n) / (SR * decay))
    e[n - r:] *= np.linspace(1, 0, r)
    return e


def put(sig, at, vol=1.0, pan=0.0):
    i = int(at * SR)
    if i >= N:
        return
    sig = sig[:N - i]
    L[i:i + len(sig)] += sig * vol * (1 - max(0, pan))
    R[i:i + len(sig)] += sig * vol * (1 + min(0, pan))


def soften(x, k):                       # a small running mean takes the buzz off a square wave
    return np.convolve(x, np.ones(k) / k, mode='same')


def pulse(f, dur, duty=0.5, vib=0.0):
    t = np.arange(int(SR * dur)) / SR
    ph = f * t + (vib * np.sin(2 * np.pi * 5.5 * t) if vib else 0)
    return soften(np.where((ph % 1) < duty, 1.0, -1.0), 5)


def tri(f, dur):
    t = np.arange(int(SR * dur)) / SR
    return 2 * np.abs(2 * ((f * t) % 1) - 1) - 1


def kick(at, vol=0.9):
    n = int(SR * 0.22)
    t = np.arange(n) / SR
    put(np.sin(2 * np.pi * (45 * t + (110 / 28) * (1 - np.exp(-28 * t)))) * np.exp(-t / 0.07), at, vol)


def noise(at, dur, vol, bright=True, pan=0.0):
    x = rng.uniform(-1, 1, int(SR * dur))
    x = np.diff(x, prepend=0) if bright else soften(x, 6)
    put(x * env(len(x), 0.001, 0.01, dur / 3), at, vol, pan)


# I  V  vi  IV in C: bright and easy, one chord a bar
CHORDS = [('C', ['C', 'E', 'G']), ('G', ['G', 'B', 'D']), ('A', ['A', 'C', 'E']), ('F', ['F', 'A', 'C'])]
LEAD = [['E5', 'G5', 'C6', 'G5', 'E5', 'G5', 'A5', None],
        ['D5', 'G5', 'B5', 'G5', 'D5', 'G5', 'A5', 'B5'],
        ['C6', None, 'A5', 'E5', 'C6', 'B5', 'A5', None],
        ['A5', 'C6', 'A5', 'F5', 'G5', 'F5', 'E5', 'D5']]

for bar in range(25):
    t0 = bar * 4 * BEAT
    root, tones = CHORDS[bar % 4]
    last = t0 >= 47.5 - 1e-6
    if t0 >= 46 and not last:            # the bar before the close holds the fourth, then climbs to it
        root, tones = 'G', ['G', 'B', 'D']
    if last:
        root, tones = 'C', ['C', 'E', 'G']
    quiet = 38 <= t0 < 45                # the handheld scene: lighter
    full = 20 <= t0 < 38

    # the running notes: chord tones up and over, sixteen to a bar, left and right in turn
    up = [tones[0] + '4', tones[1] + '4', tones[2] + '4', tones[0] + '5', tones[1] + '5', tones[0] + '5', tones[2] + '4', tones[1] + '4']
    for k in range(16):
        t = t0 + k * BEAT / 4
        if t >= 47.5:
            break
        v = 0.055 * min(1, 0.7 + t / 16) * (1.5 if t < 5 else 1) * (0.8 if quiet else 1)
        put(pulse(hz(up[k % 8]), BEAT / 4 * 0.9, 0.5) * env(int(SR * BEAT / 4 * 0.9), 0.002, 0.02, 0.09), t, v, -0.5 if k % 2 else 0.5)

    if 5 <= t0 + 1 and t0 < 47.5:        # bass and drums come in with the first screen
        for k in range(8):
            t = t0 + k * BEAT / 2
            if t < 5 or t >= 47.5:
                continue
            f = hz(root + '2') * (2 if k % 4 == 3 else 1)
            put(tri(f, BEAT / 2 * 0.85) * env(int(SR * BEAT / 2 * 0.85), 0.003, 0.03), t, 0.3)
            if not quiet or k % 2 == 0:
                noise(t, 0.04, 0.05 if k % 2 == 0 else 0.03, True, 0.3)
        for b in range(4):
            t = t0 + b * BEAT
            if t < 5 or t >= 47.5:
                continue
            if b in (0, 2) or (full and b == 3 and bar % 2):
                kick(t, 0.55 if quiet else 0.8)
            if b in (1, 3) and not quiet:
                noise(t, 0.13, 0.16, False)

    if full or 45 <= t0 < 47.5:          # the tune: over "play together" and the party, and once more into the close
        for k, name in enumerate(LEAD[bar % 4]):
            t = t0 + k * BEAT / 2
            if name is None or t >= 47.5:
                continue
            d = BEAT / 2 * (1.9 if k + 1 < 8 and LEAD[bar % 4][k + 1] is None else 0.92)
            put(pulse(hz(name), d, 0.25, 0.004) * env(int(SR * d), 0.006, 0.05, 0.5), t, 0.14)

# into the close: a short snare run, then one chord left to ring under the name
for k in range(8):
    noise(46.5 + k * BEAT / 4, 0.07, 0.06 + 0.02 * k, False)
kick(47.5, 1.0)
noise(47.5, 0.9, 0.05, True)
for name, pan in [('C3', 0), ('C4', -0.3), ('E4', 0.3), ('G4', -0.3), ('C5', 0.3), ('E5', 0)]:
    d = END - 47.5
    put((pulse(hz(name), d, 0.5) * 0.6 + tri(hz(name), d) * 0.4) * env(int(SR * d), 0.004, 0.6, 0.9), 47.5, 0.12, pan)

# level: gentle limiting, a quick fade in, peak a little under full scale
mix = np.stack([L, R], axis=1)
mix = np.tanh(mix * 1.6) / np.tanh(1.6)
mix[:int(SR * 0.02)] *= np.linspace(0, 1, int(SR * 0.02))[:, None]
mix[-int(SR * 0.3):] *= np.linspace(1, 0, int(SR * 0.3))[:, None]
mix *= 0.6 / np.max(np.abs(mix))
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'music.wav')
with wave.open(out, 'wb') as w:
    w.setnchannels(2)
    w.setsampwidth(2)
    w.setframerate(SR)
    w.writeframes((mix * 32767).astype('<i2').tobytes())
print('music.wav: %.0f s' % END)
