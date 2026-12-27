package app.absentmotion.editor

import app.absentmotion.model.finiteFloat
import app.absentmotion.audio.AUDIO_FX_TAG
import app.absentmotion.library.PresetStore
import app.absentmotion.library.SavedPreset
import app.absentmotion.model.Layer
import app.absentmotion.model.MotionSlot
import app.absentmotion.model.effects
import app.absentmotion.model.motion
import app.absentmotion.model.Scene
import app.absentmotion.model.VideoTiming
import app.absentmotion.model.XmlNode
import app.absentmotion.model.isKeyframed
import app.absentmotion.model.keyframes
import app.absentmotion.model.withKeyframes
import app.absentmotion.model.withVideoSpeedMap
import app.absentmotion.R
import app.absentmotion.i18n.AppText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val STYLED = setOf("shape", "text", "drawing", "embedScene")
private val STROKED = setOf("shape", "text")
private val MOVING = listOf("scale", "location", "rotation", "tilt", "skew", "pivot")

fun canSavePreset(layer: Layer): Boolean {
    val n = layer.node
    val transform = n.child("transform")
    fun XmlNode?.plain(one: Float) = this == null || (!isKeyframed && this["value"]?.finiteFloat().let { it == null || it == one })
    return n.children.any { it.name in setOf("path-stroke", "border", "shadow", "effect") } || n.child(AUDIO_FX_TAG)?.children?.isNotEmpty() == true ||
        (n["blending"] ?: "normal") != "normal" || !transform?.child("opacity").plain(1f) ||
        MOVING.any { transform?.child(it)?.isKeyframed == true } ||
        !n.child("gain").plain(1f) || !n.child("speedMap").plain(1f) || (n["speed"]?.finiteFloat() ?: 1f) != 1f ||
        (n["font"] ?: "") != "" || (n["size"]?.finiteFloat() ?: 18f) != 18f || (n["align"] ?: "left") != "left"
}

fun presetTitle(layer: Layer, taken: Collection<String>, numbered: (Int) -> String = { AppText.get(R.string.preset_numbered, "$it") }): String =
    layer.label.takeIf { it.isNotBlank() } ?: (1..1000).map(numbered).firstOrNull { it !in taken } ?: numbered(1)

fun presetScene(scene: Scene, layer: Layer, title: String): Scene {
    val parent = layer.node["parent"]?.toLongOrNull()
    val flat = if (parent == null) layer else scene.unparentChildrenOf(setOf(parent)).layer(layer.id) ?: layer
    val base = Scene.create(title, scene.width, scene.height, 30, 0)
    return Scene(base.node.with("type", "preset").with("ffver", "107")).add(flat.withHidden(false))
}

suspend fun EditorState.savePreset(store: PresetStore): SavedPreset? {
    val layer = selected?.takeIf { canSavePreset(it) } ?: return null
    val scene = scene
    return withContext(Dispatchers.IO) { store.load(store.save(presetScene(scene, layer, presetTitle(layer, store.list().map { it.title })))) }
}

fun EditorState.applyPreset(preset: SavedPreset) {
    val id = selectedId ?: return
    val targetScene = scene
    val from = targetScene.layer(id)?.let { preset.layerFor(it.kind) } ?: preset.layer ?: return
    edit { s -> s.update(id) { applyPreset(it, from, preset.id, preset.scene.width, preset.scene.height, targetScene.width, targetScene.height) } }
}

internal fun Scene.applyPresetToLayers(ids: Set<Long>, preset: Layer, presetId: String? = null): Scene =
    layers.filter { it.id in ids }.fold(this) { scene, layer -> scene.update(layer.id) { applyPreset(it, preset, presetId) } }

internal fun Scene.applyPresetToLayers(ids: Set<Long>, preset: SavedPreset): Scene =
    layers.filter { it.id in ids }.fold(this) { scene, layer ->
        val from = preset.layerFor(layer.kind) ?: return@fold scene
        scene.update(layer.id) { applyPreset(it, from, preset.id, preset.scene.width, preset.scene.height, width, height) }
    }

fun applyPreset(target: Layer, preset: Layer, presetId: String? = null, sourceWidth: Int = 0, sourceHeight: Int = 0, targetWidth: Int = 0, targetHeight: Int = 0): Layer {
    val retimed = target.withPresetSpeed(preset)
    val assetScale = preset.assetScaleFor(target)
    val p = if (sourceWidth > 0 && sourceHeight > 0 && targetWidth > 0 && targetHeight > 0)
        preset.node.adaptPresetGeometry(sourceWidth, sourceHeight, targetWidth, targetHeight, assetScale.first, assetScale.second)
    else preset.node
    var n = retimed.node
    if (retimed.kind in STYLED) {
        n = n.replaced(setOf("border", "shadow") + if (retimed.kind in STROKED && preset.kind in STROKED) setOf("path-stroke") else emptySet(), p)
            .with("blending", p["blending"]).withTransformPart("opacity", p.child("transform")?.child("opacity"))
    }
    if (retimed.kind != "audio") {
        for (name in MOVING) p.child("transform")?.child(name)?.takeIf { it.isKeyframed }?.let { n = n.withTransformPart(name, it) }
        n = n.replaced(setOf("effect"), p)
    }
    if (retimed.kind == "text" && preset.kind == "text") for (a in listOf("size", "align", "font")) n = n.with(a, p[a])
    if ((retimed.kind == "audio" || retimed.mediaFill?.video == true) && (preset.kind == "audio" || preset.mediaFill?.video == true)) n = n.replaced(setOf("gain", AUDIO_FX_TAG), p)
    var applied = retimed.copy(node = n.with("presetId", presetId ?: n["presetId"]))
    for (slot in MotionSlot.entries) if (applied.motion(slot) != null && !applied.hasMotionParts(slot)) applied = applied.copy(node = applied.node.with(slot.attr, null))
    return applied
}

/**
 * Rebase pixel-space preset styling and animated positions from the authoring
 * canvas to the destination canvas. Position follows each axis; stroke and
 * shadow thickness use a uniform geometric-mean scale to avoid distortion.
 */
private fun XmlNode.adaptPresetGeometry(sw: Int, sh: Int, tw: Int, th: Int, assetScaleX: Float, assetScaleY: Float): XmlNode {
    val sx = tw.toFloat() / sw
    val sy = th.toFloat() / sh
    val uniform = kotlin.math.sqrt(sx * sy)
    fun multiply(text: String?, factor: Float): String? {
        val parts = text?.split(',') ?: return null
        val values = parts.map { it.trim().toFloatOrNull() ?: return text }
        if (values.any { !it.isFinite() }) return text
        return values.map { it * factor }.joinToString(",")
    }
    fun location(node: XmlNode): XmlNode {
        fun map(text: String?): String? {
            val parts = text?.split(',') ?: return null
            val values = parts.map { it.trim().toFloatOrNull() ?: return text }
            if (values.size < 2 || values.any { !it.isFinite() }) return text
            return values.mapIndexed { i, v -> v * when (i) { 0 -> sx; 1 -> sy; else -> uniform } }.joinToString(",")
        }
        val attrs = node[ "value" ]?.let { node.attrs + ("value" to (map(it) ?: it)) } ?: node.attrs
        return node.copy(attrs = attrs, children = node.children.map { key ->
            if (key.name == "kf") key.with("v", map(key["v"]) ?: key["v"]) else key
        })
    }
    val tr = child("transform")?.let { transform ->
        val scale = transform.child("scale")?.let { node ->
            fun mapScale(text: String?): String? {
                val values = text?.split(',')?.map { it.trim().toFloatOrNull() } ?: return null
                if (values.size < 2 || values.any { it == null || !it.isFinite() }) return text
                return values.mapIndexed { i, v -> v!! * if (i == 0) assetScaleX else if (i == 1) assetScaleY else 1f }.joinToString(",")
            }
            val attrs = node["value"]?.let { node.attrs + ("value" to (mapScale(it) ?: it)) } ?: node.attrs
            node.copy(attrs = attrs, children = node.children.map { key ->
                if (key.name == "kf") key.with("v", mapScale(key["v"]) ?: key["v"]) else key
            })
        }
        transform.withChild("location", transform.child("location")?.let(::location)).withChild("scale", scale)
    }
    var result = withChild("transform", tr)
    for (tag in listOf("border", "shadow", "path-stroke")) {
        result = result.copy(children = result.children.map { style ->
            if (style.name != tag) style else style.copy(children = style.children.map { part ->
                if (part.name == "size" || part.name == "offset") {
                    val factor = if (part.name == "offset") null else uniform
                    fun adapt(text: String?): String? {
                        if (factor != null) return multiply(text, factor)
                        val values = text?.split(',')?.map { it.trim().toFloatOrNull() } ?: return null
                        if (values.size < 2 || values.any { it == null || !it.isFinite() }) return text
                        return values.mapIndexed { i, value -> value!! * if (i == 0) sx else if (i == 1) sy else uniform }.joinToString(",")
                    }
                    val attrs = part["value"]?.let { part.attrs + ("value" to (adapt(it) ?: it)) } ?: part.attrs
                    part.copy(attrs = attrs, children = part.children.map { key ->
                        if (key.name == "kf") key.with("v", adapt(key["v"]) ?: key["v"]) else key
                    })
                } else part
            })
        })
    }
    val textSize = result["size"]?.finiteFloat()?.times(uniform)
    return if (textSize != null && textSize.isFinite()) result.with("size", textSize.toString()) else result
}

private fun Layer.assetScaleFor(target: Layer): Pair<Float, Float> {
    fun size(layer: Layer): List<Float>? = layer.node.children
        .firstOrNull { it.name == "property" && it["name"] == "size" }?.get("value")
        ?.split(',')?.map { it.trim().toFloatOrNull() ?: return null }
        ?.takeIf { it.size >= 2 && it[0] > 0f && it[1] > 0f && it.all { value -> value.isFinite() } }
    val from = size(this) ?: return 1f to 1f
    val to = size(target) ?: return 1f to 1f
    return (from[0] / to[0]).coerceIn(0.01f, 100f) to (from[1] / to[1]).coerceIn(0.01f, 100f)
}

private fun Layer.hasMotionParts(slot: MotionSlot): Boolean = effects.any { it["gen"] == slot.xml } ||
    node.child("transform")?.children.orEmpty().any { part -> part.keyframes.any { it.gen == slot.xml } }

private fun XmlNode.replaced(names: Set<String>, from: XmlNode): XmlNode {
    val at = children.indexOfFirst { it.name in names }.takeIf { it >= 0 } ?: children.size
    val kept = children.filter { it.name !in names }
    return copy(children = kept.take(at) + from.children.filter { it.name in names } + kept.drop(at))
}

private fun XmlNode.withTransformPart(name: String, part: XmlNode?): XmlNode {
    val next = (child("transform") ?: XmlNode("transform")).withChild(name, part)
    return withChild("transform", next.takeIf { it.children.isNotEmpty() || it.attrs.isNotEmpty() })
}

private fun Layer.withPresetSpeed(preset: Layer): Layer {
    fun domain(layer: Layer) = if (layer.kind == "audio" || layer.mediaFill?.video == true) "media" else layer.kind
    if (domain(this) != domain(preset)) return this
    fun speedOf(l: Layer) = l.node.child("speedMap") ?: XmlNode("speedMap", mapOf("value" to (l.node["speed"] ?: "1")))
    val map = speedOf(preset)
    if (kind == "embedScene" && map.isKeyframed) return this
    val own = speedOf(this)
    if (!map.isKeyframed && !own.isKeyframed && own["value"]?.finiteFloat() == map["value"]?.finiteFloat()) return this
    fun range(l: Layer) = VideoTiming(l).let { it.mediaMs(0.0) to it.mediaMs((l.endTime - l.startTime).toDouble()) }
    val (from, to) = range(preset)
    val (start, end) = range(this)
    val stretch = (end - start) / (to - from).coerceAtLeast(1e-6)
    return withVideoSpeedMap(if (map.isKeyframed) map.withKeyframes(map.keyframes.map { it.copy(t = ((start + (it.t / 1e6 - from) * stretch) * 1e6).toFloat()) }) else map)
}
