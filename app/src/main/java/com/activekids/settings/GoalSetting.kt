package com.activekids.settings

import com.activekids.i18n.tr
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class GoalSetting(private val enTitle: String, private val faTitle: String, private val defaultRate: Int) {
    BUBBLE_POP("Bubble Pop", "ترکاندن حباب", 36),
    TRAIL_DASH("Trail Dash", "مسیر دویدن", 11),
    HORSE_JUMP("Horse Jump", "پرش با اسب", 5),
    COASTER_RUSH("Coaster Rush", "ترن هوایی", 7),
    FRUIT_NINJA("Fruit Punch", "برش میوه", 12),
    SOCCER_GOALIE("Soccer Goalie", "دروازه‌بان فوتبال", 42),
    FLOOR_IS_LAVA("Floor Is Lava", "زمین گدازه‌ای", 14),
    BALLOON_VOLLEY("Balloon Volley", "والیبال بادکنکی", 5),
    ANIMAL_SAFARI("Animal Safari", "سافاری حیوانات", 16),
    FREEZE_DANCE("Freeze Dance", "رقص و مجسمه", 8),
    PENGUIN_PARADE("Penguin Parade", "رژه پنگوئن‌ها", 10),
    METEOR_SHIELD("Meteor Shield", "سپر شهاب‌سنگ", 10),
    ZOMBIE_STREET("Zombie Street", "خیابان زامبی", 9),
    DUCK_POND("Duck Pond", "برکه اردک‌ها", 7),
    TAEKWONDO_DOJO("Taekwondo Dojo", "دوجوی تکواندو", 8),
    MAGIC_PIANO("Magic Piano", "پیانوی جادویی", 24),
    RETRO_SONIC("Sega Genesis", "سگا جنسیس", 10),
    DAWNWING("Dawnwing", "بال سپیده", 10),
    PEARL_QUEST("Pearl Quest", "راز مروارید", 3);

    val title: String get() = tr(enTitle, faTitle)

    fun target(settings: AppSettings): Int = ceil(rate(settings) * settings.roundSeconds / 60.0).toInt()

    internal val spec get() = NumberSpec(
        key = "goal_$name",
        enLabel = enTitle,
        enHelp = if (this == PEARL_QUEST) "Correct reveals per minute. One teammate can find the pearl for both."
            else if (this == DAWNWING) "Hatchlings to rescue per minute. Both players share this goal."
            else if (this == MAGIC_PIANO) "Successful notes per minute. Sustains and combos add score only."
            else "Goal points per minute. Shorter rounds need fewer points.",
        min = 1f, max = 60f, step = 1f,
        faLabel = faTitle,
        faHelp = if (this == PEARL_QUEST) "تعداد مرواریدها در دقیقه. انتخاب درست یک نفر برای هر دو کافی است."
            else if (this == DAWNWING) "تعداد بچه‌اژدهاهایی که باید با هم در هر دقیقه نجات دهید."
            else if (this == MAGIC_PIANO) "تعداد نت درست در دقیقه. نگه داشتن و زنجیره به امتیاز اضافه می‌کنند."
            else "امتیاز هدف در هر دقیقه. دورهای کوتاه‌تر به امتیاز کمتری نیاز دارند.",
        read = { rate(it).toFloat() },
        write = { settings, value -> settings.copy(goalRates = settings.goalRates + (name to value.roundToInt())) },
    )

    private fun rate(settings: AppSettings) = settings.goalRates[name] ?: defaultRate
}
