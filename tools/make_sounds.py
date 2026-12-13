#!/usr/bin/env python3
"""Synthesizes the app's ORIGINAL sound effects from scratch with numpy.

Nothing here is sampled from or modeled note-for-note on AOL audio; the sounds only
aim for the same late-90s / early-2000s desktop-messenger mood.

    python3 tools/make_sounds.py   # writes app/src/main/res/raw/*.wav
"""
import os, wave
import numpy as np

SR = 22050
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw")
rng = np.random.default_rng(2004)


def t_axis(sec):
    return np.arange(int(SR * sec)) / SR


def resonator(x, freq, q):
    """Two-pole band-pass resonator (RBJ biquad)."""
    w0 = 2 * np.pi * freq / SR
    alpha = np.sin(w0) / (2 * q)
    b0, b2 = alpha, -alpha
    a0, a1, a2 = 1 + alpha, -2 * np.cos(w0), 1 - alpha
    b0, b2, a1, a2 = b0 / a0, b2 / a0, a1 / a0, a2 / a0
    y = np.zeros_like(x)
    x1 = x2 = y1 = y2 = 0.0
    for i, xi in enumerate(x):
        yi = b0 * xi + b2 * x2 - a1 * y1 - a2 * y2
        x2, x1, y2, y1 = x1, xi, y1, yi
        y[i] = yi
    return y


def lowpass(x, cutoff):
    a = np.exp(-2 * np.pi * cutoff / SR)
    y = np.zeros_like(x)
    acc = 0.0
    for i, xi in enumerate(x):
        acc = (1 - a) * xi + a * acc
        y[i] = acc
    return y


def creak(sec, rate_from, rate_to, body=(720, 1180, 1900)):
    """Stick-slip friction creak: a pulse train whose rate wobbles, exciting wood-like resonances."""
    n = int(SR * sec)
    t = np.arange(n) / SR
    rate = np.interp(t, [0, sec * 0.35, sec * 0.7, sec], [rate_from, rate_to * 1.15, rate_to * 0.8, rate_to])
    rate *= 1 + 0.08 * np.sin(2 * np.pi * 5.3 * t)
    phase = np.cumsum(rate / SR)
    pulses = np.zeros(n)
    idx = np.nonzero(np.diff(np.floor(phase)) > 0)[0]
    pulses[idx] = 1.0 * (0.7 + 0.3 * rng.random(len(idx)))
    out = sum(resonator(pulses, f, 18 + 6 * k) * (1.0 / (k + 1)) for k, f in enumerate(body))
    out += 0.03 * lowpass(rng.standard_normal(n), 2500)
    env = np.minimum(1, t / 0.04) * np.minimum(1, (sec - t) / 0.12)
    return out * env


def thud(sec=0.35, freq=68):
    t = t_axis(sec)
    tone = np.sin(2 * np.pi * freq * t * (1 - 0.25 * t)) * np.exp(-t * 14)
    knock = lowpass(rng.standard_normal(len(t)), 900) * np.exp(-t * 45) * 2.5
    return tone + knock


def click(sec=0.03, freq=3200):
    t = t_axis(sec)
    return resonator(rng.standard_normal(len(t)) * np.exp(-t * 300), freq, 6) * 3


def bell(freq, sec, decay):
    t = t_axis(sec)
    partials = [(1.0, 1.0), (2.01, 0.45), (2.76, 0.22), (4.07, 0.12)]
    s = sum(a * np.sin(2 * np.pi * freq * m * t) * np.exp(-t * decay * (1 + 0.6 * m)) for m, a in partials)
    return s * np.minimum(1, t / 0.004)


def glide(f0, f1, sec):
    t = t_axis(sec)
    f = np.geomspace(f0, f1, len(t))
    ph = 2 * np.pi * np.cumsum(f) / SR
    s = np.sin(ph) + 0.25 * np.sin(2 * ph)
    return s * np.sin(np.pi * t / sec) ** 1.5


def mix(*parts):
    n = max(off + len(p) for off, p in parts)
    out = np.zeros(n)
    for off, p in parts:
        out[off:off + len(p)] += p
    return out


def save(name, x, peak=0.85):
    x = x - np.mean(x)
    x = x / (np.max(np.abs(x)) + 1e-9) * peak
    fade = min(len(x), int(SR * 0.01))
    x[-fade:] *= np.linspace(1, 0, fade)
    data = (x * 32767).astype("<i2")
    os.makedirs(OUT, exist_ok=True)
    with wave.open(os.path.join(OUT, name + ".wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(data.tobytes())
    print(name, f"{len(x) / SR:.2f}s")


s = lambda sec: int(SR * sec)

# Buddy signs on: latch click, then a slow rising creak as the door swings open.
door_open = mix((0, click(0.03, 2600) * 0.15), (s(0.05), lowpass(creak(0.95, 22, 70), 3200) * 1.0))
door_open = np.tanh(door_open / np.max(np.abs(door_open)) * 2.2)
save("door_open", door_open)

# Buddy signs off: a short fast creak, then the door slams and the latch catches.
door_close = mix((0, creak(0.28, 60, 95, body=(640, 1050, 1700)) * 0.7),
                 (s(0.26), thud(0.4, 64) * 1.2),
                 (s(0.27), click(0.03, 2200) * 0.3))
door_close = np.tanh(door_close / np.max(np.abs(door_close)) * 1.8)
save("door_close", door_close)

# Incoming IM: a quick upward "bwip" followed by a small two-note chime.
im_in = mix((0, glide(520, 1250, 0.09) * 0.55),
            (s(0.085), bell(1175, 0.45, 9) * 0.7),
            (s(0.16), bell(1568, 0.5, 8) * 0.6))
save("im_receive", im_in)

# Outgoing IM: an airy band-passed whoosh that sweeps upward.
n = s(0.36)
t = np.arange(n) / SR
noise = rng.standard_normal(n)
sweep = np.zeros(n)
for k, (f0, f1) in enumerate([(500, 2600), (900, 4200)]):
    seg = np.zeros(n)
    blocks = 24
    for b in range(blocks):
        a, z = b * n // blocks, (b + 1) * n // blocks
        f = f0 + (f1 - f0) * (b / blocks) ** 1.3
        seg[a:z] = resonator(noise[max(0, a - 400):z], f, 2.2)[-(z - a):]
    sweep += seg / (k + 1)
env = np.sin(np.pi * np.clip(t / 0.36, 0, 1)) ** 2 * np.minimum(1, (0.36 - t) / 0.05 + 0.2)
im_out = mix((0, sweep * env), (0, glide(700, 1100, 0.06) * 0.08))
save("im_send", im_out, peak=0.7)
