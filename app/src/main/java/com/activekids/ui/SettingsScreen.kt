package com.activekids.ui

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.activekids.game.GameKind
import com.activekids.game.difficultyFor
import com.activekids.game.withDifficulty
import com.activekids.i18n.AppLanguage
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AnalysisResolution
import com.activekids.settings.AppSettings
import com.activekids.settings.CameraChoice
import com.activekids.settings.GameDifficulty
import com.activekids.settings.GamePlaySummary
import com.activekids.settings.LimbInputMode
import com.activekids.settings.NumberSpec
import com.activekids.settings.PlayStatsRepository
import com.activekids.settings.PoseBackend
import com.activekids.settings.PoseModel
import com.activekids.settings.Processor
import com.activekids.settings.SettingSectionSpec
import com.activekids.settings.Soundtrack
import com.activekids.settings.RacerLanguage
import com.activekids.settings.SettingSpecs
import com.activekids.settings.SettingsRepository
import com.activekids.settings.StatsPeriod
import com.activekids.settings.TaekwondoBelt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SettingsBackground = Color(0xFF0D182A)
private val SettingsCard = Color(0xFF20324D)
private val SettingsText = Color(0xFFF7FAFF)
private val SettingsHelp = Color(0xFFDAE6F8)
private val SettingsAccent = Color(0xFF9ED4FF)
private val SettingsControl = Color(0xFF405A7E)

private enum class SettingsCategory(
    private val enTitle: String,
    private val faTitle: String,
    private val enDescription: String,
    private val faDescription: String,
) {
    STATISTICS(
        "Play statistics",
        "آمار بازی‌ها",
        "Plays, total time, and average duration for all games by date range",
        "تعداد بازی، زمان کل و میانگین مدت بازی برای همه بازی‌ها در بازه دلخواه",
    ),
    GESTURES(
        "Hands-free game menu",
        "منوی حرکتی بدون لمس",
        "Arm reach, gesture hold time, and how to exit",
        "گستره حرکت دست، زمان نگه داشتن ژست‌ها و روش خروج از بازی",
    ),
    GAMES(
        "Game rules",
        "قوانین بازی‌ها",
        "Difficulty, round length, goals, and individual games",
        "درجه سختی، مدت هر دور، اهداف و تنظیمات هر بازی",
    ),
    CAMERA(
        "Camera & tracking",
        "دوربین و ردیابی بدن",
        "Play zone, camera, and body detection",
        "ناحیه بازی، انتخاب دوربین و تشخیص بدن بازیکنان",
    ),
    DISPLAY(
        "Display, sound & language",
        "نمایش، صدا و زبان",
        "Language, camera picture, skeletons, music, and effects",
        "زبان برنامه، تصویر دوربین، اسکلت بازیکنان، موسیقی و افکت‌های صوتی",
    );

    val title: String get() = tr(enTitle, faTitle)
    val description: String get() = tr(enDescription, faDescription)
}

@Composable
fun SettingsScreen(repo: SettingsRepository, playStats: PlayStatsRepository, floorLineNow: () -> Float?, onBack: () -> Unit) {
    val s by repo.settings.collectAsStateWithLifecycle()
    val sessions by playStats.sessions.collectAsStateWithLifecycle()
    var category by rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    var statsPeriod by rememberSaveable { mutableStateOf(StatsPeriod.ONE_WEEK) }
    var customStartDay by rememberSaveable { mutableStateOf(LocalDate.now().minusDays(6).toEpochDay()) }
    var customEndDay by rememberSaveable { mutableStateOf(LocalDate.now().toEpochDay()) }
    var confirmClearStats by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val update: ((AppSettings) -> AppSettings) -> Unit = { error = repo.update(it) }
    val back = {
        confirmClearStats = false
        if (category == null) onBack() else category = null
    }
    BackHandler(onBack = back)

    Column(Modifier.fillMaxSize().background(SettingsBackground).padding(horizontal = 24.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = back) { Text(tr("← Back", "→ بازگشت")) }
            Spacer(Modifier.width(16.dp))
            Text(
                category?.title ?: tr("Settings", "تنظیمات"),
                color = SettingsText,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        key(category, s.language) {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (category == null) {
                    item("language_quick_picker") {
                        ChoiceRow(
                            label = tr("Language / زبان", "زبان / Language"),
                            options = AppLanguage.entries,
                            selected = s.language,
                            name = { it.nativeName },
                        ) { lang -> update { it.copy(language = lang) } }
                    }
                    SettingsCategory.entries.forEach { choice ->
                        item(choice.name) {
                            Surface(
                                onClick = { category = choice },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = SettingsCard,
                                contentColor = SettingsText,
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(choice.title, style = MaterialTheme.typography.titleMedium)
                                        Text(choice.description, color = SettingsText.copy(alpha = 0.78f))
                                    }
                                    Text(tr("›", "‹"), color = SettingsAccent, style = MaterialTheme.typography.headlineSmall)
                                }
                            }
                        }
                    }
                    item {
                        OutlinedButton(onClick = { error = repo.resetToDefaults() }) {
                            Text(tr("Reset to defaults", "بازگردانی به پیش‌فرض"))
                        }
                    }
                }
                if (category == SettingsCategory.STATISTICS) {
                    val zone = ZoneId.systemDefault()
                    val customStart = LocalDate.ofEpochDay(customStartDay)
                    val customEnd = LocalDate.ofEpochDay(customEndDay)
                    val (rangeStartMs, rangeEndMs) = PlayStatsRepository.dateRangeMs(
                        period = statsPeriod,
                        customStart = customStart,
                        customEnd = customEnd,
                        zone = zone,
                    )
                    val summaries = PlayStatsRepository.summarize(sessions, rangeStartMs, rangeEndMs)
                    val totalPlays = summaries.sumOf { it.playCount }
                    val totalMs = summaries.sumOf { it.totalDurationMs }
                    val playedGamesCount = summaries.count { it.playCount > 0 }
                    val maxDurationMs = summaries.maxOfOrNull { it.totalDurationMs }?.coerceAtLeast(1L) ?: 1L

                    item("stats_period") {
                        StatsPeriodSelector(
                            selected = statsPeriod,
                            customStart = customStart,
                            customEnd = customEnd,
                            onPeriodChange = { statsPeriod = it },
                            onCustomStartChange = { picked ->
                                customStartDay = picked.toEpochDay()
                                if (picked.isAfter(customEnd)) customEndDay = picked.toEpochDay()
                            },
                            onCustomEndChange = { picked ->
                                customEndDay = picked.toEpochDay()
                                if (picked.isBefore(customStart)) customStartDay = picked.toEpochDay()
                            },
                        )
                    }
                    item("stats_overview") {
                        StatsOverviewCard(
                            period = statsPeriod,
                            rangeStartMs = rangeStartMs,
                            rangeEndMs = rangeEndMs,
                            totalPlays = totalPlays,
                            totalDurationMs = totalMs,
                            playedGames = playedGamesCount,
                            totalGames = summaries.size,
                            zone = zone,
                        )
                    }
                    item("stats_games_header") {
                        Section(tr("All games (${summaries.size})", "همه بازی‌ها (${AppLocale.num(summaries.size)})"))
                    }
                    items(summaries, key = { "stat_${it.kind.name}" }) { row ->
                        GameStatRow(summary = row, maxDurationMs = maxDurationMs)
                    }
                    item("stats_clear") {
                        SettingCard {
                            if (!confirmClearStats) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        tr("Reset play history", "پاک کردن تاریخچه بازی‌ها"),
                                        modifier = Modifier.weight(1f),
                                        color = SettingsHelp,
                                    )
                                    OutlinedButton(
                                        onClick = { confirmClearStats = true },
                                        enabled = sessions.isNotEmpty(),
                                    ) { Text(tr("Clear statistics", "پاک کردن آمار")) }
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        tr("Delete all recorded play history for every game?", "همه سوابق ثبت‌شده برای تمام بازی‌ها حذف شود؟"),
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(onClick = {
                                            playStats.clearAll()
                                            confirmClearStats = false
                                        }) { Text(tr("Confirm clear", "تأیید و حذف")) }
                                        OutlinedButton(onClick = { confirmClearStats = false }) { Text(tr("Cancel", "انصراف")) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (category == SettingsCategory.CAMERA) {
                    item { Section(tr("Camera", "دوربین")) }
                    item(SettingSpecs.zoneSetback.key) { NumberRow(SettingSpecs.zoneSetback, s, update) }
                    item { ChoiceRow(tr("Camera", "دوربین"), CameraChoice.entries, s.camera, { it.label }) { v -> update { it.copy(camera = v) } } }
                    item { ChoiceRow(tr("Resolution", "وضوح تصویر"), AnalysisResolution.entries, s.resolution, { it.label }) { v -> update { it.copy(resolution = v) } } }
                    SettingSpecs.power.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                    item("phoneRestsOnTv") {
                        SwitchRow(
                            label = tr("Dark phone screen while on TV", "تاریک ماندن گوشی هنگام پخش روی تلویزیون"),
                            checked = s.phoneRestsOnTv,
                            help = tr(
                                "The phone doesn't draw the round a second time and its screen goes black. Keeps the phone cooler and the TV quicker.",
                                "گوشی بازی را یک بار دیگر برای خودش نمی‌کشد و صفحه‌اش سیاه می‌شود. گوشی خنک‌تر و تلویزیون سریع‌تر می‌ماند.",
                            ),
                        ) { v -> update { it.copy(phoneRestsOnTv = v) } }
                    }
                    (if (s.phoneRestsOnTv) SettingSpecs.phoneRestSeconds else SettingSpecs.tvPreviewFps).let { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                    item("fastDisplay") {
                        SwitchRow(
                            label = tr("Quick screen response", "پاسخ سریع صفحه"),
                            checked = s.fastDisplay,
                            help = tr(
                                "Leaves out a single picture whenever finished ones queue up in front of the screen, so movements show sooner.",
                                "هر وقت تصویرهای آماده پشت صفحه صف بکشند یکی را رد می‌کند تا حرکت‌ها زودتر دیده شوند.",
                            ),
                        ) { v -> update { it.copy(fastDisplay = v) } }
                    }

                    item { Section(tr("Play zone & eye safety", "ناحیه بازی و ایمنی چشم")) }
                    item("pauseWhenTooClose") {
                        SwitchRow(
                            label = tr("Eye-safety pause when too close", "توقف ایمنی چشم هنگام نزدیک شدن زیاد"),
                            checked = s.pauseWhenTooClose,
                            help = if (s.closestDepthPercent > 0) {
                                tr(
                                    "Play pauses if a player comes too close or the camera loses sight of their head or feet.",
                                    "اگر بازیکن خیلی نزدیک شود یا سر یا پاهایش از تصویر بیرون بروند، بازی متوقف می‌شود.",
                                )
                            } else {
                                tr(
                                    "Play pauses if a player comes too close or the camera loses sight of their head or feet. (Currently inactive while Closest distance limit is Off.)",
                                    "هرگاه کودک بیش از حد به تلویزیون یا دوربین نزدیک شود، بازی با هشدار عقب رفتن متوقف می‌شود. (تا زمانی که حداقل فاصله روی خاموش است، غیرفعال است.)",
                                )
                            },
                        ) { v -> update { it.copy(pauseWhenTooClose = v) } }
                    }
                    if (s.pauseWhenTooClose && s.closestDepthPercent > 0) item("floorLine") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr(
                                "Mark the closest play position on the floor. Have one player stand there with both feet visible, then set the line. Set it again if the phone moves.",
                                "مرز نزدیک بازی را روی زمین علامت بزنید. یک نفر با هر دو پا روی خط بایستد و تمام بدنش در تصویر باشد. با جابه‌جایی گوشی دوباره خط را ثبت کنید.",
                            ), color = SettingsText)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    val line = floorLineNow()
                                    if (line == null) {
                                        error = tr("Keep one player still with both feet in view, then try again.",
                                            "فقط یک نفر ثابت بایستد و هر دو پا دیده شوند. دوباره امتحان کنید.")
                                    } else update { it.copy(closestFeetPercent = line) }
                                }) { Text(if (s.closestFeetPercent == 0f) tr("Set floor line", "ثبت خط زمین")
                                    else tr("Recalibrate line", "ثبت دوبارهٔ خط")) }
                                if (s.closestFeetPercent > 0f) OutlinedButton(onClick = {
                                    update { it.copy(closestFeetPercent = 0f) }
                                }) { Text(tr("Clear line", "حذف خط")) }
                            }
                        }
                    }
                    item("pauseWhenPlayerLeaves") {
                        SwitchRow(
                            label = tr("Auto-pause when player leaves", "توقف خودکار با خروج بازیکن"),
                            checked = s.pauseWhenPlayerLeaves,
                            help = tr(
                                "Pauses the game instead of ending the round when all active players leave the camera view. Step back in and raise one hand to continue right where you left off.",
                                "وقتی همه بازیکنان از کادر دوربین خارج شوند، به‌جای پایان بازی آن را متوقف می‌کند. به کادر برگردید و یک دست را بالا ببرید تا ادامه دهید.",
                            ),
                        ) { v -> update { it.copy(pauseWhenPlayerLeaves = v) } }
                    }
                    item(SettingSpecs.playerLossTolerance.key) { NumberRow(SettingSpecs.playerLossTolerance, s, update) }
                    item("showPlayerDividerLines") {
                        SwitchRow(
                            label = tr("Show player divider lines", "نمایش خطوط جداکننده بازیکنان"),
                            checked = s.showPlayerDividerLines,
                            help = tr(
                                "Draws virtual separating lines between players in all games so each player knows their play area.",
                                "خطوط جداکننده مجازی بین بازیکنان در همه بازی‌ها رسم می‌کند تا هرکس محدوده خود را بداند.",
                            ),
                        ) { v -> update { it.copy(showPlayerDividerLines = v) } }
                    }
                    item("showDepthZoneGuides") {
                        SwitchRow(
                            label = tr("Show depth & play-zone lines", "نمایش خطوط عمق و ناحیه بازی"),
                            checked = s.showDepthZoneGuides,
                            help = tr(
                                "Draws the play-zone floor mat, far detection limit, closest-distance line, side edges, and live step-back alerts.",
                                "کفپوش ناحیه بازی، خط دورترین تشخیص، خط نزدیک‌ترین فاصله، لبه‌های کناری و هشدارهای زنده عقب رفتن را نمایش می‌دهد.",
                            ),
                        ) { v -> update { it.copy(showDepthZoneGuides = v) } }
                    }
                    (SettingSpecs.playZone - SettingSpecs.zoneSetback).forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section(tr("Body tracking", "ردیابی بدن")) }
                    item { ChoiceRow(tr("Tracking engine", "موتور ردیابی"), PoseBackend.entries, s.poseBackend, { it.label }) { v -> update { it.copy(poseBackend = v) } } }
                    if (s.poseBackend == PoseBackend.MEDIAPIPE) {
                        item { ChoiceRow(tr("Model", "مدل تشخیص"), PoseModel.entries, s.model, { it.label }) { v -> update { it.copy(model = v) } } }
                    }
                    item { ChoiceRow(tr("Run on", "اجرا روی"), Processor.entries, s.processor, { it.label }) { v -> update { it.copy(processor = v) } } }
                    SettingSpecs.tracking.forEach { spec ->
                        item(spec.key) { NumberRow(spec, s, update) }
                        if (spec.key == "maxPlayers") {
                            item("prioritizeSmallerBodies") {
                                SwitchRow(
                                    label = tr("Prioritize kids (smaller bodies)", "اولویت با کودکان (اندام کوچک‌تر)"),
                                    checked = s.prioritizeSmallerBodies,
                                    help = tr(
                                        "Prefer players in the center play zone, giving smaller bodies (kids) priority first.",
                                        "بازیکنان ناحیه مرکزی با اندام کوچک‌تر (کودکان) را در اولویت قرار می‌دهد.",
                                    ),
                                ) { v -> update { it.copy(prioritizeSmallerBodies = v) } }
                            }
                        }
                    }
                    item {
                        ChoiceRow(
                            tr("Play with (hands, feet & butt)", "بازی با (دست، پا و نشیمنگاه)"),
                            LimbInputMode.entries,
                            s.limbInputMode,
                            { it.label },
                        ) { v ->
                            update { it.copy(limbInputMode = v) }
                        }
                    }
                }
                if (category == SettingsCategory.GAMES) {
                    item { Section(tr("Game difficulty", "درجه سختی بازی‌ها")) }
                    item {
                        ChoiceRow(
                            tr("Set all games", "تنظیم برای همه بازی‌ها"),
                            GameDifficulty.entries,
                            null,
                            { it.label },
                        ) { v -> update { it.withAllDifficulties(v) } }
                    }
                    GameKind.entries.forEach { kind ->
                        item("diff_${kind.name}") {
                            ChoiceRow(kind.title, GameDifficulty.entries, s.difficultyFor(kind), { it.label }) { v ->
                                update { it.withDifficulty(kind, v) }
                            }
                        }
                    }
                }
                if (category == SettingsCategory.GESTURES || category == SettingsCategory.GAMES) {
                    val sections = if (category == SettingsCategory.GESTURES) {
                        listOf(SettingSectionSpec("gestureMenu", "Hands-free game menu", "منوی حرکتی بدون لمس", SettingSpecs.gestureMenu))
                    } else listOf(
                        SettingSectionSpec("allGames", "All games", "همه بازی‌ها", SettingSpecs.round),
                        SettingSectionSpec("goals", "Round goals", "اهداف هر دور", SettingSpecs.goals),
                        SettingSectionSpec("bubblePop", "Bubble Pop", "ترکاندن حباب", SettingSpecs.bubblePop),
                        SettingSectionSpec("trailDash", "Trail Dash", "مسیر دویدن", SettingSpecs.trailDash),
                    ) + SettingSpecs.partyGames
                    for (section in sections) {
                        if (category == SettingsCategory.GAMES) item { Section(section.title) }
                        if (section.id == "trailDash") {
                            item("runnerAutoSpring") {
                                SwitchRow(
                                    tr("Automatic spring jumps", "پرش خودکار روی فنر"),
                                    s.mechanics.runnerAutoSpring,
                                    tr("Turn off to require a jump as you reach the spring.",
                                        "اگر خاموش باشد، برای فعال کردن فنر باید خودت نزدیک آن بپری."),
                                ) { enabled ->
                                    update { it.copy(mechanics = it.mechanics.copy(runnerAutoSpring = enabled)) }
                                }
                            }
                        }
                        if (section.id == "Zombie Street") {
                            item("zombieTrackingTimeoutEnabled") {
                                SwitchRow(
                                    tr("End after tracking loss", "پایان پس از قطع ردیابی"),
                                    s.zombieTrackingTimeoutEnabled,
                                    tr(
                                        "When enabled, uses the Time to return setting. When off, the level stays paused.",
                                        "در صورت روشن بودن از «فرصت بازگشت بازیکن» استفاده می‌کند. در صورت خاموش بودن مرحله متوقف می‌ماند.",
                                    ),
                                ) { v ->
                                    update { it.copy(zombieTrackingTimeoutEnabled = v) }
                                }
                            }
                            item("zombieManualReload") {
                                SwitchRow(
                                    tr("Manual reload", "پر کردن دستی خشاب"),
                                    s.zombieManualReload,
                                    tr(
                                        "Hop to reload on any difficulty. When off, an empty gun reloads automatically.",
                                        "در هر درجه سختی با یک پرش کوچک خشاب پر کنید. در صورت خاموش بودن، سلاح خالی خودکار پر می‌شود.",
                                    ),
                                ) { v ->
                                    update { it.copy(zombieManualReload = v) }
                                }
                            }
                        }
                        section.specs.forEach { spec ->
                            if (spec.key == "exitHoldSeconds") {
                                item("exitGestureEnabled") {
                                    SwitchRow(
                                        tr("Cross arms (X) to exit game", "ضربدری کردن دست‌ها (X) برای خروج"),
                                        s.exitGestureEnabled,
                                    ) { v ->
                                        update { it.copy(exitGestureEnabled = v) }
                                    }
                                }
                            }
                            if (spec.key == "minimumWinSeconds") {
                                item("playFullRound") {
                                    SwitchRow(
                                        label = tr("Play full round after goal", "ادامه دور کامل پس از رسیدن به هدف"),
                                        checked = s.playFullRound,
                                        help = tr(
                                            "Keep playing until the round timer finishes even after reaching the goal, so kids can enjoy the whole game and chase 3 stars.",
                                            "حتی پس از رسیدن به امتیاز هدف، بازی تا پایان زمان ادامه می‌یابد تا بچه‌ها لذت ببرند و ۳ ستاره بگیرند.",
                                        ),
                                    ) { v ->
                                        update { it.copy(playFullRound = v) }
                                    }
                                }
                            }
                            if (spec.key != "minimumWinSeconds" || !s.playFullRound) {
                                item(spec.key) { NumberRow(spec, s, update) }
                            }
                        }
                    }
                }
                if (category == SettingsCategory.GAMES) {
                    item { Section(tr("Taekwondo Dojo", "دوجوی تکواندو")) }
                    item { ChoiceRow(tr("Belt curriculum", "سطح کمربند"), TaekwondoBelt.entries, s.taekwondoBelt, { it.label }) { v -> update { it.copy(taekwondoBelt = v) } } }
                    SettingSpecs.taekwondo.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                }
                if (category == SettingsCategory.DISPLAY) {
                    item("language_display_picker") {
                        ChoiceRow(
                            label = tr("Language", "زبان برنامه"),
                            options = AppLanguage.entries,
                            selected = s.language,
                            name = { it.nativeName },
                        ) { lang -> update { it.copy(language = lang) } }
                    }
                    item("racerLanguage") {
                        ChoiceRow(
                            tr("Trail Dash voices", "زبان کل‌کل مسیر دویدن"),
                            RacerLanguage.entries, s.mechanics.racerLanguage, { it.label },
                        ) { choice -> update { it.copy(mechanics = it.mechanics.copy(racerLanguage = choice)) } }
                    }
                    item { SwitchRow(tr("Show camera picture", "نمایش تصویر دوربین"), s.showCameraPicture) { v -> update { it.copy(showCameraPicture = v) } } }
                    if (s.showCameraPicture) {
                        item(SettingSpecs.cameraBrightnessPercent.key) { NumberRow(SettingSpecs.cameraBrightnessPercent, s, update) }
                    }
                    item {
                        SwitchRow(
                            tr("Show player skeletons", "نمایش اسکلت بازیکنان"),
                            s.showSkeleton,
                            tr(
                                "See which players are controlling the game, even with the camera picture off.",
                                "نشان می‌دهد کدام بازیکنان بازی را کنترل می‌کنند، حتی وقتی تصویر دوربین خاموش است.",
                            ),
                        ) { v ->
                            update { it.copy(showSkeleton = v) }
                        }
                    }
                    if (s.showSkeleton) {
                        item(SettingSpecs.skeletonOpacityPercent.key) { NumberRow(SettingSpecs.skeletonOpacityPercent, s, update) }
                    }
                    item(SettingSpecs.sceneryOpacityPercent.key) { NumberRow(SettingSpecs.sceneryOpacityPercent, s, update) }
                    item { SwitchRow(tr("Mirror picture (like a mirror)", "تصویر آینه‌ای"), s.mirrorView) { v -> update { it.copy(mirrorView = v) } } }
                    item {
                        SwitchRow(
                            tr("TV sound over HDMI", "صدای تلویزیون از طریق HDMI"),
                            s.preferHdmiAudio,
                            tr("Turn off to use Android’s selected output.", "برای استفاده از خروجی انتخابی اندروید، این گزینه را خاموش کنید."),
                        ) { v -> update { it.copy(preferHdmiAudio = v) } }
                    }
                    item { SwitchRow(tr("Sound effects", "افکت‌های صوتی"), s.soundOn) { v -> update { it.copy(soundOn = v) } } }
                    item { SwitchRow(tr("Background music", "موسیقی پس‌زمینه"), s.musicOn) { v -> update { it.copy(musicOn = v) } } }
                    if (s.musicOn) {
                        item("soundtrack") {
                            ChoiceRow(tr("Game songs", "ترانه‌های بازی"), Soundtrack.entries, s.soundtrack, { it.label }) { v ->
                                update { it.copy(soundtrack = v) }
                            }
                        }
                    }
                    item {
                        SwitchRow(
                            tr("Coach and racer voices", "صدای مربی و مسابقه‌دهنده‌ها"),
                            s.voiceCoachOn,
                            tr(
                                "Coaching, countdowns, Trail Dash challenges and step-back reminders.",
                                "راهنمای بازی، شمارش معکوس، کل‌کل در مسیر دویدن و هشدارهای فاصله.",
                            ),
                        ) { v -> update { it.copy(voiceCoachOn = v) } }
                    }
                    SettingSpecs.audio.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(
        title,
        color = SettingsAccent,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 14.dp),
    )
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SettingsCard,
        contentColor = SettingsText,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            content()
        }
    }
}

@Composable
private fun <T> ChoiceRow(label: String, options: List<T>, selected: T?, name: (T) -> String, onSelect: (T) -> Unit) {
    SettingCard {
        Text(label, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(name(option)) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = SettingsControl,
                        labelColor = SettingsText,
                        selectedContainerColor = SettingsAccent,
                        selectedLabelColor = SettingsBackground,
                    ),
                )
            }
        }
    }
}

@Composable
private fun NumberRow(spec: NumberSpec, s: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    val stored = spec.read(s)
    // Local value while dragging; saved when the finger lifts.
    var dragging by remember(stored) { mutableStateOf(stored) }
    SettingCard {
        Row {
            Text(spec.label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Text(spec.display(dragging), color = SettingsAccent, fontWeight = FontWeight.SemiBold)
        }
        Text(spec.help, color = SettingsHelp, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = dragging,
            onValueChange = { dragging = spec.snap(it) },
            onValueChangeFinished = { update { cur -> spec.write(cur, dragging) } },
            valueRange = spec.min..spec.max,
            steps = spec.sliderSteps.coerceAtLeast(0),
            colors = SliderDefaults.colors(
                thumbColor = SettingsAccent,
                activeTrackColor = SettingsAccent,
                inactiveTrackColor = SettingsControl,
                activeTickColor = SettingsBackground,
                inactiveTickColor = SettingsHelp,
            ),
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, help: String? = null, onChange: (Boolean) -> Unit) {
    SettingCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Switch(
                checked = checked,
                onCheckedChange = onChange,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = SettingsAccent,
                    checkedThumbColor = SettingsBackground,
                    uncheckedTrackColor = SettingsControl,
                    uncheckedThumbColor = SettingsHelp,
                    uncheckedBorderColor = SettingsHelp,
                ),
            )
        }
        if (help != null) {
            Text(help, color = SettingsHelp, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private val StatsDateFormatterEn: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
private val StatsDateFormatterFa: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US)

private fun formatStatsDate(date: LocalDate): String =
    if (AppLocale.isPersian) AppLocale.digits(date.format(StatsDateFormatterFa))
    else date.format(StatsDateFormatterEn)

@Composable
private fun StatsPeriodSelector(
    selected: StatsPeriod,
    customStart: LocalDate,
    customEnd: LocalDate,
    onPeriodChange: (StatsPeriod) -> Unit,
    onCustomStartChange: (LocalDate) -> Unit,
    onCustomEndChange: (LocalDate) -> Unit,
) {
    val context = LocalContext.current
    SettingCard {
        Text(tr("Time period", "بازه زمانی"), fontWeight = FontWeight.SemiBold)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StatsPeriod.entries.forEach { period ->
                FilterChip(
                    selected = period == selected,
                    onClick = { onPeriodChange(period) },
                    label = { Text(period.label) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = SettingsControl,
                        labelColor = SettingsText,
                        selectedContainerColor = SettingsAccent,
                        selectedLabelColor = SettingsBackground,
                    ),
                )
            }
        }
        if (selected == StatsPeriod.CUSTOM) {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        DatePickerDialog(
                            context,
                            { _, y, m, d -> onCustomStartChange(LocalDate.of(y, m + 1, d)) },
                            customStart.year,
                            customStart.monthValue - 1,
                            customStart.dayOfMonth,
                        ).show()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(tr("From: ${formatStatsDate(customStart)}", "از: ${formatStatsDate(customStart)}")) }
                OutlinedButton(
                    onClick = {
                        DatePickerDialog(
                            context,
                            { _, y, m, d -> onCustomEndChange(LocalDate.of(y, m + 1, d)) },
                            customEnd.year,
                            customEnd.monthValue - 1,
                            customEnd.dayOfMonth,
                        ).show()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(tr("To: ${formatStatsDate(customEnd)}", "تا: ${formatStatsDate(customEnd)}")) }
            }
        }
    }
}

@Composable
private fun StatsOverviewCard(
    period: StatsPeriod,
    rangeStartMs: Long?,
    rangeEndMs: Long?,
    totalPlays: Int,
    totalDurationMs: Long,
    playedGames: Int,
    totalGames: Int,
    zone: ZoneId,
) {
    val rangeLabel = if (rangeStartMs == null || rangeEndMs == null) {
        tr("All recorded history", "کل تاریخچه ثبت‌شده")
    } else {
        val startDate = Instant.ofEpochMilli(rangeStartMs).atZone(zone).toLocalDate()
        val endDate = Instant.ofEpochMilli(rangeEndMs).atZone(zone).toLocalDate()
        if (startDate == endDate) {
            "${period.label} · ${formatStatsDate(startDate)}"
        } else {
            "${period.label} · ${formatStatsDate(startDate)} – ${formatStatsDate(endDate)}"
        }
    }
    val avgMs = if (totalPlays > 0) totalDurationMs / totalPlays else 0L
    SettingCard {
        Text(rangeLabel, color = SettingsAccent, fontWeight = FontWeight.SemiBold)
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StatMetric(tr("Total plays", "تعداد کل بازی"), AppLocale.num(totalPlays), Modifier.weight(1f))
            StatMetric(tr("Total time", "زمان کل"), PlayStatsRepository.formatDuration(totalDurationMs), Modifier.weight(1f))
            StatMetric(tr("Average", "میانگین"), PlayStatsRepository.formatAverage(avgMs), Modifier.weight(1f))
            StatMetric(
                tr("Games played", "بازی‌های انجام‌شده"),
                "${AppLocale.num(playedGames)} / ${AppLocale.num(totalGames)}",
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = SettingsHelp, style = MaterialTheme.typography.labelMedium)
        Text(value, color = SettingsText, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun GameStatRow(summary: GamePlaySummary, maxDurationMs: Long) {
    val played = summary.playCount > 0
    val barFraction = if (played) {
        (summary.totalDurationMs.toFloat() / maxDurationMs.toFloat()).coerceIn(0.04f, 1f)
    } else 0f
    SettingCard {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    summary.kind.title,
                    color = if (played) SettingsText else SettingsText.copy(alpha = 0.55f),
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    summary.kind.category,
                    color = SettingsHelp.copy(alpha = if (played) 0.8f else 0.45f),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val playsText = if (AppLocale.isPersian) {
                    "${AppLocale.num(summary.playCount)} بار"
                } else {
                    val playsWord = if (summary.playCount == 1) "play" else "plays"
                    "${summary.playCount} $playsWord"
                }
                Text(
                    "$playsText · ${PlayStatsRepository.formatDuration(summary.totalDurationMs)}",
                    color = if (played) SettingsAccent else SettingsHelp.copy(alpha = 0.5f),
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    if (played) PlayStatsRepository.formatAverage(summary.averageDurationMs)
                    else tr("Not played in period", "در این بازه بازی نشده"),
                    color = SettingsHelp.copy(alpha = if (played) 0.85f else 0.45f),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (played) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(SettingsControl),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(barFraction)
                        .fillMaxHeight()
                        .background(Color(summary.kind.accentColor)),
                )
            }
        }
    }
}
