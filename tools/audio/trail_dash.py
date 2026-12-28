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


# The huge blast is all rumble for its first third of a second. The crisp one gives it the crack that small speakers can play.
huge = level(hit("R09-48", 1.16, 2.4, 0.75), 0.8, 2.2)
crack = level(dying(hit("R30-06", 9.8, 0.9), 0.3), 0.9, 1.6)
save("explosion", level(dying(mix(huge, crack), 1.3), 0.95, 1.6))
save("rocket_hit", level(dying(hit("R30-06", 9.8, 1.5, 0.75), 0.5), 0.85, 1.6))
save("rocket_fly", level(stretch("R30-12", 2.05, 1.45, 0.15, 0.35), 0.5, 1.5))
save("bomb_fall", level(stretch("R12-28", 3.0, 1.5, 0.2, 0.35), 0.32, 1.2))
save("ball_hit", level(hit("R15-20", 4.95, 0.45), 0.85, 1.8))
save("crash", level(mix(level(hit("R29-27", 2.36, 0.5), 0.8, 1.6), level(hit("R28-55", 2.7, 0.5), 0.7, 1.6)), 0.85, 1.4))
save("smash", level(hit("R27-15", 2.64, 0.6, 0.5), 0.8, 1.6))
