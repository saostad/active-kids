#!/bin/bash
set -eu
cd "$(dirname "$0")"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
python3 tiles.py "$temp/tiles.h"
cc -std=c11 -Wall -Werror -I"$temp" course_test.c -o "$temp/test"
"$temp/test"
