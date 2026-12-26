package app.absentmotion

import app.absentmotion.model.Scene
import app.absentmotion.model.XmlNode
import app.absentmotion.model.effects
import app.absentmotion.model.withEffectsOnAll
import org.junit.Assert.assertEquals
import org.junit.Test

class RemasterApplyToAllTest {
    private val glow = XmlNode("effect", linkedMapOf("id" to "absent.glow"))

    private fun clip(id: Long, extra: Map<String, String> = emptyMap(), children: List<XmlNode> = emptyList()) = XmlNode(
        "shape", linkedMapOf("id" to "$id", "startTime" to "0", "endTime" to "1000", "fillType" to "media", "fillImage" to "content://$id") + extra, children,
    )

    @Test fun effectsReachEveryUnlockedClipOnce() {
        val scene = Scene(XmlNode("scene", linkedMapOf("width" to "100", "height" to "100", "fps" to "30", "totalTime" to "1000"),
            listOf(clip(1, children = listOf(glow)), clip(2), clip(3, mapOf("lock" to "true")))))
        val out = scene.withEffectsOnAll(1).withEffectsOnAll(1)
        assertEquals(1, out.layer(2)!!.effects.size)
        assertEquals(0, out.layer(3)!!.effects.size)
    }
}
