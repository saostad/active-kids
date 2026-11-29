package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.withTranslation
import com.activekids.game.Palette

/** The practice screen keeps the pose, instruction and time visible from across the room. */
internal class YogaFlowStudio(private val minutes: Int, private val flow: YogaFlowLogic) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        color = INK
        textSize = 37f
    }
    private val sans = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val serif = Typeface.create("serif", Typeface.NORMAL)
    private val shapes = PartyCanvas()
    private val instructions = YogaPose.entries.associateWith {
        StaticLayout.Builder.obtain(it.cue, 0, it.cue.length, body, 780)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .build()
    }
    private val phases = YogaPhase.entries.associateWith {
        when (it) {
            YogaPhase.WARM_UP -> "Warm up"
            YogaPhase.STRENGTH -> "Strength"
            YogaPhase.BALANCE -> "Balance"
            YogaPhase.COOLDOWN -> "Cool down"
        }
    }

    fun drawPractice(canvas: Canvas, guide: PoseGuide) {
        background(canvas)
        val step = flow.currentStep
        val holding = flow.stage == YogaFlowStage.HOLD
        label(canvas, "Yoga Flow", 82f, 113f, 58f, face = serif)
        label(canvas, "${time(flow.remainingSessionSeconds)} remaining", 1838f, 111f, 34f, MUTED, Paint.Align.RIGHT)
        bar(canvas, 82f, 148f, 1838f, flow.sessionProgress, SAGE)
        phases.entries.forEachIndexed { index, (phase, name) ->
            val x = 82f + index * 442f
            val active = step.phase == phase
            label(canvas, name, x, 204f, 28f, if (active) SAGE else MUTED)
            if (active) fill(canvas, x, 217f, x + 64f, 221f, 2f, SAGE)
        }

        fill(canvas, 82f, 254f, 874f, 925f, 42f, STAGE)
        label(canvas, "Follow the guide", 125f, 325f, 30f, MUTED)
        paint.color = HALO
        canvas.drawCircle(478f, 566f, 223f, paint)
        fill(canvas, 275f, 817f, 681f, 840f, 11f, MAT)
        // Keep the guide itself steady and neutral. Personal feedback is shown below the stage.
        guide.draw(canvas, shapes, 478f, 575f, 135f, INK)
        label(canvas, "Pose ${flow.stepIndex + 1} of ${flow.totalSteps}", 478f, 892f, 26f, MUTED, Paint.Align.CENTER)

        label(canvas, if (holding) "Hold gently" else "Move into position", 946f, 318f, 35f, SAGE)
        label(canvas, "${flow.stageSecondsLeft}s", 1838f, 318f, 46f, INK, Paint.Align.RIGHT)
        bar(canvas, 946f, 340f, 1838f, 1f - flow.stageProgress, SAGE)
        label(canvas, step.pose.title, 946f, 443f, 66f, face = serif)
        label(canvas, step.pose.sanskrit, 949f, 492f, 28f, MUTED)
        canvas.withTranslation(949f, 537f) { instructions.getValue(step.pose).draw(this) }
        label(canvas, step.pose.breatheCue, 949f, 667f, 31f, SAGE)
        val easierOption = when (step.pose) {
            YogaPose.TREE_LEFT, YogaPose.TREE_RIGHT, YogaPose.STORK_LEFT, YogaPose.STORK_RIGHT ->
                "For balance, keep the toes of your lifted foot down."
            else -> "A smaller movement is fine."
        }
        label(canvas, easierOption, 949f, 718f, 28f, MUTED)

        fill(canvas, 946f, 766f, 1838f, 925f, 28f, STAGE)
        val next = flow.nextStep
        label(canvas, if (next == null) "Finish" else "Up next", 980f, 819f, 25f, MUTED)
        label(canvas, next?.pose?.title ?: "Take a moment to rest", 980f, 876f, 40f, face = serif)
        next?.pose?.guide?.draw(canvas, shapes, 1735f, 848f, 33f, SAGE)
        drawTracking(canvas, holding)
    }

    private fun drawTracking(canvas: Canvas, holding: Boolean) {
        val slots = flow.visibleSlots.sorted()
        if (slots.isEmpty()) {
            label(canvas, "Step back into view for form feedback", 82f, 1004f, 30f, MUTED)
        } else if (slots.size == 1 && holding) {
            val feedback = flow.lastFeedback[slots.single()]
            val cue = when {
                feedback == null -> "Take your time settling into the pose"
                feedback.aligned -> "Pose matched · Keep breathing comfortably"
                else -> feedback.coachingCue
            }
            label(canvas, cue, 82f, 1004f, 30f, SAGE)
        } else if (slots.size > 1) {
            slots.forEachIndexed { index, slot ->
                val x = 82f + index * 442f
                val matched = holding && flow.lastFeedback[slot]?.aligned == true
                fill(canvas, x, 982f, x + 16f, 998f, 8f, Palette.player(slot))
                label(canvas, "P${slot + 1} · ${if (matched) "Pose matched" else "In view"}", x + 30f, 1004f, 28f)
            }
        }
    }

    fun drawArrival(canvas: Canvas, countdown: Int?) {
        background(canvas)
        fill(canvas, 297f, 184f, 1623f, 899f, 44f, STAGE)
        label(canvas, "$minutes-minute practice", 960f, 295f, 30f, SAGE, Paint.Align.CENTER)
        label(canvas, "Yoga Flow", 960f, 403f, 92f, INK, Paint.Align.CENTER, serif)
        flow.currentStep.pose.guide.draw(canvas, shapes, 960f, 601f, 66f, INK)
        label(canvas, countdown?.let { "Beginning in $it" } ?: "Step into view to begin",
            960f, 786f, 40f, INK, Paint.Align.CENTER)
        label(canvas, "Leave room to stretch and keep hands and feet in view.",
            960f, 841f, 29f, MUTED, Paint.Align.CENTER)
    }

    fun drawCompletion(canvas: Canvas) {
        // Fit between the two game cards and above the menu controls.
        background(canvas)
        fill(canvas, 368f, 44f, 1552f, 772f, 40f, STAGE)
        label(canvas, "Yoga Flow", 960f, 152f, 32f, SAGE, Paint.Align.CENTER)
        label(canvas, "Practice complete", 960f, 289f, 82f, INK, Paint.Align.CENTER, serif)
        label(canvas, "$minutes minutes · ${flow.totalSteps} pose steps", 960f, 375f, 37f, MUTED, Paint.Align.CENTER)
        label(canvas, "Take a moment to rest.", 960f, 471f, 42f, INK, Paint.Align.CENTER, serif)
        val players = flow.participants.sorted()
        players.forEachIndexed { index, slot ->
            val x = 960f + (index - players.lastIndex / 2f) * 245f
            label(canvas, "Player ${slot + 1}", x, 605f, 27f, Palette.player(slot), Paint.Align.CENTER)
            label(canvas, "${flow.alignedSeconds[slot]}s matched", x, 650f, 29f, INK, Paint.Align.CENTER)
        }
    }

    private fun background(canvas: Canvas) {
        // A translucent scrim keeps the optional camera and body overlays subtle during the class.
        canvas.drawColor(0xEC111F1A.toInt())
    }

    private fun bar(canvas: Canvas, left: Float, top: Float, right: Float, progress: Float, color: Int) {
        fill(canvas, left, top, right, top + 7f, 4f, MAT)
        if (progress > 0f) fill(canvas, left, top, left + (right - left) * progress, top + 7f, 4f, color)
    }

    private fun fill(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        paint.color = color
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint)
    }

    private fun label(
        canvas: Canvas, text: String, x: Float, baseline: Float, size: Float,
        color: Int = INK, align: Paint.Align = Paint.Align.LEFT, face: Typeface = sans,
    ) {
        paint.typeface = face
        paint.textSize = size
        paint.textAlign = align
        paint.color = color
        canvas.drawText(text, x, baseline, paint)
    }

    private fun time(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

    private companion object {
        const val INK = 0xFFF8F4E9.toInt()
        const val MUTED = 0xFFC9D7CD.toInt()
        const val SAGE = 0xFFBEE8BB.toInt()
        const val STAGE = 0xFF223931.toInt()
        const val HALO = 0xFF2D493D.toInt()
        const val MAT = 0xFF456858.toInt()
    }
}
