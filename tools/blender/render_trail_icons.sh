#!/usr/bin/env bash
# Rebuild the pictures of the ball, rocket and bomb that Trail Dash shows once a player holds one.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
blender -b --factory-startup --python-exit-code 1 -P "$here/trail_icons.py" -- "$work"
for icon in icon_ball icon_rocket icon_bomb; do
    magick "$work/$icon.png" -trim +repage -resize 184x184 -background none -gravity center -extent 192x192 -strip -quality 90 "$repo/app/src/main/assets/trail_dash/$icon.webp"
done
