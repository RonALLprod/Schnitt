package app.absentmotion.editor

import app.absentmotion.model.Layer
import app.absentmotion.model.MotionSlot
import app.absentmotion.model.cutBetween
import app.absentmotion.model.motion
import app.absentmotion.model.Scene
import app.absentmotion.model.clipProgress

/** Marks the clips of the magnetic main track; every other layer is a free overlay. */
private const val MAIN = "mainTrack"

private val Layer.onMainTrack get() = node[MAIN] == "true"
private val Layer.canBeMain get() = kind != "audio" && mediaFill != null

val Scene.hasMainTrack: Boolean get() = layers.any { it.onMainTrack }

/** Every cut between one picture clip and the next, on the main track when there is one. */
internal fun Scene.mainCuts(): List<Pair<Long, Long>> {
    val clips = layers.filter { if (hasMainTrack) it.onMainTrack else it.canBeMain }.sortedBy { it.startTime }
    val near = 2000 / fps.coerceAtLeast(1)
    return clips.zipWithNext().filter { (a, b) ->
        val joined = b.motion(MotionSlot.In)?.let { it.transition && it.partner == a.id } == true
        (joined || kotlin.math.abs(b.startTime.toLong() - a.endTime.toLong() - 1L) <= near.toLong()) &&
            cutBetween(a.id, b.id) != null
    }.map { (a, b) -> a.id to b.id }
}

/** New start times for clips given as (start, length): in order, back to back from zero. */
private fun magneticStartsLong(clips: List<Pair<Int, Long>>, overlaps: List<Long> = emptyList()): List<Long> {
    val starts = LongArray(clips.size)
    var at = 0L
    for (i in clips.indices.sortedBy { clips[it].first }) {
        val lap = overlaps.getOrNull(i)?.coerceAtLeast(0L) ?: 0L
        starts[i] = (at - lap).coerceAtLeast(0L)
        at = starts[i] + clips[i].second.coerceAtLeast(0L)
    }
    return starts.toList()
}

fun magneticStarts(clips: List<Pair<Int, Int>>, overlaps: List<Int> = emptyList()): List<Int> =
    magneticStartsLong(clips.map { it.first to it.second.toLong() }, overlaps.map(Int::toLong))
        .map { it.coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }

/** The scene with no gaps on the main track, or the same scene when there are none. */
internal fun Scene.packedMainTrack(): Scene {
    val main = layers.filter { it.onMainTrack }
    // A transition laps a clip over the one before it; packing has to keep that lap.
    val order = main.sortedBy { it.startTime }
    val lap = order.zipWithNext().associate { (a, b) ->
        val joined = b.motion(MotionSlot.In)?.let { it.transition && it.partner == a.id } == true
        b.id to if (joined) (a.endTime.toLong() - b.startTime.toLong() + 1L).coerceAtLeast(0L) else 0L
    }
    val lengths = main.map { layer ->
        layer.startTime to (layer.endTime.toLong() - layer.startTime.toLong() + 1L).coerceAtLeast(0L)
    }
    val starts = magneticStartsLong(lengths, main.map { lap[it.id] ?: 0L })
    return main.zip(starts).fold(this) { out, (layer, startLong) ->
        // Do not wrap or collapse a clip if the packed track no longer fits in the Int timeline.
        val length = (layer.endTime.toLong() - layer.startTime.toLong()).coerceAtLeast(0L)
        val endLong = startLong + length
        if (startLong !in 0L..Int.MAX_VALUE.toLong() || endLong !in 0L..Int.MAX_VALUE.toLong()) out
        else {
            val start = startLong.toInt()
            val end = endLong.toInt()
            if (start == layer.startTime && end == layer.endTime) out
            else out.update(layer.id) { it.withTimes(start, end) }
        }
    }
}

/** Clips added since [known] that sit clear of every main clip join the main track; overlapping ones stay as overlays. */
internal fun Scene.joinedMainTrack(known: Set<Long>): Scene {
    if (!hasMainTrack) return this
    var out = this
    for (layer in layers.filter { it.id !in known && !it.onMainTrack && it.canBeMain }.sortedBy { it.startTime }) {
        val clear = out.layers.none { it.onMainTrack && it.startTime <= layer.endTime && layer.startTime <= it.endTime }
        if (clear) out = out.update(layer.id) { it.copy(node = it.node.with(MAIN, "true")) }
    }
    return out
}


/** Enables a magnetic main track without changing any clip's timing. Overlapping
 *  picture layers remain free overlays, while non-overlapping clips share one row. */
internal fun Scene.enableMainTrack(): Scene {
    if (hasMainTrack) return this
    var end = Long.MIN_VALUE
    val chosen = layers.filter { it.canBeMain }.sortedBy { it.startTime }.filter { layer ->
        (layer.startTime.toLong() > end).also { free -> if (free) end = layer.endTime.toLong() }
    }
    return chosen.fold(this) { out, layer ->
        out.update(layer.id) { it.copy(node = it.node.with(MAIN, "true")) }
    }
}

/**
 * Turns the magnet on or off. On: clips that follow one another become the main
 * track; a clip that overlaps an earlier main clip stays as an overlay.
 */
/** Free editing: clips keep their times and stop packing together. */
internal fun Scene.disableMainTrack(): Scene =
    layers.filter { it.onMainTrack }.fold(this) { out, l -> out.update(l.id) { it.copy(node = it.node.with(MAIN, null)) } }

internal fun EditorState.toggleMainTrack() {
    if (scene.hasMainTrack) {
        edit { s -> s.layers.filter { it.onMainTrack }.fold(s) { out, l -> out.update(l.id) { it.copy(node = it.node.with(MAIN, null)) } } }
        return
    }
    var end = Long.MIN_VALUE
    val chosen = scene.layers.filter { it.canBeMain }.sortedBy { it.startTime }.filter { l ->
        (l.startTime.toLong() > end).also { free -> if (free) end = l.endTime.toLong() }
    }
    if (chosen.isEmpty()) return
    edit { s -> chosen.fold(s) { out, l -> out.update(l.id) { it.copy(node = it.node.with(MAIN, "true")) } }.packedMainTrack() }
}
