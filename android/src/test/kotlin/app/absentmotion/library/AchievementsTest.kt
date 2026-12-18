package app.absentmotion.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AchievementsTest {
    @Test fun progressIsClampedToTheGoal() {
        assertEquals(0f, Achievements.fraction(0, 100), 0f)
        assertEquals(0.5f, Achievements.fraction(50, 100), 0f)
        assertEquals(1f, Achievements.fraction(200, 100), 0f)
        assertEquals(1f, Achievements.fraction(0, 0), 0f)
    }

    @Test fun secretAchievementsStayHiddenUntilTheyAreUnlocked() {
        assertFalse(Achievements.visible(Achievement.NightOwl, unlocked = false))
        assertTrue(Achievements.visible(Achievement.NightOwl, unlocked = true))
        assertTrue(Achievements.visible(Achievement.OneHour, unlocked = false))
    }

    @Test fun theLongestEditUnlocksTheProfileBanner() {
        assertEquals(AchievementReward.Banner, Achievement.entries.single { it.reward == AchievementReward.Banner }.reward)
        assertTrue(Achievement.entries.filter { it.reward == AchievementReward.Banner }.all { it.goal >= 100 * 3600 })
    }
}
