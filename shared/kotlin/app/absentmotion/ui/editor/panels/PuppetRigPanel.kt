package app.absentmotion.ui.editor.panels

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.absentmotion.R
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.LayerPoints
import app.absentmotion.editor.PuppetRig
import app.absentmotion.editor.RigPoseStore
import app.absentmotion.editor.shapeBox
import app.absentmotion.model.Layer
import app.absentmotion.model.Pt
import app.absentmotion.model.XmlNode
import app.absentmotion.model.formatFloats
import app.absentmotion.model.renderPuppetPins
import app.absentmotion.model.withEffect
import app.absentmotion.model.withEffectProperty
import app.absentmotion.ui.theme.Am

/**
 * Preview handles for the alpha rig: every bone tip is draggable, bones are
 * drawn from parent to child, and a drag bends the chain (IK) or turns one bone.
 */
internal fun rigPoints(
    state: EditorState,
    layer: Layer,
    index: Int,
    instance: XmlNode,
    selected: Int?,
    onSelect: (Int) -> Unit,
    ik: Boolean,
): LayerPoints {
    val t = layer.at(state.timeMs, state.scene.fps).t
    val bones = PuppetRig.bones(instance, t)
    val pins = instance.renderPuppetPins(t, state.timeMs)
    return LayerPoints(
        points = bones.map { it.tip },
        selected = selected ?: -1,
        lines = bones.mapNotNull { bone -> bone.parent.takeIf { it >= 0 }?.let { it to bone.index } },
        pick = { onSelect(it) },
        move = { i, to ->
            state.editSelected("puppet-rig-$i") { current ->
                current.withEffect(index) { effect ->
                    var next = effect
                    val start = PuppetRig.bones(next, current.t)
                    if (i !in start.indices) return@withEffect next
                    val steps = ArrayList<Pair<Int, Float>>()
                    if (ik && start.size >= 2) {
                        val upper = start[start.size - 2]
                        val lower = start[start.size - 1]
                        val dx = to.x - upper.world.x
                        val dy = to.y - upper.world.y
                        val d = kotlin.math.hypot(dx, dy)
                            .coerceIn(kotlin.math.abs(upper.length - lower.length) + 0.01f, upper.length + lower.length - 0.01f)
                        val base = PuppetRig.angleOf(upper.world, to)
                        val cosA = ((upper.length * upper.length + d * d - lower.length * lower.length) / (2f * upper.length * d)).coerceIn(-1f, 1f)
                        val bend = Math.toDegrees(kotlin.math.acos(cosA.toDouble())).toFloat()
                        steps += start.size - 2 to (base - bend - (start.getOrNull(upper.parent)?.worldAngle ?: 0f))
                    } else {
                        steps += i to (PuppetRig.angleOf(start[i].world, to) - (start.getOrNull(start[i].parent)?.worldAngle ?: 0f))
                    }
                    for ((boneIndex, wanted) in steps) {
                        val now = PuppetRig.bones(next, current.t)
                        val bone = now.getOrNull(boneIndex) ?: continue
                        val delta = wanted - bone.angle
                        if (delta == 0f) continue
                        next = PuppetRig.setAngle(next, boneIndex, wanted, current.t, current.snap)
                        val affected = PuppetRig.descendants(now, boneIndex)
                        for (p in pins) {
                            val n = "${p.number}".toIntOrNull() ?: continue
                            if (PuppetRig.pinBoneOf(next, n, current.t) !in affected) continue
                            val weight = PuppetRig.pinWeightOf(next, n, current.t)
                            val moved = PuppetRig.turned(p.at, bone, delta, weight)
                            next = next.withEffectProperty(p.name, "vec2", formatFloats(floatArrayOf(moved.x, moved.y)), current.t, current.snap)
                        }
                        if (ik && boneIndex == now.size - 2) {
                            val after = PuppetRig.bones(next, current.t)
                            val lower = after.getOrNull(boneIndex + 1) ?: continue
                            steps += boneIndex + 1 to (PuppetRig.angleOf(lower.world, to) - lower.worldAngle + lower.angle)
                        }
                    }
                    next
                }
            }
        },
    )
}

@Composable
internal fun RigSection(
    state: EditorState,
    layer: Layer,
    index: Int,
    instance: XmlNode,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    ik: Boolean,
    onIk: (Boolean) -> Unit,
) {
    if (app.absentmotion.platform.SafeMode.active) {
        Text(
            stringResource(R.string.safe_mode_feature_off),
            Modifier.padding(horizontal = 10.dp, vertical = 8.dp), color = Am.Accent, fontSize = 12.sp, lineHeight = 16.sp,
        )
        return
    }
    val context = LocalContext.current
    val t = layer.at(state.timeMs, state.scene.fps).t
    val bones = PuppetRig.bones(instance, t)
    val store = remember { RigPoseStore(context) }
    var poses by remember(layer.id) { mutableStateOf(store.poses(state.projectId, layer.id)) }
    fun edit(key: String, change: (XmlNode, Float, ClosedFloatingPointRange<Float>) -> XmlNode) =
        state.editSelected(key) { current -> current.withEffect(index) { change(it, current.t, current.snap) } }
    @Composable fun capsule(text: String, on: Boolean = false, action: () -> Unit) {
        Box(
            Modifier.height(32.dp).clip(RoundedCornerShape(16.dp)).background(if (on) Am.Accent else Am.Button)
                .clickable(onClick = action).padding(horizontal = 10.dp),
            Alignment.Center,
        ) { Text(text, color = if (on) Am.OnAccent else Am.OnDark, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(
            stringResource(R.string.puppet_rig_warning),
            color = Am.Accent, fontSize = 11.sp, lineHeight = 15.sp,
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            capsule(stringResource(R.string.puppet_rig_autorig), action = {
                val box = layer.shapeBox() ?: floatArrayOf(-100f, -100f, 100f, 100f)
                val pins = instance.renderPuppetPins(t, state.timeMs).mapNotNull { p -> "${p.number}".toIntOrNull()?.let { it to p.at } }
                edit("puppet-autorig") { effect, at, snap -> PuppetRig.autoRig(effect, box, pins, at, snap) }
                onSelect(0)
            })
            capsule(stringResource(R.string.puppet_rig_ik), on = ik, action = { onIk(!ik) })
            if (bones.isNotEmpty()) capsule(stringResource(R.string.puppet_rig_clear), action = {
                edit("puppet-rig-clear") { effect, at, snap -> PuppetRig.clear(effect, at, snap) }
                onSelect(null)
            })
        }
        Spacer(Modifier.height(6.dp))
        bones.forEach { bone ->
            val chosen = bone.index == selected
            Row(
                Modifier.fillMaxWidth().height(40.dp).clip(PanelShape).background(if (chosen) Am.FieldHi else Am.Field)
                    .clickable { onSelect(if (chosen) null else bone.index) }.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.puppet_rig_bone, "${bone.index + 1}"), Modifier.weight(1f), color = if (chosen) Am.Accent else Am.OnDark, fontSize = 12.sp)
                Text("${Math.round(bone.worldAngle)}°", color = Am.OnDark, fontSize = 12.sp)
                Spacer(Modifier.width(8.dp))
                Text("${Math.round(bone.length)}", color = Am.Caption, fontSize = 11.sp)
            }
        }
        if (bones.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                capsule(stringResource(R.string.puppet_save_pose), action = {
                    val name = "Pose ${poses.size + 1}"
                    store.save(state.projectId, layer.id, name, bones.map { it.angle })
                    poses = store.poses(state.projectId, layer.id)
                })
                for ((name, angles) in poses) {
                    capsule(name, action = {
                        edit("puppet-pose-$name") { effect, at, snap ->
                            var next = effect
                            for ((boneIndex, wanted) in angles.withIndex()) {
                                val now = PuppetRig.bones(next, at)
                                val bone = now.getOrNull(boneIndex) ?: continue
                                val delta = wanted - bone.angle
                                if (delta == 0f) continue
                                next = PuppetRig.setAngle(next, boneIndex, wanted, at, snap)
                                val affected = PuppetRig.descendants(now, boneIndex)
                                for (p in instance.renderPuppetPins(at, state.timeMs)) {
                                    val n = "${p.number}".toIntOrNull() ?: continue
                                    if (PuppetRig.pinBoneOf(next, n, at) !in affected) continue
                                    val weight = PuppetRig.pinWeightOf(next, n, at)
                                    val moved = PuppetRig.turned(p.at, bone, delta, weight)
                                    next = next.withEffectProperty(p.name, "vec2", formatFloats(floatArrayOf(moved.x, moved.y)), at, snap)
                                }
                            }
                            next
                        }
                    })
                }
            }
        }
    }
}
