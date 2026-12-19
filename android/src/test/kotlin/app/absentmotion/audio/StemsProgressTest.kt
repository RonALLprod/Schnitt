package app.absentmotion.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StemsProgressTest {
    @Test fun progressTracksTheWholeSongAndNeverReachesTheEndEarly() {
        assertEquals(0.5f, Stems.stemProgress(50.0, 100.0), 0.001f)
        assertEquals(0.98f, Stems.stemProgress(100.0, 100.0), 0.001f)
        assertEquals(0.98f, Stems.stemProgress(1e9, 100.0), 0.001f)
        assertEquals(0f, Stems.stemProgress(0.0, 0.0), 0.001f)
        // Without a known length it still moves forward with the work, and stays capped.
        val unknown = listOf(1.0, 60.0, 120.0, 6000.0).map { Stems.stemProgress(it * Stems.RATE, 0.0) }
        assertTrue(unknown.first() > 0f)
        assertTrue(unknown.zipWithNext().all { (a, b) -> b > a })
        assertTrue(unknown.all { it <= 0.98f })
    }
}
