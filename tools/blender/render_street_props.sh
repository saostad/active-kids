#!/usr/bin/env bash
# Renders the Zombie Street shell, supply crate, heart and shield into app/src/main/res/drawable-nodpi/zombie_*.webp.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
out="$repo/app/src/main/res/drawable-nodpi"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
command -v blender >/dev/null || { echo "render_street_props: blender is not installed" >&2; exit 1; }
command -v magick >/dev/null || { echo "render_street_props: ImageMagick (magick) is not installed" >&2; exit 1; }
blender -b --factory-startup -P "$here/street_props.py" -- "$work" >"$work/blender.log" 2>&1 ||
    { tail -30 "$work/blender.log" >&2; echo "render_street_props: Blender render failed" >&2; exit 1; }
pack() {
    magick "$work/$1.png" -resize "$3" -trim +repage -background none -gravity center -extent "$3" -strip \
        -define webp:alpha-quality=95 -quality 90 "$out/$2.webp"
    echo "Wrote $out/$2.webp"
}
pack shell zombie_shell 72x128
pack crate zombie_crate 256x256
pack heart zombie_heart 192x192
pack shield zombie_shield 192x192
