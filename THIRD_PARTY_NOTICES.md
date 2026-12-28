# Third-Party Notices

This project incorporates third-party visual assets under the following license:

## `nexu-io/opengame` Space Assets (`app/src/main/assets/meteor_shield/`)

- **Source repository**: <https://github.com/nexu-io/opengame>
- **License**: Apache License, Version 2.0 (<http://www.apache.org/licenses/LICENSE-2.0>)

### Included Files & Modifications

| Local Path | Upstream Source Path | Notes |
| --- | --- | --- |
| `app/src/main/assets/meteor_shield/meteor.webp` | `templates/games/comet-guard/assets/meteor.webp` | Unmodified |
| `app/src/main/assets/meteor_shield/station.webp` | `templates/games/comet-guard/assets/station.webp` | Unmodified |
| `app/src/main/assets/meteor_shield/nebula.webp` | `templates/games/comet-guard/assets/nebula.webp` | Unmodified |
| `app/src/main/assets/meteor_shield/interceptor.webp` | `templates/games/comet-guard/assets/interceptor.webp` | Unmodified |
| `app/src/main/assets/meteor_shield/crystal.webp` | `templates/games/starlight-bastion/assets/crystal.webp` | Modified (Apache-2.0 §4(b)): trimmed the bottom metallic turret pedestal and isolated stray pixels into a floating repair crystal sprite |

## Wikimedia Commons Horse-Riding Footage (`app/src/main/assets/horse_jump/`)

- **Source file**: [`File:Preliminary Cross Country at Stuart HT on Helmet Cam.webm`](https://commons.wikimedia.org/wiki/File:Preliminary_Cross_Country_at_Stuart_HT_on_Helmet_Cam.webm)
- **Creator**: Pete Landon
- **License**: Creative Commons Attribution 3.0 Unported (<https://creativecommons.org/licenses/by/3.0>)

### Included Files & Modifications

| Local Path | Upstream Source | Notes |
| --- | --- | --- |
| `app/src/main/assets/horse_jump/course_meadow.mp4` | `Preliminary_Cross_Country_at_Stuart_HT_on_Helmet_Cam.webm` | Modified (CC BY 3.0): trimmed to `0:08.5–5:26.5` (318.0s), cropped `768×520` at `(192, 92)` to remove the helmet brim while preserving wide horizon depth, scaled to `768×432` 24fps H.264 MP4 (`yuv420p`, `+faststart`), audio track removed |

## Wikimedia Commons POV Adventure Courses (`app/src/main/assets/pov_adventures/`)

All files below were trimmed/cropped, scaled to `768×432` at `24 fps` H.264 Main (`yuv420p`, `+faststart`) with original audio removed:

| Local Path | Upstream Source | Creator & License | Modifications |
| --- | --- | --- | --- |
| `app/src/main/assets/pov_adventures/coaster_rush.mp4` | [`File:Reptilian Bobsled Kings Dominion POV.webm`](https://commons.wikimedia.org/wiki/File:Reptilian_Bobsled_Kings_Dominion_POV.webm) | The Coaster Scoop • CC BY 3.0 (<https://creativecommons.org/licenses/by/3.0>) | Trimmed `0:23.0–1:22.0` (59.0s), scaled `768×432`, audio removed |


## Zombie Street walking animations

“Zombie RPG sprites” by Curt is available under [CC0](https://creativecommons.org/publicdomain/zero/1.0/). The game uses the three front-facing walk frames from each of the six characters in the author's archive, repacked in `zombie_walk.png`. [Original artwork and download](https://opengameart.org/content/zombie-rpg-sprites)

The backdrop in `zombie_street.webp` was created with the built-in image generator. Generation prompt:

> Widescreen 16:9 background plate for an eerie pixel-art arcade survival game. First-person view walking down the middle of a long abandoned city street on a rainy night. Single vanishing point at center, 45% from the top. Deep indigo and petrol blue shadows, pale fog, warm orange pools from old streetlamps, black brick storefronts and dark alley openings on both sides, silhouettes of fire escapes, wet asphalt with reflections. Bright enough to read on a TV. Detailed cinematic retro adventure game pixel art with a restrained palette and crisp chunky pixels. Clear empty street and open foreground, no people, creatures, lettering, interface or weapons.

The first-person prop in `zombie_shotgun.webp` was created with the built-in image generator. Generation prompt:

> Transparent sprite for Zombie Street, a retro first-person arcade game. A single moody, recognizable wood-and-blue-steel double-barrel shotgun seen FROM BEHIND in first person, pointing straight into the screen. Perfect vertical symmetry. Near end is broad, cropped straight across the bottom edge; twin barrels recede toward a narrow centered tip at the top. Foreshortened prominent satin barrel highlights, warm walnut, amber streetlamp edge light, cool moonlight. Broad legible shapes and crisp pixel-art shading for a dark city street. No person, hands, text, HUD, scenery, sparks or shadows outside the silhouette. Transparent background.

The animated street uses a rectified pavement texture from the original backdrop and a separate storefront texture, `zombie_facades.webp`, made with the built-in image generator. Storefront prompt:

> Tileable wide architectural game texture, straight-on orthographic front elevation. Entire 3:1 wide frame filled edge-to-edge by a continuous row of four distinct abandoned dark brick city buildings at midnight, three stories tall, aligned at street level along the bottom edge. Ground floor has boarded shop windows, one burgundy awning, a dark narrow recessed alley with a fire escape, worn blue-green storefront, shuttered loading door. Tall upper windows, a few with warm window light, dull amber pools of light on brick. Cool navy moonlight and damp highlights, eerie detailed cinematic retro pixel art. Cropped flush with masonry at top and both sides. Parallel verticals, no perspective, no sky, no pavement, no lamps in front, no characters or text. This will be wrapped onto actual moving city geometry in a game.

Level two uses original indoor wall art (`zombie_hall.webp`) and a three-frame porter animation (`zombie_ghoul.webp`) made with the built-in image generator. Generation prompts:

> Wide straight-on orthographic game texture of one entire interior corridor wall of an abandoned 1930s municipal building at night. All verticals and horizontals parallel. 3:1 landscape. Camera looks squarely at the wall. Fill entire frame from baseboard at very bottom to crown molding at very top. Four bays of peeling gray cream plaster walls, dark olive and walnut wainscoting, open pitch-black doorway, old brass framed elevator, battered closed wood door, recessed bookshelves. Dusty amber practical wall sconces. Chilling atmospheric realistic survival horror game art; readable, soft dim lighting. No floor, no ceiling, no vanishing point, no people or text. Seamless ends.

> Game character animation sprite atlas on transparent background. Wide landscape strip of exactly THREE equal width cells, same identical lanky undead hotel porter in torn dark green uniform in every cell, facing directly toward the camera. Three full body frames of a creeping walking cycle: left foot forward, feet together, right foot forward. Asymmetric reaching arms, gray gaunt face, eerie pale glowing eyes. Scary realistic illustrated survival-horror video game art, moody warm side lighting with enough highlights on face, shoes and silhouette. No blood. All three figures aligned with identical height, scale and foot baseline, centered within each third with transparent margins. No shadows on ground, labels, borders, words or props.

## Zombie Street combat audio

The following CC0 recordings were trimmed, level-adjusted, and converted to mono 22.05 kHz PCM for the game's sound-effects player.

- The shot uses `bang_07.ogg` by rubberduck. [25 CC0 bang / firework SFX](https://opengameart.org/content/25-cc0-bang-firework-sfx)
- The reload, ready, and empty cues use toy shotgun recordings by JumboSizedFish. [Toy Double Barrel Shotgun Sounds](https://opengameart.org/content/toy-double-barrel-shotgun-sounds)
- The stagger and defeat cues use the zombie clips edited by AbNormalHumanBeing from Proxy Games’ CC0 recordings. [Enemy sounds](https://opengameart.org/content/enemy-sounds)

## Trail Dash explosions, impacts and crashes

The following recordings come from the Red Library of the USC School of Cinematic Arts and Sunset Editorial, published on the Internet Archive under [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/). `tools/audio/trail_dash.py` trims, mixes and levels them and converts them to mono 22.05 kHz PCM. Fruit Punch's bombs use the explosion too.

- [Explosions](https://archive.org/details/Red_Library_Explosions): `R09-48` Huge Explosion with Wood and Sand Debris, `R30-06` Big Crisp Explosions, and `R30-12` Large Gun Shells Fly By and Explode, for the bomb, the rocket's hit and its flight.
- [Guns, Artillery](https://archive.org/details/Red_Library_Guns_Artillery): `R12-28` Cannon Shot and Whistling, for the falling bomb.
- [Fights](https://archive.org/details/Red_Library_Fights): `R15-20` Padded Hits, for the ball.
- [Impacts](https://archive.org/details/Red_Library_Impacts): `R29-27` Short Impact Sweeteners and `R28-55` Thumps on Large Hollow Wooden Surface, for running into something.
- [Crashes](https://archive.org/details/Red_Library_Crashes): `R27-15` String Twang - Wood Crash, for smashing through something.

## Genesis Plus GX Sega Genesis / Mega Drive Emulator Core

- **Source repository**: <https://github.com/libretro/Genesis-Plus-GX> (fetched at build time at pinned commit `51348f65738b0c75f4b8b4488fbc67645e3769af`)
- **Usage**: Compiled as a native JNI library (`libgenesis_jni.so`) to run user-supplied Sega Genesis / Mega Drive ROMs in Retro Sonic. No copyrighted Sega ROMs are bundled with this application.

## Persian Typography (`app/src/main/res/font/`)

- **Vazirmatn** (`vazirmatn_regular.ttf`, `vazirmatn_semibold.ttf`, `vazirmatn_bold.ttf`): Created by Saber Rastikerdar (<https://github.com/rastikerdar/vazirmatn>), licensed under the SIL Open Font License 1.1.
- **Lalezar** (`lalezar_regular.ttf`): Created by Borna Izadpanah (<https://github.com/BornaIz/Lalezar>), licensed under the SIL Open Font License 1.1.

## Jetstream Rally materials (`app/src/main/assets/jetstream/`)

[Poly Haven, CC0](https://polyhaven.com/license). The diffuse maps from
[Aerial Ground Rock](https://polyhaven.com/a/aerial_ground_rock),
[Cliff Side](https://polyhaven.com/a/cliff_side),
[Sandstone Cracks](https://polyhaven.com/a/sandstone_cracks),
[Snow 02](https://polyhaven.com/a/snow_02),
[Mossy Rock](https://polyhaven.com/a/mossy_rock),
[Rusty Painted Metal](https://polyhaven.com/a/rusty_painted_metal)
are encoded as 1K WebP. The upper hemisphere of the tonemapped
[Kloofendal 48d Partly Cloudy (Pure Sky)](https://polyhaven.com/a/kloofendal_48d_partly_cloudy_puresky)
is stored as `sky.webp`.
`canopy.webp` is a transparent Blender render of [Island Tree 01](https://polyhaven.com/a/island_tree_01).
