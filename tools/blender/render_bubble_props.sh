#!/usr/bin/env bash
# Renders the Bubble Pop bubbles (six tints, gold, rainbow, spiky) into app/src/main/assets/bubble_pop/*.webp.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
out="$repo/app/src/main/assets/bubble_pop"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
command -v blender >/dev/null || { echo "render_bubble_props: blender is not installed" >&2; exit 1; }
command -v magick >/dev/null || { echo "render_bubble_props: ImageMagick (magick) is not installed" >&2; exit 1; }
mkdir -p "$out"
blender -b --factory-startup -P "$here/bubble_props.py" -- "$work" >"$work/blender.log" 2>&1 ||
    { tail -30 "$work/blender.log" >&2; echo "render_bubble_props: Blender render failed" >&2; exit 1; }
for name in bubble_0 bubble_1 bubble_2 bubble_3 bubble_4 bubble_5 bubble_gold bubble_rainbow bubble_spiky; do
    [ -f "$work/$name.png" ] || { echo "render_bubble_props: $name.png was not rendered" >&2; exit 1; }
    # Every sprite keeps the same square framing so the bubble fills the same share of it in the game.
    magick "$work/$name.png" -resize 192x192 -strip -define webp:alpha-quality=95 -quality 90 "$out/$name.webp"
    echo "Wrote $out/$name.webp"
done
