package app.absentmotion.editor

import app.absentmotion.model.*
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private fun Double.toVideoActionLong(fallback: Long = 0L): Long = when {
    isNaN() -> fallback
    this >= Long.MAX_VALUE.toDouble() -> Long.MAX_VALUE
    this <= Long.MIN_VALUE.toDouble() -> Long.MIN_VALUE
    else -> roundToLong()
}

private fun Int.plusVideoAction(delta: Long): Int =
    (toLong() + delta).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

private fun Int.minusVideoAction(delta: Long): Int =
    (toLong() - delta).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()


fun EditorState.addVideo(media: MediaDeclaration) {
    val layer = scene.videoLayer(media, frame) ?: return
    edit { it.add(layer, listOf(media)) }
    selectedId = layer.id; panel = EditorPanel.Tools; addOpen = false
}

fun Scene.videoLayer(media: MediaDeclaration, frame: Int): Layer? {
    if (media.width <= 0 || media.height <= 0 || media.duration <= 0) return null
    val document = this
    val turned = media.orientation == 90 || media.orientation == 270
    val w = if (turned) media.height else media.width
    val h = if (turned) media.width else media.height
    val atWidth = h.toLong() * document.width / w
    val fitted = if (atWidth <= document.height) document.width to atWidth.toInt()
        else (w.toLong() * document.height / h).toInt() to document.height
    val raw = if (turned) fitted.second to fitted.first else fitted
    val id = Layer.newId()
    val duration = (media.duration / 1000).toInt()
    var layer = Layer(XmlNode("shape", linkedMapOf("id" to "$id", "label" to media.title,
        "startTime" to "${document.frameStart(frame)}", "endTime" to "${document.endTimeFor(frame, duration)}",
        "fillType" to "media", "fillVideo" to media.uri, "outTime" to "$duration", "mediaFillMode" to "fill", "s" to ".rect")))
        .withTransform("location", document.width / 2f, document.height / 2f, 0f)
        .withProp("size", "vec2", raw.first / 2f, raw.second / 2f)
    if (media.orientation != 0) layer = layer.withTransform("rotation", media.orientation.toFloat())
    return layer
}

fun EditorState.retimeVideo(start: Boolean) {
    val layer = selected ?: return
    var newStart = if (start) timeMs else layer.startTime
    var newEnd = if (start) layer.endTime else scene.frameEnd(frame)
    if (newEnd.toLong() <= newStart.toLong()) return
    if (layer.node.child("speedMap")?.isKeyframed != true) {
        val sourceLength = (layer.endTime.toLong() - layer.startTime.toLong()).coerceAtLeast(0L)
        val timing = VideoTiming(layer)
        val span = timing.mediaMs(sourceLength.toDouble()) - timing.mediaMs(0.0)
        if (!span.isFinite() || span <= 0.0) return
        val longest = (span / SLOWEST_SPEED).toVideoActionLong(Long.MAX_VALUE).coerceAtLeast(1L)
        val shortest = ceil(span / FASTEST_SPEED).toVideoActionLong(1L).coerceAtLeast(1L)
        val duration = newEnd.toLong() - newStart.toLong()
        if (duration > longest) {
            if (start) newStart = newEnd.minusVideoAction(longest) else newEnd = newStart.plusVideoAction(longest)
        }
        if (newEnd.toLong() - newStart.toLong() < shortest) {
            if (start) newStart = newEnd.minusVideoAction(shortest) else newEnd = newStart.plusVideoAction(shortest)
        }
    }
    if (newEnd.toLong() <= newStart.toLong() || !scene.showsAnyFrame(newStart, newEnd)) return
    edit { it.update(layer.id) { current -> current.retimedVideo(newStart, newEnd) } }
}

fun EditorState.stretchEndToPlayhead() {
    val layer = selected ?: return
    val oldLength = layer.endTime.toLong() - layer.startTime.toLong()
    if (oldLength <= 0L) return
    var end = scene.frameEnd(frame)
    if (if (sampleMs < layer.endTime) end >= layer.endTime else end <= layer.endTime) return
    if (!layer.remapped && layer.node.child("speedMap")?.isKeyframed != true) {
        val timing = VideoTiming(layer)
        val span = timing.mediaMs(oldLength.toDouble()) - timing.mediaMs(0.0)
        if (!span.isFinite() || span <= 0.0) return
        val shortest = ceil(span / FASTEST_SPEED).toVideoActionLong(1L).coerceAtLeast(1L)
        val longest = (span / SLOWEST_SPEED).toVideoActionLong(Long.MAX_VALUE).coerceAtLeast(shortest)
        val available = (Int.MAX_VALUE.toLong() - layer.startTime.toLong()).coerceAtLeast(1L)
        val maxDuration = minOf(longest, available)
        if (maxDuration < shortest) return
        val requested = end.toLong() - layer.startTime.toLong()
        val duration = requested.coerceIn(shortest, maxDuration)
        end = layer.startTime.plusVideoAction(duration)
        if (end == layer.endTime) return
    }
    if (end.toLong() <= layer.startTime.toLong() || !scene.showsAnyFrame(layer.startTime, end)) return
    edit { it.update(layer.id) { current -> current.timeStretchedTo(end) } }
}

private val SpeedStops = floatArrayOf(0.1f, 0.2f, 0.25f, 0.3f, 0.4f, 0.5f, 0.6f, 0.75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f, 4f, 5f, 8f, 10f, 20f, 50f, 100f).toList()

fun EditorState.setVideoSpeed(value: Float, original: Layer) {
    if (selectedId != original.id || !value.isFinite() || value <= 0f || original.remapped) return
    // Magnetic: the slider lands on the usual speeds only.
    val speed = SpeedStops.minBy { kotlin.math.abs(kotlin.math.ln(it / value.coerceAtLeast(0.01f))) }.coerceIn(SLOWEST_SPEED, FASTEST_SPEED)
    val changed = if (original.mediaTimed) original.withNormalSpeed(speed) else original.withLayerSpeed(speed)
    if (!scene.showsAnyFrame(changed.startTime, changed.endTime)) return
    edit("video-speed") { it.update(original.id) { changed } }
}

fun EditorState.applySpeedCurve(points: List<CurvePoint>?) {
    val layer = selected ?: return
    val localMs = (sampleMs.toLong() - layer.startTime.toLong()).toDouble()
    val media = VideoTiming(layer).mediaMs(localMs)
    val inside = sampleMs in layer.startTime..layer.endTime
    val changed = layer.withSpeedCurve(points)
    if (!scene.showsAnyFrame(changed.startTime, changed.endTime)) return
    edit { it.update(layer.id) { current -> current.withSpeedCurve(points) } }
    val after = selected ?: return
    if (inside) {
        val projectMs = after.startTime.toDouble() + VideoTiming(after).localMs(media)
        val safeProjectMs = if (projectMs.isFinite()) projectMs.coerceIn(Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble()).toInt() else after.startTime
        frame = scene.frameAt(safeProjectMs).coerceIn(scene.frameAt(after.startTime), scene.frameAt(after.endTime))
    }
}

val EditorState.keyLayer: Layer? get() = selected?.let {
    if (keyTarget?.ref == SpeedRef) it.atVideoTime(sampleMs, scene.fps) else it
}

internal fun EditorState.editKeyValue(key: Any? = null, change: (Layer) -> Layer) {
    if (keyTarget?.ref != SpeedRef) { editSelected(key, change); return }
    editSelected(key) { original ->
        val changed = change(original.atVideoTime(sampleMs, scene.fps))
        original.withVideoSpeedMap(changed.node.child("speedMap") ?: XmlNode("speedMap", mapOf("value" to (changed.node["speed"] ?: "1"))))
    }
}

fun EditorState.freezeFrame(seconds: Float) {
    val layer = selected ?: return
    if (!seconds.isFinite() || seconds <= 0f) return
    val holdMs = (seconds.toDouble() * 1000.0).coerceIn(100.0, 30_000.0).roundToInt()
    val frozen = layer.withFreezeFrame(sampleMs, holdMs, scene.fps) ?: return
    edit { it.update(layer.id) { frozen } }
}

fun EditorState.turnOnRemap() = editSelected { layer ->
    val timing = VideoTiming(layer)
    val keys = listOf(0.0, (layer.endTime.toLong() - layer.startTime.toLong()).coerceAtLeast(0L).toDouble()).mapIndexed { i, local ->
        XmlNode("kf", mapOf("t" to "$i", "v" to formatNumber((timing.mediaMs(local) / 1000).toFloat())))
    }
    layer.withElement(RemapRef, XmlNode("timeRemap", children = keys))
}

fun EditorState.turnOffRemap() = editSelected { layer ->
    layer.copy(node = layer.node.copy(children = layer.node.children.filterNot { it.name == "timeRemap" }))
}

fun EditorState.setRemapKeys(keys: List<Keyframe>, key: Any? = null) = editSelected(key) { layer ->
    layer.withElement(RemapRef, (layer.node.child("timeRemap") ?: XmlNode("timeRemap")).withKeyframes(keys))
}

fun EditorState.reverseRemap() = editSelected { layer ->
    layer.node.child("timeRemap")?.let { layer.withElement(RemapRef, it.reversedInTime()) } ?: layer
}
