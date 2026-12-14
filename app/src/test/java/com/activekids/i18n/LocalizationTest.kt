package com.activekids.i18n

import com.activekids.audio.VoiceCue
import com.activekids.game.GameKind
import com.activekids.game.RoundResult
import com.activekids.game.motion.CoasterAction
import com.activekids.game.motion.FruitKind
import com.activekids.game.motion.HorseJumpCourse
import com.activekids.game.motion.HorseJumpGrade
import com.activekids.game.motion.LavaGemTier
import com.activekids.game.motion.MorningExercise
import com.activekids.game.motion.PianoHitGrade
import com.activekids.game.motion.SafariAnimal
import com.activekids.game.motion.TaekwondoMove
import com.activekids.game.motion.TrailCharacter
import com.activekids.game.motion.TrailLane
import com.activekids.game.motion.TrailObstacleKind
import com.activekids.game.motion.TrailPowerUp
import com.activekids.game.motion.TrailZone
import com.activekids.game.motion.YogaPose
import com.activekids.settings.AnalysisResolution
import com.activekids.settings.AppSettings
import com.activekids.settings.CameraChoice
import com.activekids.settings.GameDifficulty
import com.activekids.settings.GoalSetting
import com.activekids.settings.LimbInputMode
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.PlayStatsRepository
import com.activekids.settings.PoseModel
import com.activekids.settings.Processor
import com.activekids.settings.SettingSpecs
import com.activekids.settings.StatsPeriod
import com.activekids.settings.TaekwondoBelt
import com.activekids.settings.WorkoutDuration
import com.activekids.settings.YogaDuration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalizationTest {

    @After
    fun restoreEnglish() {
        AppLocale.set(AppLanguage.ENGLISH)
    }

    private fun hasPersianScript(text: String): Boolean =
        text.any { it in '\u0600'..'\u06FF' || it in '\uFB50'..'\uFDFF' || it in '\uFE70'..'\uFEFF' }

    @Test
    fun localeHelpersAndDigitsSwitchBetweenEnglishAndPersian() {
        AppLocale.set(AppLanguage.ENGLISH)
        assertFalse(AppLocale.isPersian)
        assertFalse(AppLocale.isRtl)
        assertEquals("Hello", tr("Hello", "سلام"))
        assertEquals("123", AppLocale.digits("123"))
        assertEquals("P1", AppLocale.playerTag(0))
        assertEquals("Player 2", AppLocale.playerLabel(1))
        assertEquals("Playing", AppLocale.phaseLabel("Playing"))

        AppLocale.set(AppLanguage.PERSIAN)
        assertTrue(AppLocale.isPersian)
        assertTrue(AppLocale.isRtl)
        assertEquals("سلام", tr("Hello", "سلام"))
        assertEquals("۰۱۲۳۴۵۶۷۸۹", AppLocale.digits("0123456789"))
        assertEquals("ب۱", AppLocale.playerTag(0))
        assertEquals("بازیکن ۲", AppLocale.playerLabel(1))
        assertEquals("در حال بازی", AppLocale.phaseLabel("Playing"))
        assertEquals("۱:۱۵", AppLocale.timerText(75))
    }

    @Test
    fun allGamesHaveCompletePersianMetadata() {
        AppLocale.set(AppLanguage.PERSIAN)
        for (kind in GameKind.entries) {
            assertTrue("Missing Persian title for $kind", hasPersianScript(kind.title))
            assertTrue("Missing Persian description for $kind", hasPersianScript(kind.description))
            assertTrue("Missing Persian category for $kind", hasPersianScript(kind.category))
            assertTrue("Missing Persian playersLabel for $kind", hasPersianScript(kind.playersLabel(4)))
        }
    }

    @Test
    fun allSettingsSpecsAndEnumsLocalizeToPersian() {
        AppLocale.set(AppLanguage.PERSIAN)
        for (spec in SettingSpecs.all) {
            assertTrue("Missing Persian label for ${spec.key}: ${spec.label}", hasPersianScript(spec.label))
            assertTrue("Missing Persian help for ${spec.key}: ${spec.help}", hasPersianScript(spec.help))
        }
        assertEquals("خاموش", SettingSpecs.closestDepthPercent.display(0f))
        assertEquals("خاموش", SettingSpecs.idleAutoCloseMinutes.display(0f))
        assertEquals("۶۵ ٪", SettingSpecs.detectionDepthPercent.display(65f))
        assertEquals("۱۲۰ ثانیه", SettingSpecs.roundSeconds.display(120f))

        CameraChoice.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        AnalysisResolution.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        PoseModel.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        Processor.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        YogaDuration.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        WorkoutDuration.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        TaekwondoBelt.entries.forEach {
            assertTrue(hasPersianScript(it.label))
            assertTrue(hasPersianScript(it.shortLabel))
        }
        GameDifficulty.entries.forEach {
            assertTrue(hasPersianScript(it.label))
            assertTrue(hasPersianScript(it.shortLabel))
        }
        LimbInputMode.entries.forEach {
            assertTrue(hasPersianScript(it.label))
            assertTrue(hasPersianScript(it.shortLabel))
        }
        StatsPeriod.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        PianoSpeedLevel.entries.forEach {
            assertTrue(hasPersianScript(it.label))
            assertTrue(hasPersianScript(it.shortLabel))
        }
        GoalSetting.entries.forEach { assertTrue(hasPersianScript(it.title)) }
        assertEquals(AppLanguage.ENGLISH, AppSettings().language)
    }

    @Test
    fun allGameLibrariesAndStatsFormatCleanlyInPersian() {
        AppLocale.set(AppLanguage.PERSIAN)

        RoundResult.entries.forEach {
            assertTrue(hasPersianScript(it.title))
            assertTrue(hasPersianScript(it.reason))
        }
        SafariAnimal.entries.forEach {
            assertTrue("Safari animal title: $it", hasPersianScript(it.title))
            assertTrue("Safari animal cue: $it", hasPersianScript(it.cue))
        }
        TrailZone.entries.forEach {
            assertTrue(hasPersianScript(it.title))
            assertTrue(hasPersianScript(it.subtitle))
        }
        TrailLane.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        TrailObstacleKind.entries.forEach { assertTrue(hasPersianScript(it.cue)) }
        TrailPowerUp.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        TrailCharacter.entries.forEach { assertTrue(hasPersianScript(it.title)) }
        HorseJumpGrade.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        HorseJumpCourse.FENCES.forEach { assertTrue("Fence ${it.number}", hasPersianScript(it.label)) }
        CoasterAction.entries.forEach {
            assertTrue(hasPersianScript(it.headline))
            assertTrue(hasPersianScript(it.prompt))
            assertTrue(hasPersianScript(it.shortLabel))
        }
        FruitKind.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        LavaGemTier.entries.forEach { assertTrue(hasPersianScript(it.label)) }
        PianoHitGrade.entries.forEach { assertTrue(hasPersianScript(it.label)) }

        YogaPose.entries.forEach {
            assertTrue("Yoga title: ${it.name}", hasPersianScript(it.title))
            assertTrue("Yoga cue: ${it.name}", hasPersianScript(it.cue))
        }
        MorningExercise.entries.forEach {
            assertTrue("Workout title: ${it.name}", hasPersianScript(it.title))
            assertTrue("Workout cue: ${it.name}", hasPersianScript(it.cue))
        }
        TaekwondoMove.entries.forEach {
            assertTrue("TKD title: ${it.name}", hasPersianScript(it.title))
            assertTrue("TKD step1: ${it.name}", hasPersianScript(it.step1))
            assertTrue("TKD cue: ${it.name}", hasPersianScript(it.cue))
        }

        val durFa = PlayStatsRepository.formatDuration(195_000L)
        val avgFa = PlayStatsRepository.formatAverage(180_000L)
        assertTrue("Expected Persian duration: $durFa", hasPersianScript(durFa))
        assertTrue("Expected Persian average: $avgFa", hasPersianScript(avgFa))

        AppLocale.set(AppLanguage.ENGLISH)
        assertNotEquals(durFa, PlayStatsRepository.formatDuration(195_000L))
        assertEquals("3m 15s", PlayStatsRepository.formatDuration(195_000L))
    }

    @Test
    fun allVoiceCuesExistInBothEnglishAndPersianAssetsAndCoverEveryYogaPose() {
        val assetsRoot = java.io.File("src/main/assets")
        assertTrue("Assets root missing: ${assetsRoot.absolutePath}", assetsRoot.isDirectory)
        for (cue in VoiceCue.entries) {
            for (lang in AppLanguage.entries) {
                val clip = java.io.File(assetsRoot, cue.assetPath(lang))
                assertTrue("Missing voice asset: ${clip.path}", clip.isFile && clip.length() > 500L)
            }
        }
        for (pose in YogaPose.entries) {
            val cue = VoiceCue.forYogaPoseName(pose.name)
            assertTrue("Missing VoiceCue for YogaPose.${pose.name}", cue != null)
        }
        assertEquals(VoiceCue.COUNT_3, VoiceCue.forCountdown(3))
        assertEquals(VoiceCue.COUNT_2, VoiceCue.forCountdown(2))
        assertEquals(VoiceCue.COUNT_1, VoiceCue.forCountdown(1))
        assertTrue(AppSettings().voiceCoachOn)
    }
}
