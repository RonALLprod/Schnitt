package app.absentmotion.effects

import app.absentmotion.model.Pt
import app.absentmotion.model.PuppetPin
import app.absentmotion.model.puppetMeshSource
import org.junit.Assert.assertEquals
import org.junit.Test

class PuppetPinTypesTest {
    @Test fun aFrontPinNeverWarpsThePicture() {
        val pin = PuppetPin(1, Pt(100f, 100f), Pt(60f, 60f), PuppetPin.FRONT)
        val at = Pt(130f, 80f)
        val out = puppetMeshSource(listOf(pin), 1f, at)
        assertEquals(at.x, out.x, 0.001f)
        assertEquals(at.y, out.y, 0.001f)
    }

    @Test fun aStiffPinMovesRigidlyInsideItsRadiusAndNothingOutsideIt() {
        val pin = PuppetPin(1, Pt(100f, 100f), Pt(100f, 100f), PuppetPin.STIFF, radius = 20f)
        val near = puppetMeshSource(listOf(pin), 1f, Pt(105f, 103f))
        assertEquals(105f, near.x, 0.01f)
        assertEquals(103f, near.y, 0.01f)
        val far = Pt(400f, 400f)
        val out = puppetMeshSource(listOf(pin), 1f, far)
        assertEquals(far.x, out.x, 0.001f)
        assertEquals(far.y, out.y, 0.001f)
    }

    @Test fun aBendPinTurnsTheAreaAroundIt() {
        val pin = PuppetPin(1, Pt(100f, 100f), Pt(100f, 100f), PuppetPin.BEND, rotation = 90f)
        val out = puppetMeshSource(listOf(pin), 1f, Pt(110f, 100f))
        // A quarter turn maps the +X offset onto the Y axis and keeps its length.
        assertEquals(100f, out.x, 0.01f)
        assertEquals(10f, kotlin.math.abs(out.y - 100f), 0.01f)
    }

    @Test fun oldProjectsKeepTheirPinMeaning() {
        // Modes 0, 1 and 2 keep the meaning they had before Front and Free.
        assertEquals(0, PuppetPin.MOVE)
        assertEquals(1, PuppetPin.BEND)
        assertEquals(2, PuppetPin.STIFF)
    }
}
