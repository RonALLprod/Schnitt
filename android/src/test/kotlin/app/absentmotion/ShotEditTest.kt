package app.absentmotion

import app.absentmotion.editor.MontageClip
import app.absentmotion.editor.Span
import app.absentmotion.editor.closeUp
import app.absentmotion.editor.packStarts
import app.absentmotion.editor.planShotEdit
import app.absentmotion.editor.refineCut
import app.absentmotion.editor.shotSegments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShotEditTest {
    @Test fun segmentsFollowShots() =
        assertEquals(listOf(Span(0, 1000), Span(1000, 2500), Span(2500, 4000)), shotSegments(4000, listOf(1000, 2500)))

    @Test fun flashesAreAbsorbed() =
        assertEquals(listOf(Span(0, 2000), Span(2000, 4000)), shotSegments(4000, listOf(2000, 2050, 3900), minMs = 200))

    @Test fun cutIsFoundExactly() {
        val cutAt = 1234
        val found = refineCut(1000, 1400, resolutionMs = 1) { a, b -> a < cutAt && b >= cutAt }
        assertEquals(cutAt, found)
    }

    @Test fun editPiecesStartOnShots() {
        val clip = MontageClip(1, 6000, listOf(2000, 4000))
        val pieces = planShotEdit(listOf(0, 500, 1000, 1500), listOf(clip))
        assertEquals(3, pieces.size)
        assertTrue(pieces.all { it.sourceInMs in listOf(0, 2000, 4000) })
    }

    @Test fun editNeverStopsEarlyWhenLooping() {
        val pieces = planShotEdit(listOf(0, 800, 1600, 2400, 3200), listOf(MontageClip(1, 1000)))
        assertEquals(4, pieces.size)
    }

    @Test fun closeUpHasNoGaps() {
        assertEquals(listOf(Span(100, 400), Span(400, 900)), listOf(Span(0, 300), Span(2000, 2500)).closeUp(100))
        assertEquals(listOf(0, 300, 800), packStarts(listOf(300, 500, 200), 0))
    }
}
