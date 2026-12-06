#!/usr/bin/env bash
# Captures one gameplay frame per game for the game picker cards, from a debug build running on a device or emulator:
# a simulated player plays each game with the floor guides hidden, and the 16:9 game area is saved as
# app/src/main/assets/menu_previews/<game>.webp (1040x585).
#
#   tools/capture_menu_previews.sh [-s SERIAL] [GAME ...]      e.g.  tools/capture_menu_previews.sh -s emulator-5554 DUCK_POND
#
# PREVIEW_WAIT_SECONDS (default 22) is how long each game plays before the frame is taken.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
repo="$(cd "$here/.." && pwd)"
out="$repo/app/src/main/assets/menu_previews"
serial="emulator-5554"
if [ "${1:-}" = "-s" ]; then serial="$2"; shift 2; fi
wait_seconds="${PREVIEW_WAIT_SECONDS:-22}"
command -v adb >/dev/null || { echo "capture_menu_previews: adb is not installed" >&2; exit 1; }
command -v magick >/dev/null || { echo "capture_menu_previews: ImageMagick (magick) is not installed" >&2; exit 1; }
adb -s "$serial" get-state >/dev/null 2>&1 || { echo "capture_menu_previews: device $serial is not connected" >&2; exit 1; }

mapfile -t kinds < <(sed -n '/^enum class GameKind/,/^}/p' "$repo/app/src/main/java/com/activekids/game/Game.kt" |
    grep -oE '^    [A-Z_]+\(' | tr -d ' (')
(( ${#kinds[@]} > 0 )) || { echo "capture_menu_previews: could not read the game list" >&2; exit 1; }
if [ "$#" -gt 0 ]; then
    games=("$@")
else
    games=("${kinds[@]}")
fi
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$out"
failed=0
for game in "${games[@]}"; do
    if [[ " ${kinds[*]} " != *" $game "* ]]; then
        echo "capture_menu_previews: unknown game '$game'" >&2
        exit 1
    fi
    adb -s "$serial" shell am force-stop com.activekids
    adb -s "$serial" shell am start -n com.activekids/.ui.MainActivity --ez sim_players true --ei sim_count 1 \
        --ez sim_preview_capture true --es auto_game "$game" >/dev/null
    sleep "$wait_seconds"
    if ! adb -s "$serial" exec-out screencap -p >"$work/$game.png" || [ ! -s "$work/$game.png" ]; then
        echo "capture_menu_previews: no screenshot for $game" >&2
        failed=1
        continue
    fi
    # The game is letterboxed at 16:9 and full height; find its left edge as the first column that isn't black.
    size="$(magick identify -format '%w %h' "$work/$game.png")"
    width="${size% *}"
    height="${size#* }"
    game_width=$((height * 16 / 9))
    left=$(magick "$work/$game.png" -crop "${width}x1+0+$((height / 2))" +repage -threshold 3% -format '%@' info: | sed -E 's/^[0-9]+x[0-9]+\+([0-9]+)\+.*/\1/')
    if [[ ! "$left" =~ ^[0-9]+$ ]] || (( width < game_width || left + game_width > width )); then
        echo "capture_menu_previews: could not locate the landscape play area for $game on $serial" >&2
        failed=1
        continue
    fi
    magick "$work/$game.png" -crop "${game_width}x${height}+${left}+0" +repage -resize 1040x585 -strip -quality 82 \
        "$out/$(echo "$game" | tr '[:upper:]' '[:lower:]').webp"
    echo "Wrote $out/$(echo "$game" | tr '[:upper:]' '[:lower:]').webp (game area from x=$left)"
done
adb -s "$serial" shell am force-stop com.activekids
exit "$failed"
