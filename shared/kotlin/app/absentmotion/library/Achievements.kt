package app.absentmotion.library

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.absentmotion.R
import app.absentmotion.globalState

/** What an achievement unlocks. Only the ones the app can show locally do something. */
enum class AchievementReward { Badge, AnimatedBadge, AnimatedName, Banner }

/**
 * Achievements are counted from what the app already does: time spent editing,
 * how often it was late at night, and splitting stems. Secret ones stay hidden
 * until they are unlocked.
 */
enum class Achievement(
    val id: String,
    val counter: Counter,
    val goal: Long,
    val secret: Boolean = false,
    val reward: AchievementReward = AchievementReward.Badge,
    @StringRes val title: Int? = null,
) {
    OneHour("one-hour", Counter.EditingSeconds, 3600),
    TenHours("ten-hours", Counter.EditingSeconds, 36_000, reward = AchievementReward.AnimatedBadge),
    HundredHours("hundred-hours", Counter.EditingSeconds, 360_000, reward = AchievementReward.Banner),
    NightOwl("night-owl", Counter.NightSeconds, 600, secret = true, reward = AchievementReward.AnimatedName, title = R.string.achievement_night_owl),
    StemSplitter("stem-splitter", Counter.Stems, 1),
    ;

    enum class Counter { EditingSeconds, NightSeconds, Stems }
}

/**
 * Achievement progress, kept in one preferences file. Every write bumps
 * [revision], which the screens observe to redraw.
 */
object Achievements {
    var revision by globalState { mutableIntStateOf(0) }
        private set

    var open by globalState { androidx.compose.runtime.mutableStateOf(false) }

    private fun prefs(context: Context) = context.getSharedPreferences("achievements", Context.MODE_PRIVATE)

    fun progress(context: Context, counter: Achievement.Counter): Long = prefs(context).getLong(counter.name, 0L)

    fun add(context: Context, counter: Achievement.Counter, amount: Long = 1L) {
        if (amount <= 0) return
        val prefs = prefs(context)
        prefs.edit().putLong(counter.name, prefs.getLong(counter.name, 0L) + amount).apply()
        revision++
    }

    fun unlocked(context: Context, achievement: Achievement): Boolean =
        progress(context, achievement.counter) >= achievement.goal

    fun fraction(value: Long, goal: Long): Float = if (goal <= 0) 1f else (value.toFloat() / goal).coerceIn(0f, 1f)

    /** Locked secrets are listed but say nothing about themselves. */
    fun visible(achievement: Achievement, unlocked: Boolean): Boolean = !achievement.secret || unlocked

    fun unlockedCount(context: Context): Int = Achievement.entries.count { unlocked(context, it) }

    /** True when the reward's achievement is unlocked. */
    fun rewardUnlocked(context: Context, reward: AchievementReward): Boolean =
        Achievement.entries.any { it.reward == reward && unlocked(context, it) }
}
