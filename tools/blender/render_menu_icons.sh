#!/usr/bin/env bash
# Renders the Blender game-menu icons (posed runners and the Horse Jump pony) into app/src/main/assets/menu/<name>.webp.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
out="$repo/app/src/main/assets/menu"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
command -v blender >/dev/null || { echo "render_menu_icons: blender is not installed" >&2; exit 1; }
command -v magick >/dev/null || { echo "render_menu_icons: ImageMagick (magick) is not installed" >&2; exit 1; }
blender -b --factory-startup -P "$here/menu_icons.py" -- "$work" >"$work/blender.log" 2>&1 ||
    { tail -30 "$work/blender.log" >&2; echo "render_menu_icons: Blender render failed" >&2; exit 1; }
blender -b --factory-startup -P "$here/horse_icon.py" -- "$work/horse_jump.png" >"$work/horse.log" 2>&1 ||
    { tail -30 "$work/horse.log" >&2; echo "render_menu_icons: Blender horse render failed" >&2; exit 1; }
mkdir -p "$out"
for png in "$work"/*.png; do
    name="$(basename "$png" .png)"
    magick "$png" -resize 256x256 -trim +repage -background none -gravity center -extent 256x256 -strip \
        -define webp:alpha-quality=95 -quality 90 "$out/$name.webp"
    echo "Wrote $out/$name.webp"
done
