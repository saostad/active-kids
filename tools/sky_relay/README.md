# Sky Relay

This original single-player cartridge runs in the same Genesis Plus GX core as a player's imported games. All tiles, poses, level geometry and PSG phrases are made here. The Android build packages [sky_relay.bin](../../app/src/main/assets/sky_relay.bin) directly. It never downloads a game or runs the cross-compiler.

Step to move, jump to send B, and sit to duck or drop through an island. Lower the hand you used to enter the game. Holding a hand up again sends START once and toggles pause. Collect all five crystals, then intercept the moving set above the islands. The warning icon marks the drone's entry side. Contact pushes the courier back and gives a brief recovery window. Practice has no life limit.

## Audio

Active Kids holds the unused C button when a game song supplies the melody or
music is muted. The cartridge keeps channel 1 for movement and pickups. In
Classic mode channel 0 plays the original tune. The Android player remembers the
START edge and pause state with the v2 practice snapshot. The old v1 file stays
on disk because the previous cartridge used different code addresses. Imported
cartridges use their original controller, audio and snapshot formats.

## Rebuilding

Run these from the repository root. The host checks require Python 3, Bash and a C11 compiler. The cartridge also requires [GNU m68k-elf GCC](https://formulae.brew.sh/formula/m68k-elf-gcc) and [Binutils](https://formulae.brew.sh/formula/m68k-elf-binutils) on PATH. On 2026-12-29 the tested versions were 16.2.0 and 2.47. The available LLVM toolchain did not include the 68000 target. The GNU tools build freestanding code without a vendor SDK.

```sh
bash tools/sky_relay/check.sh
bash tools/sky_relay/build.sh
git diff --exit-code -- app/src/main/assets/sky_relay.bin
```

The last command checks reproducibility with the tested toolchain. To write a separate copy, give the build script an absolute output path. Set `M68K_PREFIX` only when GCC needs an explicit directory for the target assembler.

Edit [tuning.h](tuning.h) for the standalone 60 Hz cartridge's physics and timings. Move or resize platforms in [tiles.py](tiles.py) to change the art and collision map together. The in-app Sega Genesis settings control the player's gestures. Test [game.c](game.c) on the host after changes, rebuild the binary and play it on Android to verify video, sound, timing and save states. A change to the cartridge's memory layout needs a new practice save ID.

Hardware references include the [controller protocol](https://www.plutiedev.com/controllers), [VDP commands](https://www.plutiedev.com/vdp-commands) and [PSG sound](https://www.plutiedev.com/psg).
