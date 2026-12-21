package app.absentmotion.editor

/** Source clip. [shotsMs] are shot changes, relative to the source start. */
data class MontageClip(val id: Long, val durationMs: Int, val shotsMs: List<Int> = emptyList())

/** Piece placed on the timeline at [startMs], reading the source from [sourceInMs]. */
data class MontagePiece(val clipId: Long, val startMs: Int, val sourceInMs: Int, val durationMs: Int)

/**
 * Magnetic montage: one piece per beat interval, back to back, with no gaps.
 * Clips alternate in the given order. Each clip continues where it left off,
 * jumping to its next shot change when the piece would otherwise straddle one.
 * Clips too short for an interval are skipped. When none fits, [loop] starts
 * the material over; without it the montage stops there.
 */
fun planMontage(beatsMs: List<Int>, clips: List<MontageClip>, minPieceMs: Int = 120, loop: Boolean = false): List<MontagePiece> {
    val cuts = ArrayList<Int>()
    for (beat in beatsMs.sorted()) {
        if (beat >= 0 && (cuts.isEmpty() || beat - cuts.last() >= minPieceMs.coerceAtLeast(1))) cuts.add(beat)
    }
    if (cuts.size < 2 || clips.isEmpty()) return emptyList()
    val used = IntArray(clips.size)
    val out = ArrayList<MontagePiece>()
    var next = 0
    for (i in 0 until cuts.size - 1) {
        val length = cuts[i + 1] - cuts[i]
        fun fits() = clips.indices.map { (next + it) % clips.size }
            .firstOrNull { clips[it].durationMs - used[it] >= length }
        var found = fits()
        if (found == null && loop) {
            used.fill(0)
            found = fits()
        }
        val index = found ?: break
        val clip = clips[index]
        var from = used[index]
        for (shot in clip.shotsMs.sorted()) {
            if (shot > from && shot < from + length && clip.durationMs - shot >= length) from = shot
        }
        out.add(MontagePiece(clip.id, cuts[i], from, length))
        used[index] = from + length
        next = index + 1
    }
    return out
}

/** Magnetic delete: removes one piece and pulls every later piece back. */
fun List<MontagePiece>.rippleRemove(position: Int): List<MontagePiece> {
    val gone = getOrNull(position) ?: return this
    return filterIndexed { i, _ -> i != position }
        .mapIndexed { i, p -> if (i >= position) p.copy(startMs = p.startMs - gone.durationMs) else p }
}

/**
 * Merges the hit times of the chosen drum bands (kick, snare, hi-hat) into one
 * cut list. Hits closer than [minGapMs] collapse into one; the list given first
 * wins, so pass the most important band first.
 */
fun mergeCuts(bands: List<List<Int>>, minGapMs: Int = 120): List<Int> {
    val gap = minGapMs.coerceAtLeast(1)
    val kept = java.util.TreeSet<Int>()
    for (t in bands.flatten()) {
        if (t < 0) continue
        val before = kept.floor(t)
        val after = kept.ceiling(t)
        if ((before == null || t - before >= gap) && (after == null || after - t >= gap)) kept.add(t)
    }
    return kept.toList()
}

/** Back-to-back placement: the first piece starts at [originMs], no gaps. */
private fun List<MontagePiece>.packed(originMs: Int): List<MontagePiece> {
    var at = originMs
    return map { p -> p.copy(startMs = at).also { at += p.durationMs } }
}

/** Magnetic edit of one piece's length, limited by what its source still has. */
fun List<MontagePiece>.setDuration(position: Int, durationMs: Int, sourceMs: Int): List<MontagePiece> {
    val piece = getOrNull(position) ?: return this
    val max = sourceMs - piece.sourceInMs
    if (max < 1) return this
    val edited = toMutableList()
    edited[position] = piece.copy(durationMs = durationMs.coerceIn(1, max))
    return edited.packed(first().startMs)
}

/** Cuts at timeline time [atMs], drops everything before it and closes the gap. */
fun List<MontagePiece>.cutBefore(atMs: Int): List<MontagePiece> {
    if (isEmpty()) return this
    return mapNotNull { p ->
        val skip = (atMs - p.startMs).coerceAtLeast(0)
        if (skip >= p.durationMs) null
        else p.copy(sourceInMs = p.sourceInMs + skip, durationMs = p.durationMs - skip)
    }.packed(first().startMs)
}

/** Keeps one cut out of [every], to slow the pace of the montage. */
fun paceCuts(cuts: List<Int>, every: Int): List<Int> = cuts.filterIndexed { i, _ -> i % every.coerceAtLeast(1) == 0 }
