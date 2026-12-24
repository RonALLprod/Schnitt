package app.absentmotion.editor

import app.absentmotion.model.Layer
import app.absentmotion.model.Scene

/** Marks the clips of the magnetic main track; every other layer is a free overlay. */
private const val MAIN = "mainTrack"

private val Layer.onMainTrack get() = node[MAIN] == "true"
private val Layer.canBeMain get() = kind != "audio" && mediaFill != null

val Scene.hasMainTrack: Boolean get() = layers.any { it.onMainTrack }

/** New start times for clips given as (start, length): in order, back to back from zero. */
fun magneticStarts(clips: List<Pair<Int, Int>>): List<Int> {
    val starts = IntArray(clips.size)
    var at = 0
    for (i in clips.indices.sortedBy { clips[it].first }) {
        starts[i] = at
        at += clips[i].second
    }
    return starts.toList()
}

/** The scene with no gaps on the main track, or the same scene when there are none. */
internal fun Scene.packedMainTrack(): Scene {
    val main = layers.filter { it.onMainTrack }
    val starts = magneticStarts(main.map { it.startTime to it.endTime - it.startTime + 1 })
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
