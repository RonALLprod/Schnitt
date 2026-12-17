package app.absentmotion.editor

import android.content.Context
import app.absentmotion.model.Pt
import app.absentmotion.model.XmlNode
import app.absentmotion.model.effectProperty
import app.absentmotion.model.floats
import app.absentmotion.model.formatFloats
import app.absentmotion.model.valueAt
import app.absentmotion.model.withEffectProperty
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.json.JSONArray
import org.json.JSONObject

/**
 * Alpha 2D puppet rig, modelled on the rig Aurea ships: a parented bone
 * skeleton over the puppet pins, two-bone IK, an auto-rig and a pose library.
 *
 * It is stored as ordinary effect properties on the puppet instance
 * (`rigBone1.at`, `rigBone1.angle`, ..., `pinBone3`, `pinWeight3`), so bones
 * keyframe and undo exactly like every other property and no scene schema
 * changes. Poses are small named angle sets kept per project and layer.
 */
internal data class RigBone(
    val index: Int,
    val parent: Int,
    val at: Pt,
    val angle: Float,
    val length: Float,
    val world: Pt,
    val worldAngle: Float,
) {
    val tip: Pt
        get() = Pt(
            world.x + length * cos(Math.toRadians(worldAngle.toDouble())).toFloat(),
            world.y + length * sin(Math.toRadians(worldAngle.toDouble())).toFloat(),
        )
}

internal object PuppetRig {
    const val MAX_BONES = 8
    const val MAX_PINS_PER_BONE = 256

    private fun at(i: Int) = "rigBone${i + 1}.at"
    private fun angle(i: Int) = "rigBone${i + 1}.angle"
    private fun length(i: Int) = "rigBone${i + 1}.length"
    private fun parent(i: Int) = "rigBone${i + 1}.parent"

    fun pinBone(pin: Int) = "pinBone$pin"
    fun pinWeight(pin: Int) = "pinWeight$pin"

    private fun number(instance: XmlNode, id: String, t: Float): Float? =
        instance.effectProperty(id)?.valueAt(t)?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }

    private fun point(instance: XmlNode, id: String, t: Float): Pt? = instance.effectProperty(id)?.valueAt(t)?.let { text ->
        val v = floats(text, floatArrayOf(0f, 0f))
        Pt(v.getOrElse(0) { 0f }, v.getOrElse(1) { 0f })
    }

    /** The bones of [instance] at time [t], with their world roots and angles resolved. */
    fun bones(instance: XmlNode, t: Float): List<RigBone> {
        val out = ArrayList<RigBone>()
        for (i in 0 until MAX_BONES) {
            val local = point(instance, at(i), t) ?: break
            val parentIndex = ((number(instance, parent(i), t) ?: 1f).toInt() - 1).coerceIn(-1, out.size - 1)
            val parentBone = out.getOrNull(parentIndex)
            val localAngle = number(instance, angle(i), t) ?: 0f
            val rawLength = number(instance, length(i), t) ?: 40f
            // A zero-length bone is the "off" marker the rig writes past its end.
            if (rawLength <= 0f) break
            val len = rawLength.coerceIn(1f, 100000f)
            val world = if (parentBone == null) local else Pt(parentBone.tip.x + local.x, parentBone.tip.y + local.y)
            val worldAngle = (parentBone?.worldAngle ?: 0f) + localAngle
            out += RigBone(i, if (parentBone == null) -1 else parentIndex, local, localAngle, len, world, worldAngle)
        }
        return out
    }

    fun hasRig(instance: XmlNode, t: Float): Boolean = point(instance, at(0), t) != null

    private fun write(instance: XmlNode, i: Int, t: Float, snap: ClosedFloatingPointRange<Float>,
                      at: Pt? = null, angle: Float? = null, length: Float? = null, parent: Int? = null): XmlNode {
        var out = instance
        if (at != null) out = out.withEffectProperty(at(i), "vec2", formatFloats(floatArrayOf(at.x, at.y)), t, snap)
        if (angle != null) out = out.withEffectProperty(angle(i), "float", "$angle", t, snap)
        if (length != null) out = out.withEffectProperty(length(i), "float", "$length", t, snap)
        if (parent != null) out = out.withEffectProperty(parent(i), "float", "${parent + 1}", t, snap)
        return out
    }

    /** Removes every bone and pin binding. The pins themselves stay. */
    fun clear(instance: XmlNode, t: Float, snap: ClosedFloatingPointRange<Float>): XmlNode {
        var out = instance
        for (i in 0 until MAX_BONES) {
            out = write(out, i, t, snap, at = Pt(0f, 0f), angle = 0f, length = 0f, parent = i - 1)
        }
        return out
    }

    /**
     * Auto-rigs a spine of [count] bones up the layer box: the root sits at the
     * bottom centre, each next bone starts at the previous tip. Every pin binds
     * to the nearest bone segment with full weight.
     */
    fun autoRig(instance: XmlNode, box: FloatArray, pins: List<Pair<Int, Pt>>, t: Float,
                snap: ClosedFloatingPointRange<Float>, count: Int = 3): XmlNode {
        val left = box[0]; val top = box[1]; val right = box[2]; val bottom = box[3]
        val height = (bottom - top).coerceAtLeast(20f)
        val n = count.coerceIn(2, 4)
        var out = clear(instance, t, snap)
        val segment = height / n
        for (i in 0 until n) {
            out = write(out, i, t, snap, at = if (i == 0) Pt(0f, bottom) else Pt(0f, 0f), angle = if (i == 0) -90f else 0f, length = segment, parent = i - 1)
        }
        val bones = bones(out, t)
        for ((number, pin) in pins) {
            val near = bones.indices.minByOrNull { i -> distanceToSegment(pin, bones[i].world, bones[i].tip) } ?: continue
            out = out.withEffectProperty(pinBone(number), "float", "${near + 1}", t, snap)
            out = out.withEffectProperty(pinWeight(number), "float", "1", t, snap)
        }
        return out
    }

    fun bindPin(instance: XmlNode, pin: Int, bone: Int, weight: Float, t: Float,
                snap: ClosedFloatingPointRange<Float>): XmlNode =
        instance.withEffectProperty(pinBone(pin), "float", "${bone + 1}", t, snap)
            .withEffectProperty(pinWeight(pin), "float", "${weight.coerceIn(0f, 1f)}", t, snap)

    fun pinBoneOf(instance: XmlNode, pin: Int, t: Float): Int =
        ((number(instance, pinBone(pin), t) ?: 0f).toInt() - 1)

    fun pinWeightOf(instance: XmlNode, pin: Int, t: Float): Float =
        (number(instance, pinWeight(pin), t) ?: 1f).coerceIn(0f, 1f)

    /** Where a pin goes when bone [bone] turns by [delta] degrees. */
    fun turned(pin: Pt, bone: RigBone, delta: Float, weight: Float): Pt {
        val r = Math.toRadians((delta * weight).toDouble())
        val dx = pin.x - bone.world.x
        val dy = pin.y - bone.world.y
        return Pt(
            bone.world.x + (dx * cos(r) - dy * sin(r)).toFloat(),
            bone.world.y + (dx * sin(r) + dy * cos(r)).toFloat(),
        )
    }

    fun descendants(bones: List<RigBone>, bone: Int): Set<Int> {
        val out = LinkedHashSet<Int>()
        fun walk(i: Int) {
            if (!out.add(i)) return
            for (b in bones) if (b.parent == i) walk(b.index)
        }
        walk(bone)
        return out
    }

    /**
     * Two-bone IK for the last two bones: returns the local angles (upper,
     * lower) that put the lower bone's tip at [target], or null without a chain.
     */
    fun ik(bones: List<RigBone>, target: Pt): Pair<Float, Float>? {
        val lower = bones.lastOrNull() ?: return null
        val upper = bones.getOrNull(bones.size - 2) ?: return null
        val l1 = upper.length
        val l2 = lower.length
        if (l1 <= 0f || l2 <= 0f) return null
        val dx = target.x - upper.world.x
        val dy = target.y - upper.world.y
        val d = hypot(dx, dy).coerceIn(abs(l1 - l2) + 0.01f, l1 + l2 - 0.01f)
        val base = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        val cosA = ((l1 * l1 + d * d - l2 * l2) / (2f * l1 * d)).coerceIn(-1f, 1f)
        val a = Math.toDegrees(acos(cosA.toDouble())).toFloat()
        val upperWorld = base - a
        val elbow = Pt(
            upper.world.x + l1 * cos(Math.toRadians(upperWorld.toDouble())).toFloat(),
            upper.world.y + l1 * sin(Math.toRadians(upperWorld.toDouble())).toFloat(),
        )
        val lowerWorld = Math.toDegrees(atan2(target.y - elbow.y, target.x - elbow.x).toDouble()).toFloat()
        val upperParent = bones.getOrNull(upper.parent)?.worldAngle ?: 0f
        val upperLocal = upperWorld - upperParent
        val lowerLocal = lowerWorld - upperWorld
        return upperLocal to lowerLocal
    }

    private fun distanceToSegment(p: Pt, a: Pt, b: Pt): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lengthSq = dx * dx + dy * dy
        if (lengthSq < 1e-6f) return hypot(p.x - a.x, p.y - a.y)
        val u = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lengthSq).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + u * dx), p.y - (a.y + u * dy))
    }

    fun angleOf(from: Pt, to: Pt): Float = Math.toDegrees(atan2((to.y - from.y).toDouble(), (to.x - from.x).toDouble())).toFloat()

    fun setAngle(instance: XmlNode, i: Int, value: Float, t: Float,
                 snap: ClosedFloatingPointRange<Float>): XmlNode = write(instance, i, t, snap, angle = value)
}

/** Named bone poses for one project layer, kept across sessions. */
internal class RigPoseStore(context: Context) {
    private val prefs = context.getSharedPreferences("puppet_poses", Context.MODE_PRIVATE)

    private fun key(projectId: String, layerId: Long) = "$projectId:$layerId"

    fun poses(projectId: String, layerId: Long): Map<String, List<Float>> {
        val text = prefs.getString(key(projectId, layerId), null) ?: return emptyMap()
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, List<Float>>()
        for (name in root.keys()) {
            val list = root.optJSONArray(name) ?: continue
            out[name] = List(list.length()) { list.optDouble(it, 0.0).toFloat() }
        }
        return out
    }

    fun save(projectId: String, layerId: Long, name: String, angles: List<Float>) {
        val all = LinkedHashMap(poses(projectId, layerId))
        all[name.take(24)] = angles
        write(projectId, layerId, all)
    }

    fun delete(projectId: String, layerId: Long, name: String) {
        val all = LinkedHashMap(poses(projectId, layerId))
        all.remove(name)
        write(projectId, layerId, all)
    }

    private fun write(projectId: String, layerId: Long, poses: Map<String, List<Float>>) {
        val root = JSONObject()
        for ((name, angles) in poses) root.put(name, JSONArray(angles))
        prefs.edit().putString(key(projectId, layerId), root.toString()).apply()
    }
}
