"""Pinned, offline art-build inputs for the original Active Kids rigs. No character assets."""
import hashlib
import json
import math
from pathlib import Path
from urllib.request import urlopen

from mathutils import Quaternion


SOURCE = "https://raw.githubusercontent.com/Ajian-Motion/ajian-motion/f2fcfedcf6abe4a17a82ee0635134a606dac328e/"
TRACKS = {
    "rig": "04c65909c83ddf579e0f2dcae7412e77e77e35f1032abc9f4865bfce660f42af",
    "jump/ShortLeft": "202c3a010d1a71802901a647e2abefa682a3ddc825deff78c25a6925f6addfe4",
    "move/firstwalk": "901ed5f2760dd76a97dff1dce94c225e50c85c5ed18fc9d97861f79f807523d3",
    "move/longStep": "3c07a563df3aed37551404e7ea150679e0c36ef1eb108aefa30e68e974d3ee34",
    "move/naturalRun": "ee470475a48ccc7f38bf2cbb039d8799c3a902d905366ba2ba8b456e8a886be3",
    "regain/CatchFromRush14": "c33df5c57e9f54a25f6e99c5da30a3425a3302ee57c97819bd06acb8d5aa542b",
}
Z_UP = Quaternion((1, 0, 0), math.pi / 2)


def read_track(directory, name):
    path = Path(directory) / (name.split("/")[-1] + ".json")
    if not path.exists():
        url = SOURCE + ("" if name == "rig" else "Motions/JSON/") + name + ".json"
        with urlopen(url) as response:
            data = response.read()
    else:
        data = path.read_bytes()
    if hashlib.sha256(data).hexdigest() != TRACKS[name]:
        raise ValueError(f"Ajian Motion checksum mismatch for {name}")
    if not path.exists():
        path.write_bytes(data)
    return json.loads(data)


def smooth(x):
    x = min(max(x, 0), 1)
    return x * x * (3 - 2 * x)


class MotionTracks:
    def __init__(self, directory, tracks):
        rig = read_track(directory, "rig")
        self.offset = {name: 3 + 4 * i for i, name in enumerate(rig["names"])}
        self.tracks = {k: read_track(directory, k)["poses"] for k in tracks}

    def sample(self, track, t):
        a, b = self.tracks[track][int(t):int(t) + 2]
        f = t % 1

        def angles(*chain):
            # XYZW local quaternions, Y up. Fold the source spine into the single chest.
            q = Quaternion()
            for part in chain:
                i = self.offset[part]
                start = Quaternion((a[i+3], *a[i:i+3])).normalized()
                end = Quaternion((b[i+3], *b[i:i+3])).normalized()
                q = q @ start.slerp(end, f)
            return (Z_UP @ q @ Z_UP.inverted()).to_euler()

        return a[0] + f * (b[0] - a[0]), a[1] + f * (b[1] - a[1]), angles
