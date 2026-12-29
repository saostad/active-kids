#!/bin/bash
# Rebuild with GNU m68k-elf GCC and Binutils. No Android or Sega SDK required.
set -eu
cd "$(dirname "$0")"
destination=${1:-../../app/src/main/assets/sky_relay.bin}
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
python3 tiles.py "$temp/tiles.h"
m68k-elf-as -m68000 start.S -o "$temp/start.o"
flags=(-m68000)
if [ -n "${M68K_PREFIX:-}" ]; then flags+=("-B$M68K_PREFIX"); fi
m68k-elf-gcc "${flags[@]}" -Os -fno-builtin -ffreestanding -fno-common -Wall -Werror \
  -I"$temp" -c game.c -o "$temp/game.o"
m68k-elf-ld -T cart.ld "$temp/start.o" "$temp/game.o" -o "$temp/game.elf"
m68k-elf-objcopy -O binary --gap-fill 0xff --pad-to 0x20000 "$temp/game.elf" "$temp/cart.bin"
python3 - "$temp/cart.bin" "$destination" <<'PY'
from pathlib import Path
import struct, sys
rom = bytearray(Path(sys.argv[1]).read_bytes())
assert len(rom) == 0x20000
for addr, field in [(0x100,b'SEGA GENESIS    '),(0x110,b'(C)AKID 2026.DEC'),
                    (0x120,b'SKY RELAY'),(0x150,b'SKY RELAY'),(0x180,b'GM AK000001-00'),
                    (0x190,b'J'),(0x1f0,b'JUE')]:
    rom[addr:addr+len(field)] = field
struct.pack_into('>IIII',rom,0x1a0,0,len(rom)-1,0xff0000,0xffffff)
struct.pack_into('>H',rom,0x18e,sum(x[0] for x in struct.iter_unpack('>H',rom[0x200:])) & 65535)
Path(sys.argv[2]).write_bytes(rom)
PY
