#!/usr/bin/env bash
# Renders every Zombie Street walker costume and packs two sheets in app/src/main/res/drawable-nodpi:
#   zombie_walk.webp   one row per costume; 12 walk-cycle columns then 4 stagger columns (180x270 frames)
#   zombie_defeat.webp one row per costume; 6 topple columns (270x270 frames, same scale)
# Costumes 0-5 walk the street; 6-7 (hotel staff) go into zombie_hall_walk.webp / zombie_hall_defeat.webp.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
command -v blender >/dev/null || { echo "render_zombie_walker: blender is not installed" >&2; exit 1; }
command -v magick >/dev/null || { echo "render_zombie_walker: ImageMagick (magick) is not installed" >&2; exit 1; }
blender -b --factory-startup -P "$here/zombie_walker.py" -- "$work" >"$work/blender.log" 2>&1 ||
    { tail -30 "$work/blender.log" >&2; echo "render_zombie_walker: Blender render failed" >&2; exit 1; }
pack() {  # pack OUT_PREFIX COSTUME...
    local prefix=$1; shift
    local rows=() falls=()
    for costume in "$@"; do
        local frames=("$work"/c${costume}_walk*.png "$work"/c${costume}_stagger*.png)
        [ "${#frames[@]}" -eq 16 ] || { echo "render_zombie_walker: costume $costume has ${#frames[@]} frames, expected 16" >&2; exit 1; }
        magick "${frames[@]}" -resize 180x270 +append "$work/row$costume.png"
        rows+=("$work/row$costume.png")
        local fall=("$work"/c${costume}_defeat*.png)
        [ "${#fall[@]}" -eq 6 ] || { echo "render_zombie_walker: costume $costume has ${#fall[@]} defeat frames, expected 6" >&2; exit 1; }
        magick "${fall[@]}" -resize 270x270 +append "$work/defeat$costume.png"
        falls+=("$work/defeat$costume.png")
    done
    local out="$repo/app/src/main/res/drawable-nodpi"
    magick "${rows[@]}" -append -strip -define webp:alpha-quality=95 -quality 90 "$out/${prefix}_walk.webp"
    magick "${falls[@]}" -append -strip -define webp:alpha-quality=95 -quality 90 "$out/${prefix}_defeat.webp"
    echo "Wrote ${prefix}_walk.webp and ${prefix}_defeat.webp in $out"
}
pack zombie 0 1 2 3 4 5
pack zombie_hall 6 7
