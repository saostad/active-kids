"""Master local ACE renders and check the packaged Active Kids soundtrack.

Run at the repository root with Python, numpy, soundfile and FFmpeg.
    python tools/audio/game_songs.py --source "/path/to/album"
    python tools/audio/game_songs.py --check

The session folder holds private WAVs and render receipts. Only the finished
stereo files and the small production manifest belong in the Android project.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile

import numpy as np
import soundfile as sf


MANIFEST = Path(__file__).with_name("game_songs.json")
ANDROID = Path("app/src/main")


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def meter(path):
    run = subprocess.run(
        ["ffmpeg", "-nostdin", "-hide_banner", "-xerror", "-i", str(path),
         "-af", "ebur128=peak=true:framelog=verbose", "-f", "null", "-"],
        check=True, stderr=subprocess.PIPE, text=True,
    )
    summary = run.stderr.split("Summary:")[-1]
    return tuple(float(re.search(rf"\b{field}:\s+([-\d.]+)", summary)[1]) for field in ("I", "Peak"))


def destination(game, version):
    folder = "assets/magic_piano" if game == "magic_piano" else "res/raw"
    return ANDROID / folder / f"music_kids_{game}_{version}.ogg"


def master(source, output, take, config):
    if digest(source) != take["sourceSha256"]:
        raise ValueError(f"{source.name}: wrong take for {output.name}")
    frames, rate = sf.read(source, dtype="float32", always_2d=True)
    if rate != config["rate"] or frames.shape[1] != 2 or not np.isfinite(frames).all():
        raise ValueError(f"{output.name}: expected finite stereo at {config['rate']} Hz")
    frames = frames[:round(take["duration"] * rate)]
    fade_in = round(config["attack"] * rate)
    fade_out = round(take.get("release", config["release"]) * rate)
    frames[:fade_in] *= np.sin(np.linspace(0, np.pi / 2, fade_in))[:, None]
    frames[-fade_out:] *= np.cos(np.linspace(0, np.pi / 2, fade_out))[:, None] ** 2
    # Use a fixed gain for the entire song. Keep the quieter verse and the bigger chorus.
    with tempfile.TemporaryDirectory() as work:
        trimmed = Path(work) / "trimmed.wav"
        sf.write(trimmed, frames, rate, subtype="FLOAT")
        loudness, _ = meter(trimmed)
        frames *= 10 ** ((config["lufs"] - loudness) / 20)
        # Round off only the highest transients and reserve headroom for Vorbis reconstruction.
        knee, ceiling = config["knee"], config["ceiling"]
        peaks = np.abs(frames) > knee
        over = np.abs(frames[peaks]) - knee
        frames[peaks] = np.sign(frames[peaks]) * (knee + (ceiling - knee) * np.tanh(over / (ceiling - knee)))
        output.parent.mkdir(parents=True, exist_ok=True)
        # Feed Vorbis in bounded blocks. A single multi-million-frame write can crash libsndfile.
        with tempfile.TemporaryDirectory(dir=output.parent) as staging:
            pending = Path(staging) / output.name
            with sf.SoundFile(pending, "w", rate, 2, format="OGG", subtype="VORBIS",
                              compression_level=config["compression"]) as writer:
                writer.title = take["title"]
                writer.artist = "Active Kids"
                for start in range(0, len(frames), rate):
                    writer.write(frames[start:start + rate])
            decoded = check(pending, take, config)
            pending.replace(output)
            return decoded


def check(path, take, config):
    frames, rate = sf.read(path, dtype="float32", always_2d=True)
    if frames.shape != (round(take["duration"] * rate), 2) or rate != config["rate"]:
        raise ValueError(f"{path.name}: wrong duration, channels or rate")
    if not np.isfinite(frames).all() or frames.max() <= 0:
        raise ValueError(f"{path.name}: invalid audio")
    loudness, peak = meter(path)
    if abs(loudness - config["lufs"]) > config["tolerance"] or peak >= config["maxPeak"]:
        raise ValueError(f"{path.name}: {loudness} LUFS, peak {peak} dBTP")
    print(f"{path.name}: {len(frames) / rate:.3f}s  {loudness} LUFS  {peak} dBTP", flush=True)
    return hashlib.sha256(frames.tobytes()).digest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--source", type=Path)
    mode.add_argument("--check", action="store_true")
    args = parser.parse_args()
    album = json.loads(MANIFEST.read_text())
    config = album["mix"]
    seen = set()
    for game, arrangement in album["games"].items():
        for version, take in arrangement["takes"].items():
            path = destination(game, version)
            if args.source:
                data = master(args.source / take["wav"], path, take, config)
            else:
                data = check(path, take, config)
            if data in seen:
                raise ValueError(f"{path.name}: duplicated music")
            seen.add(data)
    print(f"{len(seen)} distinct stereo masters checked")


if __name__ == "__main__":
    main()
