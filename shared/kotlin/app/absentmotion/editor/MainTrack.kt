package app.absentmotion.editor

import app.absentmotion.model.Layer
import app.absentmotion.model.MotionSlot
import app.absentmotion.model.cutBetween
import app.absentmotion.model.motion
import app.absentmotion.model.Scene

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
        (joined || kotlin.math.abs(b.startTime - a.endTime - 1) <= near) && cutBetween(a.id, b.id) != null
    }.map { (a, b) -> a.id to b.id }
}

/** New start times for clips given as (start, length): in order, back to back from zero. */
fun magneticStarts(clips: List<Pair<Int, Int>>, overlaps: List<Int> = emptyList()): List<Int> {
    val starts = IntArray(clips.size)
    var at = 0
    for (i in clips.indices.sortedBy { clips[it].first }) {
        starts[i] = (at - (overlaps.getOrNull(i) ?: 0)).coerceAtLeast(0)
        at = starts[i] + clips[i].second
    }
    return starts.toList()
}

/** The scene with no gaps on the main track, or the same scene when there are none. */
internal fun Scene.packedMainTrack(): Scene {
    val main = layers.filter { it.onMainTrack }
    // A transition laps a clip over the one before it; packing has to keep that lap.
    val order = main.sortedBy { it.startTime }
    val lap = order.zipWithNext().associate { (a, b) ->
        val joined = b.motion(MotionSlot.In)?.let { it.transition && it.partner == a.id } == true
        b.id to if (joined) (a.endTime - b.startTime + 1).coerceAtLeast(0) else 0
    }
    val starts = magneticStarts(main.map { it.startTime to it.endTime - it.startTime + 1 }, main.map { lap[it.id] ?: 0 })
    return main.zip(starts).fold(this) { out, (layer, start) ->
        if (start == layer.startTime) out
        else out.update(layer.id) { it.withTimes(start, start + layer.endTime - layer.startTime) }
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
    var end = -1
    val chosen = layers.filter { it.canBeMain }.sortedBy { it.startTime }.filter { layer ->
        (layer.startTime > end).also { free -> if (free) end = layer.endTime }
    }
    return chosen.fold(this) { out, layer ->
        out.update(layer.id) { it.copy(node = it.node.with(MAIN, "true")) }
    }
}

/**
 * Turns the magnet on or off. On: clips that follow one another become the main
 * track; a clip that overlaps an earlier main clip stays as an overlay.
 */
internal fun EditorState.toggleMainTrack() {
    if (scene.hasMainTrack) {
        edit { s -> s.layers.filter { it.onMainTrack }.fold(s) { out, l -> out.update(l.id) { it.copy(node = it.node.with(MAIN, null)) } } }
        return
    }
    var end = -1
    val chosen = scene.layers.filter { it.canBeMain }.sortedBy { it.startTime }.filter { l ->
        (l.startTime > end).also { free -> if (free) end = l.endTime }
    }
    if (chosen.isEmpty()) return
    edit { s -> chosen.fold(s) { out, l -> out.update(l.id) { it.copy(node = it.node.with(MAIN, "true")) } }.packedMainTrack() }
}
