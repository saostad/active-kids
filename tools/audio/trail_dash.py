"""Cut Trail Dash's explosions, impacts and crashes from CC0 field recordings.

Run python3 -I tools/audio/trail_dash.py RECORDINGS from the project root. RECORDINGS is a folder with the Red Library
FLAC files named by their tape and take, such as R09-48.flac. THIRD_PARTY_NOTICES.md says where they come from.
"""
from pathlib import Path
import subprocess
import sys

import numpy as np

RATE = 22050
OUT = Path("app/src/main/assets/trail_dash")


def load(take):
    """The whole recording as mono samples from -1 to 1. Anything below 35 Hz only makes speakers rattle."""
    raw = subprocess.run(
        ["ffmpeg", "-v", "error", "-i", str(Path(sys.argv[1]) / f"{take}.flac"), "-ac", "1", "-ar", str(RATE),
         "-af", "highpass=f=35", "-f", "f32le", "-"],
        check=True, capture_output=True,
    ).stdout
    return np.frombuffer(raw, np.float32).astype(np.float64)


def onset(x, near, reach=0.25):
    """The sample where the loud part near this second starts."""
    a, b = int((near - reach) * RATE), int((near + reach) * RATE)
    part = np.abs(x[max(a, 0):b])
    return max(a, 0) + int(np.argmax(part > part.max() * 0.3))


def hit(take, near, seconds, fade=0.6):
    """A bang: starts right before its onset, so it's heard with the picture, and dies away by the end."""
    x = load(take)
    start = max(onset(x, near) - int(0.003 * RATE), 0)
    return ends(x[start:start + int(seconds * RATE)], 0.002, seconds * fade)


def stretch(take, start, seconds, attack, release):
    """Something passing by, from the given second."""
    x = load(take)
    a = int(start * RATE)
    return ends(x[a:a + int(seconds * RATE)], attack, release)


def dying(x, seconds):
    """Lets a bang die away faster than the canyon it was recorded in: down to a third after this many seconds."""
    return x * np.exp(-np.arange(len(x)) / RATE / seconds)


def ends(x, attack, release):
    x = x.copy()
    a, r = max(int(attack * RATE), 2), int(release * RATE)
    x[:a] *= np.linspace(0, 1, a)
    x[-r:] *= np.cos(np.linspace(0, np.pi / 2, r)) ** 2
    return x


def level(x, peak, drive):
    """Rounds off the sharpest peaks, so a TV's small speakers still get a loud, full bang."""
    x = np.tanh(x / np.abs(x).max() * drive)
    return x / np.abs(x).max() * peak


def mix(*parts):
    out = np.zeros(max(len(p) for p in parts))
    for p in parts:
        out[:len(p)] += p
    return out


def save(name, x):
    x[0] = x[-1] = 0
    OUT.joinpath(f"sfx_{name}.pcm").write_bytes(np.round(x * 32767).astype("<i2").tobytes())
    rms = np.sqrt(np.mean(x[:int(0.4 * RATE)] ** 2))
    print(f"{name:11} {len(x) / RATE:.2f} s  peak {np.abs(x).max():.2f}  first 0.4 s rms {rms:.3f}")


def cushion(x, duration, cutoff, pitch, peak):
    """Retain a short piece of the recording and let the low body ring out under it."""
    t = np.arange(round(duration * RATE)) / RATE
    # Filter before the attack envelope, with zero padding to keep the tail out of the onset.
    n = 2 * len(t)
    freq = np.fft.rfftfreq(n, 1 / RATE)
    band = (1 - np.exp(-(freq / 85)**2)) * np.exp(-(freq / cutoff)**2)
    sound = np.fft.irfft(np.fft.rfft(x[:len(t)], n) * band, n)[:len(t)]
    # A little warmth in the phone speaker range, with a quick downward pitch bend.
    phase = 2 * np.pi * pitch * (t + 0.018 * (1 - np.exp(-t * 48)))
    body = np.sin(phase) + 0.24 * np.sin(phase * 2.03)
    sound = level(sound, 0.85, 1.2) + body * 0.55
    return level(ends(dying(sound, duration / 4), 0.009, duration / 2), peak, 1.1)


def impacts(pad, wood, smash, rocket, blast):
    """Short, distinct Trail Dash impacts. Fruit Punch shares the short bomb recording."""
    save("ball_hit", cushion(pad, 0.21, 1150, 195, 0.41))
    save("crash", cushion(mix(pad, wood * 0.45), 0.26, 950, 153, 0.46))
    save("smash", cushion(mix(smash, pad * 0.5), 0.30, 1450, 185, 0.44))
    save("rocket_hit", cushion(mix(rocket, pad * 0.7), 0.32, 1200, 128, 0.46))
    save("bomb_hit", cushion(mix(blast, wood * 0.55), 0.38, 900, 109, 0.49))


def projectiles(air, fall, ball, rocket):
    """Short tails leave the next kick audible. Layered air and a rounded pitch sweep."""
    def sweep(start, end, length, sample, cutoff, tone, peak, attack):
        t = np.arange(round(RATE * length)) / RATE
        p = t / length
        wave = np.sin(2 * np.pi * (start * t + (end - start) * t * p / 2))
        # Resample one continuous take and remove the narrow high whistle.
        src = np.interp(np.linspace(0, len(sample) - 1, len(t)), np.arange(len(sample)), sample)
        hz = np.fft.rfftfreq(len(src), 1 / RATE)
        src = np.fft.irfft(np.fft.rfft(src) * np.exp(-(hz / cutoff)**2) * (1 - np.exp(-(hz / 130)**2)), len(src))
        body = level(src, 1., 1.1) + wave * tone * (1 - p)
        return level(ends(body, attack, length * .80), peak, 1.12)

    save("rocket_fly", sweep(190, 630, .43, air[:round(RATE * .58)], 1700, .22, .32, .028))
    save("bomb_fall", sweep(590, 185, .50, mix(fall, air * .28), 1000, .48, .265, .045))
    save("ball_fly", sweep(390, 210, .19, ball, 1200, .56, .30, .009))
    save("pass", sweep(435, 200, .23, air, 1600, .11, .23, .053))
    t = np.arange(round(RATE * .26)) / RATE
    shield = sum(np.exp(-t * decay) * np.sin(2 * np.pi * t * freq)
                 for freq, decay in [(670, 20), (1005, 27), (1360, 36)])
    save("guard", level(ends(shield, .005, .10), .28, 1.1))
    # Keep the underlying CC0 impact recordings. A rebounding rubber note
    # distinguishes the ball, a short fragment tail distinguishes the rocket.
    t = np.arange(len(ball)) / RATE
    skip = np.maximum(t - .088, 0.)
    rebound = np.sin(2 * np.pi * (440 - 310 * skip) * skip) * np.exp(-skip * 32)
    save("ball_hit", level(ends(ball + .113 * rebound, .005, .095), .4, .83))
    grit = sweep(305, 98, len(rocket) / RATE, air, 1260, .1, .16, .018)
    save("rocket_hit", level(ends(rocket + grit, .004, .18), .44, 1.05))


if __name__ == "__main__":
    huge = level(hit("R09-48", 1.16, 2.4, 0.75), 0.8, 2.2)
    crack = level(dying(hit("R30-06", 9.8, 0.9), 0.3), 0.9, 1.6)
    blast = level(dying(mix(huge, crack), 1.3), 0.95, 1.6)
    save("explosion", blast)
    air = level(stretch("R30-12", 2.05, 1.45, 0.15, 0.35), 0.5, 1.5)
    fall = level(stretch("R12-28", 3.0, 1.5, 0.2, 0.35), 0.32, 1.2)
    pad = level(hit("R15-20", 4.95, 0.45), 0.85, 1.8)
    wood = level(mix(level(hit("R29-27", 2.36, 0.5), 0.8, 1.6), level(hit("R28-55", 2.7, 0.5), 0.7, 1.6)), 0.85, 1.4)
    smash = level(hit("R27-15", 2.64, 0.6, 0.5), 0.8, 1.6)
    rocket = level(dying(hit("R30-06", 9.8, 1.5, 0.75), 0.5), 0.85, 1.6)
    impacts(pad, wood, smash, rocket, blast)

    def pcm(name):
        return np.fromfile(OUT / f"sfx_{name}.pcm", dtype="<i2") / 32767.
    projectiles(np.round(air * 32767.) / 32767., np.round(fall * 32767.) / 32767.,
                pcm("ball_hit"), pcm("rocket_hit"))
