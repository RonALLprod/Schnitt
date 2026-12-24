package app.absentmotion

import app.absentmotion.ai.option
import app.absentmotion.ai.smoothingOf
import app.absentmotion.export.FrameInterpolation
import app.absentmotion.export.MotionBlur
import app.absentmotion.export.SmoothLevel
import app.absentmotion.export.Smoothing
import app.absentmotion.model.fittedEnd
import app.absentmotion.ui.editor.sceneMarks
import org.junit.Assert.assertEquals
import org.junit.Test

class RemasterTest {
    @Test fun theBlurStyleSurvivesASave() {
        for (cinematic in listOf(false, true)) {
            val chosen = Smoothing(FrameInterpolation.Flow, SmoothLevel.High, MotionBlur.High, 2f, cinematic)
            assertEquals(chosen, smoothingOf(chosen.option))
        }
    }

    @Test fun aShorterReplacementShortensTheClip() {
        assertEquals(1499, fittedEnd(500, 4000, 1000, 1.0))
        assertEquals(999, fittedEnd(500, 4000, 1000, 2.0))
        assertEquals(4000, fittedEnd(500, 4000, 60_000, 1.0))
        assertEquals(4000, fittedEnd(500, 4000, 0, 1.0))
    }

    @Test fun beatMarksStayInsideTheSong() {
        assertEquals(listOf(1100, 1500), sceneMarks(listOf(500, 100, 100, 9000), 1000, 3000))
    }
}
