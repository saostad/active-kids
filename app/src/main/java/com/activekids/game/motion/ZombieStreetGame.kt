package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import androidx.core.graphics.withScale
import com.activekids.R
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.Chapter
import com.activekids.game.DisplayFont
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.HeartRecoveryGame
import com.activekids.game.Palette
import com.activekids.game.difficultyFor
import com.activekids.game.ParticleStyle
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.TrackedPlayer
import java.util.concurrent.CompletableFuture
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sin

/** Blender-rendered walker sheets (tools/blender/render_zombie_walker.sh): one row per costume. */
internal class StreetZombieArt private constructor(
    private val walkSheet: Int, private val defeatSheetId: Int, private val costumes: Int,
) {
    private var sheet: Bitmap? = null
    private var defeatSheet: Bitmap? = null
    private val src = Rect()
    private val dst = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** [stagger] in 0..1 blends from the walk cycle into the arms-up hit recoil. */
    fun draw(canvas: Canvas, context: Context?, cx: Float, feet: Float, height: Float, costume: Int, age: Long,
             alpha: Int = 255, widthScale: Float = 1f, stagger: Float = 0f) {
        val resources = context?.resources ?: return
        val bitmap = sheet ?: BitmapFactory.decodeResource(resources, walkSheet).also { sheet = it }
        val recoil = (stagger.coerceIn(0f, 1f) * STAGGER_FRAMES).roundToInt()
        val frame = if (recoil > 0) WALK_FRAMES + recoil - 1 else ((age / WALK_FRAME_MS) % WALK_FRAMES).toInt()
        val width = bitmap.width / COLUMNS
        val row = bitmap.height / costumes
        val costumeRow = costume.mod(costumes)
        src.set(frame * width, costumeRow * row, (frame + 1) * width, (costumeRow + 1) * row)
        val half = height * width / row / 2 * widthScale
        val sole = height * (269 - SHOE_ROW[frame]) / 270f
        dst.set(cx - half, feet - height + sole, cx + half, feet + sole)
        paint.alpha = alpha
        canvas.drawBitmap(bitmap, src, dst, paint)
    }

    /** Topple animation from zombie_defeat.webp; [progress] in 0..1 runs through its frames. */
    fun drawDefeat(canvas: Canvas, context: Context?, cx: Float, feet: Float, height: Float, costume: Int,
                   progress: Float, alpha: Int, widthScale: Float, mirrored: Boolean) {
        val resources = context?.resources ?: return
        val bitmap = defeatSheet ?: BitmapFactory.decodeResource(resources, defeatSheetId).also { defeatSheet = it }
        val frame = (progress.coerceIn(0f, 1f) * DEFEAT_FRAMES).toInt().coerceAtMost(DEFEAT_FRAMES - 1)
        val width = bitmap.width / DEFEAT_FRAMES
        val row = bitmap.height / costumes
        val costumeRow = costume.mod(costumes)
        src.set(frame * width, costumeRow * row, (frame + 1) * width, (costumeRow + 1) * row)
        val half = height * width / row / 2 * widthScale
        dst.set(cx - half, feet - height, cx + half, feet)
        paint.alpha = alpha
        canvas.withScale(if (mirrored) -1f else 1f, 1f, cx, feet) { drawBitmap(bitmap, src, dst, paint) }
    }

    companion object {
        // Last opaque shoe pixel in each 270px walk/recoil cell of both Blender atlases.
        private val SHOE_ROW = intArrayOf(260, 259, 257, 256, 257, 259, 260, 259, 257, 256, 257, 259, 257, 257, 258, 258)
        private const val WALK_FRAMES = 12
        private const val STAGGER_FRAMES = 4
        private const val COLUMNS = WALK_FRAMES + STAGGER_FRAMES
        /** One full shamble (two steps) lasts WALK_FRAMES * WALK_FRAME_MS. */
        private const val WALK_FRAME_MS = 85L
        private const val DEFEAT_FRAMES = 6
        val STREET = StreetZombieArt(R.drawable.zombie_walk, R.drawable.zombie_defeat, costumes = 6)
        /** Level 2 hotel staff: bellhop and chef. */
        val HALL = StreetZombieArt(R.drawable.zombie_hall_walk, R.drawable.zombie_hall_defeat, costumes = 2)
    }
}

internal class ZombieStreetGame(
    settings: AppSettings, sound: SoundFx, private val context: Context?, chapter: Chapter? = null,
) : TimedMotionGame(settings, sound), HeartRecoveryGame {
    private val indoors = chapter == Chapter.HALL
    private val rooftop = chapter == Chapter.ROOF
    private val market = chapter == Chapter.MARKET
    override val kind = GameKind.ZOMBIE_STREET
    private val manualReload = settings.zombieManualReload
    private val reloadHint: String
        get() = if (manualReload) tr("Hop to reload", "بپر تا پر شود")
        else tr("Reloads automatically when empty", "وقتی خالی شود خودکار پر می‌شود")
    override val countdownCaption: String
        get() = when {
            market -> tr("Let shoppers pass · Hitting one costs a heart", "اگر مشتری را بزنی، یک قلب از دست می‌دهی")
            rooftop -> tr("Take down the heavy to stun the others", "زامبی سنگین را بزن تا بقیه گیج شوند")
            indoors -> tr("Clear the hall and defend the exit", "سالن را پاک کن و از خروجی دفاع کن")
            else -> tr("Point, then kick or shift your hips. $reloadHint.", "با دست نشانه بگیر و با لگد یا حرکت لگن شلیک کن. $reloadHint.")
        }
    override val waitingTitle: String get() = tr("Tracking paused", "ردیابی متوقف شد")
    override val waitingCaption: String
        get() = tr("Face the camera with one hand and both feet in view", "رو به دوربین بایست؛ یک دست و هر دو پا در کادر باشند")
    override val scoreSound = null
    private val easy = settings.difficultyFor(kind) == GameDifficulty.EASY
    private val ammo = StreetAmmo(settings, emergency = easy)
    private val trigger = StreetTrigger(settings.mechanics.zombieKickBufferMs.toLong())
    private val reloadJump = StreetReloadJump(settings.zombieReloadLiftPercent / 100f, settings.bodyMotionTuning)
    private val kickDetector = StreetKick(settings.zombieKickLiftPercent / 100f,
        (settings.zombieKickConfirmSeconds * 1000).toLong(), (settings.zombieTrackingGrace * 1000).toLong())
    private val hipShot = StreetHipShot(settings.zombieHipShiftPercent / 100f,
        (settings.zombieKickConfirmSeconds * 1000).toLong(), (settings.zombieTrackingGrace * 1000).toLong())
    private var lastFired = Long.MIN_VALUE / 2
    private var lastKickLandmarks: List<Landmark>? = null
    private var currentLandmarks: List<Landmark>? = null
    private val kickRecoveryMs = (settings.zombieStaggerSeconds * 1000).toLong()
    private data class BootStrike(val foot: StreetKick.Foot, val stanceX: Float, val target: Point, val time: Long)
    private var bootStrike: BootStrike? = null
    private val boot = context?.let { BitmapFactory.decodeResource(it.resources, R.drawable.zombie_kick_boot) }
    private val bootBounds = RectF()
    private val kickWindowMs = (settings.zombieKickWindowSeconds * 1000).toLong()
    private val kicksToDefeat = settings.zombieKicksToDefeat
    private val kickRecoilMs = (settings.zombieKickRecoilSeconds * 1000).toLong()
    private val warningMs = (1000 * settings.zombieWarningSeconds).toLong()
    private val crateShells = settings.zombieCrateShells
    private var lastWarned = -1
    private val fallen = mutableListOf<StreetWalker>()
    private var emptyAt = Long.MIN_VALUE / 2
    private val propFrame = Rect()
    private val fullReach = settings.duckCenterPercent / 100f
    private val lockMargin = settings.zombieAimLockPercent / 100f
    private val controls = DuckControls(fullReach, settings.duckMiddlePercent / 100f,
        settings.duckKickPercent / 100f, settings.duckBumpPercent / 100f)
    private val street = ZombieStreetLogic((settings.zombieApproachSeconds * 1000).toLong(),
        (settings.zombieIntervalSeconds * 1000).toLong(), (settings.zombiePulseSeconds * 1000).toLong(),
        settings.heartRecoveryMs, settings.roundSeconds * 1000L, settings.zombieFinalSpeed, indoors = indoors,
        waveSize = settings.zombieWaveSize, breakMs = (settings.zombieBreakSeconds * 1000).toLong(),
        holdoutMs = settings.zombieHoldoutSeconds * 1000L, staggerMs = (settings.zombieStaggerSeconds * 1000).toLong(),
        bonusEveryBreaks = settings.zombieBonusEveryBreaks, shieldHitsPerPickup = settings.zombieShieldHits,
        rooftop = rooftop, market = market)
    private val groceries = if (market && context != null) GroceryArt(context.resources) else null
    private val camera = StreetCamera(settings.zombieWalkSpeed, if (rooftop || market) 445f else 509f)
    private val scenery = context?.takeUnless { rooftop || market }?.let { MidnightStreet(it, camera, indoors) }
    private val walkway = context?.resources?.takeIf { rooftop || market }?.let { resources ->
        CompletableFuture.supplyAsync {
            if (market) MarketAisles(resources, camera) else RoofBridge(resources, camera)
        }
    }
    private fun zombieArt(walker: StreetWalker) =
        if (walker.costume >= 6) StreetZombieArt.HALL else StreetZombieArt.STREET
    private val bounds = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val mint = 0xFFB5FFF1.toInt()
    private val shotgun = context?.let { BitmapFactory.decodeResource(it.resources, R.drawable.zombie_shotgun) }
    private var aim = StreetAim.from(StreetAim.CENTER, null, fullReach)
    private val shake = settings.zombieShake
    private var lastContact: StreetWalker? = null
    private var lastContactDamaged = false
    private val art = ZombieStreetAssets.load(context)
    /** Night-blue wash: light at the top so the skyline reads, dark along the floor where walkers and pickups stand. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x05080F, topAlpha = 0x22, bottomAlpha = 0x69,
        edgeAlpha = 0x56, edgeWidth = EDGE_SHADE)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val laser = DashPathEffect(floatArrayOf(18f, 16f), 0f)
    private val chevron = Path()
    private val displayFont = art.font ?: Typeface.DEFAULT_BOLD
    private val displayFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = displayFont }
    private val displayOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = displayFont
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val detailText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val player = Palette.player(0)
    private val warn = 0xFFFF9672.toInt()
    private val handTrail = ArrayDeque<Point>()
    private var leftFoot: Point? = null
    private var rightFoot: Point? = null
    internal val shopperLaneForSim get() = street.walkers.firstOrNull { it.shopper }?.side
    internal val targetZone get() = 4 + (street.nextThreat?.side ?: 0)
    internal val simulateShot get() = ammo.loaded > 0 && !ammo.reloading && street.nextThreat != null
    internal val lastShotForSim get() = lastFired
    internal val simulateCloseKick get() = street.walkers.any { !it.shopper && it.kickDistance(street.now) in 1L..kickWindowMs }
    internal val simulateReload get() = manualReload && ammo.loaded == 0 && ammo.needsReload && !ammo.reloading
    /** Where the simulated player should step: the ammo crate first, then a waiting heart or shield. */
    internal val supplySide get() = street.supplySide ?: street.bonusSide
    private val heartPink = 0xFFFF6B8A.toInt()
    private val shieldBlue = 0xFF60C5FF.toInt()

    override fun updateHeartEligibility(eligible: Set<Int>) {
        street.heartsMissing = eligible.isNotEmpty()
    }

    override fun updateHeartsAtRisk(atRisk: Boolean) {
        street.heartsAtRisk = atRisk
    }
    override val mistakes get() = street.impacts
    override val wave get() = street.wave
    /** The wave is shown on the ammo card instead, like Fruit Punch keeps its own HUD. */
    override val showWavePill get() = false

    override fun extractPose(player: TrackedPlayer, transform: FrameTransform, visibility: Float): MotionPose? {
        if (player.isCoasting) return null
        currentLandmarks = player.landmarks
        val pose = super.extractPose(player, transform, visibility) ?: return null
        return player.streetPose(pose, transform, visibility)
    }

    override fun readyToPlay(poses: Map<Int, MotionPose>): Boolean {
        if (walkway?.isDone == false || groceries?.ready == false) return false
        // Report a failed texture decode through the engine before allowing play.
        walkway?.join()
        val pose = poses[0]
        val visible = pose != null && (pose.leftLeg?.ankle != null || pose.rightLeg?.ankle != null) &&
            (pose.left.hand != null || pose.right.hand != null)
        if (!visible) {
            controls.update(null)
            reloadJump.reset()
            kickDetector.reset()
            trigger.clear()
            hipShot.reset()
            lastKickLandmarks = null
            aim = StreetAim(aim.stanceX, aim.stanceX, null)
            handTrail.clear()
            leftFoot = null
            rightFoot = null
        }
        return visible
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        fallen.removeAll { street.now - it.goneAt >= FALL_MS + FALLEN_FADE_MS }
        val pose = poses.getValue(0)
        val stanceX = (legX(pose.leftLeg, pose.hipCenter) + legX(pose.rightLeg, pose.hipCenter)) / 2f
        val jumped = reloadJump.update(playTimeMs, dtMs, pose)
        controls.update(pose, aimOnly = true)
        val hand = controls.pointingHand
        if (hand == null) handTrail.clear() else {
            handTrail.addLast(hand)
            while (handTrail.size > MAX_TRAIL_POINTS) handTrail.removeFirst()
        }
        leftFoot = pose.leftLeg?.let { it.ankle ?: it.knee }
        rightFoot = pose.rightLeg?.let { it.ankle ?: it.knee }
        val fresh = currentLandmarks !== lastKickLandmarks
        val foot = if (reloadJump.airborne) {
            kickDetector.reset()
            trigger.clear()
            hipShot.reset()
            lastKickLandmarks = currentLandmarks
            null
        } else if (fresh) {
            lastKickLandmarks = currentLandmarks
            kickDetector.update(playTimeMs, pose)
        } else null
        aim = StreetAim.from(stanceX, controls.horizontalReach, fullReach, aim.side, lockMargin)
        val hip = when {
            reloadJump.airborne || foot != null || kickDetector.raisedFoot != null || aim.side == null -> {
                hipShot.reset()
                false
            }
            fresh -> hipShot.update(playTimeMs, pose)
            else -> false
        }
        if (street.claimSupply(stanceX)) {
            ammo.supply(crateShells)
            fx.popup(tr("+%d shells".format(crateShells), "+${AppLocale.num(crateShells)} تیر"), stanceX, 665f, mint, 55f, 850L)
            cue(SoundFx.Sfx.COLLECT)
        }
        when (street.claimBonus(stanceX)) {
            StreetBonus.HEART -> {
                fx.popup(tr("+1 HEART", "+۱ قلب"), stanceX, 640f, heartPink, 62f, 1000L)
                fx.burst(stanceX, 720f, ParticleStyle.SPARKLE, 18, heartPink)
                cue(SoundFx.Sfx.POWERUP)
            }
            StreetBonus.SHIELD -> {
                fx.popup(tr("SHIELD UP!", "سپر فعال شد!"), stanceX, 640f, shieldBlue, 62f, 1000L)
                fx.burst(stanceX, 720f, ParticleStyle.RING, 1, shieldBlue, speed = 0f, size = 130f, lifeMs = 520L)
                cue(SoundFx.Sfx.SHIELD)
            }
            null -> Unit
        }
        when (ammo.advance(dtMs, jumped)) {
            StreetAmmo.Event.STARTED -> cue(SoundFx.Sfx.STREET_RELOAD)
            StreetAmmo.Event.READY -> cue(SoundFx.Sfx.STREET_READY)
            StreetAmmo.Event.EMERGENCY -> {
                fx.popup(tr("Emergency shells", "تیر اضطراری!"), 960f, 665f, mint, 55f, 1100L)
                cue(SoundFx.Sfx.POWERUP)
            }
            null -> Unit
        }
        val kick = if (foot != null) street.kick(kickLane(aim), kickWindowMs, kicksToDefeat, kickRecoilMs) else null
        // Without a pointing hand a deliberate kick goes straight down the player's alley.
        // The market always needs an explicit aim. Never queue a shot through a shopper.
        val shotAim = if (foot != null && aim.side == null && !market)
            StreetAim.from(stanceX, 0f, fullReach) else aim
        val fire = if (kick != null || market && ammo.reloading) {
            trigger.clear()
            false
        } else trigger.fire(playTimeMs, shotAim.side, foot != null, hip, ammo.reloadLeftMs)
        if (kick != null) {
            val (walker, hit, contact) = kick
            bootStrike = BootStrike(checkNotNull(foot), stanceX, contact, street.now)
            if (walker.shopper) {
                shopperFeedback(hit, contact.x, contact.y)
            } else {
                val defeated = hit == StreetHit.DEFEAT
                if (defeated) {
                    scores[0]++
                    fallen += walker
                }
                val message = if (defeated) tr("Kick takedown +1", "ضربه لگد +۱")
                else tr("Kick · ${walker.kickDamage}/$kicksToDefeat", "لگد · ${AppLocale.num(walker.kickDamage)}/${AppLocale.num(kicksToDefeat)}")
                val impactColor = if (defeated) mint else 0xFFFFDCAA.toInt()
                fx.burst(contact.x, contact.y, ParticleStyle.EMBER, 12, impactColor,
                    speed = 290f, size = 9f, lifeMs = kickRecoilMs)
                fx.burst(contact.x, contact.y, ParticleStyle.RING, 1, impactColor,
                    speed = 0f, size = 98f, lifeMs = kickRecoilMs)
                fx.popup(message, contact.x, contact.y - 55f, impactColor, 52f, kickRecoveryMs)
                fx.shake(shake / 2f, kickRecoilMs)
                cue(if (defeated) SoundFx.Sfx.STREET_KICK_FINISH else SoundFx.Sfx.STREET_KICK_IMPACT)
            }
        } else if (fire) {
            if (ammo.consume()) {
                street.fire(shotAim)?.let { shot ->
                    lastFired = street.now
                    if (hip) fx.burst(pose.hipCenter.x, pose.hipCenter.y, ParticleStyle.RING, 1, mint,
                        size = pose.torsoHeight * .35f, lifeMs = kickRecoilMs)
                    fx.burst(shot.origin.x, shot.origin.y, ParticleStyle.EMBER, 7, kind.secondaryColor,
                        speed = 215f, size = 10f, lifeMs = 150L)
                    cue(SoundFx.Sfx.STREET_SHOT)
                }
            } else {
                emptyAt = street.now
                cue(SoundFx.Sfx.STREET_EMPTY)
            }
        }
        if (foot != null) {
            val result = when {
                kick != null -> "contact"
                shotAim.side == null -> "aim"
                lastFired == street.now -> "shot"
                trigger.pending -> "buffered"
                ammo.reloading -> "reload"
                else -> "empty"
            }
            android.util.Log.i("StreetKick", "result=$result sampleMs=${pose.sampleIntervalMs}")
        }
        street.advance(dtMs, onShot = { pulse, hit ->
            val (message, sound) = when (hit) {
                StreetHit.SHOPPER, StreetHit.PROTECTED_SHOPPER -> {
                    shopperFeedback(hit, pulse.x, pulse.y)
                    return@advance
                }
                StreetHit.DEFEAT -> {
                    scores[0]++
                    pulse.target?.let { fallen += it }
                    fx.burst(pulse.x, pulse.y, ParticleStyle.SPARKLE, 18, mint)
                    tr("Down +1", "افتاد +۱") to SoundFx.Sfx.STREET_DEFEAT
                }
                StreetHit.STAGGER -> tr("Staggered", "گیج شد!") to SoundFx.Sfx.STREET_STAGGER
                StreetHit.MISS -> tr("Miss", "خطا") to SoundFx.Sfx.WHOOSH
            }
            fx.popup(message, pulse.x, pulse.y - 35f, mint, 52f, 650L)
            cue(sound)
        }, onContact = { walker, damaged ->
            lastContact = walker
            lastContactDamaged = damaged
            if (damaged) {
                fx.shake(shake, kickRecoveryMs)
                cue(SoundFx.Sfx.STREET_PLAYER_IMPACT)
            }
        }, onSpawn = { walker ->
            cue(if (walker.role == StreetRole.RUNNER) SoundFx.Sfx.MOVE else SoundFx.Sfx.ROAR)
        }, onSupply = { cue(SoundFx.Sfx.SPARKLE) }, onBlock = { walker ->
            val x = walker.x(walker.arrives)
            lastContact = walker
            lastContactDamaged = false
            fx.popup(tr("BLOCKED!", "دفاع شد!"), x, 520f, shieldBlue, 68f, 850L)
            fx.burst(x, 600f, ParticleStyle.SPARKLE, 20, shieldBlue)
            fx.shake(shake / 3f, kickRecoveryMs)
            cue(SoundFx.Sfx.SHIELD)
        })
        camera.moveTo(if (street.holdout) street.holdoutStart else street.now)
        val danger = street.nextThreat
        if (danger != null && danger.id != lastWarned && danger.arrives - street.now <= warningMs) {
            lastWarned = danger.id
            cue(SoundFx.Sfx.WARNING)
        }
        return false
    }

    private fun shopperFeedback(hit: StreetHit, x: Float, y: Float) {
        val lost = hit == StreetHit.SHOPPER
        val color = if (lost) heartPink else shieldBlue
        val text = if (lost) tr("Shopper  −1 ♥", "مشتری  −۱ ♥") else tr("Shopper!", "مشتری!")
        fx.popup(text, x.coerceIn(320f, 1600f), y, color, 68f, warningMs)
        fx.burst(x, y, ParticleStyle.RING, 1, color, speed = 0f, size = 138f, lifeMs = kickRecoveryMs)
        cue(SoundFx.Sfx.WARNING)
    }

    private fun laneInFront(stanceX: Float) = StreetAim.from(stanceX, 0f, fullReach).side

    /** Kick the aimed lane when a zombie is close there, otherwise the one right in front of the player. */
    private fun kickLane(aim: StreetAim): Int? {
        // Never redirect a kick to a customer in a different aisle.
        if (market) return aim.side
        val front = laneInFront(aim.stanceX)
        val aimed = aim.side ?: return front
        return if (street.kickTarget(aimed, kickWindowMs) == null && street.kickTarget(front, kickWindowMs) != null) front else aimed
    }

    private fun legX(leg: Leg?, hip: Point) = leg?.ankle?.x ?: leg?.knee?.x ?: leg?.hip?.x ?: hip.x

    override fun drawPlay(canvas: Canvas) {
        val now = street.now
        stage.backdrop(canvas) {
            scenery?.draw(canvas, street.holdout, now)
            walkway?.join()?.draw(canvas, checkNotNull(chapterBackdrop))
        }
        val shock = street.shockProgress
        if (shock < 1f) {
            paint.style = Paint.Style.STROKE
            paint.color = Color.argb(((1f - shock) * 255).toInt(), 143, 249, 255)
            paint.strokeWidth = 18f * (1f - shock)
            canvas.drawOval(960f - 1210f * shock, 760f - 410f * shock, 960f + 1210f * shock, 760f + 410f * shock, paint)
            paint.style = Paint.Style.FILL
        }
        fallen.sortedBy { it.depth(it.goneAt) }.forEach { drawFallen(canvas, it, now) }
        street.walkers.sortedBy { it.depth(now) }.forEach {
            if (it.shopper) {
                groceries?.draw(canvas, it, now, aim.side == it.side, hints.show("shopper", it.id))
            } else drawWalker(canvas, it, now)
        }
        drawSupply(canvas)
        drawBonus(canvas)
        street.incomingLane(warningMs)?.let { lane ->
            val x = StreetAim.CENTER + lane * when { market -> MARKET_AISLE; indoors -> 660f; else -> 470f }
            val y = if (market) 414f else if (lane == 0) 466f else if (indoors) 577f else 543f
            val blink = .5f + .5f * sin(now / 130f)
            stroke.color = ColorUtils.setAlphaComponent(kind.secondaryColor, (135 + blink * 100).toInt())
            stroke.strokeWidth = 6f
            for (i in 0..1) {
                val tip = y - 28f - i * 26f + 8f * blink
                canvas.drawLine(x - 24f, tip - 15f, x, tip, stroke)
                canvas.drawLine(x, tip, x + 24f, tip - 15f, stroke)
            }
        }
        val aimed = aim.side
        val target = aimed?.let(street::nearest)
        val closeTarget = street.kickTarget(kickLane(aim), kickWindowMs)
        val (aimX, aimY) = street.sight(aim)
        val caution = target?.shopper == true
        if (aimed != null) drawLaser(canvas, aimX, aimY, target != null && !caution)
        if (caution) {
            groceries?.stopSign(canvas, aimX, aimY, minOf(48f, target.height(now) * .16f))
        } else if (aimed != null) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f
            paint.color = if (target == null) Color.WHITE else mint
            for (i in 0..3) canvas.drawArc(aimX - 42f, aimY - 42f, aimX + 42f, aimY + 42f, i * 90f + 14f, 56f, false, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(aimX, aimY, 4f, paint)
        }
        val gun = StreetGun(aim.stanceX, aimX, aimY)
        shotgun?.let { image ->
            val halfWidth = gun.length * image.width / image.height * .5f
            val opening = sin(ammo.progress * Math.PI).toFloat()
            val spring = ((now - lastFired).toFloat() / kickRecoilMs.coerceAtLeast(1)).coerceIn(0f, 1f)
            val recoil = 44f * sin(spring * Math.PI).toFloat() * (1f - spring)
            // Only the hand follows the step. The actual muzzle, laser and aim stay fixed.
            val step = if (walkway != null) camera.sway * 32f else 0f
            val top = gun.baseY - gun.length + 78f * opening + recoil
            val hinge = top + gun.length * .64f
            val split = (image.height * .64f).toInt()
            paint.color = Color.WHITE
            canvas.withRotation(gun.rotation, gun.baseX, gun.baseY) {
                if (step != 0f) rotate(step, gun.baseX, top)
                propFrame.set(0, split, image.width, image.height)
                bounds.set(gun.baseX - halfWidth, hinge, gun.baseX + halfWidth, top + gun.length)
                drawBitmap(image, propFrame, bounds, paint)
                propFrame.set(0, 0, image.width, split)
                bounds.set(gun.baseX - halfWidth, top, gun.baseX + halfWidth, hinge)
                withRotation(33f * opening, gun.baseX, hinge) {
                    drawBitmap(image, propFrame, bounds, paint)
                }
            }
        }
        paint.strokeCap = Paint.Cap.ROUND
        for (pulse in street.pulses) {
            val t = (now - pulse.fired).toFloat() / (pulse.arrives - pulse.fired).coerceAtLeast(1)
            val tail = (t - 0.28f).coerceAtLeast(0f)
            val (startX, startY) = pulse.origin
            val dx = pulse.x - startX
            val dy = pulse.y - startY
            paint.color = 0x775DE6DF
            paint.strokeWidth = 28f - 12f * t
            canvas.drawLine(startX + dx * tail, startY + dy * tail, startX + dx * t, startY + dy * t, paint)
            paint.color = mint
            paint.strokeWidth = 13f - 7f * t
            canvas.drawLine(startX + dx * tail, startY + dy * tail, startX + dx * t, startY + dy * t, paint)
            canvas.drawCircle(startX + dx * t, startY + dy * t, 12f - 4f * t, paint)
        }
        val strike = bootStrike
        if (strike != null && now - strike.time < kickRecoveryMs) {
            val recovery = (now - strike.time).toFloat() / kickRecoveryMs
            drawBoot(canvas, strike.foot, strike.stanceX, strike.target, 1f - recovery * recovery * (3f - 2f * recovery))
        } else {
            val raised = kickDetector.raisedFoot
            if (raised != null && closeTarget != null && !caution) {
                drawBoot(canvas, raised, aim.stanceX, Point(closeTarget.x(now), closeTarget.chest(now)),
                    kickDetector.progress(playTimeMs).let { it * it })
            }
        }
        drawFootRings(canvas, now)
        drawHandTrail(canvas, !caution && (target != null || closeTarget != null))
        val (title, detail, isEmptyWarn) = when {
            caution -> Triple(
                tr("SHOPPER", "مشتری"),
                tr("Don't shoot or kick", "شلیک نکن و لگد نزن"),
                true,
            )
            closeTarget != null && !kickDetector.ready -> Triple(
                tr("CLOSE RANGE", "فاصله نزدیک"),
                tr("Set both feet down", "هر دو پا را روی زمین بگذار"),
                false,
            )
            closeTarget != null -> Triple(
                tr("CLOSE RANGE", "فاصله نزدیک"),
                tr("Kick to stagger", "لگد بزن تا عقب برود"),
                false,
            )
            trigger.pending -> Triple(
                tr("KICK READY", "لگد ثبت شد"),
                "",
                false,
            )
            ammo.reloading -> Triple(
                tr("RELOADING", "خشاب‌گذاری"),
                tr("Shells loading", "تیرها در حال پر شدن"),
                false,
            )
            now - emptyAt < 650L -> Triple(
                tr("EMPTY", "خالی!"),
                reloadHint,
                true,
            )
            ammo.dry -> Triple(
                tr("OUT OF SHELLS", "تیر تمام شد"),
                tr("Step to the next ammo crate", "برو سمت جعبه مهمات بعدی"),
                true,
            )
            ammo.loaded == 0 -> Triple(
                tr("RELOAD", "پر کن!"),
                reloadHint,
                false,
            )
            street.supplyBreak && street.walkers.isEmpty() -> Triple(
                tr("SUPPLY BREAK", "وقت تدارکات"),
                when {
                    manualReload && ammo.needsReload -> reloadHint
                    street.bonus == StreetBonus.HEART -> tr("Grab the heart to heal", "قلب را بردار تا جان بگیری")
                    street.bonus == StreetBonus.SHIELD -> tr("Grab the shield to block hits", "سپر را بردار تا ضربه‌ها را دفع کند")
                    else -> tr("Next wave coming", "موج بعدی در راه است")
                },
                false,
            )
            aimed == null && ammo.needsReload && manualReload -> Triple(
                tr("RELOAD", "پر کن!"),
                reloadHint,
                false,
            )
            aimed == null -> Triple(
                if (market) tr("AIM", "نشانه‌گیری") else tr("STRAIGHT AHEAD", "روبرو"),
                if (market) tr("Point left, center, or right", "به چپ، وسط یا راست اشاره کن")
                else tr("Kick straight or point to an alley", "مستقیم لگد بزن یا با دست نشانه بگیر"),
                false,
            )
            !kickDetector.ready -> Triple(
                tr("FEET DOWN", "پاها روی زمین"),
                tr("Set both feet down to fire again", "برای شلیک دوباره هر دو پا را زمین بگذار"),
                false,
            )
            target != null -> Triple(
                tr("LOCKED", "قفل شد!"),
                tr("Kick or hip bump", "لگد یا حرکت لگن"),
                false,
            )
            else -> Triple(
                tr("WATCH OUT", "حواست باشد"),
                if (market) tr("Watch the aisles", "راهروها را ببین")
                else if (rooftop) tr("Watch the bridge", "پل را نگاه کن")
                else if (indoors) tr("Watch the doorways", "مراقب درها باش") else tr("Watch the alleys", "مراقب کوچه‌ها باش"),
                false,
            )
        }
        val titleColor = when {
            caution -> warn
            target != null || closeTarget != null -> mint
            isEmptyWarn -> warn
            else -> Color.WHITE
        }
        drawShieldField(canvas)
        val tutorial = when {
            caution -> hints.show("shopper", checkNotNull(target).id)
            closeTarget != null -> hints.show("street-close", closeTarget.id)
            ammo.loaded == 0 || ammo.reloading || ammo.dry -> true
            street.supplyBreak -> hints.show("street-break", street.breaks)
            target != null -> hints.show("street-fire", target.id)
            else -> !hints.exhausted("street-fire")
        }
        drawStatusCard(canvas, title, if (tutorial) detail else "", titleColor)
        drawCombatHud(canvas)
        lastContact?.let { walker ->
            val fade = (1f - (now - walker.arrives) / 390f).coerceIn(0f, 1f)
            if (fade > 0f) {
                drawWalker(canvas, walker, walker.arrives, (255 * fade).toInt())
                if (!lastContactDamaged) return@let
                paint.color = Color.argb((fade * 230).toInt(), 255, 210, 160)
                paint.strokeWidth = 14f * fade
                val x = walker.x(walker.arrives)
                for (i in -1..1) canvas.drawLine(x + i * 75, 360f, x + i * 84 - 135f, 665f, paint)
            }
        }
    }

    private fun drawBoot(canvas: Canvas, foot: StreetKick.Foot, stanceX: Float, target: Point, reach: Float) {
        val image = boot ?: return
        val side = if (foot == StreetKick.Foot.LEFT) -1f else 1f
        val startX = (stanceX + side * 135f).coerceIn(120f, 1800f)
        val startY = 1220f
        val bend = reach * (1f - reach)
        val x = startX + (target.x - startX) * reach + side * bend * 104f
        val y = startY + (target.y - startY) * reach - bend * 78f
        val angle = Math.toDegrees(atan2(target.x - startX, startY - target.y).toDouble()).toFloat()
        val height = 820f * (.68f + .32f * reach)
        val halfWidth = height * image.width / image.height / 2f
        bootBounds.set(-halfWidth, -height * .01f, halfWidth, height)
        paint.color = Color.WHITE
        canvas.withSave {
            translate(x, y)
            rotate(angle + side * (1f - reach) * 17f)
            scale(side, 1f)
            drawBitmap(image, null, bootBounds, paint)
        }
    }

    private fun drawWalker(canvas: Canvas, walker: StreetWalker, time: Long, alpha: Int = 255) {
        val x = walker.x(time)
        val y = walker.feet(time)
        val h = walker.height(time)
        val warning = walker.arrives - time in 1L..warningMs
        val tilt = when {
            walker.staggered(time) -> -12f * walker.side
            warning -> sin((1f - (walker.arrives - time).toFloat() / warningMs) * Math.PI).toFloat() * 14f * walker.side
            else -> 0f
        }
        val width = walker.role.bodyWidth
        val age = (time - walker.born) * if (walker.role == StreetRole.RUNNER) 2 else 1
        canvas.withRotation(tilt, x, y) {
            drawWalkerSprite(this, walker, x, y, h, age, alpha, width, time)
        }
        if (alpha == 255 && time < walker.arrives && (warning || walker.role != StreetRole.WALKER)) {
            // The "!" warning always shows; the enemy-type names only introduce the first few of each kind,
            // after which a heavy just shows its remaining hits once it has been damaged.
            val badge = when {
                warning -> "!"
                walker.role == StreetRole.HEAVY && hints.show("zombie-heavy", walker.id) ->
                    tr("HEAVY %d/%d".format(walker.health, walker.role.hits), "سنگین ${AppLocale.num(walker.health)}/${AppLocale.num(walker.role.hits)}")
                walker.role == StreetRole.HEAVY -> "%d/%d".format(walker.health, walker.role.hits).takeIf { walker.health < walker.role.hits }
                else -> tr("RUNNER", "دونده").takeIf { hints.show("zombie-runner", walker.id) }
            }
            if (badge != null) {
                display(canvas, badge, x, (y - h).coerceAtLeast(205f) - 14f,
                    if (warning) 64f else 34f, if (warning) warn else kind.secondaryColor)
            }
        }
    }

    private fun drawFallen(canvas: Canvas, walker: StreetWalker, now: Long) {
        val since = now - walker.goneAt
        val at = walker.goneAt
        val h = walker.height(at)
        val x = walker.x(at)
        val y = walker.feet(at)
        val fade = 1f - ((since - FALL_MS).toFloat() / FALLEN_FADE_MS).coerceIn(0f, 1f)
        paint.color = Color.argb((0x99 * fade).toInt(), 0x10, 0x1B, 0x29)
        canvas.drawOval(x - h * .5f, y - h * .06f, x + h * .5f, y + h * .06f, paint)
        val width = walker.role.bodyWidth
        zombieArt(walker).drawDefeat(canvas, context, x, y, h, walker.costume, since.toFloat() / FALL_MS,
            (255 * fade).toInt(), width, mirrored = walker.id % 2 == 1)
    }

    private fun drawWalkerSprite(canvas: Canvas, walker: StreetWalker, x: Float, y: Float, h: Float,
                                 animationAge: Long, alpha: Int, bodyWidth: Float, animationTime: Long) {
        paint.color = 0x99101B29.toInt()
        canvas.drawOval(x - h * .35f, y - h * .055f, x + h * .35f, y + h * .055f, paint)
        zombieArt(walker).draw(canvas, context, x, y, h, walker.costume, animationAge + walker.id * 170L, alpha,
            bodyWidth, walker.stagger(animationTime))
    }

    private fun drawSupply(canvas: Canvas) {
        val side = street.supplySide ?: return
        if (!street.supplyBreak) return
        val x = StreetAim.CENTER + side * 470f
        val crate = art.crate
        if (crate != null) {
            val bob = sin(street.now * .006f) * 6f
            bounds.set(x - 82f, 790f + bob, x + 82f, 954f + bob)
            paint.color = Color.WHITE
            canvas.drawBitmap(crate, null, bounds, paint)
            display(canvas, "+%d".format(crateShells), x + 92f, 830f + bob, 46f, mint, Paint.Align.LEFT)
            if (hints.show("zombie-crate", street.breaks)) display(canvas, if (side < 0) tr("‹ STEP LEFT", "‹ برو چپ") else tr("STEP RIGHT ›", "برو راست ›"), x, 772f, 36f, Color.WHITE)
            return
        }
        paint.color = 0xCC153B32.toInt()
        canvas.drawRoundRect(x - 92f, 827f, x + 92f, 944f, 15f, 15f, paint)
        paint.color = mint
        canvas.drawRect(x - 92f, 848f, x + 92f, 854f, paint)
        ArcadeArt.drawOutlinedText(canvas, tr("AMMO +%d".format(crateShells), "تیر +${AppLocale.num(crateShells)}"), x, 910f, 30f, mint)
        if (hints.show("zombie-crate", street.breaks)) ArcadeArt.drawOutlinedText(canvas, if (side < 0) tr("STEP LEFT", "برو چپ") else tr("STEP RIGHT", "برو راست"), x, 811f, 29f, Color.WHITE)
    }

    /** The waiting heart or shield, bobbing on the floor of the alley opposite the ammo crate. */
    private fun drawBonus(canvas: Canvas) {
        val side = street.bonusSide ?: return
        val kind = street.bonus ?: return
        val x = StreetAim.CENTER + side * 470f
        val bob = sin(street.now * .007f) * 9f
        val color = if (kind == StreetBonus.HEART) heartPink else shieldBlue
        val glow = .5f + .5f * sin(street.now * .009f)
        paint.color = ColorUtils.setAlphaComponent(color, (60 + 60 * glow).toInt())
        canvas.drawOval(x - 96f, 928f, x + 96f, 968f, paint)
        val image = if (kind == StreetBonus.HEART) art.heart else art.shield
        if (image != null) {
            bounds.set(x - 72f, 800f + bob, x + 72f, 944f + bob)
            paint.color = Color.WHITE
            canvas.drawBitmap(image, null, bounds, paint)
        } else {
            paint.color = color
            canvas.drawCircle(x, 872f + bob, 62f, paint)
            display(canvas, if (kind == StreetBonus.HEART) "♥" else tr("S", "س"), x, 898f + bob, 70f, Color.WHITE)
        }
        if (!hints.show("zombie-bonus-$kind", street.breaks)) return
        val label = if (kind == StreetBonus.HEART) tr("+1 HEART", "+۱ قلب") else tr("SHIELD", "سپر")
        display(canvas, label, x, 788f + bob, 38f, color)
    }

    /** While shielded: a glowing force field along the bottom of the screen and a hit counter over the ammo card. */
    private fun drawShieldField(canvas: Canvas) {
        val hits = street.shieldHits
        if (hits <= 0) return
        val pulse = .5f + .5f * sin(street.now * .006f)
        bounds.set(-260f, 700f, GameSpace.WIDTH + 260f, 1560f)
        stroke.strokeWidth = 46f
        stroke.color = ColorUtils.setAlphaComponent(shieldBlue, (26 + 22 * pulse).toInt())
        canvas.drawArc(bounds, 200f, 140f, false, stroke)
        stroke.strokeWidth = 8f
        stroke.color = ColorUtils.setAlphaComponent(shieldBlue, (110 + 80 * pulse).toInt())
        canvas.drawArc(bounds, 200f, 140f, false, stroke)
        ArcadeArt.drawGlassPill(canvas, 40f, 830f, 300f, 888f, 22f, 0xDC0F2236.toInt(), shieldBlue, 3f)
        val icon = art.shield
        if (icon != null) {
            bounds.set(52f, 832f, 106f, 886f)
            paint.color = Color.WHITE
            canvas.drawBitmap(icon, null, bounds, paint)
        }
        display(canvas, tr("SHIELD ×$hits", "سپر ×${AppLocale.num(hits)}"), 200f, 873f, 36f, shieldBlue)
    }

    private fun drawCombatHud(canvas: Canvas) {
        ArcadeArt.drawGlassPill(canvas, 40f, 900f, 470f, 1050f, 26f, 0xDC141C24.toInt(), mint, 3f)
        val shell = art.shell
        for (slot in 0..1) {
            val loaded = slot < ammo.loaded
            val filling = ammo.reloading && ammo.progress * 2 > slot
            val x = 66f + slot * 62f
            if (shell != null) {
                paint.color = Color.WHITE
                paint.alpha = if (loaded || filling) 255 else 70
                bounds.set(x, 914f, x + 54f, 1036f)
                canvas.drawBitmap(shell, null, bounds, paint)
                paint.alpha = 255
            } else {
                paint.color = if (loaded || filling) kind.secondaryColor else 0xFF4F606D.toInt()
                canvas.drawRoundRect(x + 10f, 940f, x + 37f, 1005f, 7f, 7f, paint)
            }
        }
        val ammoLabel = if (ammo.reloading) tr("LOADING", "پر می‌شود") else tr("+%d SPARE".format(ammo.spare), "+${AppLocale.num(ammo.spare)} یدک")
        display(canvas, ammoLabel, 330f, 968f, 44f, Color.WHITE)
        display(canvas, tr("WAVE ${street.wave}", "موج ${AppLocale.num(street.wave)}"), 330f, 1024f, 34f, mint)
        val danger = street.nextThreat
        if (danger != null && danger.arrives - street.now <= warningMs) {
            val x = StreetAim.CENTER + danger.side * 660f
            val warning = when (danger.side) {
                -1 -> tr("‹ ATTACK", "‹ حمله")
                1 -> tr("ATTACK ›", "حمله ›")
                else -> tr("ATTACK AHEAD", "حمله از روبه‌رو")
            }
            display(canvas, warning, x, 275f, 56f, warn)
            if (danger.side != 0) drawEdgeChevrons(canvas, danger.side)
        }
        if (street.holdout) display(canvas, tr("EXIT HOLDOUT", "دفاع از خروجی"), 960f, 212f, 48f, kind.secondaryColor)
    }

    private fun drawStatusCard(canvas: Canvas, title: String, detail: String, titleColor: Int) {
        if (detail.isEmpty()) {
            display(canvas, title, 1620f, 1004f, 48f, titleColor)
            return
        }
        ArcadeArt.drawGlassPill(canvas, 1360f, 900f, 1880f, 1050f, 26f, 0xDC141C24.toInt(),
            if (titleColor == Color.WHITE) 0x99B5FFF1.toInt() else titleColor, 3f)
        display(canvas, title, 1620f, 976f, 54f, titleColor)
        val detailLocalized = AppLocale.digits(detail)
        detailText.typeface = DisplayFont.resolve(display = false)
        detailText.textSize = 30f
        detailText.textSize = 30f * minOf(1f, 470f / detailText.measureText(detailLocalized).coerceAtLeast(1f))
        detailText.color = 0xFFE2E8F0.toInt()
        canvas.drawText(detailLocalized, 1620f, 1024f, detailText)
    }

    /** Darkens the street toward the bottom and edges so walkers, HUD and skeleton stand out. */
    /** A faint dashed sight line from the aiming hand to the reticle. */
    private fun drawLaser(canvas: Canvas, aimX: Float, aimY: Float, locked: Boolean) {
        val hand = handTrail.lastOrNull() ?: return
        stroke.pathEffect = laser
        stroke.strokeWidth = 4f
        stroke.color = if (locked) ColorUtils.setAlphaComponent(mint, 150) else 0x66FFFFFF
        canvas.drawLine(hand.x, hand.y, aimX, aimY, stroke)
        stroke.pathEffect = null
    }

    /** Fruit Punch-style ribbon behind the aiming hand, with a glowing tip right on the hand. */
    private fun drawHandTrail(canvas: Canvas, locked: Boolean) {
        val tip = handTrail.lastOrNull() ?: return
        val core = if (locked) mint else Color.WHITE
        for (i in 1 until handTrail.size) {
            val frac = i.toFloat() / handTrail.size
            val a = handTrail.elementAt(i - 1)
            val b = handTrail.elementAt(i)
            stroke.color = ColorUtils.setAlphaComponent(player, (frac * 200).toInt())
            stroke.strokeWidth = 3f + frac * 11f
            canvas.drawLine(a.x, a.y, b.x, b.y, stroke)
            stroke.color = ColorUtils.setAlphaComponent(core, (frac * 190).toInt())
            stroke.strokeWidth = 1f + frac * 4f
            canvas.drawLine(a.x, a.y, b.x, b.y, stroke)
        }
        paint.color = 0xD51B1824.toInt()
        canvas.drawCircle(tip.x, tip.y, 17f, paint)
        stroke.strokeWidth = 4f
        stroke.color = player
        canvas.drawCircle(tip.x, tip.y, 16f, stroke)
        paint.color = core
        canvas.drawCircle(tip.x, tip.y, 6f, paint)
    }

    /**
     * A floor ring under each foot: dim while the feet must settle, filling while a kick is being
     * confirmed, and bursting when the kick fires, so players can see every kick being read.
     */
    private fun drawFootRings(canvas: Canvas, now: Long) {
        val strike = bootStrike?.takeIf { now - it.time < kickRecoveryMs }
        for ((foot, point) in arrayOf(StreetKick.Foot.LEFT to leftFoot, StreetKick.Foot.RIGHT to rightFoot)) {
            val p = point ?: continue
            val y = p.y.coerceAtMost(GameSpace.HEIGHT - FOOT_RING * .5f)
            bounds.set(p.x - FOOT_RING, y - FOOT_RING * .42f, p.x + FOOT_RING, y + FOOT_RING * .42f)
            stroke.strokeWidth = 5f
            stroke.color = if (kickDetector.ready) ColorUtils.setAlphaComponent(player, 150) else 0x7894A3B8
            canvas.drawOval(bounds, stroke)
            if (kickDetector.raisedFoot == foot) {
                stroke.strokeWidth = 9f
                stroke.color = mint
                canvas.drawArc(bounds, -90f, 360f * kickDetector.progress(playTimeMs), false, stroke)
            }
            if (strike?.foot == foot) {
                val t = (now - strike.time).toFloat() / kickRecoveryMs
                val grow = 1f + t * .9f
                bounds.set(p.x - FOOT_RING * grow, y - FOOT_RING * .42f * grow, p.x + FOOT_RING * grow, y + FOOT_RING * .42f * grow)
                stroke.strokeWidth = 10f * (1f - t)
                stroke.color = ColorUtils.setAlphaComponent(mint, ((1f - t) * 230).toInt())
                canvas.drawOval(bounds, stroke)
            }
        }
    }

    /** Pulsing arrows on the screen edge pointing at the alley the next zombie arrives from. */
    private fun drawEdgeChevrons(canvas: Canvas, side: Int) {
        val edge = if (side < 0) 46f else GameSpace.WIDTH - 46f
        stroke.strokeWidth = 12f
        for (k in 0..2) {
            val pulse = .5f + .5f * sin(street.now * .012f - k * 1.1f)
            stroke.color = ColorUtils.setAlphaComponent(warn, (90 + pulse * 165).toInt())
            val tipX = edge - side * k * 34f
            chevron.rewind()
            chevron.moveTo(tipX - side * 30f, 490f)
            chevron.lineTo(tipX, 540f)
            chevron.lineTo(tipX - side * 30f, 590f)
            canvas.drawPath(chevron, stroke)
        }
    }

    private fun display(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int,
                        align: Paint.Align = Paint.Align.CENTER) {
        val text = AppLocale.digits(value)
        val face = DisplayFont.resolve(displayFont, display = true)
        displayOutline.typeface = face
        displayOutline.textSize = size
        displayOutline.textAlign = align
        displayOutline.color = 0xFF0A1220.toInt()
        displayOutline.strokeWidth = size * .14f
        canvas.drawText(text, x, y, displayOutline)
        displayFill.typeface = face
        displayFill.textSize = size
        displayFill.textAlign = align
        displayFill.color = color
        canvas.drawText(text, x, y, displayFill)
    }

    private companion object {
        /** Topple animation length, then how long the fallen body takes to fade away. */
        const val FALL_MS = 480L
        const val FALLEN_FADE_MS = 420L
        /** Hand-trail length, floor-ring radius and edge-shade width, in game pixels. */
        const val MAX_TRAIL_POINTS = 9
        const val FOOT_RING = 64f
        const val EDGE_SHADE = 240f
    }
}

private val StreetRole.bodyWidth get() = when (this) {
    StreetRole.HEAVY -> 1.38f
    StreetRole.RUNNER -> .84f
    StreetRole.WALKER -> 1f
    StreetRole.SHOPPER -> error("The shopping cart uses its own artwork")
}
