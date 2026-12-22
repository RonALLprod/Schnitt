package app.absentmotion.ai

import app.absentmotion.export.FrameInterpolation
import app.absentmotion.export.MotionBlur
import app.absentmotion.export.SmoothLevel
import app.absentmotion.export.Smoothing
import org.junit.Assert.assertEquals
import org.junit.Test

class ClipSmoothSettingsTest {
    @Test fun customMotionBlurStrengthSurvivesTheRenderedClipMetadata() {
        val selected = Smoothing(FrameInterpolation.Flow, SmoothLevel.High, MotionBlur.Extreme, 6.75f)
        assertEquals(selected, smoothingOf(selected.option))
    }

    @Test fun olderRenderedClipsKeepTheDefaultBlurStrength() {
        assertEquals(
            Smoothing(FrameInterpolation.Flow, SmoothLevel.Medium, MotionBlur.Medium),
            smoothingOf("Flow:Medium:Medium"),
        )
    }

    @Test fun invalidSavedBlurStrengthFallsBackSafely() {
        assertEquals(
            Smoothing(FrameInterpolation.Flow, SmoothLevel.Medium, MotionBlur.Medium),
            smoothingOf("Flow:Medium:Medium:99"),
        )
    }
}
