"""Dawnwing: three loopable original scores and the short mono effects.
Run at the repo root: uv run --with numpy --with soundfile tools/audio/dawnwing.py
"""
from pathlib import Path
import numpy as np
import soundfile as sf
from jetstream import sr, drums, env, noise, time, tau
from trail_score import note

# Each landscape has a different meter, mode, timbre and melodic question/answer.
PIECES = [
    ("meadow", 118, 4, 57, "flute", "pluck", (0, 7, 9, 5),
     (0, 4, 7, 9, 12, 9, 7, 4, 2, 7, 4, 2, 0, 2, -1, 2)),
    ("hollow", 109, 3, 62, "bell", "wood", (0, -2, -4, -5),
     (0, 7, 10, 12, 15, 14, 7, 5, 3, 0, -2, -5)),
    ("forge", 141, 4, 55, "brass", "reed", (0, 3, -2, -5),
     (0, 7, 0, 10, 12, 7, 10, 5, 3, 7, 3, 2, 0, -2, -5, -2)),
]


def score(name, bpm, meter, key, lead, second, chords, tune):
    beat = 60 / bpm
    length = round(16 * meter * beat * sr)
    music = np.zeros((length, 2), dtype='float32')
    percussion = np.zeros_like(music)
    kick, snare, hat, brush = drums()

    def add(bus, start, voice, gain, pan=0):
        n = round(start * beat * sr) % length
        a = voice[:, None] * np.array([gain * (1 - pan), gain * (1 + pan)])
        first = min(len(a), length - n)
        bus[n:n + first] += a[:first]
        bus[:len(a) - first] += a[first:]

    def play(start, timbre, pitch, dur, gain, pan=0):
        add(music, start, note(timbre, pitch, round(beat * dur * 1000)), gain, pan)

    for bar in range(16):
        b = bar * meter
        root = key + chords[bar % len(chords)]
        play(b, "bass", root - 12, 1.65, .35)
        play(b + 1.5, "bass", root - 5, 1.25, .21)
        for i in range(meter):
            add(percussion, b + i, kick if i % 2 == 0 else brush, .29 if i == 0 else .17)
            add(percussion, b + i + .5, hat, .11, .32)
            if meter == 4 and i % 2 == 1:
                add(percussion, b + i, snare, .12, -.25)
            play(b + i + .5, "keys", root + [7, 12, 19, 12][i], .8, .15, -.42)
            index = (bar % 4) * meter + i
            pitch = key + tune[index] + 12
            if bar % 8 < 6:
                play(b + i, lead if bar % 4 < 2 else second, pitch, .96, .32, .16)
            if i == meter - 1 or bar >= 8:
                play(b + i + .5, second, pitch - 12, .46, .18, .4)
            if bar % 8 >= 6:
                play(b + i, "pluck", root + [0, 7, 12, 19][i], 1.3, .38)
        if name == "forge":
            add(percussion, b + .75, kick, .21)
            add(percussion, b + 2.5, kick, .18)
    mix = np.tanh(music + percussion + .18 * np.roll(music[:, ::-1], round(.375 * beat * sr), axis=0))
    mix *= min(.84 / np.max(abs(mix)), .14 / np.sqrt(np.mean(mix ** 2)))
    path = Path("app/src/main/res/raw") / f"music_dawn_{name}.ogg"
    sf.write(path, mix, sr, subtype="VORBIS", compression_level=.62)
    assert sf.info(path).frames == length
    print(path, length)


def cues():
    out = Path("app/src/main/assets/dawnwing")
    out.mkdir(exist_ok=True)

    def save(name, wave):
        # The mixer expects mono 22050 Hz signed PCM. Smooth both sides of the transient.
        audio = np.tanh(wave) * env(np.arange(len(wave)) / sr, .007, .05)
        pcm = (.5 * (audio[::2] + audio[1::2]) * 19200).astype("<i2")
        (out / f"{name}.pcm").write_bytes(pcm)

    t = time(.24)
    save("spark", (.3 * noise(t, 500, 2600) + .58 * np.sin(tau * (420 * t - 690 * t*t))) * np.exp(-9*t))
    t = time(.32)
    save("crack", (.24 * noise(t, 420, 3400) + .43 * np.sin(tau * 640*t) + .34 * np.sin(tau*961*t)) * np.exp(-14*t))
    t = time(.60)
    chord = np.zeros_like(t)
    for i, pitch in enumerate((76, 80, 83, 88)):
        offset = round(.077 * i * sr)
        wave = note("keys", pitch, 340)
        chord[offset:offset + len(wave)] += .7 * wave
    save("free", chord)
    t = time(.22)
    save("bump", (.52 * np.sin(tau * (176*t - 226*t*t)) + .2 * noise(t, 120, 560)) * np.exp(-12*t))


if __name__ == "__main__":
    for piece in PIECES:
        score(*piece)
    cues()
