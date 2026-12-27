package app.absentmotion.pc

import app.absentmotion.engine.previewRenderEma
import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewPerformanceTest {
    @Test fun firstLivePreviewSampleInitializesTheAdaptiveQualityMetric() {
        assertEquals(32f, previewRenderEma(0f, 32.0), 0.001f)
    }

    @Test fun laterSamplesAreSmoothedInsteadOfOverreactingToOneSlowFrame() {
        assertEquals(24f, previewRenderEma(20f, 40.0), 0.001f)
    }

    @Test fun invalidMeasurementsDoNotPoisonTheMetric() {
        assertEquals(18f, previewRenderEma(18f, Double.NaN), 0.001f)
        assertEquals(18f, previewRenderEma(18f, -1.0), 0.001f)
    }
}
