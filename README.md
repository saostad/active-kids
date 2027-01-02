<img src="assets/icon.svg" width="64" height="64" alt="">

# Active Kids

A home-made, camera-based active-play console. An Android phone (built for a Pixel 8 Pro) tracks
players' bodies with MediaPipe and shows games on the TV over USB-C → HDMI, while the phone itself
becomes the parent control panel. ESP32 accessories (wristbands, hit pads, LED targets) come next.

Everything runs on the phone. Video is never saved or uploaded.

Start a new game with the [design brief](GAME_DESIGN.md#brief). Use the
[design guide](GAME_DESIGN.md) for movement, visuals, sound and reference clips,
then check the [playtest checklist](GAME_DESIGN.md#review) and record the evidence in
the [playtest log](PLAYTESTS.md).

## What works now

- **Body tracking**: CameraX feeds MediaPipe Pose Landmarker (lite/full models, GPU with CPU fallback),
  up to 4 players. Each person keeps a stable colour and score slot.
- **Ultrawide camera**: "Rear, widest" picks the shortest-focal-length rear camera and zooms to its
  minimum (below 1× on Pixels). If the phone doesn't offer that to apps, a visible notice says so.
- **TV output**: when an external display appears, the game opens full screen on it (Android
  `Presentation`) and the phone shows settings and touch controls. To stay cool the phone doesn't draw the
  round itself and its screen goes black 20 seconds after the last touch; touch it to bring the controls
  back. **Dark phone screen while on TV** in **Settings → Camera & tracking** switches that off. The game
  opens full screen on the phone when using it by itself or mirroring it. Tap **Phone controls** for Settings.
- **Bubble Pop**: move to burst bubbles rising through a reef, crossing the water and fanning out.
  In Settings → Game rules → Bubble Pop, **Pop movement** sets how much movement counts.
  Set it to zero for stationary touches. **Extra bubbles per friend** controls how much the
  arrival rate grows with additional players. Foot and hip modes keep targets within low reach.
- **Trail Dash** has eleven worlds with three acts each. Choose any world from the start.
  Use the same cards as the game menu. Rest your hands, point at a card and hold until
  its border fills, or tap it. Hold an arm straight out to the side to scroll. Then
  point and hold again to choose your runner from the same grid. Choose difficulty and
  raise one hand to start. Each world remembers
  its own act and checkpoint. After the third act, the world is ready to replay.
  On ground stages, lean or step sideways to change lanes, hop over hurdles and
  holes, and duck under birds. The road splits: your side picks the coin road, the turbo road or the
  cave, and a jump at the right spot leads to the road in the sky. There are flights over gorges,
  loops, springs and pots. Each act is a race. In World 5 **Snowline Express**, dodge
  oncoming trains, duck under signals and jump onto the elevated route over the train roofs.
  In World 7 **Copper Run**, ride a mine cart, switch tracks and jump the broken rails.
  Run `python3 tools/blender/trail_rail.py` to rebuild the railway models in the existing world.
  Snowline Express and Copper Run use raised rails that follow the road through banked turns
  and switches. The rooftop path has its own metal panels. Snow, cinders and suspended ore
  buckets move on the round clock and freeze when the round pauses.
  Scroll one column right to find **Tidal Isles**. In **10-1 Windward Bluffs**, leap across the inlet,
  then take a high road over the cliffs. **10-2 Regatta Pier** opens with a three-way fork
  among sailboats. **10-3 Storm Beacon** takes the race past the storm beacon.
  Jump the full-width pontoons and duck under the low sails.
  **World Tour** is the middle card in the same column as Tidal Isles. Each of its three
  races visits all nine ground worlds and Jetstream Sky. Follow the cyan stretch on the map.
  The jet takes off automatically at halfway in 11-1, a quarter of the way in 11-2 and
  three quarters of the way in 11-3, which ends in the sky. Keep steering, jump to climb,
  duck to dive and spread both arms for thrust. Lower them on an outside lane to recharge.
  Racers change vehicles independently and keep their hearts, place and inventory.
  On the Palm Coast, Cloud Temple, Tidal Isles and Starlight Circuit stretches, the cyan
  edges enclose glass panels. The road is still safe to run on. Adjust **Glass transparency**
  in Trail Dash settings. Zero restores an opaque road without changing the route.
  In World 9 **Jetstream Sky**, every player's
  chosen character sprints down the runway, leaps into their colour-matched fighter jet and blasts
  off into a different route. Lean or step to steer, spread both arms to boost and lower them
  near the edge to recharge. **Settings → Game rules → Trail Dash → Impact volume** adjusts
  crashes and hits independently of the engine, pickups and music. Zero mutes the impacts.
  Rebuild the score and turbine sounds with `python3 tools/audio/jetstream.py` after the impact recordings.
  In **9-1**, steer past the sandstone towers, then follow a river through jungle ruins.
  In **9-2**, weave between icebergs, then skim the harvest road past windmills and combines.
  Duck to collect the low gold trails. In **9-3**, fly between satellites, then dive into a coral
  garden and jump to reach the last gold pickup on rising trails. Missing a bonus relay costs boost.
  In all three acts, jump over the low obstacles, duck under the hanging ones and kick to fire
  a rocket through a target shield. The coloured arrows show when to move. A check mark
  confirms the move will be held past the obstacle. **Jump and duck timing** adjusts the lead time.
  If a friend's shot needs a conflicting movement, that barrier opens without the stunt bonus.
  Follow the gold rings on the steering rows. Collecting three and clearing that row refills
  boost and adds a personal point. The radar shows the final lane of incoming ships and rovers.
  Jump with both arms spread over a launch ramp to roll over the crest and get free acceleration.
  **Roll boost** sets the duration, capped so the jet levels out before the next rings.
  Set it to zero to disable rolls. The camera stays upright throughout the trick.
  Pick a bridge at the fork. The choice sticks until the routes merge. Duck on the left,
  jump for two points on the right or take the high road at a three-way split and jump the gap.
  The right bridge at a three-way split has a breakable shield. A clean crossing earns a bonus.
  In multiplayer, nearby jets carry their pilot’s colour and number. Kick to launch a ball,
  rocket or bomb at the closest pilot ahead (the leader targets the closest behind). If your
  legs are out of view, raise one hand when prompted. Jump over balls, duck under rockets and
  step sideways away from bombs. A hit drains boost and briefly slows the jet without costing a
  heart. **Things to kick at friends** sets the reload time and zero disables throws.
  In **Trail Dash · Jet Flight**, **Jet size** scales the nose, body and wings for both rendering
  and contact. The jet slows and banks according to the impact speed, material and point of contact.
  **Camera smoothing** steadies steering between tracking samples and **Jet tilt response**
  controls how quickly the jet banks and pitches. Rebuild flight
  scenery with `python3 tools/blender/jetstream_course.py`. The riverbank, orchard and coral meshes
  each have a matching WebP texture atlas. Lost River draws nearby banks, foliage and waterfalls
  into a small reflection buffer for each pilot before shading the water.
  Run `python3 tools/blender/jetstream_hazards.py`
  to bake the 24 side obstacles, 12 low and high barriers and their compound collision boxes together.
  **Course length at cruising speed** sets the distance of the three races in each world.
  Boosts shorten the time it takes to reach the line. Hits cost speed and can cost a heart.
  The checkpoint halfway along the course lets you retry the second half.
  You can adjust **Running speed**, **Steering
  look-ahead** and **Trail Dash · Jet Flight** settings in Settings, and **3D picture detail** in
  **Camera & tracking**.
  Rebuild the world with `tools/blender/trail_world.py`; its first lines give the command.
  **Settings → Game rules → Trail Dash → Racers on the course** defaults to 12 racers.
  With one person, 11 computer opponents race against you and each other. Set it to one
  to switch them off or choose any field size up to 12. Friends can join up to **Players at once**,
  taking priority over computer racers. Only human players get a view. **Runner size** scales everyone on foot, including the runway sequence.
  **Computer pace** sets cruising speed on Medium. Easy opponents react later, use less boost
  and attack less often. Hard opponents race at full speed. **Computer skill** adjusts accuracy.
  A white outline and gold chevron mark your character. The full-course diagram shows
  the start, midpoint and finish. The white arrow follows the first active player.
  The first racer across the checkered stripe wins. A dead heat shares the place.
  The race stops at the first human crossing, even if a computer finished earlier.
  Everyone else is ordered by distance left. Every finisher opens the next act.
  Computer racers have the same heart and recovery rules. A racer with zero hearts
  drops out, stops attacking and appears as out of the race in the results.
  In races with opponents, a row of **?** boxes with a green **+** has one box per
  running lane (five by default, three in Settings) or three choices in flight.
  A live bomb has a lit fuse and a warning triangle. Collect a box to equip a ball,
  rocket or bomb immediately. Your previous item becomes next in line. Each racer
  chooses independently. Change **Question box rows**
  in Trail Dash settings to adjust spacing or turn them off. Run over a spring in its
  lane to flip through seven elevated coins. A jump just before the pad starts the same
  arc early. Turn off **Automatic spring jumps** to require that deliberate jump.
  **Starting throws** gives each racer 12 throws by default. Kick once per throw.
  The pack refills at checkpoints, special track sections, flight bridges and changes
  of district in World Tour. Extra pickups and the loaded weapon carry over. Set this to
  zero for normal pickups and reloads, or set **Things to kick at friends** to zero
  to disable throwing. During practice, computer attacks on people are blocked.
  **Follow to pass** charges a blue slipstream behind a nearby rival on the same route.
  Move to the side once charged to spend it on a burst. Set the time to zero to turn it off.
  Chain different moves before the chevrons above the speed gauge fade. A precise move
  or a clean move more than one obstacle row behind the leader adds extra charge.
  Fill all three for a speed burst, or launch a throw to spend a partial charge.
  A crash clears the charge. No time passes on the meter while paused.
  The high road pays off after a clean gap jump. The coin road offers another throw,
  the tunnel offers cover and the fast road offers turbo. On a flight bridge,
  complete the indicated maneuver to earn the bonus.
  In solo races a translucent white marker follows your best recorded pace on the map.
  It uses local split times for each act, difficulty, distance and starting point.
  A checkpoint run has its own record. A second human joining disables the comparison.
  Set **Best pace marker** to zero to stop recording and displaying splits.
  Shots leave the runner's foot and follow the road. Jets fire from under a wing.
  An aligned bomb or rocket can hit the first opponent in its path. **Projectile size**
  controls the visible scale. The shot indicator distinguishes hits, dodges and blocks.
  Jump over balls, duck under rockets and avoid bombs. The first opponent to touch a
  landed bomb on its road sets it off. Nearby racers on the same route can also be thrown
  into the air and slowed. The thrower is exempt. **Bomb radius** starts at 4.5 metres.
  Set it to zero for a single target. A hit costs coins and time but no heart.
  The thrower's panel shows the racers knocked back, even if they fall behind the camera.
  To record a reproducible pack hit in the emulator with the debug app and its test APK
  installed, run `adb shell am instrument -w -e bombProof true com.activekids.test/com.activekids.game.motion.TrailPictureTime`.
  The test preloads a bomb and sets computer skill to zero to isolate the impact. It reports
  the racers hit and distance lost and writes 240 frames to the app's `files/bomb-proof` folder.
  **Character style** adjusts stride and computer tactics. Orbit, Pip, Ember, Nori, Lumi,
  Echo, Pebble and Kite each have their own rigged motion, jump shell and runway aircraft.
  To rebuild these runners and their portraits, run `python3 tools/blender/trail_cast.py`.
  Each of the 33 acts pairs the racing song with its own instrumental. See `tools/audio/trail_score.py`
  to render them with the Jetstream instruments.
  Up to four players can run or fly together. The screen splits into one view per player as they join,
  and everybody takes their own roads or flight paths.
- **Pearl Quest** (راز مروارید) is a tracking puzzle for one or two players.
  Lower your hands while the cups move. Point to either side or raise a hand near
  the middle of your chest for the center cup. Hold until the ring fills. Each
  player gets a separate guess. A correct guess by either player earns one team
  pearl. A miss by both or an unanswered puzzle counts as one shared mistake.
  **Settings → Game rules → Pearl Quest** controls the time to look, movement,
  reach and hold. Each chapter defaults to 45 seconds or the global limit if shorter.
  The [Blender source](tools/blender/pearl_quest.py) builds the four cup models,
  pearl, star and menu emblem.
- **Dawnwing** (بال سپیده) is a side-scrolling rescue flight for one or two people.
  From the initial grid, go left once and pick the lower-left dragon. Raise a hand to start.
  Spread both hands, then lift or lower them together to fly. When the gold lock lights up,
  bring your hands together to breathe a spark. Open your arms before shooting again.
  Dodge the red thorns. The meadow teaches aiming, the crystal hollow adds moving cages,
  and the forge has two seals. Friends can split the two hits and share the rescue goal
  and hearts. Each dragon also shows its own rescues in co-op.
  Settings → Game rules → Dawnwing adjusts hand height and spacing, aim assist, flight
  response, obstacles and rescue timing. The new [art](tools/dawnwing_art.py) and
  [three scores and effects](tools/audio/dawnwing.py) can be rebuilt independently.
- **Magic Piano** plays a short phrase and then asks for the same keys. Only the reply counts.
  Choose **بارون روی کلیدها** or **Raindrop Keys** for the Persian or English song.
  Set **Echo phrase length** to zero for the original song chart.
- **Fruit Punch** can extend a combo to two nearby fruit. **Chain reactions** controls the number
  of links and **Chain reach** sets the maximum distance. Bombs and special fruit are excluded.
- **Freeze Dance** keeps the song in place while up to four dancers hold still.
- **Penguin Parade**: lean with both feet planted to collect fish and avoid snowbanks. Solo.
- **Meteor Shield**: block meteors with your hands. Two players each defend a side of the moon base.
- **Round goals**: timed games show their score target, timer and outcome. Trail Dash uses a finish line.
  New installs have a two-minute time limit and an earliest win of 45 seconds. Trail Dash,
  Penguin Parade, and Meteor Shield have a 30-second practice period before mistakes count.
  After losing a heart, a player or team has 3 seconds to recover. The HUD shows the time left,
  and **Settings → Game rules → All games → Heart recovery time** adjusts it from 2 to 8 seconds.
- **Settings page**: every tunable (camera, model, confidences, players, round length, bubble
  rate/size/speed, hand reach, brightness, skeleton, mirror, sound) with ranges and validation.
- **Visible errors and fallbacks**: problems show as notices on the phone, and fallbacks also show as
  badges on the TV. They're logged under the `ActiveKids` tag; fallbacks carry `fallback=true`.

## Continuing a round

After a win, the next chapter counts down with the enrolled players, current difficulty
and input modes. Each chapter starts with a fresh target and hearts. If you lose after
the first chapter, choose **Retry level** and raise a hand to start there. Leaving for
the game grid starts a fresh run next time. There is no permanent chapter unlock.

[The campaign list](app/src/main/java/com/activekids/game/GameCampaign.kt) follows the
game menu. Trail Dash, Sega Genesis and Taekwondo Dojo keep their own progression.
Zombie Street and Pearl Quest have four chapters each. The other campaigns have two. The [scenery
notes](docs/references/chapter-art.md) record the backgrounds and generation prompts.

| Game | New chapter | How to play |
| --- | --- | --- |
| Bubble Pop | Pearl Reef | Pop one tethered bubble and catch its golden twin. A teammate can finish the pair. |
| Horse Jump | Wildflower Cup | Reach up on the flag side between jumps on the filmed course. |
| Coaster Rush | Switchback | The film and bends mirror together. Keep a hand up while banking. |
| Fruit Punch | Golden Blades | Cut along the gold line to double the fruit value. |
| Soccer Goalie | Crossfire | Track shots from the wings. The yellow mark shows the bounce. |
| Floor Is Lava | Icebound Basalt | Take a gem to cool the stone through the eruption. |
| Balloon Volley | Trade Winds | High lobs drift with the wind on the ship. The direction changes on serve. |
| Animal Safari | Moonlit Pairs | Copy each pair in order for a bonus on the second photo. |
| Freeze Dance | Spotlight | Follow the highlighted hands to match the new poses. |
| Penguin Parade | Flying Fish | Line up with a goldfish and jump for it. |
| Meteor Shield | Fragment Orbit | Guard the red meteor, then move across for the companion crystal. |
| Duck Pond | Reed Islands | Tag birds traveling in both directions to finish a flock. |
| Zombie Street | Rooftop Rescue | Clear the street and hotel. Cross the rooftop bridge and defeat a heavy to stagger the others. |
| Zombie Street | Grocery Run | Walk between shelves. Let shoppers with carts and stop signs pass. Aim for the zombies in the other two lanes. |
| Magic Piano | Mirror Keys | Play Starlight Steps on a reflected chart. Duets stay on their own halves. If this was the opening song, the encore uses the language's Rain track. |
| Pearl Quest | Coral City | Track cups that cross around the middle cup. |
| Pearl Quest | Sky Harbor | Watch all three cups rotate together. |
| Pearl Quest | Palace of Stars | Keep the pearl apart from a red star during mixed exchanges. |
| Dawnwing | Twin Suns | Change height and strike again to rescue both hatchlings. |

All four Zombie Street chapters use **Walking speed** in Game rules → Zombie Street.
The camera keeps walking through the bridge towers and supermarket aisles between
waves and while reloading. Only the hotel has a stationary exit defense. The floor,
rails and shelves use the same distance as the player's steps and freeze on pause.

In Grocery Run, a misdirected shot or close kick costs a heart. A shopper who reaches
the checkout safely has no effect on the score or hearts. The shield still blocks
zombies. Heart recovery applies to both kinds of damage. **Grocery warm-up** in the
Zombie Street settings defaults to zero seconds, so mistakes count from the start.
A loss on this chapter offers **Retry level 4**.

Install both debug APKs on a test emulator, then run
`adb shell am instrument -w -e campaign journey com.activekids.test/com.activekids.game.motion.TrailPictureTime`.
Use `full` for default durations, `check` for all supported player counts in the later
chapters, or `retry` for a stationary player. The probes use generated landmarks and do
not save scores. On an isolated emulator, `all` keeps stills and `reel` writes six
seconds of 30 fps game frames per new chapter under the app's cache for review.
These omit the camera, the shared TV overlay and live audio. Use `-e campaign market`
to aim at a customer, check the heart loss and then hit a zombie. `-e campaign market-clip`
also records 22 seconds of game frames to the app's private cache under `grocery/`.
Use `pearl-clip` to record one guess per Pearl Quest stage and the matching sound events
in the app’s external files directory under `pearl/`.
Use `roof-clip` for the same duration under `bridge/`. Use `street-walk` to check both
routes for motion with a stationary player and for drift when the clock is frozen.

## Trail Dash animation

Each runner has a separate sequence of glances at the camera, nearby rivals and
the sides of the course. **Look-back interval** sets the average number of ordinary
jumps between turns. Zero keeps runners facing forward. Springs and ramps retain their flips.
**Jump cheer chance** controls occasional calls from human players' characters.
They share the **Racer voices** cooldown with passes and hits, which take priority.

After rebuilding the meshes and cast, run the command in [trail_motion.py](tools/blender/trail_motion.py)
to bake the running, airborne and landing clips into `world.bin`. This art step reads
checksum-pinned motion data. The Android build uses the committed file offline.

With both debug APKs on an emulator, use `-e jumpClip ORBIT` with `TrailPictureTime`
to replay four jumps at 60 simulation steps per second. The app's external files directory
contains `jumps/` with frames and timed effect samples. Set `-e jumpSeed 13` to
repeat a sequence or vary the seed to change it. The report lists each accepted
cheer with its frame and asset path. Use `-e springClip true` for the
spring and seven elevated coins.

## Build and install

Requirements: the Android SDK at `~/Android/Sdk` (platform 36) and JDK 21 (pinned in `mise.toml`;
run `mise install`).

```sh
./gradlew testDebugUnitTest      # unit tests (game rules, player tracking, transforms, settings)
./gradlew assembleDebug          # first build downloads the MediaPipe models (~15 MB)
./gradlew lintDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

To run just the desktop playability simulations, use
`mise exec -- ./gradlew testDebugUnitTest --tests '*PlayabilitySimulationTest'`.
They advance the game rules with simulated reaction delays, irregular frame intervals, and missed
moves. They check a route to a win for each game and cover the loss conditions.

For Trail Dash, `TrailPictureTime` reports first frame, median and p95 render times separately
for every ground level and flight sector. Add `-e flightOnly true` for just the six flight sectors.
Compare the same view counts and heat conditions.
The offscreen test includes GPU readback. To measure delivery during play, use the Perfetto
commands in `tools/trail_pacing.sql` and compare gaps over 25 ms on the 60 Hz TV.

On the phone: Settings → About phone → tap **Build number** 7× → Developer options → **USB debugging**.

## GitHub releases

Each push to `main` builds the latest commit, including all changes in that push. GitHub
Actions runs tests and lint, signs and verifies the APK, and publishes it with a SHA-256
checksum. The workflow checks the tip of `main` again before publishing so a superseded
build cannot replace a newer release. Manual `v*` tags must also point to the current tip.

An hourly check at minute 23 UTC picks up the current tip if GitHub suppressed its push
workflow (for example, a `[skip ci]` message). It never backfills older revisions. Retry
failed builds from GitHub Actions while that commit is still current.

Releases from `main` are tagged
automatically as `v<major>.<minor>.<commit-count>` with a matching `versionCode` so Android
treats each build as an in-place upgrade. The workflow checks the signing certificate against the
original sideloaded builds so it can update them in place. GitHub Actions uses the
`APK_SIGNING_KEYSTORE_BASE64` and `APK_SIGNING_KEYSTORE_PASSWORD` repository secrets.

## Hardware setup

1. Mount the phone in landscape under or over the TV, rear camera facing the room. Players stand
   about 2–3 m back.
2. Connect a **USB-C → HDMI adapter with power pass-through** and keep the phone charging, because
   tracking keeps it busy.
3. If the TV shows nothing, update the phone. Some builds also need a display-output toggle under
   Developer options.

Stand in the middle and point at a card to highlight it. Hold until its outline fills to open
the game page. If your hand was already up, lower it first or point to a different card.
Hold an arm straight out to the side at shoulder height to scroll.
You can also tap a card or swipe the grid on the phone. On the game page, lower your hands and then
raise one hand to start. At the end of a round, raise a hand to replay or reach left to see all games.
The same menu works on the phone screen when mirroring. Settings and touch controls are on the phone.

Sega Genesis includes [Sky Relay](tools/sky_relay/README.md), a practice game for one player.
Collect five crystals and chase the moving set on the next pass. Sit to drop through an island or
dodge a drone. Imported games keep their own saves and appear first in the list. Hold a hand up
to press START once. Lower it before sending another press.

For an imported **Ultimate Mortal Kombat 3** Genesis cartridge, keep a hand near your
chest and punch out, or lift a knee or foot while the other foot stays planted. Return
to guard between strikes. The right edge lights up for **A** (punch) and **C** (kick).
Jump sends Up. Raising a hand above guard still sends START. A punch also confirms
your fighter selection. Lean to move one space, then return to centre before the
next choice. A rising bent-arm punch from chest to chin triggers an uppercut.
The C meter shows leg lift and lights up when the console receives the kick.
**Phone controls → Fight menu** returns to the mode menu during the credits, leaving
the current match and keeping manual saves. The shortcut uses the current session's
menu snapshot. If no menu was seen, it opens the Sega library with a notice. Adjust sensitivity
and timing in **Settings → Game rules → Sega Genesis**. These controls apply to the
default pad layout. Other games keep their existing controls.

To run the optional fight replay with your own USA cartridge on a **debug emulator**,
copy the unzipped file into the debug app's private storage as `files/kombat.md`.
With the debug app and its instrumentation installed, run
`adb shell am instrument -w -e combat check com.activekids.test/com.activekids.game.motion.TrailPictureTime`.
The test restores a fight and compares the rendered video area for each body
movement against touch and idle controls. It never reads or writes player saves.

In Sega games, stand comfortably as you lower your starting hand. The green area of the stance
meter shows where to stand still. Step just outside it to walk, or farther to run. Jump upright
to go straight up. To land on something nearby, start in the middle and lean toward it in the air.
Adjust **Center zone** and **Jump steering strength** in **Settings → Game rules → Sega Genesis**.

Sit on the floor for Down. Sitting and jumping are measured against the player's own legs, so the phone can
stand high, low or tilted, and can be moved during a round. The whole body should be in view. If moves
register before they happen, lower **Movement look-ahead** in **Settings → Camera & tracking**; if the phone
gets hot, set **Camera frame rate** there to 30. The phone panel shows the tracking and picture speed, their
delays and the phone's heat; keep it cool and put the TV in its game mode for the quickest response. In a dark
room the camera slows down by itself for a clearer picture; **Dark room limit** sets when.

The app opens in Persian. Switch to English in Settings.

The starter keeps Player 1 for the round. Additional players claim an open seat by holding one hand up.
If the camera loses an enrolled player, that seat waits for the same player to come back into view.
In **Settings → Camera & tracking → Play zone & eye safety**, turn on the step-back pause
and keep **Closest distance limit** above zero. Put a mark where the front of the play
area should be, with clear space to jump and step sideways. Have one player stand still
at the mark, facing the camera with both feet visible. Tap **Set floor line** and move
behind the mark. Recalibrate after moving the camera. Only the ankle row is saved.
Before calibration, the default limit is 45% of the frame from nose to ankle.
The game pauses if it loses sight of the head or both ankles on a detected body.
Body size and the calibrated line are visual estimates. The phone cannot measure the
distance to the TV in metres. Check the pause with an adult before play.

In **Settings → Camera & tracking**, increase **Player tracking loss tolerance** if short tracking gaps prompt you to raise a hand. It defaults to 2 seconds and applies across games.
**Player lock strength** controls how cautious matching is during overlaps.

### Game songs

In **Settings → Display & sound → Game songs**, choose **App language**, **Persian**,
**English** or **Classic**. The default follows the menus. Classic uses the original
recordings. Music volume, effects and coaching remain separate controls.

Each of the 19 games has its own Persian and English recording. Fifteen games alternate
a song with a dedicated instrumental in the opening round. The follow-up chapters
add 37 original instrumental tracks, including a four-piece riding playlist.
Trail Dash rotates ten tracks in both running and flight. Eight new instrumentals
join the selected vocal and the act's own theme. Classic rotates ten of the original
act scores. Short retries continue the rotation during the session. **Settings → Game
rules → Trail Dash → Race music boost** adds 15% to the background level by default
(up to full volume). Set it to zero to match the other games.

Dawnwing uses the current stage’s score. Freeze Dance pauses the track
on each freeze. Magic Piano follows the selected song and switches charts for the encore. Only Sky Relay uses the new songs in the Sega player. Imported
cartridges keep their audio.

The songs play offline. The [production manifest](tools/audio/game_songs.json) lists the
local ACE Music Flash and ACE Step XL takes, writing prompts, lyrics, seeds, hashes and mix
settings. The private weights and source recordings stay outside the project. Check the
packaged masters with `python tools/audio/game_songs.py --check`. With both debug APKs
installed on an emulator, run
`adb shell am instrument -w -e gameSongs true com.activekids.test/com.activekids.game.motion.TrailPictureTime`
to open the recordings with Android's player and test the race playlists.
Use `-e springClip true` in place of `-e gameSongs true` for a five-second seeded
spring replay with the real course, no physical takeoff input and time-stamped sound
effects under the app's external files directory in `spring/`.

## Code map

| Path | What |
|---|---|
| `pose/CameraController.kt` | CameraX setup, widest-lens selection, frame rotation |
| `pose/PoseTracker.kt` | MediaPipe live-stream wrapper, GPU→CPU fallback |
| `pose/PlayerTracker.kt` | Stable player slots across frames |
| `game/GameEngine.kt` | Per-display-frame loop shared by TV and phone views |
| `game/GameView.kt` | Draws camera, skeletons, game; letterboxed 1920×1080 game space |
| `game/bubblepop/` | `BubblePopLogic` (pure, tested) + `BubblePopGame` (drawing, sound) |
| `game/motion/` | Motion game rules, drawing, and shared round controls |
| `display/TvDisplayController.kt` | External display detection and `Presentation` |
| `settings/` | `AppSettings` + specs/validation, SharedPreferences repository |

To add a game, implement `Game`, add an entry to `GameKind`, and put the rules in a pure class with
tests.

## Next

- ESP32 Bluetooth accessories: a shared message format, multi-device connect and auto-reconnect.
