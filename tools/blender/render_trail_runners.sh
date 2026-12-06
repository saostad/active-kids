#!/usr/bin/env bash
# Renders the four Trail Dash runners and packs app/src/main/assets/trail_dash/runner_<name>.webp.
# Each sheet is one row of 288x288 frames: portrait, 8 run frames (seen from behind), slide, tuck.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
command -v blender >/dev/null || { echo "render_trail_runners: blender is not installed" >&2; exit 1; }
command -v magick >/dev/null || { echo "render_trail_runners: ImageMagick (magick) is not installed" >&2; exit 1; }
blender -b --factory-startup -P "$here/trail_runner.py" -- "$work" >"$work/blender.log" 2>&1 ||
    { tail -30 "$work/blender.log" >&2; echo "render_trail_runners: Blender render failed" >&2; exit 1; }
for name in dash volt nova blaze; do
    frames=("$work/${name}"_*.png)
    [ "${#frames[@]}" -eq 11 ] || { echo "render_trail_runners: $name has ${#frames[@]} frames, expected 11" >&2; exit 1; }
    magick "${frames[@]}" -resize 288x288 +append -strip -define webp:alpha-quality=95 -quality 90 \
        "$repo/app/src/main/assets/trail_dash/runner_$name.webp"
done
echo "Wrote runner_{dash,volt,nova,blaze}.webp in $repo/app/src/main/assets/trail_dash"
