package app.absentmotion

import app.absentmotion.editor.magneticStarts
import org.junit.Assert.assertEquals
import org.junit.Test

class MainTrackTest {
    @Test fun closesGapsKeepingTheOrderOnScreen() =
        assertEquals(listOf(100, 0), magneticStarts(listOf(900 to 50, 200 to 100)))
}
