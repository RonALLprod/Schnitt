package app.absentmotion.editor

import app.absentmotion.model.Layer
import app.absentmotion.model.PropRef
import app.absentmotion.model.Scene
import app.absentmotion.model.XmlNode
import app.absentmotion.model.keyframes
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionSculptTest {
    @Test fun bakingSculptOnAFullRangeClipUsesLongTimelineOffsets() {
        val layer = Layer(XmlNode("shape", mapOf(
            "id" to "101",
            "startTime" to Int.MIN_VALUE.toString(),
            "endTime" to Int.MAX_VALUE.toString(),
        ), listOf(XmlNode("transform", children = listOf(
            XmlNode("location", mapOf("value" to "0,0,0")),
        )))))
        val scene = Scene.create("sculpt", 1080, 1920, 30, 0).let {
            Scene(it.node.copy(children = it.node.children + layer.node))
        }
        val session = SculptSession(layer.id).apply {
            baseLocation = floatArrayOf(0f, 0f, 0f)
            smoothing = 0f
            freeDuration = false
            durationSec = 1f
            samples += SculptSample(0f, 0f, 0f)
            samples += SculptSample(1f, 100f, 50f)
        }

        val baked = scene.bakeMotionSculpt(session)
        val keys = baked.layer(layer.id)!!.element(PropRef.Location)!!.keyframes
        assertTrue(keys.isNotEmpty())
        assertTrue(keys.all { it.t.isFinite() && it.t in 0f..1f })
        assertTrue(keys.any { it.t in 0.49f..0.51f })
    }
}
