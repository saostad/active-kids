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

The following recordings come from the Red Library of the USC School of Cinematic Arts and Sunset Editorial, published on the Internet Archive under [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/). `tools/audio/trail_dash.py` trims, mixes and levels them and converts them to mono 22.05 kHz PCM. The short Trail Dash impacts combine filtered recordings with a low pitched resonance. `tools/audio/jetstream.py` adds a rush of air to the padded crash for the jets. Fruit Punch shares the short bomb impact and has its own setting for bomb volume, flash and shake.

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

## Trail Dash flight materials (`app/src/main/assets/jetstream/`)

[Poly Haven, CC0](https://polyhaven.com/license). The flight surfaces use 1K WebP diffuse maps from
[Cliff Side](https://polyhaven.com/a/cliff_side), [Mossy Rock](https://polyhaven.com/a/mossy_rock),
[Snow 02](https://polyhaven.com/a/snow_02) and [Rusty Painted Metal](https://polyhaven.com/a/rusty_painted_metal).
The upper hemisphere of the tonemapped
[Kloofendal 48d Partly Cloudy (Pure Sky)](https://polyhaven.com/a/kloofendal_48d_partly_cloudy_puresky)
is stored as `sky.webp`.
`canopy.webp` is a transparent Blender render of [Island Tree 01](https://polyhaven.com/a/island_tree_01).

The original foliage atlas `riverbank.webp` was generated with the built-in ImageGen tool for Trail Dash. It is stored with alpha and sampled in four quadrants. The generation prompt was

> A single production texture atlas of four extremely photorealistic cutout plant specimens for a high-end 3D game, square canvas with transparent background. The image is split into four equal invisible square quadrants in a perfectly regular 2 by 2 grid. Each quadrant contains ONE isolated vegetation cluster photographed straight on against alpha, fills its own square with 5 percent transparent padding. Do not let any branches touch the central grid lines. No grid lines or divider visible. Top left quadrant: dense leafy bright lime-green willow tree with elegant twisting trunk, broad irregular crown and hanging branches, thousands of fine hanging leaves lit by sunshine, whole tree from base of trunk to top. Top right quadrant: mass of wild hanging vines and lush green ivy dangling down from a horizontal ledge, a few tiny purple flowers, long tendrils, hanging DOWN like a curtain. Bottom left quadrant: dense broad riverbank shrub of tropical ferns, detailed sweeping feathered fronds, pointed leaves and lush grass, a few scarlet heliconia flowers. Bottom right quadrant: a beautiful patch of tall intensely colorful red poppies, blue cornflowers and bright small white and yellow daisies amidst a tuft of fresh green meadow grass. All natural live plants, bright warm afternoon light from upper left, very deep cool shadows inside, crisp sunlit edges with real gaps between leaves. Full saturated natural colors. Only these four botanical elements, no dirt, no soil, no horizon, no rocks, no cast shadows outside their silhouettes, no white outlines, no characters, no labels, no text. Transparent empty areas including around the entire silhouettes.

The other two original plant atlases were generated with the same built-in ImageGen tool. The prompt for `orchard.webp` was

> Create a square 2 by 2 vegetation atlas, a production game material with actual transparent alpha. Four individual isolated fully photorealistic 3D botanical cutouts on transparency, each centered in its own square quadrant with uniform 5 percent transparent padding on all sides. The dividing lines are invisible. Do not let specimens overlap into other quadrants. Top LEFT is one expansive lush broadleaf green oak tree in summer with a big crown, a thick short branching trunk and fine sunlit leaves, fully in view to base of trunk. Top RIGHT is one similarly proportioned autumn maple tree with deep fiery orange, amber and golden leaves with red accents, visible tree trunk, whole tree. Bottom LEFT is a group of blooming yellow sunflowers seen from the front, detailed brown seed heads, large leaves and full stems of varying height, set among garden grasses, roughly 8 slightly asymmetrical blossoms on the entire plant group. Bottom RIGHT is a dense thicket of green wild grasses with delicate poppies and blue wildflowers, detailed sparkling stems. All four elements lit by sunny summer daylight from the upper left with leafy shadows. Extremely detailed natural leaves in realistic scale. No outlines, no glow, no scenery, no cast shadows beyond the plants, no ground, no pots, no borders, no text, empty space is fully transparent.

The prompt for `corals.webp` was

> A photorealistic reef vegetation atlas for an advanced 3D diving game. A square containing four separate unlabeled square quadrants in a 2 by 2 layout, isolated coral cutouts on a truly transparent background. Precisely centered in each quarter with a margin. Top left quadrant contains a broad red-orange elkhorn coral head with dozens of intricate irregular branches and pale tips on a small natural rock base. Top right contains a dense patch of tall, twisting, flowing emerald-green and turquoise kelp fronds growing from a tuft. Bottom left contains a cluster of deep purple, pink, and pale lavender sea fans with delicate fractal vein patterns and many gaps between branches. Bottom right contains a mound of honeycomb brain coral, yellow sea sponges and pink anemones on a rugged, mossy rock. Each specimen is isolated with 5 percent padding around it inside its own quadrant, no overlap. Soft light from the surface overhead, fine shifting caustic patterns, saturated natural coral and kelp colors, deep occlusion shadows, photographed from a scuba diver's front-on view, detailed small textures, high fidelity and sharpness. Show these four and nothing else. No water background, no sand or ground plane, no text, no bubbles, no fish, no creatures, no labels, no drawn outlines or frames, no shadows outside silhouettes. All empty pixels transparent.

The original Tidal Isles coastal scenery atlas `headland.webp` was generated with the built-in ImageGen tool using this prompt

> A square botanical and coastal rock cutout atlas for a realistic 3D seaside game, photoreal cutouts on genuine transparent alpha. A regular 2 by 2 grid of four independent objects filling exactly one square quadrant each. No visible grid lines. Leave five percent empty transparent margin between specimens. Top left a wind bent coastal Monterey cypress tree, crooked twisting trunk and irregular sweeping bright green windswept canopy, seen in full from ground to top. Top right a fan of long beach dune grasses blowing sideways in the breeze together with dense low pink thrift, little yellow coastal wildflowers and white daisies. Bottom left a tall, steep sea stack descending into water, just the rock isolated from the water, ragged shale and layered warm limestone cliff with a cap of fresh seaside turf and a few tiny bushes growing in crevices. Bottom right broad coastal driftwood stump and a thicket of silvery-green wild sage, purple lupins and scarlet poppies. Natural crisp warm sunlight, clean silhouettes, sharp, each highly detailed individual subject front on. No background, no soil plane, no water, no sky, no cast shadow beyond silhouettes. No manmade objects, no buildings or people, no lettering, no labels, no lines or watermarks. Fully transparent empty space.

## Bubble Pop reef

The built-in ImageGen tool created the original backdrop `app/src/main/assets/bubble_pop/reef.webp` with the following prompt.

> Create an original, wide 16:9 landscape underwater environment plate for an exceptionally polished family motion arcade game. Art direction: cinematic luminous hand-painted 3D stylized realism, crisp layered shapes, exquisite warm rim lighting, turquoise water, shafts of sunlight glancing through a softly rippled sunlit sea surface across the very top, sandy seabed dappled with light along the bottom, atmospheric distance. View straight toward a wide underwater valley. Left and right form asymmetric framing reefs, with warm tangerine fan coral, branching lavender, pink and gold corals and emerald ribbon kelp anchored in sculpted craggy rocks ONLY at the outermost edges and lower corners. A distant bluish arched rock bridge at the far right recedes into the haze. The CENTRAL TWO THIRDS must be uncluttered open water, medium-dark rich deep azure blue and teal, quiet and readable, smooth diffuse gradient for gameplay on top. A few tiny distant schooling fish silhouettes near the left third. Dim ambient specks of plankton. No player, no people, no large creature, no bubbles, no UI, no lettering, no borders, no logo. This is the background layer only. Fill the entire image.

## Fruit Punch orchard

The built-in ImageGen tool created `app/src/main/assets/fruit_punch/orchard_stall.webp` with this prompt.

> Generate a 16:9 landscape game environment plate for an original family motion game called Fruit Punch. Sunset inside a beautifully crafted Mediterranean citrus market stall, looking straight out to a quiet lush valley of orchards receding to hazy warm terracotta rooftops with distant coastal mountains. Polished painterly 3D animated feature quality with convincing wood grain and vividly lit leaves. Frame the outermost edges only with tall old walnut timbers, climbing glossy green citrus leaves, a little flowering bougainvillea and two small warm hanging brass and green glass lamps. A scalloped green and cream cloth awning across the top 6 percent. A narrow weathered walnut counter at the bottom 8 percent, with woven baskets of small oranges and purple figs, only in the extreme left and right corners. A few late-afternoon sun shafts at the upper edges. The central 75 percent is a continuous, calm, softly atmospheric and defocused view in mid-dark petrol blue, jade and muted blue-greens into the distant orchard valley, deep and open so the gameplay objects will stand out, with a subtle golden pink band of twilight at the horizon at the top third. No fruit or objects in midair, no foreground round objects near center, no people, no mascots, no storefront signs, no game UI, no text, no words or icons, no border, no watermark. Render full bleed, ready to put bright moving targets over.

## Soccer Goalie stadium and kicking sequence

The built-in ImageGen tool created `app/src/main/assets/soccer_goalie/arena.webp` with this prompt.

> A premium original soccer video game background plate, wide landscape 16:9. Goalkeeper's POV facing a world-class, packed open-air football stadium during the final minutes of luminous blue hour, at grass height looking straight out into the pitch from inside the goal. Huge curving oval stadium roof sweeping down to the horizon in the middle, elegant layered trusses and brilliant banks of white floodlights at the UPPER LEFT and UPPER RIGHT sides, atmospheric light haze in the beams, crowds with tiny scattered glints, muted crimson scarves and navy and warm amber sections. Bright teal-green mown grass pitch begins halfway down the image and covers the LOWER HALF with immaculate realistic turf texture, blades of grass and subtle alternating stripes that converge at the distant center. A single distant tiny empty goal is centered on the far side. Leave room to overlay a player and ball. Lush, crisp and atmospheric premium sports illustration, very believable near-photorealistic 3D rendering with rich color and vivid directional lighting. No foreground net or frame, no goalposts near the camera, no white line across the foreground, no text, no banners with writing, no brands, no logos, no UI, no players or balls on the field, no icons, no borders. Wide-angle symmetrical image with straight horizon, perfectly level.

The built-in ImageGen tool created `app/src/main/assets/soccer_goalie/striker.webp` with this prompt.

> Create one 3:2 landscape sprite sheet of SIX poses of an original athletic adult soccer striker, age 25, brown skin, short dark curly hair, vibrant red jersey with ivory trim, navy shorts, red and white socks, bright turquoise boots. Professional stylized 3D sports game character with realistic human anatomy and cinematic self-shading. Six full body figures arranged precisely in THREE equal-width columns and TWO equal-height rows on TRANSPARENT alpha. Each cell is square, invisible grid, no borders, no labels, same proportions, same camera, same character, entire hair and both boots inside each cell, with some clear padding. The camera is at the goal line, the player faces the viewer at a very slight three-quarter angle with his left foot kicking toward the camera. The player's anatomical left is on the RIGHT side of each cell. TOP ROW left to right: (1) leaning into a running approach, (2) sprinting forward with raised knee and arms pumping, (3) plants his right foot and draws kicking leg back far, elbows out. BOTTOM ROW left to right: (4) strikes with left boot at ground level toward camera and slightly toward viewer's right, arms out for balance; (5) follows through with leg swinging high at hip height across his body, balancing on planted right foot; (6) settles onto both feet looking at the shot. Keep all planted feet on same baseline at 93% of each cell height. Make each pose different. No soccer ball, no cast shadow on ground, no field, no text, no numbers, no brands, no team badge, no celebrity, no floating props, no logo.

## Floor Is Lava temple and islands

The built-in ImageGen tool created `app/src/main/assets/floor_is_lava/caldera.webp` with this prompt.

> Design a wide cinematic original 16:9 background painting for a premium family platform game in an ancient flooded volcanic temple. Frontal fixed widescreen view across a pool of lava, camera low above ground. Luminous warm orange-red molten lake fills the bottom 28 percent, with rich streaks of glowing yellow currents and fine dark basalt crust, uninterrupted across the entire bottom edge. No platforms, no stepping stones, no foreground objects in the lava. Upper 72 percent: mysterious immense deep teal basalt cavern with a mist-filled open valley in its center, a narrow distant volcano and tiny glowing streams in the far distance low down. Frame the left and right edges with towering carved monolithic broken temple arches, carved geometric stone, a few cool glowing aqua crystals and thin cascades of brilliant lava spilling from the two sides into the lake below. Warm light bouncing off the rocks, blue evening light coming down through the roof. Hint of green hanging vines and ferns on upper corners. Give the cavern incredible depth, scale and atmosphere, dramatic rim lighting, realistic stylized 3D handpainted rock textures, art directed emerald vs amber colors. Keep center tranquil dark turquoise so three moving characters could be placed across the center. No characters, humans, skeletons, animals, signs, type, logos, game controls or borders. Edge to edge landscape environment only.

The built-in ImageGen tool created `app/src/main/assets/floor_is_lava/islands.webp` with this prompt.

> A transparent game art sprite sheet in a SQUARE image with FOUR small volcanic stepping stone islands arranged precisely as two columns and two rows, each entire island centered in its own equal square cell. These are original realistic polished handpainted 3D platform game sprites, orthographic front angle looking down at 18 degrees to show the entire flat upper surface. Each stone is a wide flat roughly oval octagonal island of blue-black fractured basalt, about TWICE as wide as tall, with clear padding on all sides. Tops are flat horizontal rock decks with concentric worn carved geometric patterns, large enough for a player to stand on. Thick faceted cliffs below rim, spectacular warm bright orange bounced light from unseen lava on the underside. Top row: two variants of SOLID safe basalt with glowing emerald turquoise thin runic inlays around the perimeter, top left with mossy rocky edges and top right with small blue crystals on edge. Bottom row: two variants of DANGEROUS cracking islands, same size and perspective, red-hot orange glowing fissures going through their fractured top decks, breaking open from within. No outlines, no floating debris, no smoke, no lava pool, no background, no connecting shadows, no words or symbols, no characters, no text or UI. Pieces cleanly isolated on transparent alpha.

The built-in ImageGen tool created `app/src/main/assets/floor_is_lava/magma.webp` with this prompt.

> Wide landscape 3:2 game asset sprite sheet on fully transparent alpha. Three separate stylized realistic molten lava fountain VFX sprites seen from the front, each isolated within its own equal-width vertical third and no overlapping. Each fountain is a different irregular upward burst of viscous brilliant orange liquid magma like a volcano fountain exploding vertically out of the water, not a fire, not a flame icon. The upward central jet of each burst has a white yellow-hot fluid core, branching orange fingers, darker red edges, a few flying dark basalt clumps and bright gold molten drops around it. Bases of all three are at y=90% of image height with a short flat splash spreading sideways, tops of each jet near y=12%. FIRST slightly fans left, SECOND taller straight up, THIRD slightly fans right. Cinematic game art, painterly realistic 3D lighting, rich contrasting reds oranges and highlights, fine texture. Each entire jet and its spray must fit within the bounds of its third. No terrain, no crater, no background, no rocks on ground, no smoke, no text, no dividing lines. A transparent asset atlas.

## Balloon Volley beach and robot

The built-in ImageGen tool created `app/src/main/assets/balloon_volley/bay.webp` with this prompt.

> Original wide cinematic 16:9 tropical beach volleyball game environment background, side-on at the boundary of an empty sand volleyball court. Premium sports game concept painting in vivid summer light with convincing stylized 3D textures, brilliant sun hitting from the far right, turquoise breakers, gold sunlit beach, teal sky with puffy clouds, distant blue mountains of a tropical bay. Horizontal sea horizon near 54 percent of image height, curving tide line across at 64 percent, wet sand and a beautifully textured, level warm golden sand court filling the bottom 35 percent with subtle kicked-up sand, rake marks and footprints near edges. At extreme left only a lifeguard observation hut on wooden stilts painted bright coral and white with a turquoise surfboard leaning on it, half-hidden by palms. At extreme right a cropped cluster of palms arching in from upper corner, striped gold parasol, folded beach towels and a blue cooler on the sand. A tiny sailboat far out to sea. Keep the entire middle three quarters remarkably clear and calm from sky to sand; the game ball needs open space. Eye-level view across the beach facing the sea, straight horizon. No court lines, no net, no posts, no players, no people, no game equipment on court, no ball, no typography, no words, no emblems or UI. Edge-to-edge landscape.

The built-in ImageGen tool created `app/src/main/assets/balloon_volley/buddy.webp` with this prompt.

> A single isolated head of an original small sporty beach volleyball robot mascot for a premium 3D game, transparent alpha, square product shot, slight three-quarter view facing left, not looking down. Big round friendly helmet shell made of glossy ivory enamel with bold sunset-orange sports stripe, dark teal sides, round amber ear pieces, short upturned orange sun visor, a wide shiny dark navy glass face display with two bright glowing cyan cheerful open oval eyes looking slightly toward the upper left at a ball, subtle delighted smile, playful personality. A small side antenna ending in a round orange cap. Exquisite believable materials with sunlit rim highlights from above and bounced light underside. Compact smoothly rounded industrial design, polished family game 3D rendering. No neck, no torso, no body, no arms, no lettering, no logos, no floating symbols, no ball, no frame, no scenery. Very clean silhouette fills most of square with narrow transparent margins. This is only the head which will attach to animated body in a 2D game.

## Animal Safari valley and wildlife

The built-in ImageGen tool created `app/src/main/assets/animal_safari/valley.webp` with this prompt.

> Beautiful original widescreen 16:9 landscape plate for a polished wildlife exploration family game. Golden late afternoon at a lush East African savanna waterhole. Distant blue-violet hills, soft apricot clouds, angled rays of warm sun catching floating pollen, ochre grass, a reflective teal river curling from middle distance at 57% height into a calm dark jade pool along the bottom edge. A small distant white waterfall far left of center. Frame left and right edges with massive sculptural acacia trees, richly painted twisting trunks, hanging broad glossy leaves and a few exotic red flowers against dark vegetation. A hand-built wooden wildlife photographer lookout and rope ladder at the extreme right edge. Relaxed, cinematic, beautiful textured and natural, stylish high-end hand-painted 3D animated movie lighting. Clear deep middle 75 percent with simple midtone distant silhouettes so players can overlay there and still be visible. No people, no animals, no foreground objects in the middle, no writing, no interface or border. Full bleed.

The built-in ImageGen tool created `app/src/main/assets/animal_safari/savanna.webp` with this prompt.

> Create a SQUARE transparent texture atlas of exactly nine original richly detailed stylized wildlife portraits for a high-end family nature game. Strict grid, exactly THREE equal-width columns by THREE equal-height rows, no visible lines. One face or bust centered within EACH of the NINE squares. Clear 10 percent transparent margin around every single portrait. No overlap, no crops. Premium dimensional 3D animation quality, lovely believable eyes, natural colors, very detailed fur and feathers, warm rim light and cool reflected light, friendly expressions. All animals facing toward viewer. Top row, from left to right: (1) majestic brown and white eagle with wings spread, (2) cheerful little lime-green tree frog crouching on toes, (3) striking pink flamingo with curled neck balancing on one leg. Middle row: (4) gray African elephant calf with its trunk curved playfully upwards, (5) spotted giraffe face and tall neck, (6) orange-red beach crab with two open claws. Bottom row: (7) playful lion face with a full golden mane, (8) mischievous small brown monkey with large rounded ears and its hand reaching upward, (9) fluffy white rabbit face with both tall ears upright. Uniform sizes and lighting. Pay attention to every cell position. Only these animals. NO borders, backgrounds, solid tiles, accessories, text, logos, numbers, symbols, frames, cast shadows, lettering or other objects.

The built-in ImageGen tool created `app/src/main/assets/animal_safari/companions.webp` with this prompt.

> Create a SQUARE transparent texture atlas of exactly nine original richly detailed stylized wildlife portraits for a high-end family nature game. Strict grid, exactly THREE equal-width columns by THREE equal-height rows, no visible lines. One face or bust centered within EACH of the NINE squares. Clear 10 percent transparent margin around every single portrait. No overlap, no crops. Premium dimensional 3D animation quality, lovely believable eyes, natural colors, very detailed fur and feathers, warm rim light and cool reflected light, friendly expressions. All animals facing toward viewer. Top row, from left to right: (1) baby grey seal with front flippers clapping together, (2) fluffy tawny owl with big bright eyes, (3) ginger tabby kitten raising both paws. Middle row: (4) bright mallard duck with metallic green head and open orange beak, (5) beautiful chestnut horse head with white blaze and chestnut mane, (6) white and black dairy cow head with two curved horns. Bottom row: (7) adorable golden retriever puppy with floppy ears, (8) colorful scarlet macaw parrot with one outstretched wing, (9) rust colored chicken with red comb flapping. Uniform sizes and lighting. Pay attention to every cell position. Only these animals. NO borders, backgrounds, solid tiles, accessories, text, logos, numbers, symbols, frames, cast shadows, lettering or other objects.

## Freeze Dance roof stage

The built-in ImageGen tool created `app/src/main/assets/freeze_dance/rooftop.webp` with this prompt.

> A wide 16:9 original premium motion dance game background, nighttime neon rooftop festival high above a beautiful waterfront city. Straight frontal view, polished glossy violet-blue dance floor filling bottom third, fine perspective grid of inset luminous magenta and cyan LED tiles with reflections. Distant city skyline with many glittering windows and a thin crescent moon reflected in a river, deep indigo sky. At the far outside edges only, vertical stacked large round professional concert speaker cabinets, glowing cyan and hot pink rings in black chrome housing, stage truss arches high across the ceiling carrying stage lamps. Gauzy soft angled cyan and magenta beams through stage haze only at the outer edges, a few tiny floating silver confetti flakes. Wide calm dark open blue-purple middle two thirds with a clear view for dancers to appear later. Cinematic depth, gorgeous sophisticated vivid synthwave concert lighting and photorealistic detailed 3D materials. No disco ball, no text, no letters, no logos, no writing, no UI, no dancers, no characters, no people, no silhouettes, no instruments, no furniture in the center, no borders. Render full bleed.

## Penguin Parade ice and slalom poses

The built-in ImageGen tool created `app/src/main/assets/penguin_parade/fjord.webp` with this prompt.

> Create an original widescreen 16:9 premium family downhill ice racing game background. First-person low perspective looking down a vast smooth frozen arctic fjord, gliding between monumental blue glacier walls toward snow-capped mountains. Perfectly level horizon at about 39 percent from the top. The whole LOWER 60 PERCENT of the picture is a broad uninterrupted, gently reflective smooth turquoise ice surface with fine frost textures, skate streaks in subtle perspective and luminous cyan edges, vanishing point at center. Upper sky: breathtaking dancing luminous mint green, vivid turquoise and violet aurora borealis sweeping obliquely across a deep indigo starry sky behind the mountains, with a tiny sliver of moon off to the right. Warm golden lights from a small cozy wooden marina settlement with a lighthouse on extreme far left, distant jagged floating icebergs at extreme far right. Frame far outside corners with snow on sculpted ice crystals, highly dimensional natural winter materials, crisp rim lights, volumetric arctic mist. Magical but physically believable atmospheric 3D animated feature rendering. Center and lower area open with no foreground obstacles, no animals, no fish, no characters, no cartoons, no penguins, no player, no text, no track markings, no vehicles, no game HUD. Full bleed.

The built-in ImageGen tool created `app/src/main/assets/penguin_parade/slides.webp` with this prompt.

> A single original stylized character animation atlas for a family ice racing game. Landscape 3:2 transparent PNG with exactly SIX whole-body poses of the SAME charming original small Adélie penguin GLIDING ON ITS BELLY toward the viewer across invisible ice, dark navy blue feathers, white face and belly, bright amber feet trailing behind, large friendly brown eyes, little orange beak, bright fluttering crimson and golden stripe scarf and no other accessories. Premium 3D animated feature rendering, cool blue bounced light, warm face light, soft dimensional feathers. Strict three equal columns and two equal rows with six invisible square cells. Each penguin fits entirely within its single square cell, centered both ways with generous transparent margins, same proportions, entire scarf and both flippers visible in each. TOP ROW: three frames of a smooth slalom. Left cell banking strongly and looking toward viewer's LEFT, left flipper skimming low and right flipper up with scarf trailing right. Middle going straight, smiling, BOTH flippers stretched sideways. Right cell banking strongly toward viewer's RIGHT, looking right, left flipper high and right skimming low with scarf streaming left. BOTTOM ROW: left veering left with both flippers swept back, center a joyful brief hop with flippers raised and mouth open, right veering right with both flippers swept back. Same character in every cell. NO background, no ground, no shadows on ground, no ice particles, snow, no text or labels, no extra props, no numbers, no panel borders, no words, no logos.

## Meteor Shield lunar outpost

The built-in ImageGen tool created `app/src/main/assets/meteor_shield/outpost.webp` with this prompt.

> Paint an original ultra-wide 16:9 high-end cinematic game background plate for a children's science fiction arcade game set on a deep blue moon. A colony to defend. The top 80% is mostly DARK ultramarine open starry night for action, rich subtle wisps of blue nebulae fading into nearly black at center. A distant magnificent ringed, slender crescent turquoise planet partially cropped by the upper RIGHT edge. At the very bottom 13% a side view horizon of rugged lunar stone with beautiful miniature 3D industrial pressurized silver habitats, luminous amber portholes, solar cells, slim aerials and radar dishes assembled into two outpost clusters toward each lower corner, pearl rim light, soft moon dust and layers of distant peaks. Keep buildings small and low to the ground, bright against dark. Strong spatial depth, warm-cool contrast, intricate production concept art in a polished stylized realistic digital painting. No HUD, icons, graphics, text, letters, border, meteors, astronauts or characters, no projectiles. Full bleed landscape game art.

## Duck Pond bubble machine

The built-in ImageGen tool created `app/src/main/res/drawable-nodpi/duck_pond_bubbler.webp` with this prompt.

> Create an original single isolated 3D game sprite on transparent background, square. A compact deluxe summer water park BUBBLE MAKER mounted on a small rounded swivel base, like an arcade toy for a lakeside carnival, smooth deep turquoise lacquer body, yellow-orange trim, silver screws and seams, translucent bright cyan glass bubble-water tank with tiny fizz bubbles and realistic glints. Straight orthographic rear three-quarter overhead view, perfectly symmetric left and right. The toy points straight UP toward 12 o'clock at the top center of the image, away from the viewer. Very clear single shallow yellow oval lip at the TOP CENTER of the tube with a dark teal opening inside. Large round hemispherical tank and curved blue and golden mounting feet toward bottom, cute, chunky and beautifully lit. Camera aligned with the object, so nozzle is at x 50%, y 10% and circular base centered at x 50% y 76%. Fills almost the whole canvas, no handle, no arrows, not a weapon, no lettering or numbers, NO separate bubbles or particles above the nozzle, no water spray, no backdrop or ground, no cast shadow. Transparent clean alpha edges.

## Zombie Street night cinema and aquarium

The built-in ImageGen tool created `app/src/main/res/drawable-nodpi/zombie_cinema.webp` with this prompt.

> New original video game texture. 2.4:1 wide horizontal texture for a long block of stylized art deco two-storey brick storefronts at dusk in a lively animated action game. Pure flat orthographic EXACT SIDE ELEVATION FACING THE WALL, no perspective and no depth except the 3D surface relief. Image filled from edge to edge with wall, bottom exactly aligned with bottom of doors, flat roof cornice at very top edge. No sky, NO ground, no road, no vehicles, no characters. A neon-lit corner block in a seaside city. From left to right a cyan neon striped café with warm orange glowing frosted windows and teal awning, chunky brick pilaster, vivid glowing retro theatre ticket windows, wine red canopy with golden light bulbs and dark closed entrance to a vintage arcade, aged cornices, pipes, rooftop facade, rain-damp teal window reflections. Top half an upper storey of varied dark stone with individual softly amber and blue glowing windows and wrought iron balconies; higher style and detail than pixel art, polished dimensional feature animation quality, gorgeous atmospheric cinematic lighting. Flat straight verticals, all parallel, suitable to map onto a wall. NO text, NO words, NO numbers, no logos, no lettering, no trademark, no advertisements, no borders.

The built-in ImageGen tool created `app/src/main/res/drawable-nodpi/zombie_maritime.webp` with this prompt.

> Original wall texture for a stylized animation game, ultra-wide landscape 3:1. Directly facing a long strip of the interior wall of a mysterious maritime natural history museum at night. This is a pure rectangular orthographic flat elevation with NO perspective. Edge-to-edge filled by wall, NO ceiling or floor. Extremely wide panorama, high-end game CGI render. Dark wood dado rail below large arched observation windows filled with pale teal luminous water and shafts of light from above. Behind the glass, an elegant manta ray silhouette, a handful of beautiful glowing jellyfish drifting through water, kelp and rocky aquascape below. Brass-rimmed portholes, amber sconces, dark Victorian wood trimmed pillars at front, vertical copper pipes and an ornate closed double door right at the bottom edge of picture to the left. Dramatic, layered, atmospheric teal against dark walnut panelling, elegant subdivision into distinct sections but no graphic borders. The wall fills the frame exactly. Clearly readable from low resolution. All verticals and horizontals straight parallel. No signs, text, letters, numbers, posters, logos, furniture, characters, people, no sky or ground.

## Magic Piano skyline concert

The built-in ImageGen tool created `app/src/main/res/drawable-nodpi/piano_concert.webp` with this prompt.

> Create a new original wide landscape 16:9 mobile rhythm game BACKGROUND plate. A breathtaking midnight rooftop concert above a futuristic floating city, seen from centre stage looking over the audience. At both far left and far right cropped edges are beautifully rendered dark glossy speaker stacks and slender gold trim art-deco stage trusses with tiny amber lamps, turquoise and violet spotlights cross high above. A crowded arena of distant tiny warm fairy lights and glowing batons, an enchanting layered night skyline with a sliver of a crescent moon at upper left. Glossy midnight indigo concert floor at bottom 15%, elegant reflections of neon lights in the polished surface, low drifting haze, saturated jewel palette. The middle 55 percent is QUIET and dark with subtle depth, almost empty, for game tiles added later. Focus rich atmospheric detail on the outermost edges. High-end stylized game 3D illustration with handsome silhouettes, subtle bloom, theatrical lighting. Symmetric stage framing, no characters or distinct people, no graphic overlays, no logos, no text, no symbols, NO music notes, no keyboard, no piano, no grid or letters, no frame.

## Sky Relay original cartridge cover

The built-in ImageGen tool created `app/src/main/assets/sega_covers/sky_relay.webp` with this prompt.

> Original vertical retro arcade cartridge cover, portrait 3:4 borderless full-bleed, deluxe pixel art poster. Bold custom chunky cream & lemon-yellow 16-bit lettering with a dark navy drop shadow at the very top spelling exactly 'SKY RELAY' on two lines. No other text anywhere. A little original orange space courier leaps between floating grassy rock islands above a sea of fluffy coral clouds at sunset. Big round tangerine pressure helmet with a clean unbroken reflective cyan glass visor (no face or eyes), ivory stripe, compact orange flightsuit, dark navy boots, teal jet pack, a long scarlet scarf flying behind, dynamic joyful jumping silhouette. Glowing faceted golden diamond just out of reach. In the distance a soaring luminous cream sun, indigo mountain ridges, turquoise pines, distant floating lighthouse beacon and glowing magenta/purple evening sky. Strong cinematic pixel clusters, crisp intentional stair-stepped edges, luminous sparkles, rich painted 16-bit pixel art with depth and rimlight. Compose like an iconic classic game cover, no brands, borders, badges or recognizable characters. Highly legible title centered, no added letters besides SKY RELAY.

## Ajian Motion 6.5 in Zombie Street and Trail Dash

The [Ajian motion tracks](https://github.com/Ajian-Motion/ajian-motion/tree/f2fcfedcf6abe4a17a82ee0635134a606dac328e/Motions)
`move/firstwalk`, `move/longStep`, `move/naturalRun` and `regain/CatchFromRush14` supply
joint rotations and weight shifts for Zombie Street. The offline art build adapts their
timing and limb poses, adds recoil and falls, and renders transparent sheets.

Trail Dash uses `move/naturalRun` and `jump/ShortLeft` for the runners' skeletons.
The build retargets the movements, adds glances, gestures and flips, and bakes joint
transforms into `trail_dash/world.bin`. No Ajian character, viewer or inference runtime
ships with the game.

Copyright (c) 2026 Ajian Motion contributors. The [MIT license](app/src/main/assets/zombie_street/Ajian-Motion-LICENSE.txt)
is included in the APK.
