#!/usr/bin/env bash
# Rebuild Zombie Street's 24 original characters. The art build fetches only pinned motion
# data, never the Ajian character. The Android build uses the committed WebP sheets offline.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
out="$here/../../app/src/main/res/drawable-nodpi"
command -v uv >/dev/null || { echo "Install uv to run the Blender Python module." >&2; exit 1; }
python=(uv run --no-project --python 3.13 --with bpy==5.3.1 --with pillow==13.0.0 python)
"${python[@]}" "$here/zombie_walker.py" -- "$work"
"${python[@]}" "$here/pack_zombies.py" "$work" "$work"
cp "$work"/zombie_*.webp "$out/"
