#!/usr/bin/env python3
"""Synthesizes the app's ORIGINAL sound effects from scratch (numpy/scipy). No sampled audio.

The sounds are physically-inspired and only aim at the same early-2000s desktop-messenger
character: creaky wooden door, door slam, bubbly water-drop chimes.

    python3 tools/make_sounds.py [--preview DIR]   # writes app/src/main/res/raw/*.wav (44.1 kHz mono 16-bit)
"""
import os, sys, wave
import numpy as np
from scipy.signal import lfilter, fftconvolve

SR = 44100
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res", "raw")
PEAK = 10 ** (-3 / 20)  # -3 dBFS
rng = np.random.default_rng(1999)


def tax(sec):
    return np.arange(int(SR * sec)) / SR


def bandpass(x, freq, q):
    """RBJ constant-0dB-peak band-pass biquad."""
    w0 = 2 * np.pi * freq / SR
    al = np.sin(w0) / (2 * q)
    b = [al, 0, -al]
    a = [1 + al, -2 * np.cos(w0), 1 - al]
    return lfilter(b, a, x)


def lowpass(x, fc, order=2):
    for _ in range(order):
        a = np.exp(-2 * np.pi * fc / SR)
        x = lfilter([1 - a], [1, -a], x)
    return x


def highpass(x, fc):
    return x - lowpass(x, fc, 1)


def smooth_noise(n, fc):
    """Slowly varying noise in roughly [-1, 1] (for jitter / pressure wobble)."""
    v = lowpass(rng.standard_normal(n), fc, 2)
    return v / (np.max(np.abs(v)) + 1e-9)


def creak(sec, f_start, f_end, curve=1.0, pressure=None, bodies=None, jitter=0.07, tension=1.0):
    """Stick-slip friction creak.

    A hinge sticks, builds up elastic energy, then slips: a pulse train whose rate is the
    (rising, jittery) slip frequency. The pulses each have a slow build-up and a sharp release
    (sawtooth-like), amplitude follows an irregular pressure curve (grabs and lets go), and the
    result is pushed through wood-body resonances.
    """
    n = int(SR * sec)
    t = np.arange(n) / SR
    u = t / sec
    f0 = f_start * (f_end / f_start) ** (u ** curve)
    f0 = f0 * (1 + jitter * smooth_noise(n, 35) + 0.02 * smooth_noise(n, 400))
    phase = np.cumsum(f0 / SR)
    frac = phase % 1.0
    # sawtooth-ish: slow stick ramp, fast slip. 'tension' sharpens the release (more squeal)
    saw = frac ** (1.0 + 0.8 * tension) - 0.5
    # random per-slip amplitude
    cyc = np.floor(phase).astype(int)
    amp_per = 0.75 + 0.25 * rng.random(cyc.max() + 2)
    exc = saw * amp_per[cyc]
    exc += 0.12 * rng.standard_normal(n) * (1 - frac) ** 3  # rosin-like grit right at slip
    if bodies is None:
        bodies = [(540, 14, 1.0), (1130, 20, 0.8), (1900, 24, 0.6), (3100, 28, 0.35)]
    out = sum(g * bandpass(exc, f, q) for f, q, g in bodies)
    if pressure is None:
        pressure = np.ones(n)
    return out * pressure


def pressure_curve(sec, knots, wobble=0.35, seed_fc=9):
    n = int(SR * sec)
    t = np.arange(n) / SR
    base = np.interp(t, [k[0] * sec for k in knots], [k[1] for k in knots])
    w = 1 + wobble * smooth_noise(n, seed_fc)
    return np.clip(base * w, 0, None)


def room_ir(sec=0.45, rt=0.3, brightness=2800):
    n = int(SR * sec)
    t = np.arange(n) / SR
    ir = rng.standard_normal(n) * np.exp(-6.9 * t / rt)
    ir = lowpass(ir, brightness, 1)
    ir[: int(0.004 * SR)] *= np.linspace(0, 1, int(0.004 * SR))
    return ir / np.sqrt(np.sum(ir ** 2))


def reverb(x, wet=0.35, **kw):
    ir = room_ir(**kw)
    y = fftconvolve(x, ir)[: len(x)]
    return x * (1 - wet) + y * wet * 3.0


def place(dst, src, at):
    i = int(at * SR)
    end = min(len(dst), i + len(src))
    dst[i:end] += src[: end - i]


def finalize(x, name, fade_in=0.004, fade_out=0.03, preview=None):
    x = x - np.mean(x)
    fi, fo = int(fade_in * SR), int(fade_out * SR)
    x[:fi] *= np.sin(np.linspace(0, np.pi / 2, fi)) ** 2
    x[-fo:] *= np.cos(np.linspace(0, np.pi / 2, fo)) ** 2
    x = x / np.max(np.abs(x)) * PEAK
    data = np.round(x * 32767).astype("<i2")
    os.makedirs(OUT, exist_ok=True)
    with wave.open(os.path.join(OUT, name + ".wav"), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(data.tobytes())
    print(f"{name}: {len(x) / SR:.2f}s peak={np.max(np.abs(x)):.3f}")


def door_open():
    """Buddy signs on: wooden hinge creaks upward, squeals, then the door swings free."""
    sec = 1.2
    n = int(SR * sec)
    p = pressure_curve(sec, [(0, 0), (0.04, 0.5), (0.3, 0.85), (0.6, 1.0), (0.82, 0.7), (0.93, 0.15), (1, 0)], wobble=0.5)
    c = creak(sec, 150, 780, curve=0.85, pressure=p)
    # second, higher "squeak" layer in the last half (the hinge sings as it frees up)
    sq_p = pressure_curve(sec, [(0, 0), (0.35, 0), (0.55, 0.5), (0.8, 0.6), (0.95, 0)], wobble=0.5, seed_fc=7)
    sq = creak(sec, 330, 1500, curve=0.9, pressure=sq_p, bodies=[(1500, 22, 1.0), (2400, 26, 0.7), (3600, 30, 0.35)], jitter=0.05)
    x = c / (np.max(np.abs(c)) + 1e-9) + 0.55 * sq / (np.max(np.abs(sq)) + 1e-9)
    # faint latch tick at start and soft airy swing at end
    tick = bandpass(rng.standard_normal(int(0.02 * SR)), 1800, 3) * np.exp(-tax(0.02) * 260)
    x[: len(tick)] += 0.35 * tick / (np.max(np.abs(tick)) + 1e-9)
    air = bandpass(rng.standard_normal(n), 700, 0.8) * pressure_curve(sec, [(0, 0), (0.7, 0), (0.9, 0.18), (1, 0)], wobble=0.1)
    x += air * 0.5
    x = reverb(x, wet=0.18, sec=0.3, rt=0.18)
    return x


def door_close():
    """Buddy signs off: short descending creak, then a solid wooden slam with room tail."""
    sec = 1.0
    n = int(SR * sec)
    cs = 0.32
    p = pressure_curve(cs, [(0, 0), (0.1, 0.8), (0.8, 1.0), (1, 0.55)], wobble=0.4)
    c = creak(cs, 560, 190, curve=0.9, pressure=p)
    c = c / (np.max(np.abs(c)) + 1e-9) * 0.5
    x = np.zeros(n)
    place(x, c, 0.0)
    t0 = 0.30  # slam moment
    ts = tax(0.6)
    # broadband impact: filtered noise burst
    burst = lowpass(rng.standard_normal(len(ts)), 3200) * np.exp(-ts * 70)
    burst += 0.8 * bandpass(rng.standard_normal(len(ts)), 900, 1.2) * np.exp(-ts * 38)
    # low thump: panel + frame resonances, slightly downward glide
    thump = np.zeros(len(ts))
    for f, d, g in [(78, 15, 1.0), (118, 22, 0.7), (190, 30, 0.45), (310, 40, 0.3)]:
        ff = f * (1 - 0.12 * np.minimum(ts / 0.1, 1))
        thump += g * np.sin(2 * np.pi * np.cumsum(ff) / SR) * np.exp(-ts * d)
    # wood body ring of the door panel
    ring = sum(g * bandpass(rng.standard_normal(len(ts)) * np.exp(-ts * 120), f, 20) for f, g in [(420, 1.0), (760, 0.6)])
    slam = 1.0 * burst / np.max(np.abs(burst)) + 1.3 * thump / np.max(np.abs(thump)) + 0.7 * ring / (np.max(np.abs(ring)) + 1e-9)
    place(x, slam, t0)
    # latch rebound: tiny second knock
    knock = bandpass(rng.standard_normal(int(0.05 * SR)), 1400, 4) * np.exp(-tax(0.05) * 120)
    place(x, 0.35 * knock / np.max(np.abs(knock)), t0 + 0.085)
    x = reverb(x, wet=0.35, sec=0.55, rt=0.38, brightness=2200)
    return x


def drop(f0, f1, sec, decay, bend_tau=0.03, partial2=0.12):
    """Water-drop / bubble: sine whose pitch glides quickly toward f1, with quick exponential decay."""
    t = tax(sec)
    f = f1 + (f0 - f1) * np.exp(-t / bend_tau)
    ph = 2 * np.pi * np.cumsum(f) / SR
    s = np.sin(ph) + partial2 * np.sin(2 * ph + 0.4)
    env = np.exp(-t * decay) * np.minimum(1, t / 0.004)
    nf = int(len(t) * 0.35)
    env[-nf:] *= np.cos(np.linspace(0, np.pi / 2, nf)) ** 2  # no click when the drop is cut
    return s * env


def im_receive():
    """Two rising bubbly notes: 'boo-doop'."""
    n = int(SR * 0.4)
    x = np.zeros(n)
    place(x, drop(560, 800, 0.2, 13, bend_tau=0.05) * 0.9, 0.0)
    place(x, drop(820, 1240, 0.27, 11, bend_tau=0.06) * 1.0, 0.115)
    x = reverb(x, wet=0.12, sec=0.15, rt=0.1, brightness=4000)
    return x


def im_send():
    """Short soft descending bubbly 'blip'."""
    n = int(SR * 0.22)
    x = np.zeros(n)
    place(x, drop(1500, 820, 0.2, 21, bend_tau=0.035, partial2=0.08), 0.0)
    return x


if __name__ == "__main__":
    finalize(door_open(), "door_open", fade_in=0.01, fade_out=0.06)
    finalize(door_close(), "door_close", fade_in=0.006, fade_out=0.08)
    finalize(im_receive(), "im_receive", fade_in=0.003, fade_out=0.04)
    finalize(im_send(), "im_send", fade_in=0.003, fade_out=0.03)
