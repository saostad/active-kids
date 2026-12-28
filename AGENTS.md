# Active Kids game rules

These universal rules apply to **every game** in Active Kids (existing and future). They are enforced centrally by the shared engine (`GameEngine`, `GameRoster`, `PlayerTracker`, `ObjectiveGame`, and `GameView`) so individual games inherit them automatically.

## 1. Starting and joining a round

- **Only one player starts every game.** The single person who completes the raised-hand hold to start the round becomes **Player 1** (`slot 0`). Even if multiple people stand in frame or raise hands simultaneously, only one person starts as Player 1. A touch, a phone command or pointing at a card in the game grid can select a game (opening its page), but the round must wait for someone to complete the raised-hand hold. Apply this rule to starts, replays, and retries.
- **Additional players join only by raising a hand, capped by Settings.** Every additional player must complete their own raised-hand hold during the round to claim an open seat (`P2`, `P3`, `P4`), strictly capped by `minOf(AppSettings.maxPlayers, GameKind.supportedPlayers)` (configured by **Players at once** on the Settings page). Seeing someone on camera, choosing a multiplayer capacity, or another player starting the game does not enroll them. Single-player games or `AppSettings.maxPlayers == 1` admit only Player 1.
- Pass only enrolled players from `GameRoster` to game logic.

## 2. Auto-pause on player exit & raise-hand resume

- **Never finish or fail a round** just because a player stepped out of frame (while `AppSettings.pauseWhenPlayerLeaves` is enabled — the default).
- When **all active enrolled players** leave the camera frame past the short absence grace window (`AppSettings.playerLossToleranceSeconds`, preventing false pauses during jumps or motion blur), `GameEngine` automatically pauses the round — freezing `Game.update(dtMs, ...)`, timers, hazards, POV videos, and background music — and `GameView` displays the pause overlay.
- While paused for missing players, a returning player steps back into frame and completes a **raised-hand hold** to reclaim their paused seat and continue right where they left off (exact time, score, lives, wave, and video frame), even if the camera tracker assigns them a new `trackId`. Standing with arms down or walking past must not resume the game.
- In multiplayer rounds, if **some** enrolled players step out while at least one enrolled player remains in frame, the remaining players keep playing uninterrupted. Input for the missing seat is withheld; the missing player can automatically reconnect on their existing `trackId`, or reclaim the missing seat via a deliberate raised-hand hold after `GameRoster.MISSING_RECLAIM_GRACE_MS`.
- Eliminated seats stay closed for the rest of the round and cannot be reclaimed.

## 3. Translucent player skeletons

- Enrolled players are rendered with a light, translucent body skeleton overlay (`AppSettings.showSkeleton = true`, default `skeletonOpacityPercent = 45%`) and color-coded `P1`, `P2`, ... badges drawn **above** the game’s background and scenery by default in `GameView`.
- Only enrolled players get active player skeletons and badges so everyone in the room can instantly see which person is being tracked as which player. Unenrolled people and bystanders remain unmarked unless they are actively raising a hand to join or resume.
- Games draw inside `Game.draw(...)` beneath the shared overlay pass. Horse Jump, Coaster Rush, Retro Sonic and Trail Dash use their full-brightness gameplay view during active play. GameView shows tracking again during setup, loss-of-player recovery and proximity warnings.

## 4. Anti-jump identity lock

- Keep each enrolled seat locked to its enrolled person (`PlayerTracker` + `AppSettings.playerLockPercent`). When tracking is uncertain, occluded, or a bystander crosses in front of a player, withhold input (or pause if all active players disappear) rather than silently jumping control to another person.
- Never allow an unenrolled bystander to hijack an active seat simply by standing closer or walking through the frame.

## 5. Heart recovery after a hit

- After losing a heart, the affected player or team gets **Heart recovery time** from Settings → Game rules → All games (`AppSettings.heartRecoverySeconds`, 3 seconds by default). During that window, further hits cost zero hearts and do not extend the window. When players have separate heart counts, each player's protection runs independently.
- `ObjectiveGame` owns heart loss and shows the protection countdown on the game HUD. The countdown advances with gameplay time and freezes whenever the round pauses.
- Heart and shield pickups go through `ObjectiveGame` too: a game with pickups implements `HeartRecoveryGame`, offers a heart only to players `updateHeartEligibility` reports as missing one, and heals by lowering its reported mistake count. Protective pickups (shields) must not be used up while `updateHeartsAtRisk` is false (warm-up), because those hits cost nothing.

## 6. Helper labels fade after the first few objects

- Text that teaches what to do with an object — "JUMP!", "DUCK", "STEP LEFT", "REPAIR +2", "RAISE HAND!", an enemy-type badge, a how-to banner — shows only for the **first few objects of each kind**, then disappears so it stops taking up the screen. The count is **Helper labels per object type** in Settings → Game rules → All games (`AppSettings.helperHintRepeats`, 3 by default; 0 hides them from the start).
- Gate every such label with a `HintBudget` (`TimedMotionGame.hints`; games that don't extend `TimedMotionGame` keep their own `HintBudget(settings.helperHintRepeats)`): `hints.show(key, objectId)` returns true for the first N distinct objects under that key and keeps returning true for an object it already admitted, so a label never vanishes halfway through an object's approach. Use one key per object kind, and a stable id per object (a data-class instance, a spawn counter or an arrival time; never something that repeats, such as a wrapped index).
- A standing how-to line that isn't tied to one object retires once its objects have been introduced: draw it while `!hints.exhausted(key)`.
- Keep what isn't teaching: warnings ("!"), countdowns, status, scores and changing values (a heavy enemy's remaining hits once it's damaged) stay visible. Icons, rings and telegraphs stay too; only the words go.

## 7. The Fruit Punch look: see-through scenery, body-anchored feedback, a clear centre

Fruit Punch is the reference for how a game looks around the player. Horse Jump, Coaster Rush, Retro Sonic and Trail Dash use full-brightness video, emulator or 3D frames and keep motion cues at the screen edge during play. The following recipe applies to the other games:

- **See-through scenery with a dark wash.** Draw the backdrop (painted scene, track, POV video) through a `SeeThroughStage`: `stage.scenery(canvas) { … }` draws it at **Scenery opacity** from Settings → Display (`AppSettings.sceneryOpacityPercent`, 65% by default), then `stage.shade(canvas)` adds a themed dark wash and shaded side edges. Game objects go on top at full strength. The camera picture shows faintly through, and the translucent skeleton stays readable over bright snow, sky, water or turf. Never hard-code a backdrop alpha; derive it from the setting.
- **Body-anchored feedback.** When hands or feet drive the game, show where they are with `LimbTrails` (fading ribbons with a glowing tip on each tracked limb, updated in `updatePlay` so they freeze on pause) or a game-specific marker on the limb. Players should see the result of every movement instantly.
- **A clear centre and the game's own HUD.** Hide the generic top pills (`showWavePill = false`, `feverPillLabel = null`) when the game already shows that information in its own themed card, and keep the middle of the screen for the player and the objects.
- **Telegraphs.** Warn where the next object will come from (edge arrows, a shadow, a pulse) before it arrives.

## 8. Sitting and jumping come from the player's own body

- **Never compare the body with a saved picture position alone.** Sitting, ducking and takeoff go through the shared `BodyMotion`, which measures the hips against the player's own ankles, knees and learned standing height and takes the middle of the three. That keeps working for any height, distance and camera position, including a camera moved mid-round. A pixel baseline or a fixed drop breaks as soon as someone moves the phone.
- **React before the movement ends.** `BodyMotion.takeoff` fires during the push-off, and sitting looks ahead by **Movement look-ahead**. Foot lift stays only as a backup.
- **`BodyMotionTest` plays children and adults in front of cameras at six heights, angles and distances.** Any change to sit or jump detection must keep it and `RetroSonicTest` passing. Add a camera or a body there when a real case is missed; don't tune a threshold for one room.
- **Check changes against both trackers.** MediaPipe and YOLO26 place the hips and knees differently; the game phone runs YOLO26 on the GPU. Footage that works on one can fail on the other.
- **Hold the camera's frame rate; don't offer it a range.** Given a range, the Pixel picks 30 fps and 33 ms exposures even in a lit room, adding about 30 ms to every movement. `CameraSpeed.LightWatch` allows slower frames only when the room is really dark.
- **Never drop camera frames while tracking is busy.** `PoseTracker` keeps the picture open until its result arrives, so CameraX hands over the newest one at once. Frames carry their capture time, and speeds are measured from it.

## 9. Quick answers on screen

- **Steer with a prediction.** `LaneSteering` moves the runner to where the hips will be **Steering look-ahead** later and commits to a lane before the step ends. `TrailResponseTest` plays real side steps through the pose smoothing at three tracking speeds and limits the delay in milliseconds. Any change to lane steering must keep it passing; lower its limits when things get faster, never raise them.
- **As many pictures as the display can show.** `PictureRate` asks for up to **Pictures per second** from Settings (120) and moves to a steady 60 when the phone is hot or can't keep up, with a notice. Android holds external displays at 60 on the Pixel, and holds every app with `android:appCategory="game"` at 60, so never add that attribute. Everything must work with 8 ms steps as well as 16 ms ones.
- **Nothing slow on the main thread.** It runs the game and draws the TV. Sounds, voices, music and audio routes have their own threads (`SoundFx`, `BackgroundMusic`, `GameAudioOutput`), because each call into Android's audio service can take 15 to 80 ms, and opening the next song 330 ms. While a TV shows a round, the phone's panel is refreshed only every two seconds.
- **Tell Android how long the work should take.** `TrailSurface` reports to a `PerformanceHintManager` session. Without it the processor stays slow and a picture takes about eight times as long to prepare.
- **Finished pictures must not queue up.** `PictureQueue` and `PictureLine` leave out a picture when they do. Views that redraw every frame go through `GameView.refresh()`, and the phone's own picture is redrawn at only a few frames per second while a TV shows the game.
- **The phone rests while a TV shows the game** (**Dark phone screen while on TV**, on by default). `GameView.followTv` takes away its 3D surface and draws a round as plain black; the menu keeps its picture, so a game can be touched. `PhoneRest` turns the whole screen black at the lowest brightness some seconds after the last touch; a touch, a new notice, the keyboard, the settings page or a missing camera permission keep it lit. The phone's `GameView` stays attached, because the engine stops with its last view when the TV is unplugged. Try it in the emulator with `settings put global overlay_display_devices 1280x720/213`.
- **Heavy scenes get their own surface.** Trail Dash's world is drawn by `TrailRenderer` on its own thread straight to a `TrailSurface`; the window on top holds only the instruments. The game logic makes an immutable `TrailFrame` in `Game.update`, so pausing freezes the picture.
- **Measure on the phone, not by eye.** `./gradlew assembleRelease -PmeasureBuild=true` makes a full-speed build with simulated players (never publish it). Start it with `--ez sim_players true --es auto_game TRAIL_DASH`, and add `--ez sim_with_camera true` to run the camera and tracking beside them, as in a real round. Then record a Perfetto trace. Count the pictures the display really took (`BufferTX`), not the ones the app drew.
- **The world is generated.** `tools/blender/trail_world.py` (with the obstacles, animals, signs and caves of `trail_creatures.py`) writes `trail_dash/world.bin` (including the colour-matched boarding jets `jet_dash`..`jet_blaze`), colours per level and time of day are in `TrailLook`, and `TrailWorldTest` runs through all eight ground levels.
- **Trail Dash has 27 acts** (`TrailStage`: eight ground levels of three acts plus World 9 **Jetstream Sky**, three supersonic flight acts, one level lasts **Length of a level**). Ground acts collect coins (act 1), free animals (act 2) or fight a boss (act 3). Flight acts (`TrailFlightParty`) open with a 3D runway boarding intro where each player's runner sprints to and leaps into their colour-matched fighter jet before launching into `JetstreamCourse` canyon flight on `TrailSurface` (1–4 player split-screen, dual lean/step steering, arm-spread boost, wall-skim recharge, real crash/explosion audio and shake). Stage `9-1` is unlocked from the start alongside `1-1` via `GameProgressRepository`. Every act has a checkpoint in the middle; `GameProgressRepository` keeps it, the open acts and the stars. A new act starts only after the raised-hand hold.
- **Every player of Trail Dash has a road and a view of their own** (one to four). A `TrailRun` is one player's logic, world, camera and instruments; `TrailParty` says who runs, who is away, who leads and what the team has done; `TrailScreens` divides the picture and slides the views; `TrailRenderer` draws one viewport per `TrailPicture.Tile`. All runs share the seed and the act's clock, so a friend ahead really is ahead, and one player's hit weakens everybody's boss. Views can be a few pixels wide while they slide: clamp positions with `within`, never `coerceIn`. The mission grows with the players who run (`runnerTeamGoalPercent`) and shrinks again when one leaves; progress is saved as one player's share. `TrailPartyTest` plays all of this.
- **Friends in Trail Dash kick things at each other** (`TrailThrow`: ball, rocket, bomb), only while at least two run. `TrailKick` sees a kick as the height of one ankle above the other, compared with how high this player usually lifts their feet; without legs in the picture a raised hand throws, with a notice. `TrailParty` picks the target (the nearest friend ahead; the leader kicks at the nearest behind; a boss while there is one), and a `TrailIncoming` is dodged by a jump, by ducking or by a step aside. A hit costs time and coins, **never a heart**, and whoever got up is safe for a while. Throws keep away from obstacle rows, and only the target sees them come down in front of them. `TrailKickTest` plays kicks and ordinary running in front of six cameras, `TrailThrowTest` the throws. The icons come from `tools/blender/render_trail_icons.sh`.
- **Every impact in Trail Dash has a real recording and a shake.** `TrailRun.bang` plays the ball, rocket or bomb at the moment it lands, `Sfx.CRASH` an obstacle and `Sfx.SMASH` one run through with turbo; a shot at the boss waits in `shots` until it gets there. All shakes go through `TrailRun.shake`, scaled by **Impact shake**. `tools/audio/trail_dash.py` cuts the sounds and sets how loud they are to each other.
- **`TrailPlan` is the one source for forks, sky roads, caves, jumps and loops.** The logic, the 3D road and the scenery all read it, so what the player sees is what counts. Things on a road carry their `TrailRoad`; ask `trail.onPath` before treating one as in the player's way.
- **`TrailActTest` plays whole acts** with a simulated child who reacts after half a second and errs. Run it after any change to goals, spacing or specials: every mission must stay winnable with its hearts, and not by standing still.
- **`TrailPictureTime` draws all levels into memory on the phone**, even while it is locked: it proves that the shaders compile on its driver and gives the time per picture. Its first lines give the commands; `-e views 4` measures four players. Compare with the last release in the same session, and uninstall `com.activekids.test` afterwards.
- **Look at it in the emulator** when the game phone is locked: build with `-PemulatorBuild=true` and add `--ei sim_trail_stage 1..24` (and `--ez sim_trail_checkpoint true`; `--ei sim_count 1..4` for players and `--ei sim_seats 4` to let more of them join later with another `sim_count`) to the extras above. Simulated rounds are never saved as the child's progress.

## 10. Language

- The app opens in Persian (`AppLanguage.DEFAULT`); English is a choice in Settings. Every new text needs both through `tr(en, fa)`.

## 11. Architecture & verification for every game

- **Advance gameplay strictly inside `Game.update(dtMs, players, ...)` using `dtMs`**: never advance round timers, obstacle spawns, or POV video timestamps from wall-clock time (`System.currentTimeMillis` / `SystemClock.uptimeMillis`), so engine-level pauses (player exit, proximity guard, menu overlay) freeze the game cleanly with zero time drift.
- **Use `GameKind.roundGoal(settings)`**: do not hardcode custom absence-timeout losses; `roundGoal` automatically disables `returnMs` when `pauseWhenPlayerLeaves` is enabled.
- **Verification checklist** when adding or modifying any game or start/join/pause flow:
  1. A bystander standing in frame stays unmarked and never controls or enrolls in the game.
  2. The starter plays alone after completing the raised-hand hold.
  3. Stepping out of view pauses the round without ending it, freezes timers/video/music, and raising one hand resumes from the exact paused state (including with a new `trackId`).
  4. In multiplayer games, a second player joins by raising one hand, and if one player steps out the other keeps playing while the missing player can rejoin by raising a hand.
  5. Translucent enrolled-player skeletons and `P1`/`P2` badges remain clearly visible over gameplay, except during Horse Jump’s, Coaster Rush’s, Retro Sonic’s and Trail Dash’s active play.
  6. Consecutive hits cost one heart until the recovery window expires. Check that the countdown freezes on pause and that one player's recovery does not protect a teammate who has a separate heart count.
  7. Helper labels on objects ("JUMP!", "STEP LEFT", enemy names, how-to banners) show for the first few objects of each kind only, then disappear, while warnings, countdowns and scores stay.
  8. Outside Horse Jump, Coaster Rush, Retro Sonic and Trail Dash, the scenery is see-through at the Settings → Display → Scenery opacity value, with a dark wash so the skeleton stays readable, and 100% makes it solid again.
