#!/usr/bin/env bash
# Rebuild the four portraits of the Trail Dash runners. The running figures are in world.bin, see trail_world.py.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
for name in dash volt nova blaze; do
    portrait="rival_$name"
    if [[ "$name" = dash ]]; then portrait=hero_run; fi
    magick "$here/trail_art/$portrait.webp" -resize 238x238 -background none -gravity center -extent 256x256 -strip -quality 90 \
        "$repo/app/src/main/assets/trail_dash/runner_$name.webp"
done
