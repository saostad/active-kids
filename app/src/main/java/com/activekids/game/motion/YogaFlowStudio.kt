package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.withTranslation
import com.activekids.game.DisplayFont
import com.activekids.game.Palette
import com.activekids.i18n.AppLanguage
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr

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
    private var instructionsLang: AppLanguage? = null
    private var instructionsCache: Map<YogaPose, StaticLayout> = emptyMap()

    private fun instructionLayout(pose: YogaPose): StaticLayout {
        if (instructionsLang != AppLocale.current || instructionsCache.isEmpty()) {
            instructionsLang = AppLocale.current
            body.typeface = if (AppLocale.isPersian) {
                DisplayFont.uiRegular
            } else {
                Typeface.create("sans-serif", Typeface.NORMAL)
            }
            instructionsCache = YogaPose.entries.associateWith {
                val cueText = AppLocale.digits(it.cue)
                StaticLayout.Builder.obtain(cueText, 0, cueText.length, body, 780)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(false)
                    .build()
            }
        }
        return instructionsCache.getValue(pose)
    }

    private fun phaseLabel(phase: YogaPhase): String = when (phase) {
        YogaPhase.WARM_UP -> tr("Warm up", "گرم‌کردن")
        YogaPhase.STRENGTH -> tr("Strength", "قدرت")
        YogaPhase.BALANCE -> tr("Balance", "تعادل")
        YogaPhase.COOLDOWN -> tr("Cool down", "سرد کردن")
    }

    fun drawPractice(canvas: Canvas, guide: PoseGuide) {
        background(canvas)
        val step = flow.currentStep
        val holding = flow.stage == YogaFlowStage.HOLD
        val rtl = AppLocale.isPersian
        if (rtl) {
            label(canvas, tr("Yoga Flow", "یوگا فلو"), 1838f, 113f, 58f, align = Paint.Align.RIGHT, face = serif)
            label(canvas, tr("${time(flow.remainingSessionSeconds)} remaining", "${time(flow.remainingSessionSeconds)} باقیمانده"), 82f, 111f, 34f, MUTED, Paint.Align.LEFT)
        } else {
            label(canvas, tr("Yoga Flow", "یوگا فلو"), 82f, 113f, 58f, face = serif)
            label(canvas, tr("${time(flow.remainingSessionSeconds)} remaining", "${time(flow.remainingSessionSeconds)} باقیمانده"), 1838f, 111f, 34f, MUTED, Paint.Align.RIGHT)
        }
        bar(canvas, 82f, 148f, 1838f, flow.sessionProgress, SAGE)
        YogaPhase.entries.forEachIndexed { index, phase ->
            val x = 82f + index * 442f
            val active = step.phase == phase
            label(canvas, phaseLabel(phase), x, 204f, 28f, if (active) SAGE else MUTED)
            if (active) fill(canvas, x, 217f, x + 64f, 221f, 2f, SAGE)
        }

        fill(canvas, 82f, 254f, 874f, 925f, 42f, STAGE)
        label(
            canvas,
            tr("Follow the guide", "همراه راهنما انجام بده"),
            if (rtl) 831f else 125f,
            325f,
            30f,
            MUTED,
            if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT,
        )
        paint.color = HALO
        canvas.drawCircle(478f, 566f, 223f, paint)
        fill(canvas, 275f, 817f, 681f, 840f, 11f, MAT)
        // Keep the guide itself steady and neutral. Personal feedback is shown below the stage.
        guide.draw(canvas, shapes, 478f, 575f, 135f, INK)
        label(
            canvas,
            tr("Pose ${flow.stepIndex + 1} of ${flow.totalSteps}", "حرکت ${flow.stepIndex + 1} از ${flow.totalSteps}"),
            478f, 892f, 26f, MUTED, Paint.Align.CENTER,
        )

        val stagePrompt = if (holding) tr("Hold gently", "به‌آرامی نگه دار") else tr("Move into position", "به حالت حرکت برو")
        val stageTime = tr("${flow.stageSecondsLeft}s", "${flow.stageSecondsLeft} ث")
        if (rtl) {
            label(canvas, stagePrompt, 1838f, 318f, 35f, SAGE, Paint.Align.RIGHT)
            label(canvas, stageTime, 946f, 318f, 46f, INK, Paint.Align.LEFT)
        } else {
            label(canvas, stagePrompt, 946f, 318f, 35f, SAGE)
            label(canvas, stageTime, 1838f, 318f, 46f, INK, Paint.Align.RIGHT)
        }
        bar(canvas, 946f, 340f, 1838f, 1f - flow.stageProgress, SAGE)

        val colX = if (rtl) 1838f else 949f
        val colAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        label(canvas, step.pose.title, if (rtl) 1838f else 946f, 443f, 66f, align = colAlign, face = serif)
        label(canvas, step.pose.sanskrit, colX, 492f, 28f, MUTED, colAlign)
        canvas.withTranslation(if (rtl) 1838f - 780f else 949f, 537f) { instructionLayout(step.pose).draw(this) }
        label(canvas, step.pose.breatheCue, colX, 667f, 31f, SAGE, colAlign)
        val easierOption = when (step.pose) {
            YogaPose.TREE_LEFT, YogaPose.TREE_RIGHT, YogaPose.STORK_LEFT, YogaPose.STORK_RIGHT ->
                tr("For balance, keep the toes of your lifted foot down.", "برای تعادل بهتر، نوک انگشتان پای بالا را روی زمین نگه دار.")
            else -> tr("A smaller movement is fine.", "انجام حرکت با دامنه کمتر هم کاملاً عالی است.")
        }
        label(canvas, easierOption, colX, 718f, 28f, MUTED, colAlign)

        fill(canvas, 946f, 766f, 1838f, 925f, 28f, STAGE)
        val next = flow.nextStep
        val nextX = if (rtl) 1804f else 980f
        label(canvas, if (next == null) tr("Finish", "پایان") else tr("Up next", "حرکت بعدی"), nextX, 819f, 25f, MUTED, colAlign)
        label(canvas, next?.pose?.title ?: tr("Take a moment to rest", "لحظه‌ای استراحت کن"), nextX, 876f, 40f, align = colAlign, face = serif)
        next?.pose?.guide?.draw(canvas, shapes, if (rtl) 1049f else 1735f, 848f, 33f, SAGE)
        drawTracking(canvas, holding)
    }

    private fun drawTracking(canvas: Canvas, holding: Boolean) {
        val slots = flow.visibleSlots.sorted()
        val rtl = AppLocale.isPersian
        val singleX = if (rtl) 1838f else 82f
        val singleAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        if (slots.isEmpty()) {
            label(canvas, tr("Step back into view for form feedback", "برای دریافت راهنمای فرم دوباره وارد کادر شو"), singleX, 1004f, 30f, MUTED, singleAlign)
        } else if (slots.size == 1 && holding) {
            val feedback = flow.lastFeedback[slots.single()]
            val cue = when {
                feedback == null -> tr("Take your time settling into the pose", "با آرامش در حالت حرکت قرار بگیر")
                feedback.aligned -> tr("Pose matched · Keep breathing comfortably", "حرکت دقیق است · آرام و راحت نفس بکش")
                else -> feedback.coachingCue
            }
            label(canvas, cue, singleX, 1004f, 30f, SAGE, singleAlign)
        } else if (slots.size > 1) {
            slots.forEachIndexed { index, slot ->
                val x = 82f + index * 442f
                val matched = holding && flow.lastFeedback[slot]?.aligned == true
                fill(canvas, x, 982f, x + 16f, 998f, 8f, Palette.player(slot))
                val stateLabel = if (matched) tr("Pose matched", "حرکت دقیق") else tr("In view", "در کادر")
                label(canvas, "${AppLocale.playerTag(slot)} · $stateLabel", x + 30f, 1004f, 28f)
            }
        }
    }

    fun drawArrival(canvas: Canvas, countdown: Int?) {
        background(canvas)
        fill(canvas, 297f, 184f, 1623f, 899f, 44f, STAGE)
        label(canvas, tr("$minutes-minute practice", "تمرین $minutes دقیقه‌ای"), 960f, 295f, 30f, SAGE, Paint.Align.CENTER)
        label(canvas, tr("Yoga Flow", "یوگا فلو"), 960f, 403f, 92f, INK, Paint.Align.CENTER, serif)
        flow.currentStep.pose.guide.draw(canvas, shapes, 960f, 601f, 66f, INK)
        val prompt = countdown?.let { tr("Beginning in $it", "شروع تا $it ثانیه دیگر") }
            ?: tr("Step into view to begin", "برای شروع وارد کادر شو")
        label(canvas, prompt, 960f, 786f, 40f, INK, Paint.Align.CENTER)
        label(
            canvas,
            tr("Leave room to stretch and keep hands and feet in view.", "فضای کافی برای کشش داشته باش و دست‌ها و پاها را داخل کادر نگه دار."),
            960f, 841f, 29f, MUTED, Paint.Align.CENTER,
        )
    }

    fun drawCompletion(canvas: Canvas) {
        // Fit between the two game cards and above the menu controls.
        background(canvas)
        fill(canvas, 368f, 44f, 1552f, 772f, 40f, STAGE)
        label(canvas, tr("Yoga Flow", "یوگا فلو"), 960f, 152f, 32f, SAGE, Paint.Align.CENTER)
        label(canvas, tr("Practice complete", "تمرین کامل شد"), 960f, 289f, 82f, INK, Paint.Align.CENTER, serif)
        label(canvas, tr("$minutes minutes · ${flow.totalSteps} pose steps", "$minutes دقیقه · ${flow.totalSteps} حرکت"), 960f, 375f, 37f, MUTED, Paint.Align.CENTER)
        label(canvas, tr("Take a moment to rest.", "لحظه‌ای استراحت کن و نفس بکش."), 960f, 471f, 42f, INK, Paint.Align.CENTER, serif)
        val players = flow.participants.sorted()
        players.forEachIndexed { index, slot ->
            val x = 960f + (index - players.lastIndex / 2f) * 245f
            label(canvas, AppLocale.playerLabel(slot), x, 605f, 27f, Palette.player(slot), Paint.Align.CENTER)
            label(canvas, tr("${flow.alignedSeconds[slot]}s matched", "${flow.alignedSeconds[slot]} ثانیه هماهنگ"), x, 650f, 29f, INK, Paint.Align.CENTER)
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

    private fun resolvedFace(face: Typeface): Typeface {
        if (!AppLocale.isPersian) return face
        return when (face) {
            serif -> DisplayFont.uiBold
            sans -> DisplayFont.uiBold
            else -> DisplayFont.uiRegular
        }
    }

    private fun label(
        canvas: Canvas, text: String, x: Float, baseline: Float, size: Float,
        color: Int = INK, align: Paint.Align = Paint.Align.LEFT, face: Typeface = sans,
    ) {
        paint.typeface = resolvedFace(face)
        paint.textSize = size
        paint.textAlign = align
        paint.color = color
        canvas.drawText(AppLocale.digits(text), x, baseline, paint)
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
