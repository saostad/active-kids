package com.activekids.settings

import com.activekids.i18n.tr
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class GoalSetting(private val enTitle: String, private val faTitle: String, private val defaultRate: Int) {
    BUBBLE_POP("Bubble Pop", "ترکاندن حباب", 10),
    TRAIL_DASH("Trail Dash", "مسیر دویدن", 11),
    HORSE_JUMP("Horse Jump", "پرش با اسب", 5),
    JETSTREAM_RALLY("Jetstream Rally", "رالی جت", 20),
    COASTER_RUSH("Coaster Rush", "ترن هوایی", 7),
    FRUIT_NINJA("Fruit Punch", "برش میوه", 12),
    SOCCER_GOALIE("Soccer Goalie", "دروازه‌بان فوتبال", 8),
    FLOOR_IS_LAVA("Floor Is Lava", "زمین گدازه‌ای", 8),
    BALLOON_VOLLEY("Balloon Volley", "والیبال بادکنکی", 5),
    ANIMAL_SAFARI("Animal Safari", "سافاری حیوانات", 6),
    FREEZE_DANCE("Freeze Dance", "رقص و مجسمه", 4),
    PENGUIN_PARADE("Penguin Parade", "رژه پنگوئن‌ها", 10),
    METEOR_SHIELD("Meteor Shield", "سپر شهاب‌سنگ", 10),
    ZOMBIE_STREET("Zombie Street", "خیابان زامبی", 9),
    DUCK_POND("Duck Pond", "برکه اردک‌ها", 7),
    YOGA_TRAINER("Yoga Trainer", "مربی یوگا", 6),
    YOGA_FLOW("Yoga Flow", "یوگا فلو", 4),
    MORNING_WORKOUT("Morning Workout", "ورزش صبحگاهی", 10),
    TAEKWONDO_DOJO("Taekwondo Dojo", "دوجوی تکواندو", 8),
    MAGIC_PIANO("Magic Piano", "پیانوی جادویی", 24),
    RETRO_SONIC("Sega Genesis", "سگا جنسیس", 10);

    val title: String get() = tr(enTitle, faTitle)

    fun target(settings: AppSettings): Int = ceil(rate(settings) * settings.roundSeconds / 60.0).toInt()

    internal val spec get() = NumberSpec(
        key = "goal_$name",
        enLabel = enTitle,
        enHelp = "Goal points per minute. Shorter rounds need fewer points.",
        min = 1f, max = 60f, step = 1f,
        faLabel = faTitle,
        faHelp = "امتیاز هدف در هر دقیقه. دورهای کوتاه‌تر به امتیاز کمتری نیاز دارند.",
        read = { rate(it).toFloat() },
        write = { settings, value -> settings.copy(goalRates = settings.goalRates + (name to value.roundToInt())) },
    )

    private fun rate(settings: AppSettings) = settings.goalRates[name] ?: defaultRate
}
