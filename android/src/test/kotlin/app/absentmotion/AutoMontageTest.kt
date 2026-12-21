package app.absentmotion

import app.absentmotion.editor.*
import org.junit.Assert.assertEquals
import org.junit.Test

class AutoMontageTest {
    private val pieces = planMontage(listOf(0, 500, 1000, 1500), listOf(MontageClip(1, 3000), MontageClip(2, 3000)))

    @Test fun mergesCloseHits() =
        assertEquals(listOf(0, 500, 750, 1000), mergeCuts(listOf(listOf(0, 500, 1000), listOf(450, 750, -5))))

    @Test fun cutBeforeClosesTheGap() =
        assertEquals(listOf(0, 300), pieces.cutBefore(700).map { it.startMs })

    @Test fun durationEditStaysMagnetic() =
        assertEquals(listOf(0, 800, 1300), pieces.setDuration(0, 800, 3000).map { it.startMs })

    @Test fun loopReusesShortMaterial() =
        assertEquals(3, planMontage(listOf(0, 500, 1000, 1500), listOf(MontageClip(1, 600)), loop = true).size)

    @Test fun pacingKeepsEveryNthCut() = assertEquals(listOf(0, 2, 4), paceCuts(listOf(0, 1, 2, 3, 4), 2))
}
