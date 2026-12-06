#!/usr/bin/env bash
# Rebuild the four Trail Dash atlases. Optionally pass an existing hedgehog_runner.py render directory.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/../.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
art="$here/trail_art"
frames="${1:-$work/render}"
if [ "$#" -eq 0 ]; then
    mkdir -p "$frames"
    blender -b -t 4 --factory-startup --python-exit-code 1 -P "$here/hedgehog_runner.py" -- "$frames"
fi
for name in dash volt nova blaze; do
    portrait="rival_$name"
    case "$name" in
        dash) portrait=hero_run; hue=100 ;;
        volt) hue=8 ;;
        nova) hue=137 ;;
        blaze) hue=169 ;;
    esac
    cells=("$work/portrait.png")
    magick "$art/$portrait.webp" -resize 238x238 -background none -gravity center -extent 256x256 "$work/portrait.png"
    for ((n=1; n<=24; n++)); do
        printf -v frame '%s/%s_%04d.png' "$frames" "$name" "$n"
        cells+=("$frame")
    done
    if [[ "$name" = dash ]]; then
        magick "$art/hero_slide.webp" -resize 206x142 -background none -gravity south -extent 256x256 "$work/slide.png"
        cells+=("$work/slide.png")
    else
        cells+=("$frames/${name}_0025.png")
    fi
    magick "$art/hero_spinball.webp" -modulate "100,100,$hue" -resize 184x184 -background none -gravity center -extent 256x256 "$work/ball.png"
    cells+=("$work/ball.png" "$frames/${name}_0026.png")
    magick montage "${cells[@]}" -background none -tile 7x4 -geometry '256x256+0+0' -strip -quality 90 "$work/runner_$name.webp"
done
cp "$work"/runner_*.webp "$repo/app/src/main/assets/trail_dash/"
