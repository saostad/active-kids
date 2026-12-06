#!/usr/bin/env bash
# Renders the Trail Dash star coin into app/src/main/assets/trail_dash/prop_coin.webp.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
command -v blender >/dev/null || { echo "render_star_coin: blender is not installed" >&2; exit 1; }
command -v magick >/dev/null || { echo "render_star_coin: ImageMagick (magick) is not installed" >&2; exit 1; }
blender -b --factory-startup -P "$here/star_coin.py" -- "$work/coin.png" >"$work/blender.log" 2>&1 ||
    { tail -30 "$work/blender.log" >&2; echo "render_star_coin: Blender render failed" >&2; exit 1; }
magick "$work/coin.png" -resize 256x256 -trim +repage -background none -gravity center -extent 256x256 -strip \
    -define webp:alpha-quality=95 -quality 90 "$repo/app/src/main/assets/trail_dash/prop_coin.webp"
echo "Wrote $repo/app/src/main/assets/trail_dash/prop_coin.webp"
