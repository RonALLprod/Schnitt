package app.absentmotion.ui.editor.panels

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import app.absentmotion.ui.editor.DeskTip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import app.absentmotion.R
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.KeypadField
import app.absentmotion.editor.KeypadRequest
import app.absentmotion.editor.LayerPoints
import app.absentmotion.effects.EffectDefinition
import app.absentmotion.effects.EffectParam
import app.absentmotion.model.Layer
import app.absentmotion.model.MAX_PINS
import app.absentmotion.model.Pt
import app.absentmotion.model.Scene
import app.absentmotion.model.PuppetBend
import app.absentmotion.model.PuppetPin
import app.absentmotion.model.XmlNode
import app.absentmotion.model.effectProperty
import app.absentmotion.model.effects
import app.absentmotion.model.finiteFloat
import app.absentmotion.model.formatFloats
import app.absentmotion.model.isKeyframed
import app.absentmotion.model.withKeyframeToggled
import app.absentmotion.model.puppetFalloff
import app.absentmotion.model.allPuppetPins
import app.absentmotion.model.puppetPins
import app.absentmotion.model.renderPuppetPins
import app.absentmotion.model.puppetOffset
import app.absentmotion.model.sways
import app.absentmotion.model.puppetNumber
import app.absentmotion.model.puppetMeshSource
import app.absentmotion.model.withPuppetPin
import app.absentmotion.model.valueAt
import app.absentmotion.model.withEffect
import app.absentmotion.model.withEffectProperty
import app.absentmotion.model.withoutPuppetPin
import app.absentmotion.ui.editor.ChromeIcons
import app.absentmotion.ui.editor.PanelIcons
import app.absentmotion.ui.editor.SelectionIcons
import app.absentmotion.ui.theme.Am
import app.absentmotion.ui.HoldName

internal const val TEXT_PATH_ID = "absent.textpath"
internal const val PUPPET_ID = "absent.puppet"

private fun XmlNode.point(param: EffectParam, t: Float): Pt =
    (effectProperty(param.id)?.valueAt(t) ?: param.missingDefault).split(',').map { it.trim().finiteFloat() ?: 0f }.let { Pt(it.getOrElse(0) { 0f }, it.getOrElse(1) { 0f }) }

private fun XmlNode.number(param: EffectParam, t: Float): Float = (effectProperty(param.id)?.valueAt(t) ?: param.missingDefault).finiteFloat() ?: 0f

internal fun arcGuide(a: Pt, b: Pt, c: Pt, d: Pt, steps: Int = 48): List<Pt> = List(steps + 1) { i ->
    val t = i.toFloat() / steps
    val u = 1 - t
    Pt(u * u * u * a.x + 3 * u * u * t * b.x + 3 * u * t * t * c.x + t * t * t * d.x, u * u * u * a.y + 3 * u * u * t * b.y + 3 * u * t * t * c.y + t * t * t * d.y)
}

internal fun circleGuide(c: Pt, r: Float, steps: Int = 72): List<Pt> = List(steps + 1) { i ->
    val angle = 2 * Math.PI * i / steps
    Pt(c.x + r * kotlin.math.cos(angle).toFloat(), c.y + r * kotlin.math.sin(angle).toFloat())
}

internal fun textPathPoints(state: EditorState, layer: Layer, index: Int, instance: XmlNode, definition: EffectDefinition, active: EffectParam?, select: (EffectParam) -> Unit): LayerPoints? {
    fun param(id: String) = definition.params.firstOrNull { it.id == id }
    fun setPoint(p: EffectParam, to: Pt) = state.editSelected("effect-$index-${p.id}") { current ->
        current.withEffect(index) { it.withEffectProperty(p.id, p.type, formatFloats(floatArrayOf(to.x.coerceIn(p.min, p.max), to.y.coerceIn(p.min, p.max))), current.t, current.snap) }
    }
    val arc = listOf("start", "control1", "control2", "end").mapNotNull(::param).filter { definition.shown(it, instance, layer.t) }
    if (arc.size == 4) {
        val (a, b, c, d) = arc.map { instance.point(it, layer.t) }
        return LayerPoints(listOf(a, b, c, d), arc.indexOf(active), lines = listOf(0 to 1, 3 to 2), guide = arcGuide(a, b, c, d), pick = { select(arc[it]) }) { i, to -> setPoint(arc[i], to) }
    }
    val center = param("center")?.takeIf { definition.shown(it, instance, layer.t) } ?: return null
    val radius = param("radius") ?: return null
    val c = instance.point(center, layer.t)
    val r = kotlin.math.abs(instance.number(radius, layer.t))
    val chosen = when (active) { center -> 0; radius -> 1; else -> -1 }
    return LayerPoints(listOf(c, Pt(c.x, c.y - r)), chosen, lines = listOf(0 to 1), guide = circleGuide(c, r), pick = { select(if (it == 0) center else radius) }) { i, to ->
        if (i == 0) setPoint(center, to)
        else state.editSelected("effect-$index-radius") { current ->
            val now = current.effects.getOrNull(index)?.point(center, current.t) ?: c
            val value = to.distanceTo(now).coerceIn(radius.min, radius.max)
            current.withEffect(index) { it.withEffectProperty(radius.id, radius.type, formatFloats(floatArrayOf(value)), current.t, current.snap) }
        }
    }
}

internal fun Scene.missesPathBelow(layer: Layer, instance: XmlNode): Boolean {
    if ((instance.effectProperty("shape")?.valueAt(layer.t)?.finiteFloat() ?: 0f).roundToInt() != 2) return false
    val list = layers
    val index = list.indexOfFirst { it.id == layer.id }
    if (index < 0) return false
    val pinned = layer.node["pathLayer"]?.toLongOrNull()?.takeIf { it != layer.id }?.let { id -> list.firstOrNull { it.id == id } }
    val below = pinned ?: list.getOrNull(index - 1)
    return below == null || below.kind in setOf("nullobj", "camera", "audio")
}

@Composable
internal fun TextPathHint(state: EditorState, layer: Layer, instance: XmlNode) {
    if (!state.scene.missesPathBelow(layer, instance)) return
    Text(stringResource(R.string.textpath_nothing_below), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = Am.Caption, fontSize = 12.sp, lineHeight = 15.sp)
}

private fun EditorState.movePin(index: Int, pin: PuppetPin, to: Pt, key: Any?) = editSelected(key) { current ->
    current.withEffect(index) { effect ->
        // Auto-key turns the first drag of a still pin into a keyframe so the
        // motion can be played back; later drags update that key.
        val prop = effect.effectProperty(pin.name)
        val keyed = if (puppetAutoKey && prop != null && !prop.isKeyframed)
            effect.copy(children = effect.children.map { if (it === prop) it.withKeyframeToggled(current.t, current.snap) else it })
        else effect
        keyed.withEffectProperty(pin.name, "vec2", formatFloats(floatArrayOf(to.x, to.y)), current.t, current.snap)
    }
}

/** The deformed mesh as line segments, for the "show mesh" overlay: a rest-space grid pushed through the warp. */
internal fun puppetMeshOverlay(source: (Pt) -> Pt, pins: List<PuppetPin>, cells: Int = 8): List<Pair<Pt, Pt>> {
    if (pins.isEmpty()) return emptyList()
    val xs = pins.map { it.at.x } + pins.map { it.rest.x }
    val ys = pins.map { it.at.y } + pins.map { it.rest.y }
    val pad = 40f
    val left = xs.min() - pad; val right = xs.max() + pad
    val top = ys.min() - pad; val bottom = ys.max() + pad
    // We only have destination -> source, so invert it: nudge each point until it lands on the grid point.
    fun forward(q: Pt): Pt {
        var d = q
        repeat(6) {
            val s = source(d)
            d = Pt(d.x + (q.x - s.x), d.y + (q.y - s.y))
        }
        return d
    }
    val grid = List(cells + 1) { j -> List(cells + 1) { i ->
        forward(Pt(left + (right - left) * i / cells, top + (bottom - top) * j / cells))
    } }
    val segments = ArrayList<Pair<Pt, Pt>>(2 * cells * (cells + 1))
    for (j in 0..cells) for (i in 0..cells) {
        if (i < cells) segments += grid[j][i] to grid[j][i + 1]
        if (j < cells) segments += grid[j][i] to grid[j + 1][i]
    }
    return segments
}

internal fun puppetPoints(state: EditorState, layer: Layer, index: Int, instance: XmlNode, pin: String?, adding: Boolean, meshOverlay: Boolean,
                          onPin: (String?) -> Unit, onFull: () -> Unit): LayerPoints {
    val t = layer.at(state.timeMs, state.scene.fps).t
    val pins = instance.renderPuppetPins(t, state.timeMs)
    val mesh = instance.puppetNumber("density", t, 0f, 0f, 48f) > 0 || instance.puppetNumber("expansion", t, 0f, 0f, 500f) > 0 || pins.any { it.mode != 0 }
    val source: (Pt) -> Pt = if (mesh) { at -> puppetMeshSource(pins, instance.puppetFalloff(t), at) }
        else PuppetBend(pins, instance.puppetFalloff(t))::source
    val add: ((Pt) -> Unit)? = if (!adding) null else { at ->
        if (instance.allPuppetPins(layer.t).size >= MAX_PINS) onFull()
        else {
            var made: String? = null
            val rest = source(at)
            state.editSelected { current ->
                current.withEffect(index) { effect ->
                    val added = effect.withPuppetPin(at, rest)
                    val p = added.puppetPins(current.t).last()
                    made = p.name
                    val chain = added.puppetPins(current.t).takeWhile { it.name != p.name }.count { added.sways(it, current.t) }
                    val base = at - added.puppetOffset(p, t, state.timeMs, chain)
                    added.withEffectProperty(p.name, "vec2", formatFloats(floatArrayOf(base.x, base.y)), current.t, current.snap)
                }
            }
            onPin(made)
        }
    }
    return LayerPoints(pins.map { it.at }, pins.indexOfFirst { it.name == pin }, pick = { onPin(pins[it].name) }, tap = add, source = source,
        mesh = if (meshOverlay) puppetMeshOverlay(source, pins) else emptyList()) { i, to ->
        pins.getOrNull(i)?.let { p ->
            val chain = pins.take(i).count { instance.sways(it, t) }
            val offset = instance.puppetOffset(p, t, state.timeMs, chain)
            state.movePin(index, p, to - offset, "puppet-$index-${p.name}")
        }
    }
}

@Composable
private fun PinTool(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, description, Modifier.size(20.dp), tint = when { active -> Am.Accent; enabled -> Am.OnDark; else -> Am.Caption })
    }
}

@Composable
internal fun PuppetSection(state: EditorState, layer: Layer, index: Int, instance: XmlNode, pin: String?, field: String, onField: (String) -> Unit, adding: Boolean,
                           meshOverlay: Boolean, onMesh: (Boolean) -> Unit, onPin: (String?) -> Unit, onAdding: (Boolean) -> Unit) {
    val all = instance.allPuppetPins(layer.t)
    val pins = all.take(MAX_PINS)
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).fillMaxHeight().clip(PanelShape).background(if (adding) PanelDark else Am.Button).toggleable(adding, role = Role.Switch, onValueChange = onAdding), contentAlignment = Alignment.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PanelIcon(PanelIcons.Pin, if (adding) Am.Accent else Am.OnDark, size = 18.dp)
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.puppet_add_pins), color = if (adding) Am.Accent else Am.OnDark, fontSize = 13.sp, maxLines = 1)
            }
        }
    }
    if (pins.isNotEmpty()) {
        // Pin tools: step through the pins, copy the selected one, and the pose
        // actions that mirror the whole layout or reset every pin, each undoable.
        val chosen = pins.indexOfFirst { it.name == pin }
        fun cycle(step: Int) = pins[if (chosen < 0) (if (step < 0) pins.size - 1 else 0) else ((chosen + step) % pins.size + pins.size) % pins.size].name
        fun pose(change: (PuppetPin) -> Pt) = state.editSelected("puppet-pose") { current ->
            current.withEffect(index) { effect ->
                pins.fold(effect) { acc, p ->
                    val to = change(p)
                    acc.withEffectProperty(p.name, "vec2", formatFloats(floatArrayOf(to.x, to.y)), current.t, current.snap)
                }
            }
        }
        fun duplicate(p: PuppetPin) {
            if (all.size >= MAX_PINS) return
            var made: String? = null
            state.editSelected("puppet-duplicate") { current ->
                current.withEffect(index) { effect ->
                    val added = effect.withPuppetPin(p.at + Pt(16f, 16f), p.rest + Pt(16f, 16f))
                    val copy = added.puppetPins(current.t).last()
                    made = copy.name
                    var next = added
                    for (base in listOf("pinMode", "pinRotation", "pinScale", "pinRadius", "pinExtent", "swayPin")) {
                        val value = effect.effectProperty("$base${p.number}")?.valueAt(current.t) ?: continue
                        next = next.withEffectProperty("$base${copy.number}", "float", value, current.t, current.snap)
                    }
                    next
                }
            }
            onPin(made)
        }
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            PinTool(SelectionIcons.Previous, stringResource(R.string.puppet_previous_pin), pins.size > 1) { onPin(cycle(-1)) }
            PinTool(SelectionIcons.Next, stringResource(R.string.puppet_next_pin), pins.size > 1) { onPin(cycle(1)) }
            PinTool(ChromeIcons.Duplicate, stringResource(R.string.puppet_duplicate_pin), chosen >= 0) { duplicate(pins[chosen]) }
            PinTool(ChromeIcons.Copy, stringResource(R.string.puppet_mirror_pose)) { pose { Pt(-it.at.x, it.at.y) }; onPin(null) }
            PinTool(ChromeIcons.Undo, stringResource(R.string.puppet_reset_pose)) { pose { it.rest }; onPin(null) }
            PinTool(PanelIcons.Keyframe, stringResource(R.string.puppet_auto_key), active = state.puppetAutoKey) { state.puppetAutoKey = !state.puppetAutoKey }
        }
        Row(Modifier.fillMaxWidth().height(44.dp).toggleable(meshOverlay, role = Role.Switch) { onMesh(it) }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.puppet_show_mesh), color = if (meshOverlay) Am.Accent else Am.OnDark, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            Text(stringResource(if (meshOverlay) R.string.puppet_sway_on else R.string.puppet_sway_off), color = if (meshOverlay) Am.Accent else Am.Caption, fontSize = 13.sp)
        }
    }
    if (pins.isEmpty() || adding) Text(stringResource(R.string.puppet_pins_hint), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = Am.Caption, fontSize = 12.sp, lineHeight = 15.sp)
    if (all.size > MAX_PINS) Text(stringResource(R.string.puppet_pins_full, "$MAX_PINS"), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = Am.Caption, fontSize = 12.sp, lineHeight = 15.sp)
    for (p in pins) {
        val chosen = p.name == pin
        fun keypad(which: Int) {
            onPin(p.name)
            state.keypad = KeypadRequest(listOf(KeypadField("X", p.at.x), KeypadField("Y", p.at.y)), which) { v -> state.movePin(index, p, Pt(v[0], v[1]), null) }
        }
        val label = stringResource(R.string.puppet_pin_name, "${p.number}")
        Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 3.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            PropertyLabel(label, chosen, true, Modifier.width(75.dp).fillMaxHeight()) { onPin(if (chosen) null else p.name) }
            Spacer(Modifier.width(4.dp))
            ValueBox(formatFixed(p.at.x, 1), false, chosen, Modifier.weight(1f).fillMaxHeight(), 5.5f, true, { onPin(p.name) }) { keypad(0) }
            Spacer(Modifier.width(3.dp))
            ValueBox(formatFixed(p.at.y, 1), false, chosen, Modifier.weight(1f).fillMaxHeight(), 5.5f, true, { onPin(p.name) }) { keypad(1) }
            Box(Modifier.size(48.dp).clickable { state.movePin(index, p, p.rest, null) }, contentAlignment = Alignment.Center) {
                DeskTip("$label, ${stringResource(R.string.puppet_reset_pin)}") { Icon(ChromeIcons.Undo, "$label, ${stringResource(R.string.puppet_reset_pin)}", Modifier.size(20.dp), tint = Am.OnDark) }
                HoldName(stringResource(R.string.audiofx_reset))
            }
            Box(Modifier.size(48.dp).clickable {
                if (chosen) onPin(null)
                state.editSelected { current -> current.withEffect(index) { it.withoutPuppetPin(p.number) } }
            }, contentAlignment = Alignment.Center) {
                DeskTip("$label, ${stringResource(R.string.puppet_delete_pin)}") { Icon(ChromeIcons.Trash, "$label, ${stringResource(R.string.puppet_delete_pin)}", Modifier.size(20.dp), tint = Am.OnDark) }
                HoldName(stringResource(R.string.puppet_delete_pin))
            }
        }
        if (chosen) {
            val modes = listOf(
                stringResource(R.string.puppet_position),
                stringResource(R.string.puppet_bend),
                stringResource(R.string.puppet_stiff),
                stringResource(R.string.puppet_front),
                stringResource(R.string.crop_free),
            )
            Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.puppet_mode), Modifier.width(75.dp), color = Am.OnDark, fontSize = 12.sp)
                modes.forEachIndexed { mode, label ->
                    Box(Modifier.weight(1f).fillMaxHeight().padding(2.dp).clip(PanelShape).background(if (p.mode == mode) PanelDark else Am.Button).clickable {
                        state.editSelected { current -> current.withEffect(index) {
                            it.withEffectProperty("pinMode${p.number}", "float", "$mode", current.t, current.snap)
                        } }
                        onField("position")
                    }, contentAlignment = Alignment.Center) {
                        Text(label, color = if (p.mode == mode) Am.Accent else Am.OnDark, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
            val params = buildList {
                if (p.mode == PuppetPin.BEND || p.mode == PuppetPin.FREE) {
                    add(EffectParam("pinRotation${p.number}", stringResource(R.string.puppet_rotation), "angle", "0", -3600f, 3600f, 0.1f))
                    add(EffectParam("pinScale${p.number}", stringResource(R.string.puppet_scale), "float", "1", 0.05f, 10f, 0.01f, percent = true))
                }
                if (p.mode == PuppetPin.STIFF) {
                    add(EffectParam("pinRadius${p.number}", stringResource(R.string.shape_param_radius), "float", "40", 0f, 500f, 1f))
                }
                if (p.mode == PuppetPin.FRONT) {
                    add(EffectParam("pinExtent${p.number}", stringResource(R.string.puppet_extent), "float", "0", -500f, 500f, 1f))
                }
            }
            params.forEach { param ->
                val raw = instance.effectProperty(param.id)?.valueAt(layer.t) ?: param.default
                EffectNumbers(state, param, raw, true, field == param.id, { onField(param.id) }) { value, gesture ->
                    onField(param.id)
                    state.editSelected(if (gesture) "puppet-$index-${param.id}" else null) { current ->
                        current.withEffect(index) { it.withEffectProperty(param.id, "float", value, current.t, current.snap) }
                    }
                }
            }
            val swayName = "swayPin${p.number}"
            val sway = (instance.effectProperty(swayName)?.valueAt(layer.t)?.finiteFloat() ?: 0f) >= 0.5f
            Row(Modifier.fillMaxWidth().height(48.dp).toggleable(sway, role = Role.Switch) { enabled ->
                state.editSelected { current -> current.withEffect(index) {
                    it.withEffectProperty(swayName, "float", if (enabled) "1" else "0", current.t, current.snap)
                } }
            }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.puppet_sway_pin), color = if (sway) Am.Accent else Am.OnDark, fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                Text(stringResource(if (sway) R.string.puppet_sway_on else R.string.puppet_sway_off), color = if (sway) Am.Accent else Am.Caption, fontSize = 13.sp)
            }
        }
    }
}

@Composable
internal fun rememberPinsFull(): () -> Unit {
    val context = LocalContext.current
    val message = stringResource(R.string.puppet_pins_full, "$MAX_PINS")
    return { android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show() }
}
