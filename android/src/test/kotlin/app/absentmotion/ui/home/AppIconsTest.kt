package app.absentmotion.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppIconsTest {
    @Test fun theChristmasThemeSelectsTheChristmasCat() {
        assertEquals("christmas", iconKeyForTheme("Christmas"))
        assertEquals("christmas", iconKeyForTheme("christmas"))
        assertEquals("sakura", iconKeyForTheme(" Sakura "))
        assertEquals("ocean", iconKeyForTheme("OCEAN"))
    }

    @Test fun otherThemesSelectNothingSoTheCurrentIconStays() {
        assertNull(iconKeyForTheme("Schnitt"))
        assertNull(iconKeyForTheme("Dark"))
        assertNull(iconKeyForTheme("Daylight"))
        assertNull(iconKeyForTheme("LightGreen"))
        assertNull(iconKeyForTheme(""))
        assertNull(iconKeyForTheme("original"))
    }
}
