package app.absentmotion.ui.editor

import app.absentmotion.model.Layer

/**
 * Which clips share each timeline row, top row first. Normally one clip per row, in stacking order.
 * With [singleMain], the magnetic main track is one row (where its lowest clip is stacked) and the
 * audio rows, which have no stacking order to show, go underneath.
 */
internal class TimelineRows(val layers: List<Layer>, singleMain: Boolean) {
    private val main: List<Layer> = if (singleMain) layers.filter { it.node["mainTrack"] == "true" }.sortedBy { it.startTime } else emptyList()

    /** False when the rows are exactly the layers, top of the stack first. */
    val merged: Boolean = main.size > 1

    private val rows: List<List<Layer>> = if (!merged) layers.asReversed().map { listOf(it) } else buildList {
        val together = main.mapTo(HashSet()) { it.id }
        val anchor = layers.first { it.id in together }.id
        for (layer in layers.asReversed()) {
            if (layer.kind == "audio") continue
            if (layer.id == anchor) add(main) else if (layer.id !in together) add(listOf(layer))
        }
        for (layer in layers.asReversed()) if (layer.kind == "audio") add(listOf(layer))
    }

    private val byId: Map<Long, Int> = buildMap { rows.forEachIndexed { row, clips -> for (clip in clips) put(clip.id, row) } }

    val size: Int get() = rows.size

    // The only multi-clip row is [main], already sorted by start time. Cache its
    // real joins once per scene snapshot; do not sort the same row a second time.
    private val touchingBoundariesByRow: List<List<Int>> = rows.map { clips ->
        clips.zipWithNext().mapNotNull { (before, after) ->
            after.startTime.takeIf { before.endTime.toLong() + 1L == it.toLong() }
        }
    }

    fun clips(row: Int): List<Layer> = rows.getOrNull(row).orEmpty()

    /** Millisecond positions where consecutive clips in this row touch end-to-start. */
    fun touchingBoundaries(row: Int): List<Int> = touchingBoundariesByRow.getOrNull(row).orEmpty()

    fun rowOf(id: Long): Int? = byId[id]

    fun sharesRow(id: Long): Boolean = byId[id]?.let { rows[it].size > 1 } == true

    /** The position in [layers] a clip takes when it is dragged to [row]. */
    fun layerIndex(row: Int): Int {
        val ids = clips(row).mapTo(HashSet()) { it.id }
        return layers.indexOfFirst { it.id in ids }
    }

    /** [row] kept among the rows [id] may be dragged over: audio stays with audio once they are apart. */
    fun dragTarget(id: Long, row: Int): Int {
        val from = byId[id] ?: return row
        if (!merged) return row.coerceIn(0, maxOf(size - 1, 0))
        val audio = rows[from].first().kind == "audio"
        val allowed = rows.indices.filter { (rows[it].first().kind == "audio") == audio }
        return row.coerceIn(allowed.first(), allowed.last())
    }
}


/**
 * Mouse-hover selection must not steal an explicit multi-selection or interrupt a gesture.
 * A null current selection is allowed so the first clip under the pointer is selectable too.
 */
internal fun shouldSelectTimelineClipOnHover(
    editing: Boolean,
    multiSelectActive: Boolean,
    gestureOpen: Boolean,
    sourcePicking: Boolean = false,
    drawingActive: Boolean = false,
    selectedId: Long?,
    hoveredId: Long?,
): Boolean = editing && !multiSelectActive && !gestureOpen && !sourcePicking && !drawingActive &&
    hoveredId != null && hoveredId != selectedId

/** Keeps hover provenance until an explicit action changes the selected layer. */
internal fun retainedHoverSelectionId(hoverSelectedId: Long?, selectedId: Long?): Long? =
    hoverSelectedId?.takeIf { it == selectedId }

/** A first click must keep a clip selected when hover selected it just before the press. */
internal fun shouldClearDesktopSelectionOnRelease(
    plain: Boolean,
    multiSelectActive: Boolean,
    pressedId: Long?,
    selectedId: Long?,
    selectedByHover: Boolean,
): Boolean = plain && !multiSelectActive && pressedId != null &&
    pressedId == selectedId && !selectedByHover
