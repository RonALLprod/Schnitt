package app.absentmotion.editor

import app.absentmotion.model.Pt
import app.absentmotion.model.XmlNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PuppetRigTest {
    private fun prop(name: String, type: String, value: String) = XmlNode("property", mapOf("name" to name, "type" to type, "value" to value))

    private val chain = XmlNode("effect", mapOf("id" to "puppet"), listOf(
        prop("rigBone1.at", "vec2", "0,100"),
        prop("rigBone1.angle", "float", "-90"),
        prop("rigBone1.length", "float", "50"),
        prop("rigBone2.at", "vec2", "0,0"),
        prop("rigBone2.angle", "float", "0"),
        prop("rigBone2.length", "float", "50"),
        prop("rigBone2.parent", "float", "1"),
    ))

    @Test fun aParentedChainResolvesWorldPositions() {
        val bones = PuppetRig.bones(chain, 0f)
        assertEquals(2, bones.size)
        assertEquals(-90f, bones[0].worldAngle, 1e-4f)
        assertEquals(0f, bones[0].world.x, 1e-4f)
        assertEquals(100f, bones[0].world.y, 1e-4f)
        assertEquals(0f, bones[0].tip.x, 1e-3f)
        assertEquals(50f, bones[0].tip.y, 1e-3f)
        assertEquals(0f, bones[1].world.x, 1e-3f)
        assertEquals(50f, bones[1].world.y, 1e-3f)
        assertEquals(-90f, bones[1].worldAngle, 1e-4f)
    }

    @Test fun twoBoneIkReachesTheTarget() {
        val bones = PuppetRig.bones(chain, 0f)
        val (upper, lower) = PuppetRig.ik(bones, Pt(50f, 50f))!!
        assertEquals(-90f, upper, 0.5f)
        assertEquals(90f, lower, 0.5f)
        // Resolving the solved angles puts the chain tip on the target.
        val solved = PuppetRig.bones(
            PuppetRig.setAngle(PuppetRig.setAngle(chain, 0, upper, 0f, 0f..0f), 1, lower, 0f, 0f..0f), 0f,
        )
        assertEquals(50f, solved.last().tip.x, 0.5f)
        assertEquals(50f, solved.last().tip.y, 0.5f)
    }

    @Test fun aTurnedPinSwingsAroundTheBoneRoot() {
        val bone = PuppetRig.bones(chain, 0f)[0]
        val moved = PuppetRig.turned(Pt(10f, 0f), bone.copy(world = Pt(0f, 0f)), 90f, 1f)
        assertEquals(0f, moved.x, 1e-3f)
        assertEquals(10f, moved.y, 1e-3f)
        val half = PuppetRig.turned(Pt(10f, 0f), bone.copy(world = Pt(0f, 0f)), 90f, 0.5f)
        assertTrue(half.x > 6f && half.y > 6f)
    }

    @Test fun autoRigBuildsASpineAndBindsPins() {
        val pins = listOf(1 to Pt(0f, 80f), 2 to Pt(0f, 10f))
        val rigged = PuppetRig.autoRig(chain, floatArrayOf(-80f, -100f, 80f, 100f), pins, 0f, 0f..0f, count = 3)
        val bones = PuppetRig.bones(rigged, 0f)
        assertEquals(3, bones.size)
        assertEquals(100f, bones[0].world.y, 1e-3f)
        assertEquals(0, PuppetRig.pinBoneOf(rigged, 1, 0f))
        assertEquals(1, PuppetRig.pinBoneOf(rigged, 2, 0f))
        assertEquals(1f, PuppetRig.pinWeightOf(rigged, 1, 0f), 1e-4f)
    }
}
