#!/usr/bin/env python3
"""Generate the VVVF inverter / traction-motor loops shipped with CTCS.

The inverter core is physically grounded: three sine modulation waves 120
degrees apart, a triangle carrier, and a comparator producing the PWM line
voltage. The previous revision had two audible defects:

  1. Every band used a different pulse count (21/15/11/7/5/3/1). Playback then
     rescaled the whole sample by pitch = speed / bandBaseFrequency, so the
     heard carrier became pulseCount * speed. Changing band dropped the carrier
     from ~570 Hz to ~400 Hz, then ~360 Hz ... all the way to ~70 Hz. That
     downward jump at every mode change is the "error beep / modem" sound.
  2. A 2.6x lift on the 1.6-6.5 kHz band plus heavy broadband noise layers made
     the square-wave edges read as digital garble rather than a machine.

Fix: one fixed pulse count for all bands. The generator carrier is
PULSES * baseFrequency, playback pitch is speed / baseFrequency, so the heard
carrier is always PULSES * speed - continuous across all eight bands and rising
with speed the way a real traction inverter does. The modulation index still
climbs per band, so the timbre thins out towards single-pulse operation without
the pitch falling over. Noise is kept as a quiet floor, not the main voice.

Every frequency is an integer multiple of 1/2 Hz so a 2 s buffer holds a whole
number of cycles and loops without a click. Filtering is done in the FFT
domain for the same reason.

Run:  python tools/gen_vvvf.py [outdir]
"""

import os
import sys

import numpy as np
import soundfile as sf

SR = 44100
DUR = 2.0
N = int(round(SR * DUR))
T = np.arange(N) / SR
GRID = 1.0 / DUR
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..",
                   "src", "main", "resources", "assets", "cstc", "sounds")

# Same pulse count in every band => heard carrier = PULSES * speed, no jumps.
PULSES = 40


def hz(f):
    """Snap to the loop grid (0.5 Hz) so the buffer stays seamless."""
    return max(GRID, round(f / GRID) * GRID)


def triangle(phase):
    return 2.0 / np.pi * np.arcsin(np.sin(phase))


def spectrum_filter(x, gain_fn):
    """Apply a magnitude response in the FFT domain; result stays loop-perfect."""
    spec = np.fft.rfft(x)
    fr = np.fft.rfftfreq(len(x), 1.0 / SR)
    return np.fft.irfft(spec * gain_fn(fr), len(x))


def lowpass(x, cutoff_hz, order=1):
    """One-pole (6 dB/oct) roll-off - winding inductance + microphone."""
    return spectrum_filter(x, lambda fr: 1.0 / np.sqrt(1.0 + (fr / cutoff_hz) ** (2 * order)))


def highpass(x, cutoff_hz, order=1):
    return spectrum_filter(x, lambda fr: 1.0 / np.sqrt(1.0 + (cutoff_hz / np.maximum(fr, 1e-6)) ** (2 * order)))


def seamless(a, fade=0.012):
    """Overlap the tail onto the head and drop it, so the wrap point is smooth.

    A PWM line voltage has real step edges, and one can land right on the loop
    boundary. Folding the last `n` samples onto the first `n` and shortening the
    buffer moves the wrap point inside the waveform, where consecutive samples
    are genuinely adjacent.
    """
    n = max(16, min(int(SR * fade), len(a) // 4))
    length = len(a) - n
    out = a[:length].copy()
    w = np.linspace(0.0, 1.0, n)
    out[:n] = a[:n] * w + a[length:length + n] * (1.0 - w)
    return out


def emphasise(x, lo, hi, gain):
    """Lift one band by `gain` (linear) with soft knees, in the FFT domain."""
    lo_e, hi_e = lo * 1.25, hi * 0.8
    def fn(fr):
        rise = np.clip((fr - lo) / max(lo_e - lo, 1e-6), 0.0, 1.0)
        fall = np.clip((hi - fr) / max(hi - hi_e, 1e-6), 0.0, 1.0)
        shape = np.minimum(rise, fall)
        shape = 0.5 - 0.5 * np.cos(np.pi * shape)
        return 1.0 + (gain - 1.0) * shape
    return spectrum_filter(x, fn)


def band_noise(seed, lo, hi, tilt=0.0, edge=0.25):
    """Loop-safe noise band: white noise shaped in the frequency domain."""
    rng = np.random.default_rng(seed)
    fr = np.fft.rfftfreq(N, 1.0 / SR)
    mask = np.zeros_like(fr)
    if hi <= lo:
        return np.zeros(N)
    lo_e, hi_e = lo * (1.0 + edge), hi * (1.0 - edge)
    inner = (fr >= lo_e) & (fr <= hi_e)
    mask[inner] = (np.maximum(fr[inner], 1.0) / max(lo, 1.0)) ** (-tilt)
    ramp_in = (fr > lo) & (fr < lo_e)
    ramp_out = (fr > hi_e) & (fr < hi)
    if ramp_in.any():
        mask[ramp_in] = 0.5 - 0.5 * np.cos(np.pi * (fr[ramp_in] - lo) / (lo_e - lo))
    if ramp_out.any():
        mask[ramp_out] = 0.5 + 0.5 * np.cos(np.pi * (fr[ramp_out] - hi_e) / (hi - hi_e))
    out = np.fft.irfft(np.fft.rfft(rng.standard_normal(N)) * mask, N)
    peak = np.max(np.abs(out))
    return out / peak if peak > 1e-9 else out


def pwm_line(f_base, pulse_count=PULSES, mod_index=0.9):
    """PWM line voltage of a 3-phase bridge: sine vs triangle -> switching states."""
    f_base = hz(f_base)
    f = f_base * T
    u = mod_index * np.sin(2 * np.pi * f)
    v = mod_index * np.sin(2 * np.pi * f - 2 * np.pi / 3)
    carrier = triangle(2 * np.pi * pulse_count * f)
    su = np.where(u > carrier, 1.0, -1.0)
    sv = np.where(v > carrier, 1.0, -1.0)
    line = (su - sv) / 2.0
    return line - line.mean()


# name, modulation index, base frequency (playback pitch = speed / f0).
# Pulse count is deliberately identical in every row - see module docstring.
BANDS = [
    ("vvvf_1", 0.55, 10.0),
    ("vvvf_2", 0.64, 20.0),
    ("vvvf_3", 0.72, 30.0),
    ("vvvf_4", 0.79, 46.0),
    ("vvvf_5", 0.85, 54.0),
    ("vvvf_6", 0.89, 60.0),
    ("vvvf_7", 0.93, 67.0),
    ("vvvf_8", 0.97, 80.0),
]


def build_vvvf(idx, mod_index, f0):
    raw = pwm_line(f0, pulse_count=PULSES, mod_index=mod_index)

    # The PWM switching band is what reads as "electronic". Roll it off hard
    # above ~5 kHz and CUT (not lift) the 1.6-6.8 kHz region: the old 1.3x lift
    # plus a 9.5 kHz ceiling left a bright square-wave whine sitting on top of
    # everything. What remains is the low-order switching tone, enough to
    # convey an inverter without sounding like a synthesiser.
    body = lowpass(raw, 4200.0, order=2)
    body = highpass(body, 45.0, order=1)
    body = emphasise(body, 1600.0, 6800.0, 0.60)
    body /= np.max(np.abs(body)) + 1e-9

    # Motor slot harmonics are now the MAIN voice. These low, pitched partials
    # are what make the ear hear a heavy traction motor rather than a buzzer.
    slot = (0.42 * np.sin(2 * np.pi * hz(f0 * 6) * T)
            + 0.24 * np.sin(2 * np.pi * hz(f0 * 12) * T + 1.1)
            + 0.11 * np.sin(2 * np.pi * hz(f0 * 3) * T + 0.6))

    # Gear whine is present but quiet - a trace, not a layer of its own.
    whine = min(6200.0, max(1600.0, f0 * 40.0))
    gear = (0.016 + 0.002 * idx) * band_noise(100 + idx, whine * 0.95, whine * 1.05, edge=0.3)
    gear *= 0.8 + 0.2 * np.sin(2 * np.pi * hz(2.0) * T)

    # Mechanical floor: rail rumble and broadband air. Raised so the sound has
    # body and masks the pure switching tone.
    rumble = 0.24 * band_noise(200 + idx, 30.0, 130.0, tilt=0.6)
    floor = (0.09 + 0.005 * idx) * band_noise(300 + idx, 150.0, 4200.0, tilt=0.9)

    sig = 0.42 * body + slot + gear + rumble + floor

    # Slow breathing keeps it from sounding like a frozen sample.
    sig *= 1.0 + 0.04 * np.sin(2 * np.pi * hz(0.5) * T + idx) \
        + 0.02 * np.sin(2 * np.pi * hz(1.5) * T + idx * 2)

    sig = np.tanh(sig * 1.08)
    return sig / (np.max(np.abs(sig)) + 1e-9)


def build_motor(idx, f0, pulses, cutoff):
    """Traction motor: mechanical hum dominates; switching band is a quiet underlayer."""
    body = lowpass(pwm_line(f0, pulse_count=pulses, mod_index=0.9), min(cutoff, 3200.0), order=2)
    body = highpass(body, 40.0)
    body /= np.max(np.abs(body)) + 1e-9
    hum = (0.55 * np.sin(2 * np.pi * hz(f0) * T)
           + 0.28 * np.sin(2 * np.pi * hz(f0 * 2) * T + 0.4)
           + 0.14 * np.sin(2 * np.pi * hz(f0 * 3) * T + 1.2))
    whine = min(5600.0, max(1600.0, f0 * 40.0))
    gear = 0.028 * band_noise(400 + idx, whine * 0.95, whine * 1.05, edge=0.3)
    floor = 0.07 * band_noise(500 + idx, 90.0, 3600.0, tilt=0.9)
    rumble = 0.20 * band_noise(600 + idx, 26.0, 110.0, tilt=0.5)
    sig = 0.30 * body + hum + gear + floor + rumble
    sig *= 1.0 + 0.03 * np.sin(2 * np.pi * hz(0.5) * T + idx)
    sig = np.tanh(sig * 1.08)
    return sig / (np.max(np.abs(sig)) + 1e-9)


def build_muffled(source, cutoff_hz):
    """Zero-phase low-pass twin of an existing loop, for wall occlusion.

    Two properties matter here:

    * The filter is applied in the FFT domain with a REAL magnitude response,
      so it is zero-phase. Normal and muffled variants stay aligned sample for
      sample; crossfading between them removes highs instead of producing the
      comb-filter "swish" a causal IIR would.
    * The corner is deliberately low. Playback multiplies every frequency by
      pitch = speed / base, so a 200 Hz corner is heard around 1 kHz at 5x
      speed - still obviously dull next to the ~10 kHz open-air source.
    """
    out = lowpass(source, cutoff_hz, order=2)
    peak = float(np.max(np.abs(out)))
    return out / (peak + 1e-9) if peak > 1e-9 else out


def build_wind(seed, lo, hi, tilt, center=None):
    """Aerodynamic / run wind: broadband hiss with a slow gust envelope.

    Unlike the inverter loops this has no pitched component - a pass-by wind
    should read as a whoosh, not a note. Two layers are generated:
      * low  - body of the air moving around the cars (rumble + mid hiss)
      * high - the bright edge that only appears at speed
    Both are loop-safe band noise (FFT-shaped, so the buffer is periodic) with
    a 0.5 Hz breathing envelope, and every partial is on the 0.5 Hz grid.
    """
    base = band_noise(seed, lo, hi, tilt=tilt, edge=0.2)
    if center is not None:
        base = emphasise(base, center * 0.55, center * 1.8, 1.25)
    # 0.5 Hz and 1.0 Hz both divide the 2 s buffer exactly -> no wrap click.
    gust = 1.0 + 0.16 * np.sin(2 * np.pi * hz(0.5) * T + (seed % 5) * 0.9) \
               + 0.07 * np.sin(2 * np.pi * hz(1.0) * T + (seed % 3) * 1.7)
    base = base * gust
    peak = float(np.max(np.abs(base)))
    return base / (peak + 1e-9) if peak > 1e-9 else base


def write(path, data):
    data = seamless(data)
    peak = float(np.max(np.abs(data)))
    if peak > 1e-9:
        data = data / peak
    data = (data * 0.89).astype(np.float32)
    sf.write(path, data, SR, format="OGG", subtype="VORBIS")
    rms = float(np.sqrt(np.mean(data.astype(np.float64) ** 2)))
    print("wrote %-14s rms=%.3f peak=%.3f" % (os.path.basename(path), rms, float(np.max(np.abs(data)))))


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else OUT
    os.makedirs(out, exist_ok=True)
    for i, (name, mod_index, f0) in enumerate(BANDS, start=1):
        write(os.path.join(out, name + ".ogg"), build_vvvf(i, mod_index, f0))
    # 32 pulses on motor_1 keeps its heard carrier at 40*speed, matching
    # motor_2 (40 pulses, base 64, playback pitch speed/64).
    motor1 = build_motor(1, 20.0, 32, 5000.0)
    write(os.path.join(out, "motor_1.ogg"), motor1)
    write(os.path.join(out, "motor_2.ogg"), build_motor(2, 64.0, 40, 5800.0))

    # Occlusion twins. Built from the SAME base waveforms as vvvf_1/motor_1 so
    # they stay sample-aligned at any playback pitch: vvvf_muffled keeps the
    # inverter's low slot harmonics and drops the switching whine; motor_muffled
    # keeps the hum and drops the gear/air floor.
    write(os.path.join(out, "vvvf_muffled.ogg"), build_muffled(
        build_vvvf(1, BANDS[0][1], BANDS[0][2]), 210.0))
    write(os.path.join(out, "motor_muffled.ogg"), build_muffled(motor1, 190.0))

    # Aerodynamic wind. Low = air around the body (audible from ~40 km/h),
    # high = bright rushing edge (only meaningful at high speed). No pitch:
    # the playback layer fades these in by speed, never rescales them.
    write(os.path.join(out, "wind_low.ogg"), build_wind(700, 70.0, 1400.0, 0.9, center=320.0))
    write(os.path.join(out, "wind_high.ogg"), build_wind(701, 900.0, 9000.0, 0.35, center=2600.0))
    print("done ->", os.path.normpath(out))


if __name__ == "__main__":
    main()
