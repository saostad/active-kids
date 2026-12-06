package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import androidx.core.graphics.withScale
import com.activekids.R
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.difficultyFor
import com.activekids.game.ParticleStyle
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sin

/** Blender-rendered walker sheet (tools/blender/render_zombie_walker.sh): one row per costume. */
internal object StreetZombieArt {
    private const val WALK_FRAMES = 12
    private const val STAGGER_FRAMES = 4
    private const val COLUMNS = WALK_FRAMES + STAGGER_FRAMES
    private const val COSTUMES = 6
    /** One full shamble (two steps) lasts WALK_FRAMES * WALK_FRAME_MS. */
    private const val WALK_FRAME_MS = 85L
    private const val DEFEAT_FRAMES = 6
    private var sheet: Bitmap? = null
    private var defeatSheet: Bitmap? = null
    private val src = Rect()
    private val dst = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** [stagger] in 0..1 blends from the walk cycle into the arms-up hit recoil. */
    fun draw(canvas: Canvas, context: Context?, cx: Float, feet: Float, height: Float, costume: Int, age: Long,
             alpha: Int = 255, widthScale: Float = 1f, stagger: Float = 0f) {
        val resources = context?.resources ?: return
        val bitmap = sheet ?: BitmapFactory.decodeResource(resources, R.drawable.zombie_walk).also { sheet = it }
        val recoil = (stagger.coerceIn(0f, 1f) * STAGGER_FRAMES).roundToInt()
        val frame = if (recoil > 0) WALK_FRAMES + recoil - 1 else ((age / WALK_FRAME_MS) % WALK_FRAMES).toInt()
        val width = bitmap.width / COLUMNS
        val row = bitmap.height / COSTUMES
        src.set(frame * width, costume * row, (frame + 1) * width, (costume + 1) * row)
        val half = height * width / row / 2 * widthScale
        dst.set(cx - half, feet - height, cx + half, feet)
        paint.alpha = alpha
        canvas.drawBitmap(bitmap, src, dst, paint)
    }

    /** Topple animation from zombie_defeat.webp; [progress] in 0..1 runs through its frames. */
    fun drawDefeat(canvas: Canvas, context: Context?, cx: Float, feet: Float, height: Float, costume: Int,
                   progress: Float, alpha: Int, widthScale: Float, mirrored: Boolean) {
        val resources = context?.resources ?: return
        val bitmap = defeatSheet ?: BitmapFactory.decodeResource(resources, R.drawable.zombie_defeat).also { defeatSheet = it }
        val frame = (progress.coerceIn(0f, 1f) * DEFEAT_FRAMES).toInt().coerceAtMost(DEFEAT_FRAMES - 1)
        val width = bitmap.width / DEFEAT_FRAMES
        val row = bitmap.height / COSTUMES
        src.set(frame * width, costume * row, (frame + 1) * width, (costume + 1) * row)
        val half = height * width / row / 2 * widthScale
        dst.set(cx - half, feet - height, cx + half, feet)
        paint.alpha = alpha
        canvas.withScale(if (mirrored) -1f else 1f, 1f, cx, feet) { drawBitmap(bitmap, src, dst, paint) }
    }
}

internal class ZombieStreetGame(settings: AppSettings, sound: SoundFx, private val context: Context?, private val indoors: Boolean = false) :
    TimedMotionGame(settings, sound) {
    override val kind = GameKind.ZOMBIE_STREET
    private val manualReload = settings.zombieManualReload
    private val reloadHint = if (manualReload) "Hop to reload" else "Reloads automatically when empty"
    override val countdownCaption = if (indoors) "Level 2 • Clear the hall and defend the exit"
        else "Level 1 • Point to aim. Kick to fire. $reloadHint."
    override val waitingTitle = "Tracking paused"
    override val waitingCaption = "Face the camera with one hand and both feet in view"
    override val scoreSound = null
    private val easy = settings.difficultyFor(kind) == GameDifficulty.EASY
    private val ammo = StreetAmmo(settings, emergency = easy)
    private val reloadJump = StreetReloadJump(settings.zombieReloadLiftPercent / 100f)
    private val kickDetector = StreetKick(settings.zombieKickLiftPercent / 100f,
        (settings.zombieKickConfirmSeconds * 1000).toLong(), (settings.zombieTrackingGrace * 1000).toLong())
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
        holdoutMs = settings.zombieHoldoutSeconds * 1000L, staggerMs = (settings.zombieStaggerSeconds * 1000).toLong())
    private val scenery = context?.let { MidnightStreet(it.resources, settings.zombieWalkSpeed, indoors) }
    private val porter = if (indoors) context?.let { BitmapFactory.decodeResource(it.resources, R.drawable.zombie_ghoul) } else null
    private val porterFrame = Rect()
    private val bounds = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val mint = 0xFFB5FFF1.toInt()
    private val shotgun = context?.let { BitmapFactory.decodeResource(it.resources, R.drawable.zombie_shotgun) }
    private var aim = StreetAim.from(StreetAim.CENTER, null, fullReach)
    private val shake = settings.zombieShake
    private var lastContact: StreetWalker? = null
    private var lastContactDamaged = false
    internal val targetZone get() = 4 + (street.walkers.minByOrNull { it.arrives }?.side ?: 0)
    internal val simulateShot get() = ammo.loaded > 0 && !ammo.reloading && street.walkers.isNotEmpty()
    internal val simulateCloseKick get() = street.walkers.any { it.kickDistance(street.now) in 1L..kickWindowMs }
    internal val simulateReload get() = manualReload && ammo.loaded == 0 && ammo.needsReload && !ammo.reloading
    internal val supplySide get() = street.supplySide
    override val mistakes get() = street.impacts
    override val wave get() = street.wave
    override val showWavePill get() = true

    override fun extractPose(player: TrackedPlayer, transform: FrameTransform, visibility: Float): MotionPose? {
        currentLandmarks = player.landmarks
        fun confident(index: Int) = player.landmarks.getOrNull(index)?.let {
            it.visibility >= visibility && it.x in 0f..1f && it.y in 0f..1f
        } == true
        val pose = super.extractPose(player, transform, visibility) ?: return null
        // Drop only the unreliable ankle: a front kick points one foot at the camera and blurs it,
        // while the planted foot and the kicking knee are still tracked well enough to read the kick.
        fun Leg.trusted(index: Int) = if (confident(index)) this else copy(ankle = null, foot = null)
        return pose.copy(leftLeg = pose.leftLeg?.trusted(PoseLandmarks.LEFT_ANKLE),
            rightLeg = pose.rightLeg?.trusted(PoseLandmarks.RIGHT_ANKLE))
    }

    override fun readyToPlay(poses: Map<Int, MotionPose>): Boolean {
        val pose = poses[0]
        val visible = pose != null && (pose.leftLeg?.ankle != null || pose.rightLeg?.ankle != null) &&
            (pose.left.hand != null || pose.right.hand != null)
        if (!visible) {
            controls.update(null)
            reloadJump.reset()
            kickDetector.reset()
            lastKickLandmarks = null
            aim = StreetAim(aim.stanceX, aim.stanceX, null)
        }
        return visible
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        val pose = poses.getValue(0)
        val stanceX = (legX(pose.leftLeg, pose.hipCenter) + legX(pose.rightLeg, pose.hipCenter)) / 2f
        val jumped = reloadJump.update(playTimeMs, dtMs, pose)
        controls.update(pose, aimOnly = true)
        val foot = if (reloadJump.airborne) {
            kickDetector.reset()
            lastKickLandmarks = currentLandmarks
            null
        } else if (currentLandmarks !== lastKickLandmarks) {
            lastKickLandmarks = currentLandmarks
            kickDetector.update(playTimeMs, pose)
        } else null
        aim = StreetAim.from(stanceX, controls.horizontalReach, fullReach, aim.side, lockMargin)
        if (street.claimSupply(stanceX)) {
            ammo.supply(crateShells)
            fx.popup("+%d shells".format(crateShells), stanceX, 665f, mint, 55f, 850L)
            cue(SoundFx.Sfx.COLLECT)
        }
        when (ammo.advance(dtMs, jumped)) {
            StreetAmmo.Event.STARTED -> cue(SoundFx.Sfx.STREET_RELOAD)
            StreetAmmo.Event.READY -> cue(SoundFx.Sfx.STREET_READY)
            StreetAmmo.Event.EMERGENCY -> {
                fx.popup("Emergency shells", 960f, 665f, mint, 55f, 1100L)
                cue(SoundFx.Sfx.POWERUP)
            }
            null -> Unit
        }
        val kick = if (foot != null) street.kick(kickLane(aim), kickWindowMs, kicksToDefeat, kickRecoilMs) else null
        if (kick != null) {
            val (walker, hit, contact) = kick
            val defeated = hit == StreetHit.DEFEAT
            if (defeated) {
                scores[0]++
                fallen += walker
            }
            bootStrike = BootStrike(checkNotNull(foot), stanceX, contact, street.now)
            val message = if (defeated) "Kick takedown +1" else "Kick · ${walker.kickDamage}/$kicksToDefeat"
            val impactColor = if (defeated) mint else 0xFFFFDCAA.toInt()
            fx.burst(contact.x, contact.y, ParticleStyle.EMBER, 12, impactColor,
                speed = 290f, size = 9f, lifeMs = kickRecoilMs)
            fx.burst(contact.x, contact.y, ParticleStyle.RING, 1, impactColor,
                speed = 0f, size = 98f, lifeMs = kickRecoilMs)
            fx.popup(message, contact.x, contact.y - 55f, impactColor, 52f, kickRecoveryMs)
            fx.shake(shake / 2f, kickRecoilMs)
            cue(if (defeated) SoundFx.Sfx.STREET_KICK_FINISH else SoundFx.Sfx.STREET_KICK_IMPACT)
        } else if (foot != null && aim.side != null && !ammo.reloading) {
            if (ammo.consume()) {
                street.fire(aim)?.let { shot ->
                    fx.burst(shot.origin.x, shot.origin.y, ParticleStyle.EMBER, 7, kind.secondaryColor,
                        speed = 215f, size = 10f, lifeMs = 150L)
                    cue(SoundFx.Sfx.STREET_SHOT)
                }
            } else {
                emptyAt = street.now
                cue(SoundFx.Sfx.STREET_EMPTY)
            }
        }
        street.advance(dtMs, onShot = { pulse, hit ->
            val (message, sound) = when (hit) {
                StreetHit.DEFEAT -> {
                    scores[0]++
                    pulse.target?.let { fallen += it }
                    fx.burst(pulse.x, pulse.y, ParticleStyle.SPARKLE, 18, mint)
                    "Down +1" to SoundFx.Sfx.STREET_DEFEAT
                }
                StreetHit.STAGGER -> "Staggered" to SoundFx.Sfx.STREET_STAGGER
                StreetHit.MISS -> "Miss" to SoundFx.Sfx.WHOOSH
            }
            fx.popup(message, pulse.x, pulse.y - 35f, mint, 52f, 650L)
            cue(sound)
        }, onContact = { walker, damaged ->
            lastContact = walker
            lastContactDamaged = damaged
            fx.shake(if (damaged) shake else shake / 2f, kickRecoveryMs)
            cue(if (damaged) SoundFx.Sfx.STREET_PLAYER_IMPACT else SoundFx.Sfx.SHIELD)
        }, onSpawn = { walker ->
            cue(if (walker.enemy == StreetEnemy.RUNNER) SoundFx.Sfx.MOVE else SoundFx.Sfx.ROAR)
        }, onSupply = { cue(SoundFx.Sfx.SPARKLE) })
        val danger = street.walkers.minByOrNull { it.arrives }
        if (danger != null && danger.id != lastWarned && danger.arrives - street.now <= warningMs) {
            lastWarned = danger.id
            cue(SoundFx.Sfx.WARNING)
        }
        return false
    }

    private fun laneInFront(stanceX: Float) = StreetAim.from(stanceX, 0f, fullReach).side

    /** Kick the aimed lane when a zombie is close there, otherwise the one right in front of the player. */
    private fun kickLane(aim: StreetAim): Int? {
        val front = laneInFront(aim.stanceX)
        val aimed = aim.side ?: return front
        return if (street.kickTarget(aimed, kickWindowMs) == null && street.kickTarget(front, kickWindowMs) != null) front else aimed
    }

    private fun legX(leg: Leg?, hip: Point) = leg?.ankle?.x ?: leg?.knee?.x ?: leg?.hip?.x ?: hip.x

    override fun drawPlay(canvas: Canvas) {
        val now = street.now
        scenery?.draw(canvas, if (street.holdout) street.holdoutStart else now, street.holdout)
        fallen.removeAll { now - it.goneAt >= FALL_MS + FALLEN_FADE_MS }
        fallen.sortedBy { it.depth(it.goneAt) }.forEach { drawFallen(canvas, it, now) }
        street.walkers.sortedBy { it.depth(now) }.forEach { drawWalker(canvas, it, now) }
        drawSupply(canvas)
        val aimed = aim.side
        val target = aimed?.let(street::nearest)
        val closeTarget = street.kickTarget(kickLane(aim), kickWindowMs)
        val (aimX, aimY) = street.sight(aim)
        if (aimed != null) {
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
            val top = gun.baseY - gun.length + 78f * opening
            val hinge = top + gun.length * .64f
            val split = (image.height * .64f).toInt()
            paint.color = Color.WHITE
            canvas.withRotation(gun.rotation, gun.baseX, gun.baseY) {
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
            if (raised != null && closeTarget != null) {
                drawBoot(canvas, raised, aim.stanceX, Point(closeTarget.x(now), closeTarget.chest(now)),
                    kickDetector.progress(playTimeMs).let { it * it })
            }
        }
        val hint = when {
            closeTarget != null && !kickDetector.ready -> "Close range · Set both feet down"
            closeTarget != null -> "Close range · Kick to stagger"
            ammo.reloading -> "Reloading"
            now - emptyAt < 650L -> "EMPTY"
            ammo.dry -> "Out of shells • Step to the next ammo crate"
            ammo.loaded == 0 -> reloadHint
            street.supplyBreak && street.walkers.isEmpty() -> if (manualReload && ammo.needsReload) "Supply break • $reloadHint" else "Supply break"
            aimed == null && ammo.needsReload && manualReload -> reloadHint
            aimed == null -> "Point left, center, or right"
            !kickDetector.ready -> "Set both feet down to fire again"
            target != null -> "Locked · Kick to fire"
            else -> if (indoors) "Watch the doorways" else "Watch the alleys"
        }
        label(canvas, hint, 960f, 792f, 36f, if (target != null || closeTarget != null) mint else Color.WHITE)
        drawCombatHud(canvas)
        lastContact?.let { walker ->
            val fade = (1f - (now - walker.arrives) / 390f).coerceIn(0f, 1f)
            if (fade > 0f) {
                drawWalker(canvas, walker, walker.arrives, (255 * fade).toInt())
                paint.color = if (lastContactDamaged) Color.argb((fade * 94).toInt(), 240, 72, 46)
                else Color.argb((fade * 48).toInt(), 86, 184, 232)
                canvas.drawRect(0f, 0f, 1920f, 1080f, paint)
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
        val width = walker.enemy.bodyWidth
        val age = (time - walker.born) * if (walker.enemy == StreetEnemy.RUNNER) 2 else 1
        canvas.withRotation(tilt, x, y) {
            drawWalkerSprite(this, walker, x, y, h, age, alpha, width, time)
        }
        if (alpha == 255 && time < walker.arrives && (warning || walker.enemy != StreetEnemy.WALKER)) {
            val badge = when {
                warning -> "!"
                walker.enemy == StreetEnemy.HEAVY -> "HEAVY %d/%d".format(walker.health, walker.enemy.hits)
                else -> "RUNNER"
            }
            ArcadeArt.drawOutlinedText(canvas, badge, x, (y - h).coerceAtLeast(205f) - 14f,
                if (warning) 56f else 29f, if (warning) 0xFFFF9672.toInt() else kind.secondaryColor)
        }
    }

    private fun drawFallen(canvas: Canvas, walker: StreetWalker, now: Long) {
        val since = now - walker.goneAt
        val at = walker.goneAt
        val h = walker.height(at)
        val x = walker.x(at)
        val y = walker.feet(at)
        val fade = 1f - ((since - FALL_MS).toFloat() / FALLEN_FADE_MS).coerceIn(0f, 1f)
        if (porter != null) {
            // The indoor ghoul has no topple frames: let it sink and fade where it stood.
            val sink = (since.toFloat() / (FALL_MS + FALLEN_FADE_MS)).coerceIn(0f, 1f)
            canvas.withScale(1f + .15f * sink, 1f - .55f * sink, x, y) {
                drawWalkerSprite(this, walker, x, y, h, walker.goneAt - walker.born, (255 * fade).toInt(), 1f, at)
            }
            return
        }
        paint.color = Color.argb((0x99 * fade).toInt(), 0x10, 0x1B, 0x29)
        canvas.drawOval(x - h * .5f, y - h * .06f, x + h * .5f, y + h * .06f, paint)
        val width = walker.enemy.bodyWidth
        StreetZombieArt.drawDefeat(canvas, context, x, y, h, walker.costume, since.toFloat() / FALL_MS,
            (255 * fade).toInt(), width, mirrored = walker.id % 2 == 1)
    }

    private fun drawWalkerSprite(canvas: Canvas, walker: StreetWalker, x: Float, y: Float, h: Float,
                                 animationAge: Long, alpha: Int, bodyWidth: Float, animationTime: Long) {
        paint.color = 0x99101B29.toInt()
        canvas.drawOval(x - h * .35f, y - h * .055f, x + h * .35f, y + h * .055f, paint)
        val sheet = porter
        if (sheet == null) {
            StreetZombieArt.draw(canvas, context, x, y, h, walker.costume, animationAge + walker.id * 170L, alpha,
                bodyWidth, walker.stagger(animationTime))
        } else {
            val beat = ((animationAge / 170L + walker.id) % 4).toInt()
            val frame = if (beat == 3) 1 else beat
            val width = sheet.width / 3
            porterFrame.set(frame * width, 0, (frame + 1) * width, sheet.height)
            val half = h * width / sheet.height * .5f * bodyWidth
            bounds.set(x - half, y - h, x + half, y)
            paint.color = Color.WHITE
            paint.alpha = alpha
            canvas.drawBitmap(sheet, porterFrame, bounds, paint)
        }
    }
    private fun drawSupply(canvas: Canvas) {
        val side = street.supplySide ?: return
        if (!street.supplyBreak) return
        val x = StreetAim.CENTER + side * 470f
        paint.color = 0xCC153B32.toInt()
        canvas.drawRoundRect(x - 92f, 827f, x + 92f, 944f, 15f, 15f, paint)
        paint.color = mint
        canvas.drawRect(x - 92f, 848f, x + 92f, 854f, paint)
        ArcadeArt.drawOutlinedText(canvas, "AMMO +%d".format(crateShells), x, 910f, 30f, mint)
        ArcadeArt.drawOutlinedText(canvas, if (side < 0) "STEP LEFT" else "STEP RIGHT", x, 811f, 29f, Color.WHITE)
    }

    private fun drawCombatHud(canvas: Canvas) {
        ArcadeArt.drawGlassPill(canvas, 55f, 912f, 390f, 1044f, 21f, 0xE31C2731.toInt(), mint, 3f)
        val fill = ammo.progress
        for (slot in 0..1) {
            val x = 89f + slot * 41f
            paint.color = if (slot < ammo.loaded || fill * 2 > slot) kind.secondaryColor else 0xFF4F606D.toInt()
            canvas.drawRoundRect(x, 940f, x + 27f, 1005f, 7f, 7f, paint)
        }
        val ammoLabel = if (ammo.reloading) "LOADING" else "%d / %d".format(ammo.loaded, ammo.spare)
        ArcadeArt.drawOutlinedText(canvas, ammoLabel, 258f, 981f, 39f, Color.WHITE)
        ArcadeArt.drawOutlinedText(canvas, "LOADED / SPARE", 258f, 1011f, 19f, mint)
        val danger = street.walkers.minByOrNull { it.arrives }
        if (danger != null && danger.arrives - street.now <= warningMs) {
            val x = StreetAim.CENTER + danger.side * 660f
            val warning = when (danger.side) {
                -1 -> "‹ ATTACK"
                1 -> "ATTACK ›"
                else -> "ATTACK AHEAD"
            }
            ArcadeArt.drawOutlinedText(canvas, warning,
                x, 275f, 48f, 0xFFFF9672.toInt())
        }
        if (street.holdout) ArcadeArt.drawOutlinedText(canvas, "EXIT HOLDOUT", 960f, 212f, 42f, kind.secondaryColor)
    }

    private companion object {
        /** Topple animation length, then how long the fallen body takes to fade away. */
        const val FALL_MS = 480L
        const val FALLEN_FADE_MS = 420L
    }
}

private val StreetEnemy.bodyWidth get() = when (this) {
    StreetEnemy.HEAVY -> 1.38f
    StreetEnemy.RUNNER -> .84f
    StreetEnemy.WALKER -> 1f
}
