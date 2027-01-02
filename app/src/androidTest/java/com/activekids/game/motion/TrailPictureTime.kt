package com.activekids.game.motion

import android.app.Activity
import android.app.Instrumentation
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Matrix
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES30.*
import android.os.Bundle
import android.util.Log
import com.activekids.app
import com.activekids.audio.SoundFx
import com.activekids.audio.SoundSamples
import java.io.File
import java.nio.ByteBuffer
import kotlin.random.Random

/**
 * Draws all ground levels and each flight sector of Trail Dash into memory on a real phone and reports how long a picture takes.
 * With -e views it draws the split screen of that many players.
 * Use -e flightOnly true to measure just the six jet environments.
 * It checks the shaders on the phone's own driver and works while the phone is locked.
 *
 * ./gradlew installRelease installReleaseAndroidTest -PmeasureBuild=true
 * adb shell am instrument -w -e views 4 com.activekids.test/com.activekids.game.motion.TrailPictureTime
 */
class TrailPictureTime : Instrumentation() {
    private var views = 1
    private var levelCards = false
    private var gallery = false
    private var bombProof = false
    private var rocketClip = false
    private var directProof: TrailThrow? = null
    private var bridgeLayers = false
    private var bridgeFrame = 86
    private var bridgeClip = false
    private var springClip = false
    private var jumpClip: TrailCharacter? = null
    private var jumpSeed = 13
    private var duels = false
    private var bridgeTiming = false
    private var flightOnly = false
    private var campaign: String? = null
    private var gameSongs = false
    private var kombat: String? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        kombat = arguments?.getString("combat")
        campaign = arguments?.getString("campaign")
        gameSongs = arguments?.getString("gameSongs") == "true"
        levelCards = arguments?.getString("levelCards") == "true"
        gallery = arguments?.getString("gallery") == "true"
        directProof = arguments?.getString("directProof")?.let { TrailThrow.valueOf(it) }
        rocketClip = arguments?.getString("rocketClip") == "true"
        bombProof = rocketClip || directProof != null || arguments?.getString("bombProof") == "true"
        bridgeLayers = arguments?.getString("bridgeLayers") == "true"
        bridgeFrame = arguments?.getString("bridgeFrame")?.toInt() ?: bridgeFrame
        duels = arguments?.getString("duels") == "true"
        springClip = arguments?.getString("springClip") == "true"
        jumpClip = arguments?.getString("jumpClip")?.let(TrailCharacter::valueOf)
        jumpSeed = arguments?.getString("jumpSeed")?.toInt() ?: jumpSeed
        bridgeClip = duels || arguments?.getString("bridgeClip") == "true"
        bridgeTiming = arguments?.getString("bridgeTiming") == "true"
        flightOnly = arguments?.getString("flightOnly") == "true"
        views = arguments?.getString("views")?.toInt() ?: 1
        start()
    }

    override fun onStart() {
        val report = StringBuilder("\n")
        val code = try {
            if (campaign == "distance") {
                val probe = java.util.concurrent.FutureTask { checkPlayDistance(targetContext, report) }
                runOnMainSync(probe)
                probe.get()
            } else if (campaign != null) {
                waitForIdleSync()
                CampaignProbe(targetContext).run(checkNotNull(campaign), report)
            } else if (kombat != null) {
                waitForIdleSync()
                KombatProbe(targetContext).run(checkNotNull(kombat), report)
            } else if (gameSongs) {
                val count = com.activekids.audio.GameSongPlayback(targetContext).checkAll()
                report.append("Prepared $count packaged game tracks.\n")
            } else measure(report)
            Activity.RESULT_OK
        } catch (e: Throwable) {
            Log.e("TrailPictureTime", "failed", e)
            report.append("FAILED: ").append(Log.getStackTraceString(e))
            Activity.RESULT_CANCELED
        }
        finish(code, Bundle().apply { putString(REPORT_KEY_STREAMRESULT, report.toString()) })
    }

    private fun measure(report: StringBuilder) {
        val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        check(eglInitialize(display, null, 0, null, 0)) { "eglInitialize ${eglGetError()}" }
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        // Use the same single-sample target for captures and their matching readback timings.
        val capture = jumpClip != null || springClip || levelCards || bombProof || bridgeLayers || bridgeClip || bridgeTiming
        val wanted = intArrayOf(
            EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8,
            EGL_DEPTH_SIZE, 24, EGL_SAMPLE_BUFFERS, if (capture) 0 else 1, EGL_SAMPLES, if (capture) 0 else 4, EGL_NONE,
        )
        check(eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) && count[0] > 0) { "no EGL config" }
        val context = eglCreateContext(display, found[0], EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE), 0)
        val surface = eglCreatePbufferSurface(display, found[0], intArrayOf(EGL_WIDTH, WIDTH, EGL_HEIGHT, HEIGHT, EGL_NONE), 0)
        check(eglMakeCurrent(display, surface, surface, context)) { "eglMakeCurrent ${eglGetError()}" }
        report.append(glGetString(GL_RENDERER)).append('\n')
        val places = TrailScreens.places(views)
        val renderer = TrailRenderer(targetContext.assets)

        val lights = TrailLook.Light.entries
        val pixel = java.nio.ByteBuffer.allocateDirect(4)
        val scenes = TrailZone.entries.flatMap { zone ->
            when {
                zone.flight -> RallySector.entries.map { Triple(zone, it, 1) }
                zone == TrailZone.TIDAL_ISLES -> (1..TrailStage.ACTS).map { Triple(zone, null, it) }
                else -> listOf(Triple(zone, null, 1))
            }
        }
        if (jumpClip != null) TrailSpringProbe(targetContext).capture(renderer, report, jumpClip, jumpSeed)
        else if (springClip) TrailSpringProbe(targetContext).capture(renderer, report)
        else if (bridgeLayers || bridgeClip || bridgeTiming) bridge(renderer, report)
        else if (bombProof) captureBomb(renderer, report)
        else if (levelCards) captureLevels(renderer, report) else if (gallery) captureGates(renderer, report)
        for ((zone, sector, act) in scenes) {
            if (gallery || capture) break
            if (flightOnly && sector == null) continue
            val z = zone.ordinal
            val name = sector?.name ?: if (zone == TrailZone.TIDAL_ISLES) "${zone.name}_$act" else zone.name
            val times = FloatArray(PICTURES)
            var prepare = 0L
            if (sector != null) {
                for (i in 0 until PICTURES) {
                    val time = i * 16L
                    val before = System.nanoTime()
                    // Sweep a full loop, alternating boost and cruise. Offset the views so
                    // split-screen doesn't measure four identical texture/cache lookups.
                    val steering = i / 60 % 2 == 0
                    val flight = RallyFrame(
                        sector = sector, time = time / 1000f, distance = i * 2.1f, position = 0.25f, speed = 870f,
                        bank = -0.2f, thrust = if (i % 120 < 40) 1f else 0f,
                        gateNumber = i / 60 + 1, remaining = 200f - (i % 60) * 3f,
                        obstacle = if (steering) 0f else 9.5f, radius = 5f,
                        sincePass = (i % 60) * 3f, passedObstacle = if (steering) 9.5f else 0f,
                        span = 200f, rings = if (steering) FlightRings(.7f, true) else null,
                        trick = if (steering) null else FlightTrick.CLIMB,
                    )
                    val picture = TrailPicture(places.mapIndexed { j, place ->
                        TrailPicture.Tile(null, place, flight.copy(distance = flight.distance + j * 47f))
                    })
                    val ready = System.nanoTime()
                    prepare += ready - before
                    renderer.render(picture, WIDTH, HEIGHT)
                    glReadPixels(WIDTH / 2, HEIGHT / 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                    times[i] = (System.nanoTime() - ready) / 1e6f
                }
            } else {
                val plan = TrailPlan(4, SPEED, 150f, 214f, 275f, zone, act, finish = 240_000L * SPEED)
                val start = plan.tour?.takeoff ?: z * 2_000f
                val world = TrailWorld(TrailCourse(Random(4), plan), 4)
                val lighting = if (zone == TrailZone.TIDAL_ISLES) lights[act - 1] else lights[z % lights.size]
                world.start(zone, lighting, start)
                for (i in 0 until PICTURES) {
                    val time = i * 16L
                    val distance = start + time * SPEED * 3f
                    val road = plan.at(distance)?.roads?.keys?.firstOrNull() ?: TrailRoad.MAIN
                    val runners = listOf(-2.3f, 2.3f).map { side ->
                        TrailWorld.RunnerView(
                            if (side < 0f) TrailCharacter.DASH else TrailCharacter.BLAZE, road, side, 0f, 0f, false, false, landing = false, boosting = true,
                            stride = time / 400f % 1f, bank = 0f, shield = 0xA855F7, blink = false, accent = 0x38BDF8, spin = 0f,
                            jetScale = if (plan.tour?.inAir(distance) == true) .48f else 0f,
                        )
                    }
                    val before = System.nanoTime()
                    world.advance(16L, distance, zone, lighting, null, lighting, road, runners, boosting = true)
                    val items = (1..14).map { TrailWorld.Item(if (it % 3 == 0) "jump${zone.sceneryNumber}" else "ring", (it % 3 - 1) * 2.3f, 1f, distance + it * 9f, road = road) }
                    val frame = world.frame(distance, time, 0.5f, items, runners, TrailSparks(Random(1)), 0f to 0f, road)
                    val ready = System.nanoTime()
                    prepare += ready - before
                    renderer.render(TrailPicture(places.map { TrailPicture.Tile(frame, it) }), WIDTH, HEIGHT)
                    // Reading a pixel back waits until the picture is really finished.
                    glReadPixels(WIDTH / 2, HEIGHT / 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel)
                    times[i] = (System.nanoTime() - ready) / 1e6f
                }
            }
            val error = glGetError()
            check(error == GL_NO_ERROR) { "GL error $error in $name" }
            val sorted = times.drop(20).sorted()
            report.append(
                "%-18s first %.1f ms, median %.2f ms, p95 %.2f ms, over 60 Hz budget %d/%d, preparing %.2f ms\n".format(
                    name, times.first(), sorted[sorted.size / 2], sorted[sorted.size * 19 / 20],
                    sorted.count { it > 1000f / 60 }, sorted.size, prepare / 1e6 / PICTURES,
                ),
            )
        }
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
        eglDestroySurface(display, surface)
        eglDestroyContext(display, context)
    }

    /** -e bridgeLayers true draws the same tick at every cumulative material and lighting level.
     * -e bridgeClip true saves a motion pass. -e bridgeTiming true measures real GL completion.
     * -e duels true leaves P1 still with practice off. Only computer opponents fire. */
    private fun bridge(renderer: TrailRenderer, report: StringBuilder) {
        val folder = checkNotNull(targetContext.getExternalFilesDir(if (bridgeClip) "bridge-clip" else "bridge"))
        val w = if (bridgeClip) 1280 else WIDTH
        val h = if (bridgeClip) 720 else HEIGHT
        val bytes = ByteBuffer.allocateDirect(w * h * 4)
        val source = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val flip = Matrix().apply { setScale(1f, -1f) }
        val samples = if (bridgeTiming) listOf(0, 9) else if (bridgeClip) listOf(9) else (0..9).toList()
        var reference: List<Float>? = null
        for (level in samples) {
            // The reference replay predates five lanes. A motion pass uses the current
            // defaults so it can also catch regressions in the shipped race layout.
            val defaults = com.activekids.settings.GameMechanics()
            val defaultsForRace = com.activekids.settings.AppSettings()
            val settings = defaultsForRace.copy(runnerZoneMinutes = 6,
                hazardPracticeSeconds = if (duels) 0 else defaultsForRace.hazardPracticeSeconds,
                mechanics = if (bridgeClip) defaults else defaults.copy(runnerBridgeDetail = level, runnerLanes = 3, runnerBridgeLines = h))
            val duration = TrailStage.actSeconds(settings) * 1000L
            val assets = TrailDashAssets.load(if (duels) targetContext else null)
            val round = TrailRound(settings, TrailStage(TrailZone.WORLD_TOUR, 1), duration, 0, 17, assets) {}
            val map = if (duels) TrailMap(assets, TrailMapRoute.ground(round)) else null
            val hearts = com.activekids.game.HeartPool(settings.mistakeLimit)
            var hits = 0
            val party = TrailParty(round, TrailCharacter.ORBIT)
            val control = TrailComputer(0, settings, 17, duration, character = TrailCharacter.ORBIT)
            val pose = mapOf(0 to control.pose())
            val times = ArrayList<Float>()
            val last = if (duels) 719 else if (bridgeClip) 359 else if (bridgeTiming) 210 else bridgeFrame
            for (i in 0..last) {
                val dt = (i + 1) * 1000L / 60 - i * 1000L / 60
                check(party.gather(pose, dt))
                party.advance(dt, pose)
                val me = party.runs.getValue(0)
                val time = (i + 1) * 1000L / 60
                if (duels) {
                    if (hearts.advance(me.runner.collisions, time, settings.heartRecoveryMs, true)) {
                        report.appendLine("Heart at $time ms, left ${hearts.remaining}")
                    }
                    for (bot in party.race.computers.values) for (e in bot.trail.events) {
                        if (e.type == TrailEventType.KNOCKED && e.friend in party.race.computers) {
                            hits++
                            report.appendLine("$time ms: ${e.friend} hit ${bot.slot} with ${e.throwable}")
                        }
                    }
                }
                if (!bridgeClip && !bridgeTiming && i != last) continue
                val shot = checkNotNull(party.picture)
                val frame = checkNotNull(shot.tiles.single().frame)
                if (i == last) {
                    val key = frame.view.toList() + party.race.places.map { it.distance }
                    check(reference == null || reference == key) { "Camera or race diverged at layer $level" }
                    reference = key
                }
                val start = System.nanoTime()
                renderer.render(shot, w, h)
                bytes.rewind()
                if (bridgeTiming) {
                    glReadPixels(w/2, h/2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, bytes)
                    if (i >= 30) times += (System.nanoTime() - start) / 1e6f
                    continue
                }
                glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, bytes)
                check(glGetError() == GL_NO_ERROR)
                bytes.rewind()
                source.copyPixelsFromBuffer(bytes)
                val image = Bitmap.createBitmap(source, 0, 0, w, h, flip, false)
                if (duels) {
                    val canvas = Canvas(image)
                    canvas.scale(w / 1920f, h / 1080f)
                    me.draw(canvas, TrailScore(alone = true, onRight = false))
                    checkNotNull(map).draw(canvas, party.race.places, false)
                    TrailHearts.draw(canvas, 1882f, 51f, true, hearts.remaining, settings.mistakeLimit, 0,
                        ((hearts.protectedUntilMs - time).coerceAtLeast(0L) + 999L) / 1000L, racePlace = party.race.rank(me))
                }
                val file = if (bridgeClip) "frame-$i.jpg" else "layer-$level.png"
                File(folder, file).outputStream().use {
                    check(image.compress(if (bridgeClip) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 96, it))
                }
                image.recycle()
            }
            if (duels) {
                check(hits > 0 && hearts.remaining < settings.mistakeLimit) { "The replay missed a duel or heart change" }
            }
            if (bridgeTiming) {
                times.sort()
                report.append("Layer $level at ${w}x$h, p50=${times[times.size/2]}, p95=${times[times.size*19/20]} ms above budget=${times.count { it > 1000f/60 }}/${times.size} ").appendLine()
            } else report.appendLine("Layer $level rendered through tick $last")
        }
        source.recycle()
    }

    /** -e bombProof true records the opening volley. -e directProof BOMB or ROCKET also checks the shot path. Only the starting item,
     * reactions and grid speed are arranged. All contacts, motion and the HUD come from play. */
    private fun captureBomb(renderer: TrailRenderer, report: StringBuilder) {
        val settings = if (rocketClip) com.activekids.settings.AppSettings(runnerRaceSize = 1, runnerSpeedGainPercent = 0)
        else com.activekids.settings.AppSettings(runnerRaceSize = 12, runnerComputerSkill = 0,
            runnerComputerPacePercent = 97, runnerSpeedGainPercent = 0, runnerApproachSeconds = 6f,
            runnerThrowSeconds = 1.6f, runnerThrowEverySeconds = 40, runnerZoneMinutes = 6)
        val assets = TrailDashAssets.load(targetContext)
        val duration = TrailStage.actSeconds(settings) * 1000L
        var frameNumber = 0
        val cues = mutableListOf<Pair<Int, SoundFx.Sfx>>()
        val zone = if (rocketClip) TrailZone.SNOW_METRO else TrailZone.WORLD_TOUR
        val round = TrailRound(settings, TrailStage(zone, 1), duration, 0, 17, assets) {
            if (rocketClip) cues += frameNumber to it
            if (it == com.activekids.audio.SoundFx.Sfx.TRAIL_BOMB) report.append("Bomb contact\n")
        }
        val party = TrailParty(round, TrailCharacter.ORBIT)
        val control = TrailComputer(0, settings, 17, duration, character = TrailCharacter.ORBIT)
        val folder = checkNotNull(targetContext.getExternalFilesDir(if (rocketClip) "rocket-proof" else "bomb-proof"))
        val w = 1280
        val h = 720
        val bytes = ByteBuffer.allocateDirect(w * h * 4)
        val source = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val flip = Matrix().apply { setScale(1f, -1f) }
        var victims = emptyList<TrailRun>()
        var hitTime = 0L
        var atHit = 0f
        var measured = false
        var direct: TrailIncoming? = null
        var hurdle: TrailObstacle? = null
        var rocketFrames = 0
        var impact: Int? = null
        var passed = false
        val map = TrailMap(assets, TrailMapRoute.ground(round))
        repeat(240) { i ->
            frameNumber = i
            val time = i * 1000L / 60
            val dt = (i + 1) * 1000L / 60 - time
            val poses = mapOf(0 to control.pose(kick = if (rocketClip) time in 1700L..1900L else time in 450L..650L))
            check(party.gather(poses, dt))
            val me = party.runs.getValue(0)
            if (i == 26) me.runner.heldThrow = if (rocketClip) TrailThrow.ROCKET else directProof ?: TrailThrow.BOMB
            party.advance(dt, poses)
            if (rocketClip) {
                val first = hurdle ?: checkNotNull(me.trail.rocketTarget(TrailLane.CENTER)).also { hurdle = it }
                val frame = checkNotNull(me.frame)
                if (TrailThrow.ROCKET.mesh in frame.meshes) rocketFrames++
                if (me.trail.demolished(first) && impact == null) {
                    check(first !in me.trail.obstacles && me.trail.courseMs < first.arrivesAtMs)
                    check(TrailThrow.ROCKET.mesh !in frame.meshes)
                    check((frame.actions.indices step TrailEffects.FLOATS).any {
                        frame.actions[it + 4] == TrailEffects.Kind.BLAST.ordinal.toFloat()
                    })
                    impact = i
                    report.appendLine("Rocket contact frame $i, ${first.arrivesAtMs - me.trail.courseMs} course ms before the hurdle")
                }
                if (me.trail.courseMs >= first.arrivesAtMs) passed = true
                check(me.runner.collisions == 0)
            }
            if (directProof != null) {
                for (bot in party.race.computers.values) for (shot in bot.trail.incoming) if (shot.by == me.slot) {
                    if (direct == null) report.appendLine("$time ms: ${shot.kind} at CPU ${bot.slot}, gap ${bot.distance - me.distance} m")
                    direct = shot
                    check(shot.direct != null) { "Expected an aligned rival at launch" }
                    val model = bot.show(shot)
                    check(model.at <= bot.distance && model.height <= 1.3f) { "Weapon overshot" }
                }
            }
            if (victims.isEmpty()) {
                val trace = direct?.trace
                victims = if (directProof == null) party.race.computers.values.filter { it.blastProgress < 1f }
                else if (trace?.result == TrailAttack.Result.HIT) (listOf(trace.target) + trace.alsoHit).map { it as TrailRun }
                else emptyList()
                if (victims.isNotEmpty()) {
                    hitTime = time
                    atHit = victims.first().distance - me.distance
                    report.append("Hit at $time ms, CPU seats ${victims.map { it.slot }}\n")
                }
            } else if (!measured && time >= hitTime + 1200L) {
                val lost = atHit - (victims.first().distance - me.distance)
                report.append("Lost $lost m relative to the kicker after 1.2 s\n")
                check(lost > 0f)
                measured = true
            }
            renderer.render(checkNotNull(party.picture), w, h)
            bytes.rewind()
            glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, bytes)
            check(glGetError() == GL_NO_ERROR)
            bytes.rewind()
            source.copyPixelsFromBuffer(bytes)
            val picture = Bitmap.createBitmap(source, 0, 0, w, h, flip, false)
            val canvas = Canvas(picture)
            canvas.scale(w / 1920f, h / 1080f)
            me.draw(canvas, TrailScore(alone = true, onRight = false))
            if (directProof != null || rocketClip) {
                map.draw(canvas, party.race.places, false)
                TrailHearts.draw(canvas, 1882f, 51f, true, settings.mistakeLimit, settings.mistakeLimit,
                    (settings.hazardPracticeSeconds - time / 1000L).coerceAtLeast(0), racePlace = party.race.rank(me))
            }
            File(folder, "frame-$i.jpg").outputStream().use {
                check(picture.compress(Bitmap.CompressFormat.JPEG, 95, it))
            }
            picture.recycle()
        }
        source.recycle()
        if (rocketClip) {
            check(passed && rocketFrames > 0 && impact != null)
            check(cues.single { it.second == SoundFx.Sfx.ROCKET_HIT }.first == impact)
            File(folder, "cues.txt").writeText(cues.joinToString("\n") { (n, cue) -> "$n ${cue.name}" })
            for (cue in cues.map { it.second }.distinct()) {
                val samples = targetContext.app.sound.cueSamples(cue)
                val data = ByteBuffer.allocate(samples.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                data.asShortBuffer().put(samples)
                File(folder, "${cue.name}.pcm").writeBytes(data.array())
            }
            report.appendLine("Rocket visible for $rocketFrames frames, first hurdle passed, zero collisions, ${SoundSamples.SAMPLE_RATE} Hz")
        } else if (directProof != null) check(measured && direct?.result == TrailAttack.Result.HIT) { "Expected direct hit" }
        else check(measured && victims.size > 1) { "Expected a direct hit and blast damage to nearby opponents" }
    }

    /** -e levelCards true renders the stage picker assets on the emulator using the actual game shaders. */
    private fun captureLevels(renderer: TrailRenderer, report: StringBuilder) {
        val folder = checkNotNull(targetContext.getExternalFilesDir("level-cards"))
        val w = 960
        val h = 540
        val bytes = ByteBuffer.allocateDirect(w * h * 4)
        val source = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val flip = Matrix().apply { setScale(.5f, -.5f) }
        val place = TrailScreens.places(1).single()
        val rules = com.activekids.settings.AppSettings()
        val actMs = TrailStage.actSeconds(rules) * 1000L
        val player = TrailComputer(0, rules, 4, actMs)
        for (i in 0 until TrailStage.COUNT) {
            val stage = TrailStage.at(i)
            fun capture(tile: TrailPicture.Tile): Bitmap {
                renderer.render(TrailPicture(listOf(tile)), w, h)
                bytes.rewind()
                glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, bytes)
                check(glGetError() == GL_NO_ERROR) { "Stage capture failed for $stage" }
                bytes.rewind()
                source.copyPixelsFromBuffer(bytes)
                return Bitmap.createBitmap(source, 0, 0, w, h, flip, true)
            }
            val picture = if (stage.isFlight) {
                val sector = stage.flightSector(false)
                val frame = RallyFrame(
                    sector = sector, time = 4f, distance = 364f, position = -.2f,
                    speed = 870f, bank = -.25f, thrust = .42f, gateNumber = 1,
                    remaining = 46f, obstacle = 0f, radius = 5f, sincePass = 154f, passedObstacle = 0f,
                )
                capture(TrailPicture.Tile(null, place, frame))
            } else if (stage.zone == TrailZone.WORLD_TOUR) {
                // Three slices of the actual route, each taken from the real game camera.
                val tour = WorldTour(stage.act, actMs.toFloat())
                val samples = listOf(tour.route.first(), TrailZone.JETSTREAM, tour.route.last { !it.flight })
                val card = Bitmap.createBitmap(w / 2, h / 2, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(card)
                val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCAFFFFFF.toInt(); strokeWidth = 3f }
                for ((column, district) in samples.withIndex()) {
                    val index = tour.route.indexOf(district)
                    val start = if (index == 0) 0f else tour.boundaryAfter(index - 1)
                    val at = ((start + tour.boundaryAfter(index)) / 2f).toLong()
                    val round = TrailRound(rules, stage, actMs, at, 4, TrailDashAssets.load(null)) {}
                    val run = TrailRun(0, TrailCharacter.VOLT, round)
                    val pose = player.pose()
                    run.trail.calibrate(0, pose)
                    run.begin()
                    run.advance(40L, pose)
                    run.settle(40L)
                    run.picture(40L, listOf(run), emptyList())
                    val panel = capture(TrailPicture.Tile(checkNotNull(run.frame), place))
                    val x = column * card.width / 3f
                    val y = card.height.toFloat()
                    canvas.save()
                    if (column > 0) canvas.clipPath(Path().apply {
                        moveTo(x + 27f, 0f)
                        lineTo(card.width.toFloat(), 0f)
                        lineTo(card.width.toFloat(), y)
                        lineTo(x - 27f, y)
                        close()
                    })
                    canvas.drawBitmap(panel, (column - 1) * card.width / 3f, 0f, null)
                    canvas.restore()
                    if (column > 0) canvas.drawLine(x + 27f, 0f, x - 27f, y, line)
                    panel.recycle()
                }
                card
            } else {
                val start = if (stage.act == TrailStage.ACTS) actMs / 2 else 0L
                val round = TrailRound(rules, stage, actMs, start, 4, TrailDashAssets.load(null)) {}
                val run = TrailRun(0, TrailCharacter.VOLT, round)
                val pose = player.pose()
                run.trail.calibrate(0, pose)
                run.begin()
                repeat(if (stage.act == 3) 100 else 47) {
                    run.advance(50L, pose)
                    run.settle(50L)
                    run.picture(50L, listOf(run), emptyList())
                }
                capture(TrailPicture.Tile(checkNotNull(run.frame), place))
            }
            File(folder, "$i.webp").outputStream().use {
                check(picture.compress(Bitmap.CompressFormat.WEBP_LOSSY, 89, it)) { "Could not save $stage" }
            }
            picture.recycle()
        }
        source.recycle()
        report.append("Captured ${TrailStage.COUNT} stages\n")
    }

    /** -e gallery true saves the approaches, forks and a contact frame for each sector.
     * This exercises the actual phone shaders without filming any players. */
    private fun captureGates(renderer: TrailRenderer, report: StringBuilder) {
        val folder = checkNotNull(targetContext.getExternalFilesDir("flight-gallery"))
        val bytes = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4)
        val source = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val flip = Matrix().apply { setScale(1f, -1f) }
        for (sector in RallySector.entries) {
            val route = when (sector) {
                RallySector.FROST, RallySector.FARMS -> FlightRoute.SLALOM
                RallySector.SALVAGE, RallySector.REEF -> FlightRoute.STATION
                else -> FlightRoute.CANYON
            }
            val rules = com.activekids.settings.AppSettings()
            val race = JetstreamRace(rules, Random(4), route).apply { this.sector = sector }
            for (index in 1..8) {
                val view = RallyFrame(
                    sector = sector, time = index * 2f, distance = index * 182f, position = 0f,
                    speed = 870f, bank = -.15f, thrust = .34f, gateNumber = index,
                    remaining = if (index == 1) 46f else 19f, obstacle = race.obstacle * 12f, radius = race.obstacleRadius * 12f,
                    sincePass = 30f, passedObstacle = 0f, trick = race.trick,
                )
                val frame = when (index) {
                    5, 6, 7 -> {
                        val fork = FlightFork(rules.jetSpacingMeters * FlightPlan.SCALE, triple = index != 5)
                        val at = if (index == 6) -29f else fork.span - 33f
                        val road = when (index) {
                            5 -> TrailRoad.LEFT
                            6 -> null
                            else -> TrailRoad.MAIN
                        }
                        val bridge = FlightBridge(fork, at, road)
                        view.copy(bridge = bridge, cameraPosition = bridge.lane(0f),
                            remaining = if (road == null) -at else fork.span - at,
                            trick = road?.let(fork::action))
                    }
                    8 -> view.copy(remaining = 140f, sincePass = 5f, gateNumber = 2,
                        hit = FlightHit(1, -1f, 2.7f, FlightMaterial.ICE, .8f, -.8f, false), impactAge = .15f)
                    else -> view
                }
                renderer.render(TrailPicture(listOf(TrailPicture.Tile(null, TrailScreens.places(1).single(), frame))), WIDTH, HEIGHT)
                bytes.rewind()
                glReadPixels(0, 0, WIDTH, HEIGHT, GL_RGBA, GL_UNSIGNED_BYTE, bytes)
                check(glGetError() == GL_NO_ERROR) { "Gate capture failed in $sector" }
                bytes.rewind()
                source.copyPixelsFromBuffer(bytes)
                val picture = Bitmap.createBitmap(source, 0, 0, WIDTH, HEIGHT, flip, false)
                File(folder, "${sector.asset}-$index.jpg").outputStream().use {
                    check(picture.compress(Bitmap.CompressFormat.JPEG, 96, it)) { "Could not save $sector gate $index" }
                }
                picture.recycle()
                while (race.checkpoint == index) race.advance(20, 0f, false)
            }
            report.append("Captured $sector\n")
        }
        source.recycle()
    }

    private companion object {
        const val WIDTH = 1920
        const val HEIGHT = 1080
        const val SPEED = 0.05f
        const val PICTURES = 400
    }
}
