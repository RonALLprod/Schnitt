package app.absentmotion.model

import androidx.annotation.StringRes
import app.absentmotion.R
import app.absentmotion.engine.NativeEngine
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sqrt
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private fun Double.toBoundedInt(fallback: Int = 0): Int = when {
    isNaN() -> fallback
    this >= Int.MAX_VALUE.toDouble() -> Int.MAX_VALUE
    this <= Int.MIN_VALUE.toDouble() -> Int.MIN_VALUE
    else -> roundToInt()
}

private fun Double.toBoundedLong(fallback: Long = 0L): Long = when {
    isNaN() -> fallback
    this >= Long.MAX_VALUE.toDouble() -> Long.MAX_VALUE
    this <= Long.MIN_VALUE.toDouble() -> Long.MIN_VALUE
    else -> roundToLong()
}

private fun saturatedAdd(a: Long, b: Long): Long = when {
    b > 0L && a > Long.MAX_VALUE - b -> Long.MAX_VALUE
    b < 0L && a < Long.MIN_VALUE - b -> Long.MIN_VALUE
    else -> a + b
}

private fun Int.plusBounded(delta: Long): Int =
    saturatedAdd(toLong(), delta).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()

val SpeedRef = PropRef(PropRef.Kind.Child, "speedMap")
val RemapRef = PropRef(PropRef.Kind.Child, "timeRemap")

val Layer.remapped: Boolean get() = node.child("timeRemap") != null

fun XmlNode.reversedInTime(): XmlNode {
    val keys = children.filter { it.name == "kf" && it["t"]?.toFloatOrNull() != null }.sortedBy { it["t"]!!.toFloat() }
    if (keys.size < 2) return this
    val flipped = keys.indices.map { j ->
        val source = keys[keys.lastIndex - j]
        val curve = if (j == 0) null else keys[keys.lastIndex - j + 1]["e"]?.let { Easing.parse(it).reversed()?.toString() ?: it }
        source.with("t", String.format(java.util.Locale.US, "%.6f", 1f - source["t"]!!.toFloat())).with("e", curve)
    }
    return copy(children = children.filter { it.name != "kf" } + flipped)
}

enum class RemapPreset(@StringRes val label: Int, val shape: List<Float>) {
    Normal(R.string.remap_preset_normal, listOf(0f, 1f)),
    Reverse(R.string.remap_preset_reverse, listOf(1f, 0f)),
    Scrub(R.string.remap_preset_scrub, listOf(0f, 4 / 7f, 2 / 7f, 5 / 7f, 1f)),
}

fun RemapPreset.keys(end: Float): List<Keyframe> = shape.mapIndexed { i, v -> Keyframe(i / shape.lastIndex.toFloat(), formatNumber(v * end)) }

fun List<Keyframe>.remapMoved(index: Int, t: Float, seconds: Float): List<Keyframe> {
    if (index !in indices) return this
    val x = if (index == 0 || index == lastIndex) this[index].t else {
        val lo = this[index - 1].t + CURVE_GAP
        val hi = this[index + 1].t - CURVE_GAP
        if (lo <= hi) t.coerceIn(lo, hi) else this[index].t
    }
    return toMutableList().also { it[index] = it[index].copy(t = x, v = formatNumber(seconds)) }
}

private const val MIN_SPEED = 0.00001
const val SLOWEST_SPEED = 0.05f
const val FASTEST_SPEED = 100f
const val SPEED_STEP = 0.05f

class VideoTiming(layer: Layer) {
    private data class Point(val media: Double, val speed: Double, val item: Double)
    private val origin = layer.mediaFill?.inTime?.toDouble() ?: layer.node["inTime"]?.finiteDouble() ?: 0.0
    private val points: List<Point>
    private val remap = layer.node.child("timeRemap")
    private val span = (layer.endTime.toLong() - layer.startTime.toLong()).toDouble().coerceAtLeast(1.0)

    private fun remapped(localMs: Double): Double? = remap?.let {
        val local = if (localMs.isFinite()) localMs else 0.0
        val progress = (local / span).coerceIn(-Float.MAX_VALUE.toDouble(), Float.MAX_VALUE.toDouble()).toFloat()
        val value = it.valueAt(progress)?.toDoubleOrNull()?.takeIf(Double::isFinite) ?: 0.0
        (value * 1000.0).takeIf(Double::isFinite) ?: 0.0
    }

    init {
        val map = layer.node.child("speedMap")
        val keys = map?.keyframes.orEmpty().distinctBy { it.t }.filter { it.v.toDoubleOrNull()?.isFinite() == true }
        val samples = mutableListOf<Pair<Double, Double>>()
        if (keys.isEmpty()) {
            samples += 0.0 to ((map?.get("value")?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: layer.node["speed"]?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 1.0).coerceIn(SLOWEST_SPEED.toDouble(), FASTEST_SPEED.toDouble()))
        } else {
            samples += keys.first().t.toDouble() / 1_000_000 to keys.first().v.toDouble().coerceIn(MIN_SPEED, FASTEST_SPEED.toDouble())
            for ((a, b) in keys.zipWithNext()) {
                val easing = Easing.parse(b.e)
                val mediaStart = a.t.toDouble()
                val mediaSpan = b.t.toDouble() - mediaStart
                val count = if (easing.isLinear) 1 else ceil(mediaSpan / 50_000_000.0).toInt().coerceIn(1, 250)
                val eased = if (easing.isLinear) null else NativeEngine.ease(easing.toString(), FloatArray(count) { (it + 1).toFloat() / count })
                for (i in 1..count) {
                    val u = i.toFloat() / count
                    val factor = (eased?.get(i - 1) ?: u).toDouble()
                    val value = a.v.toDouble() + (b.v.toDouble() - a.v.toDouble()) * factor
                    samples += (mediaStart + mediaSpan * u.toDouble()) / 1_000_000.0 to value.coerceIn(MIN_SPEED, FASTEST_SPEED.toDouble())
                }
            }
        }
        var item = 0.0
        points = samples.mapIndexed { i, (media, speed) ->
            if (i > 0) item += 2 * (media - samples[i - 1].first) / (speed + samples[i - 1].second)
            Point(media, speed, item)
        }
    }

    private fun itemAt(media: Double): Double {
        val first = points.first(); val last = points.last()
        if (media <= first.media) return first.item + (media - first.media) / first.speed
        if (media >= last.media) return last.item + (media - last.media) / last.speed
        val next = points.indexOfFirst { it.media > media }
        if (next <= 0) return first.item
        val a = points[next - 1]; val b = points[next]
        val itemSpan = b.item - a.item
        if (!itemSpan.isFinite() || itemSpan <= 1e-12) return a.item
        val acceleration = (b.speed - a.speed) / itemSpan
        val distance = media - a.media
        val radicand = (a.speed * a.speed + 2 * acceleration * distance).coerceAtLeast(0.0)
        val denominator = sqrt(radicand) + a.speed
        val time = if (abs(acceleration) < 1e-12 || denominator <= 1e-12) distance / a.speed else 2 * distance / denominator
        return (a.item + time).takeIf(Double::isFinite) ?: a.item
    }

    private fun mediaAt(item: Double): Double {
        val first = points.first(); val last = points.last()
        if (item <= first.item) return first.media + (item - first.item) * first.speed
        if (item >= last.item) return last.media + (item - last.item) * last.speed
        val next = points.indexOfFirst { it.item > item }
        if (next <= 0) return first.media
        val a = points[next - 1]; val b = points[next]
        val itemSpan = b.item - a.item
        if (!itemSpan.isFinite() || itemSpan <= 1e-12) return a.media
        val elapsed = item - a.item
        val mapped = a.media + a.speed * elapsed + (b.speed - a.speed) * elapsed * elapsed / (2 * itemSpan)
        return mapped.takeIf(Double::isFinite) ?: a.media
    }

    fun mediaMs(localMs: Double): Double {
        val local = if (localMs.isFinite()) localMs else 0.0
        val value = remapped(local) ?: mediaAt(itemAt(origin) + local)
        return value.takeIf(Double::isFinite) ?: origin
    }

    fun localMs(mediaMs: Double): Double {
        val media = if (mediaMs.isFinite()) mediaMs else origin
        if (remap == null) return (itemAt(media) - itemAt(origin)).takeIf(Double::isFinite) ?: 0.0
        return (0..400).asSequence()
            .map { span * it / 400.0 }
            .minByOrNull { abs(remapped(it)!! - media) } ?: 0.0
    }

    fun speed(localMs: Double): Float {
        val local = if (localMs.isFinite()) localMs else 0.0
        if (remap != null) {
            val at = local.coerceIn(1.0, maxOf(1.0, span - 1.0))
            val speed = abs(remapped(at + 1.0)!! - remapped(at - 1.0)!!) / 2.0
            return speed.takeIf(Double::isFinite)?.coerceAtMost(FASTEST_SPEED.toDouble())?.toFloat() ?: FASTEST_SPEED
        }
        val item = itemAt(origin) + local
        if (item <= points.first().item) return points.first().speed.toFloat()
        if (item >= points.last().item) return points.last().speed.toFloat()
        val next = points.indexOfFirst { it.item > item }
        if (next <= 0) return points.first().speed.toFloat()
        val a = points[next - 1]; val b = points[next]
        val itemSpan = b.item - a.item
        if (!itemSpan.isFinite() || itemSpan <= 1e-12) return b.speed.toFloat()
        val value = a.speed + (b.speed - a.speed) * (item - a.item) / itemSpan
        return value.takeIf(Double::isFinite)?.coerceIn(MIN_SPEED, FASTEST_SPEED.toDouble())?.toFloat()
            ?: a.speed.toFloat()
    }
}

private class NodeKey(val node: XmlNode) {
    override fun equals(other: Any?) = other is NodeKey && other.node === node
    override fun hashCode() = System.identityHashCode(node)
}

private val timings = object : LinkedHashMap<NodeKey, VideoTiming>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<NodeKey, VideoTiming>) = size > 64
}

val Layer.videoTiming: VideoTiming
    get() = NodeKey(node).let { key -> synchronized(timings) { timings[key] } ?: VideoTiming(this).also { made -> synchronized(timings) { timings[key] = made } } }

fun Layer.steppedMs(timeMs: Double): Double {
    val effect = effects.firstOrNull { it["id"] == "absent.timequant" && it["hidden"] != "true" } ?: return timeMs
    if (!timeMs.isFinite()) return timeMs
    val span = endTime.toLong() - startTime.toLong()
    if (span <= 0L) return timeMs
    val offset = timeMs - startTime.toDouble()
    val progress = (offset / span.toDouble()).coerceIn(-Float.MAX_VALUE.toDouble(), Float.MAX_VALUE.toDouble()).toFloat()
    val fps = effect.effectProperty("fps")?.valueAt(progress)?.finiteFloat() ?: 8f
    if (!(fps > 0f) || !fps.isFinite()) return timeMs
    val frameOffset = offset * fps.toDouble() / 1000.0
    val stepped = if ((effect.effectProperty("style")?.valueAt(0f)?.finiteFloat() ?: 0f) > 0.5f)
        (maxOf(kotlin.math.ceil(frameOffset - 1e-6) - 1.0, 0.0) + 0.5) * 1000.0 / fps
    else kotlin.math.floor(frameOffset + 1e-4) * 1000.0 / fps
    return (startTime.toDouble() + stepped).takeIf(Double::isFinite) ?: timeMs
}

fun Layer.videoTimeUs(timeMs: Int, scene: Scene, timing: VideoTiming = videoTiming): Long {
    val fill = mediaFill ?: return 0
    return (bounded(fill, timing.mediaMs(steppedMs(scene.frameTime(scene.frameAt(timeMs)).toDouble()) - startTime)) * 1000).toLong() - 500
}

val Layer.loopStart: Int?
    get() {
        if (node["loop"] != "true") return null
        val start = node["inTime"]?.toIntOrNull() ?: 0
        return node["loopIn"]?.toIntOrNull()?.takeIf { it in 0..start } ?: start
    }

private fun Layer.bounded(fill: MediaFill, mapped: Double): Double {
    if (remapped) return mapped.coerceAtLeast(0.0)
    val from = loopStart ?: return mapped.coerceIn(fill.inTime.toDouble(), fill.outTime.toDouble().coerceAtLeast(fill.inTime.toDouble()))
    val span = (fill.outTime.toDouble() - from).coerceAtLeast(1.0)
    return from + ((mapped - from) % span + span) % span
}

fun exportFrameMs(timeMs: Int, fps: Int): Double {
    val rate = fps.coerceAtLeast(1)
    return frameOfMs(timeMs.toLong(), rate).toDouble() * 1000.0 / rate
}

internal fun Layer.localMs(timeMs: Double, scene: Scene): Double {
    val first = scene.frameAt(startTime)
    return timeMs - if (scene.frameStart(first) == startTime) first * 1000.0 / scene.fps else startTime.toDouble()
}

fun Layer.needsFrameInterpolation(timeMs: Double, scene: Scene, stamps: LongArray, fps: Int): Boolean =
    pairAround(timeMs, scene, stamps)?.let { needs(it, timeMs, scene, fps) } == true

fun Layer.exportFrame(timeMs: Double, scene: Scene, stamps: LongArray, fps: Int, playbackRate: Double = 1.0): FramePair? {
    val around = pairAround(timeMs, scene, stamps) ?: return null
    return when {
        needs(around, timeMs, scene, fps, playbackRate) -> around.pair
        fps == scene.fps && playbackRate == 1.0 -> null
        else -> FramePair(around.pair.a, around.pair.a, 0f)
    }
}

internal fun Layer.needs(around: Around, timeMs: Double, scene: Scene, fps: Int, playbackRate: Double = 1.0): Boolean =
    around.gap > 0 && videoTiming.speed(localMs(timeMs, scene)) * playbackRate * 1e6 / around.gap < fps * 0.99

data class FramePair(val a: Long, val b: Long, val t: Float)

internal class Around(val pair: FramePair, val gap: Long)

private const val PAIR_SNAP = 0.005

fun Layer.framePair(timeMs: Double, scene: Scene, stamps: LongArray): FramePair {
    val first = stamps.firstOrNull() ?: return FramePair(0L, 0L, 0f)
    return pairAround(timeMs, scene, stamps)?.pair ?: FramePair(first, first, 0f)
}

internal fun Layer.pairAround(timeMs: Double, scene: Scene, stamps: LongArray): Around? {
    val fill = mediaFill ?: return null
    if (stamps.isEmpty()) return null
    val loop = node["loop"] == "true"
    val first = (loopStart ?: fill.inTime) * 1000.0 - 500
    val last = fill.outTime * 1000.0 - 500
    val mapped = videoTiming.mediaMs(localMs(steppedMs(timeMs), scene))
    val us = if (!loop && mapped >= fill.outTime) last else bounded(fill, mapped) * 1000
    val i = stamps.atOrBefore(us)
    val gap = if (i + 1 < stamps.size) stamps[i + 1] - stamps[i] else if (i > 0) stamps[i] - stamps[i - 1] else 0
    fun held(at: Long) = Around(FramePair(at, at, 0f), gap)
    val a = stamps[i]
    val b = stamps.getOrNull(i + 1)
    if (a > last) return held(stamps[stamps.atOrBefore(last)])
    // A trimmed clip starts and ends between two source frames. The one just outside the cut is real
    // footage, so it is blended with instead of freezing the picture. A loop must stay inside its window.
    if (b == null || (loop && b > last)) return held(a)
    if (loop && a < first) return held(b)
    val t = ((us - a) / (b - a)).coerceIn(0.0, 1.0)
    return when {
        t < PAIR_SNAP -> held(a)
        t > 1 - PAIR_SNAP -> held(b)
        else -> Around(FramePair(a, b, t.toFloat()), gap)
    }
}

private fun LongArray.atOrBefore(us: Double): Int {
    val found = binarySearch(kotlin.math.floor(us).toLong())
    return if (found >= 0) found else (-found - 2).coerceAtLeast(0)
}

fun Layer.trimmedTo(start: Int, end: Int, mediaMs: Int = Int.MAX_VALUE, childMediaMs: ((Layer) -> Int)? = null): Layer {
    val oldStart = startTime
    val oldEnd = endTime
    val oldCut = nestedCut
    val fill = mediaFill
    val timing = if ((fill?.video == true || kind == "audio") && !remapped) VideoTiming(this) else null
    var from = start
    var to = end
    if (timing != null) {
        if (start < startTime) {
            val earliest = (startTime.toDouble() + minOf(0.0, timing.localMs(0.0))).toBoundedInt(startTime)
            from = maxOf(start, earliest)
        }
        if (end > endTime && mediaMs != Int.MAX_VALUE && node["loop"] != "true") {
            val latest = (startTime.toDouble() + timing.localMs(mediaMs.toDouble())).toBoundedInt(endTime)
            to = minOf(end, maxOf(endTime, latest))
        }
    }
    var trimmed = withTimes(from, to)
    if (nested != null && from != startTime) {
        val cut = (oldCut.toLong() + from.toLong() - oldStart.toLong()).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
        trimmed = trimmed.copy(node = trimmed.node.with("inTime", cut.takeIf { it > 0 }?.toString()))
    }
    if (timing != null) {
        val loopEnd = node["outTime"]?.toIntOrNull()
        val window = loopStart?.takeIf { loopEnd != null }
        if (from != startTime) {
            val media = timing.mediaMs((from.toLong() - startTime.toLong()).toDouble()).toBoundedInt()
            trimmed = trimmed.copy(node = if (window == null || loopEnd == null) trimmed.node.with("inTime", "${media.coerceAtLeast(0)}")
                else {
                    val windowLength = (loopEnd.toLong() - window.toLong()).coerceAtLeast(1L)
                    val offset = Math.floorMod(media.toLong() - window.toLong(), windowLength)
                    trimmed.node.with("inTime", "${saturatedAdd(window.toLong(), offset).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())}")
                        .with("loopIn", "$window")
                })
        }
        if (to != endTime && node["loop"] != "true") {
            val out = timing.mediaMs((to.toLong() - startTime.toLong()).toDouble()).toBoundedInt().coerceAtMost(mediaMs)
            trimmed = trimmed.copy(node = trimmed.node.with("outTime", "$out"))
        }
    }
    return trimmed.extendedNested(oldStart, oldEnd, oldCut, childMediaMs)
}

/** A group trimmed longer than its content gets the inner layers extended too. */
private fun Layer.extendedNested(oldStart: Int, oldEnd: Int, oldCut: Int, childMediaMs: ((Layer) -> Int)?): Layer {
    val inner = nested ?: return this
    if (kind != "embedScene" || link != null || startTime >= oldStart && endTime <= oldEnd) return this
    if (node.children.any { it.name == "ai" && it["type"] == "video" }) return this
    if (node.child("frame") != null || remapped) return this
    val method = inner.retime
    if (method != "off" && !(method == "freeze" && inner.retimeIn == 0 && inner.retimeOut == 0)) return this
    val speed = if (method == "off") (node.child("speedMap")?.valueAt(0f)?.toDoubleOrNull() ?: node["speed"]?.toDoubleOrNull())?.takeIf { it > 0 && it.isFinite() } ?: 1.0 else 1.0
    val frameMs = (1000 / inner.fps.coerceAtLeast(1)).coerceAtLeast(1)
    var children = inner.node.children
    var total = inner.totalTime
    val leftExtraHost = if (startTime < oldStart) (oldStart.toLong() - startTime.toLong() - oldCut.toLong()).coerceAtLeast(0L) else 0L
    if (leftExtraHost > 0L) {
        val shift = (leftExtraHost.toDouble() * speed).toBoundedLong().coerceIn(0L, Int.MAX_VALUE.toLong())
        if (shift > 0L) {
            total = saturatedAdd(total.toLong(), shift).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
            children = children.map { child ->
                if (child.name !in Scene.LAYER_TAGS) child
                else {
                    val item = Layer(child)
                    val shifted = item.movedTo(item.startTime.plusBounded(shift))
                    if (item.startTime <= frameMs && !item.timingLocked) {
                        shifted.trimmedTo(0, shifted.endTime, childMediaMs?.invoke(shifted) ?: Int.MAX_VALUE, childMediaMs).node
                    } else shifted.node
                }
            }
        }
    }
    val innerScene = Scene(inner.node.with("totalTime", "$total").copy(children = children))
    val requiredInnerMs = (nestedCut.toLong() + endTime.toLong() - startTime.toLong()).coerceAtLeast(0L).toDouble() * speed
    val neededEnd = requiredInnerMs.toBoundedInt(0).coerceAtLeast(0)
    val oldInnerEnd = maxOf(innerScene.totalTime, innerScene.layers.maxOfOrNull { it.endTime } ?: 0)
    if (neededEnd > oldInnerEnd) {
        val lastExtendableStart = (oldInnerEnd.toLong() - frameMs.toLong()).coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        children = children.map { child ->
            if (child.name !in Scene.LAYER_TAGS) child
            else {
                val item = Layer(child)
                if (item.endTime >= lastExtendableStart && !item.timingLocked && neededEnd > item.startTime) {
                    item.trimmedTo(item.startTime, neededEnd, childMediaMs?.invoke(item) ?: Int.MAX_VALUE, childMediaMs).node
                } else child
            }
        }
        val boundaryFreeze = method == "freeze" && neededEnd > 0 && innerScene.frameStart(innerScene.frameAt(neededEnd)) == neededEnd
        total = maxOf(total, if (boundaryFreeze) neededEnd - 1 else neededEnd)
    }
    var nextNode = if (children !== inner.node.children || total != inner.totalTime) {
        node.withChild("scene", inner.node.with("totalTime", "$total").copy(children = children))
    } else node
    val pinned = nextNode["retimeLength"]?.toIntOrNull()
    val requiredHostMs = nestedCut.toLong() + endTime.toLong() - startTime.toLong()
    if (pinned != null && pinned.toLong() < requiredHostMs) nextNode = nextNode.with("retimeLength", null)
    return if (nextNode === node) this else copy(node = nextNode)
}

fun Layer.trimHitsSourceLimit(start: Boolean, wanted: Int, mediaMs: Int = Int.MAX_VALUE): Boolean =
    if (start) wanted < startTime && trimmedTo(wanted, endTime, mediaMs).startTime > wanted
    else wanted > endTime && trimmedTo(startTime, wanted, mediaMs).endTime < wanted

fun Scene.trimStartAt(layer: Layer, frame: Int): Layer? =
    frameStart(frame).takeIf { it > layer.startTime && showsAnyFrame(it, layer.endTime) }?.let { withEdgeMotions(layer, layer.trimmedTo(it, layer.endTime)) }

fun Scene.trimEndAt(layer: Layer, frame: Int): Layer? =
    frameEnd(frame).takeIf { it < layer.endTime && showsAnyFrame(layer.startTime, it) }?.let { withEdgeMotions(layer, layer.trimmedTo(layer.startTime, it)) }

fun Scene.canSplitAt(layer: Layer, frame: Int): Boolean {
    val cut = frameStart(frame)
    return cut > layer.startTime && showsAnyFrame(layer.startTime, cut - 1) && showsAnyFrame(cut, layer.endTime)
}

fun Scene.splitAt(layer: Layer, frame: Int, newId: Long): Pair<Layer, Layer>? {
    if (!canSplitAt(layer, frame)) return null
    val cut = frameStart(frame)
    val copied = layer.nested?.let { layer.copy(node = layer.node.withChild("scene", it.withCopiedLayerIds().node)) } ?: layer
    val second = copied.copy(node = copied.node.copy(children = copied.node.children.filterNot { it.name == "beatLink" }))
    return layer.trimmedTo(layer.startTime, cut - 1).withoutMotionMarks(MotionSlot.Out) to
        second.withId(newId).trimmedTo(cut, layer.endTime).withoutMotionMarks(MotionSlot.In)
}

fun Scene.withSplit(layer: Layer, frame: Int, newId: Long, nextId: () -> Long = Layer::newId): Scene? {
    val (first, second) = splitAt(layer, frame, newId) ?: return null
    val list = layers
    val index = list.indexOfFirst { it.id == layer.id }
    if (index < 0) return add(second)
    var end = index + 1
    if (!list.isMask(index)) while (end < list.size && list.isMask(end)) end++
    val cut = frameStart(frame)
    val lower = mutableListOf(first)
    val upper = mutableListOf(second)
    for (mask in list.subList(index + 1, end)) {
        val halves = splitAt(pinnedPath(mask).withPinnedClock(), frame, nextId())
        when {
            halves != null -> { lower += halves.first; upper += halves.second }
            mask.startTime >= cut || !showsAnyFrame(mask.startTime, cut - 1) -> upper += mask
            else -> lower += mask
        }
    }
    val split = withLayers(list.subList(0, index) + lower + upper + list.subList(end, list.size))
    val out = layer.motion(MotionSlot.Out)?.takeIf { it.transition } ?: return split
    return split.update(out.partner) { next ->
        next.motion(MotionSlot.In)?.takeIf { it.transition && it.partner == layer.id }
            ?.let { next.copy(node = next.node.with(MotionSlot.In.attr, it.copy(partner = newId).toString())) } ?: next
    }
}

fun Layer.retimedVideo(start: Int, wanted: Int): Layer {
    if (wanted <= start) return this
    val timing = VideoTiming(this)
    val length = endTime.toLong() - startTime.toLong()
    if (length <= 0L) return copy(node = node.with("startTime", "$start").with("endTime", "$wanted"))
    val wantedLength = wanted.toLong() - start.toLong()
    if (wantedLength <= 0L) return this
    val span = timing.mediaMs(length.toDouble()) - timing.mediaMs(0.0)
    val safeSpan = span.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    val keyed = node.child("speedMap")?.takeIf { it.isKeyframed }
    val top = keyed?.keyframes?.mapNotNull { it.v.finiteFloat()?.takeIf(Float::isFinite) }?.maxOrNull()?.toDouble() ?: 0.0
    val raw = safeSpan / wantedLength.toDouble()
    val maxLength = (Int.MAX_VALUE.toLong() - start.toLong()).coerceAtLeast(1L)
    val actualLength = when {
        keyed != null && top > 0.0 && top * length.toDouble() / FASTEST_SPEED > wantedLength.toDouble() ->
            ceil(top * length.toDouble() / FASTEST_SPEED).toBoundedLong().coerceIn(1L, maxLength)
        safeSpan <= 0.0 || raw in SLOWEST_SPEED.toDouble()..FASTEST_SPEED.toDouble() ->
            wantedLength.coerceAtMost(maxLength)
        else ->
            (safeSpan / raw.coerceIn(SLOWEST_SPEED.toDouble(), FASTEST_SPEED.toDouble()))
                .toBoundedLong().coerceIn(1L, maxLength)
    }
    val end = start.plusBounded(actualLength)
    val duration = (end.toLong() - start.toLong()).coerceAtLeast(1L)
    val speed = (safeSpan / duration.toDouble()).toFloat().let {
        if (it.isFinite()) it.coerceIn(SLOWEST_SPEED, FASTEST_SPEED) else SLOWEST_SPEED
    }
    val scale = length.toDouble() / duration.toDouble()
    var n = node.with("startTime", "$start").with("endTime", "$end")
    n = if (keyed != null) n.withChild("speedMap", keyed.withKeyframes(keyed.keyframes.map { key ->
        key.v.finiteFloat()?.let { key.copy(v = (it.toDouble() * scale).coerceAtLeast(MIN_SPEED).toFloat().toString()) } ?: key
    })).with("speed", null)
    else n.withChild("speedMap", null).with("speed", speed.toString())
    return copy(node = n)
}

fun Layer.timeStretchedTo(end: Int): Layer {
    if (end <= startTime || end == endTime) return this
    if (remapped) return copy(node = node.with("endTime", "$end"))
    var n = retimedVideo(startTime, end).node
    val oldLength = (endTime.toLong() - startTime.toLong()).coerceAtLeast(1L).toDouble()
    val newEnd = n["endTime"]?.toIntOrNull() ?: end
    val scale = (newEnd.toLong() - startTime.toLong()).toDouble() / oldLength
    if (nested != null && scale.isFinite()) {
        n["inTime"]?.toIntOrNull()?.let { n = n.with("inTime", (it.toDouble() * scale).toBoundedInt(it).coerceAtLeast(0).toString()) }
        n["retimeLength"]?.toIntOrNull()?.let { n = n.with("retimeLength", (it.toDouble() * scale).toBoundedInt(it).coerceAtLeast(0).toString()) }
    }
    return copy(node = n)
}

fun Layer.withVideoSpeedMap(map: XmlNode): Layer {
    val old = VideoTiming(this)
    var changed = copy(node = node.withChild("speedMap", map).with("speed", null))
    val timing = VideoTiming(changed)
    val oldLengthExclusive = (endTime.toLong() - startTime.toLong() + 1L).coerceAtLeast(1L)
    val availableExclusive = (Int.MAX_VALUE.toLong() - startTime.toLong() + 1L).coerceAtLeast(1L)
    val availableDuration = (availableExclusive - 1L).coerceAtLeast(1L)
    val mappedDuration = timing.localMs(old.mediaMs(oldLengthExclusive.toDouble()))
    val duration = (if (mappedDuration.isFinite()) mappedDuration else oldLengthExclusive.toDouble())
        .coerceIn(2.0, maxOf(2.0, availableExclusive.toDouble()))
        .roundToLong().coerceAtLeast(2L).minus(1L).coerceIn(1L, availableDuration)
    val newEnd = startTime.plusBounded(duration)

    fun adjust(n: XmlNode): XmlNode {
        if (n.name == "speedMap" || n.name == "scene") return n
        if (n.name == "kf") {
            val local = (n["t"]?.finiteDouble() ?: 0.0) * (endTime.toLong() - startTime.toLong()).toDouble()
            val mapped = timing.localMs(old.mediaMs(local))
            val normalized = if (mapped.isFinite()) mapped / duration.toDouble() else 0.0
            return n.with("t", normalized.toString())
        }
        return n.copy(children = n.children.map(::adjust))
    }

    changed = changed.copy(node = adjust(changed.node).with("endTime", "$newEnd"))
    val keys = map.keyframes
    if (keys.isEmpty()) {
        val value = map["value"] ?: "1"
        changed = changed.copy(node = changed.node.copy(children = changed.node.children.filterNot { it.name == "speedMap" })
            .with("speed", value.takeUnless { it.toFloatOrNull() == 1f }))
    }
    return changed
}

fun Layer.atVideoTime(timeMs: Int, fps: Int): Layer {
    val timing = VideoTiming(this)
    val rate = fps.coerceAtLeast(1)
    val frame = frameOfMs(timeMs.toLong(), rate)
    fun ns(ms: Double): Float {
        val value = timing.mediaMs(ms - startTime.toDouble()) * 1_000_000.0
        return (if (value.isFinite()) value else 0.0).coerceIn(-Float.MAX_VALUE.toDouble(), Float.MAX_VALUE.toDouble()).toFloat()
    }
    // Whole milliseconds, like frameStart: a key written at a frame's start must fall inside it.
    fun frameEdge(at: Long) = Math.floorDiv(at * 1000L, rate.toLong()) - 0.5
    return copy(t = ns(timeMs.toDouble()), snap = ns(frameEdge(frame))..ns(frameEdge(frame + 1L)))
}

private fun Layer.speedKeyFrame(timing: VideoTiming, key: Keyframe, fps: Int): Long {
    val projectMs = startTime.toDouble() + timing.localMs(key.t.toDouble() / 1_000_000.0)
    return frameOfMs(projectMs.toBoundedLong(startTime.toLong()), fps.coerceAtLeast(1))
}

fun Layer.withSpeedKeyframeToggled(projectTime: Int, fps: Int): Layer {
    val local = (projectTime.toLong() - startTime.toLong()).toDouble()
    val timing = VideoTiming(this)
    val media = (timing.mediaMs(local) * 1_000_000.0).let {
        (if (it.isFinite()) it else 0.0).coerceIn(-Float.MAX_VALUE.toDouble(), Float.MAX_VALUE.toDouble()).toFloat()
    }
    val map = node.child("speedMap") ?: XmlNode("speedMap", mapOf("value" to (node["speed"] ?: "1")))
    val keys = map.keyframes
    val here = keys.indexOfFirst { speedKeyFrame(timing, it, fps) == frameOfMs(projectTime.toLong(), fps) }
    val changed = if (here >= 0) {
        if (keys.size == 1) map.copy(children = map.children.filterNot { it.name == "kf" }).with("value", keys[0].v)
        else map.withKeyframes(keys.filterIndexed { index, _ -> index != here })
    } else {
        val next = keys.indexOfFirst { it.t > media }
        val value = timing.speed(local).toString()
        val inserted = Keyframe(media, value)
        if (next > 0 && Easing.parse(keys[next].e).let { it.type == "cubicBezier" && !it.isLinear } && keys[next - 1].v.finiteFloat() != null && keys[next].v.finiteFloat() != null && keys[next].t > keys[next - 1].t) {
            val a = keys[next - 1]; val b = keys[next]
            val curve = Easing.parse(b.e)
            val split = splitSpeedBezier(curve, (media - a.t) / (b.t - a.t))
            val speed = a.v.toFloat() + (b.v.toFloat() - a.v.toFloat()) * curve.at((media - a.t) / (b.t - a.t))
            map.withKeyframes(keys.mapIndexed { i, key -> if (i == next) key.copy(e = split.second.toString()) else key } +
                inserted.copy(v = speed.coerceAtLeast(MIN_SPEED.toFloat()).toString(), e = split.first.toString()))
        } else map.withKeyframes(keys + inserted)
    }
    return copy(node = node.withChild("speedMap", changed))
}

enum class SpeedRamp(@StringRes val label: Int, val points: List<Pair<Float, Float>>) {
    Montage(R.string.timing_ramp_montage, listOf(0f to 1f, 0.25f to 2.5f, 0.5f to 0.6f, 0.75f to 2.5f, 1f to 1f)),
    Hero(R.string.timing_ramp_hero, listOf(0f to 2.5f, 0.4f to 0.3f, 0.6f to 0.3f, 1f to 2.5f)),
    Bullet(R.string.timing_ramp_bullet, listOf(0f to 3f, 0.3f to 0.2f, 0.7f to 0.2f, 1f to 3f)),
    JumpCut(R.string.timing_ramp_jump_cut, listOf(0f to 1f, 0.4f to 1f, 0.5f to 4f, 0.6f to 1f, 1f to 1f)),
    FlashIn(R.string.timing_ramp_flash_in, listOf(0f to 4f, 0.4f to 1f, 1f to 1f)),
    FlashOut(R.string.timing_ramp_flash_out, listOf(0f to 1f, 0.6f to 1f, 1f to 4f)),
}

const val RAMP_EASE = "cubicBezier 0.42 0.0 0.58 1.0"

private const val HOLD_RAMP_NS = 250_000f
private const val HOLD_SPAN_NS = 500_000f

fun Layer.withFreezeFrame(projectTime: Int, holdMs: Int, fps: Int): Layer? {
    if (projectTime <= startTime || projectTime >= endTime || holdMs <= 0) return null
    val local = (projectTime.toLong() - startTime.toLong()).toDouble()
    val timing = VideoTiming(this)
    val near = node.child("speedMap")?.keyframes.orEmpty().firstOrNull { speedKeyFrame(timing, it, fps) == frameOfMs(projectTime.toLong(), fps) }
    val keyed = if (near != null) this else withSpeedKeyframeToggled(projectTime, fps)
    val map = keyed.node.child("speedMap") ?: return null
    val keys = map.keyframes
    val media = (timing.mediaMs(local) * 1_000_000).toFloat()
    val at = near ?: keys.minByOrNull { abs(it.t - media) } ?: return null
    val ramp = maxOf(HOLD_RAMP_NS, 2 * Math.ulp(at.t))
    val t1 = at.t + ramp
    val t2 = t1 + maxOf(HOLD_SPAN_NS, 2 * Math.ulp(t1))
    val t3 = t2 + maxOf(ramp, 2 * Math.ulp(t2))
    val s = (at.v.finiteDouble() ?: 1.0).coerceAtLeast(MIN_SPEED)
    val e1 = (t1 - at.t) / 1e6
    val d = (t2 - t1) / 1e6
    val e2 = (t3 - t2) / 1e6
    val r = holdMs + (e1 + d + e2) / s
    val b = r * s - 2 * (e1 + e2) - d
    val hold = ((-b + sqrt(b * b + 4 * r * d * s)) / (2 * r)).coerceAtLeast(MIN_SPEED)
    val text = String.format(java.util.Locale.US, "%.9f", hold)
    val kept = keys.filter { it.t <= at.t || it.t > t3 }
    return keyed.withVideoSpeedMap(map.withKeyframes(kept + Keyframe(t1, text) + Keyframe(t2, text) + Keyframe(t3, at.v)))
}

fun Layer.withKeyframesMoved(from: Int, to: Int, scene: Scene, scope: KeyScope? = null): Layer {
    val length = endTime.toLong() - startTime.toLong()
    val target = scene.frameTime(to).coerceIn(startTime, endTime)
    if (length <= 0L || scene.frameAt(target) == from) return this
    val timing = VideoTiming(this)
    val map = node.child("speedMap").takeIf { scope?.ref == SpeedRef }
    fun keyAt(frame: Int) = { t: Float -> scene.frameAt(timeOf(t)) == frame }
    val speedMoves = { t: Float ->
        val projectMs = startTime.toDouble() + timing.localMs(t.toDouble() / 1e6)
        scene.frameAt(projectMs.toBoundedInt(startTime)) == from
    }
    if (map == null || map.keyframes.none { speedMoves(it.t) }) {
        if (scope?.ref == SpeedRef) return this
        return withScopedKeys(scope) {
            val normalized = (target.toLong() - startTime.toLong()).toDouble() / length.toDouble()
            val to = normalized.toFloat().takeIf(Float::isFinite) ?: return@withScopedKeys it
            val colliding = keyAt(scene.frameAt(target))
            if (scope?.nonEffect == true) it.allKeysMovedNonEffect(to, keyAt(from), colliding) else it.allKeysMoved(to, keyAt(from), colliding)
        }
    }
    fun shifted(media: Double) = VideoTiming(copy(node = node.withChild("speedMap", map.keysMoved((media * 1e6).toFloat(), speedMoves) { false })))
    var lo = timing.mediaMs(0.0)
    var hi = timing.mediaMs(length.toDouble())
    if (!lo.isFinite() || !hi.isFinite() || hi <= lo) return this
    val targetLocal = target.toDouble() - startTime.toDouble()
    repeat(48) {
        val mid = (lo + hi) / 2.0
        if (shifted(mid).localMs(mid) < targetLocal) lo = mid else hi = mid
    }
    val media = (lo + hi) / 2.0
    val after = shifted(media)
    fun landing(atMedia: Double): Int {
        val projectMs = startTime.toDouble() + after.localMs(atMedia)
        return scene.frameAt(projectMs.toBoundedInt(startTime))
    }
    val landed = landing(media)
    return withVideoSpeedMap(map.keysMoved((media * 1e6).toFloat(), speedMoves) { landing(it / 1e6) == landed })
}

private fun Layer.withScopedKeys(scope: KeyScope?, change: (XmlNode) -> XmlNode): Layer = when {
    scope == null || scope.nonEffect -> copy(node = change(node))
    scope.ref != null -> element(scope.ref)?.let { withElement(scope.ref, change(it)) } ?: this
    else -> withEffect(scope.effectIndex, change)
}

private val XmlNode.time: Float get() = this["t"]?.finiteFloat() ?: 0f

private fun XmlNode.keysMoved(to: Float, moving: (Float) -> Boolean, colliding: (Float) -> Boolean): XmlNode {
    val keys = children.filter { it.name == "kf" }
    val moved = keys.lastOrNull { moving(it.time) } ?: return this
    val kept = keys.filter { !moving(it.time) && !colliding(it.time) } + moved.with("t", String.format(java.util.Locale.US, "%.6f", to))
    return copy(children = children.filterNot { it.name == "kf" } + kept.sortedBy { it.time })
}

private fun XmlNode.allKeysMoved(to: Float, moving: (Float) -> Boolean, colliding: (Float) -> Boolean): XmlNode = when {
    name == "speedMap" || name == "scene" || children.isEmpty() -> this
    else -> copy(children = children.map { it.allKeysMoved(to, moving, colliding) }).keysMoved(to, moving, colliding)
}

private fun XmlNode.allKeysMovedNonEffect(to: Float, moving: (Float) -> Boolean, colliding: (Float) -> Boolean): XmlNode = when {
    name == "speedMap" || name == "scene" || name == "effect" || children.isEmpty() -> this
    else -> copy(children = children.map { if (it.name == "effect") it else it.allKeysMovedNonEffect(to, moving, colliding) }).keysMoved(to, moving, colliding)
}

private fun splitSpeedBezier(curve: Easing, x: Float): Pair<Easing, Easing> {
    if (curve.type != "cubicBezier" || curve.p.size < 4) return Easing.Linear to Easing.Linear
    data class P(val x: Float, val y: Float)
    fun mix(a: P, b: P, t: Float) = P(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
    val p0 = P(0f, 0f); val p1 = P(curve.p[0], curve.p[1]); val p2 = P(curve.p[2], curve.p[3]); val p3 = P(1f, 1f)
    var lo = 0f; var hi = 1f
    repeat(24) {
        val t = (lo + hi) / 2
        val u = 1 - t
        val at = 3 * u * u * t * p1.x + 3 * u * t * t * p2.x + t * t * t
        if (at < x) lo = t else hi = t
    }
    val t = (lo + hi) / 2
    val a = mix(p0, p1, t); val b = mix(p1, p2, t); val c = mix(p2, p3, t)
    val d = mix(a, b, t); val e = mix(b, c, t); val point = mix(d, e, t)
    fun unit(v: Float) = v.coerceIn(0f, 1f)
    val left = Easing("cubicBezier", listOf(unit(a.x / point.x), unit(a.y / point.y.coerceAtLeast(1e-6f)),
        unit(d.x / point.x), unit(d.y / point.y.coerceAtLeast(1e-6f))))
    val right = Easing("cubicBezier", listOf(unit((e.x - point.x) / (1 - point.x)), unit((e.y - point.y) / (1 - point.y).coerceAtLeast(1e-6f)),
        unit((c.x - point.x) / (1 - point.x)), unit((c.y - point.y) / (1 - point.y).coerceAtLeast(1e-6f))))
    return left to right
}

fun Layer.withSlowestSpeed(): Layer {
    if (kind != "audio" && mediaFill?.video != true) return this
    val map = node.child("speedMap")
    if (map?.isKeyframed == true) return this
    val raw = (map?.get("value") ?: node["speed"])?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: return this
    if (raw >= SLOWEST_SPEED - 1e-6) return this
    val length = (endTime.toLong() - startTime.toLong()).coerceAtLeast(1L)
    val available = (Int.MAX_VALUE.toLong() - startTime.toLong()).coerceAtLeast(1L)
    val shorter = (length.toDouble() * raw / SLOWEST_SPEED).toBoundedLong(1L).coerceIn(1L, minOf(length, available))
    var n = node.with("endTime", "${startTime.plusBounded(shorter)}")
    n = if (map != null) n.withChild("speedMap", map.with("value", SLOWEST_SPEED.toString())) else n.with("speed", SLOWEST_SPEED.toString())
    return copy(node = n)
}

fun Scene.withSlowestSpeeds(): Scene = layers.fold(this) { scene, layer ->
    val fixed = layer.withSlowestSpeed()
    if (fixed === layer) scene else scene.update(layer.id) { fixed }
}
