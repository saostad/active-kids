#!/usr/bin/env bash
# Renders every Zombie Street walker costume and packs two sheets in app/src/main/res/drawable-nodpi:
#   zombie_walk.webp   one row per costume; 12 walk-cycle columns then 4 stagger columns (180x270 frames)
#   zombie_defeat.webp one row per costume; 6 topple columns (270x270 frames, same scale)
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
command -v blender >/dev/null || { echo "render_zombie_walker: blender is not installed" >&2; exit 1; }
command -v magick >/dev/null || { echo "render_zombie_walker: ImageMagick (magick) is not installed" >&2; exit 1; }
blender -b --factory-startup -P "$here/zombie_walker.py" -- "$work" >"$work/blender.log" 2>&1 ||
    { tail -30 "$work/blender.log" >&2; echo "render_zombie_walker: Blender render failed" >&2; exit 1; }
rows=()
defeat=()
for costume in 0 1 2 3 4 5; do
    frames=("$work"/c${costume}_walk*.png "$work"/c${costume}_stagger*.png)
    [ "${#frames[@]}" -eq 16 ] || { echo "render_zombie_walker: costume $costume has ${#frames[@]} frames, expected 16" >&2; exit 1; }
    magick "${frames[@]}" -resize 180x270 +append "$work/row$costume.png"
    rows+=("$work/row$costume.png")
    falls=("$work"/c${costume}_defeat*.png)
    [ "${#falls[@]}" -eq 6 ] || { echo "render_zombie_walker: costume $costume has ${#falls[@]} defeat frames, expected 6" >&2; exit 1; }
    magick "${falls[@]}" -resize 270x270 +append "$work/defeat$costume.png"
    defeat+=("$work/defeat$costume.png")
done
magick "${defeat[@]}" -append -strip -define webp:alpha-quality=95 -quality 90 "$repo/app/src/main/res/drawable-nodpi/zombie_defeat.webp"
magick "${rows[@]}" -append -strip -define webp:alpha-quality=95 -quality 90 "$repo/app/src/main/res/drawable-nodpi/zombie_walk.webp"
echo "Wrote zombie_walk.webp and zombie_defeat.webp in $repo/app/src/main/res/drawable-nodpi"
