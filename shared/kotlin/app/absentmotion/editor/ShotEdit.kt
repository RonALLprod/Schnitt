package app.absentmotion.editor

/** A stretch of a clip, in ms from its start: [start] inclusive, [end] exclusive. */
data class Span(val start: Int, val end: Int) {
    val length: Int get() = end - start
}

/**
 * Splits a clip of [durationMs] at its shot changes. Shots shorter than [minMs]
 * (flashes, glitches) are absorbed by the shot before them, and a too-short last
 * shot is absorbed as well, so no tiny leftovers appear on the timeline.
 */
fun shotSegments(durationMs: Int, shotsMs: List<Int>, minMs: Int = 200): List<Span> {
    if (durationMs <= 0) return emptyList()
    val floor = minMs.coerceAtLeast(1)
    val bounds = ArrayList<Int>()
    bounds.add(0)
    for (shot in shotsMs.sorted()) {
        if (shot <= 0 || shot >= durationMs) continue
        if (shot - bounds.last() >= floor && durationMs - shot >= floor) bounds.add(shot)
    }
    bounds.add(durationMs)
    return bounds.zipWithNext { a, b -> Span(a, b) }
}

/**
 * Finds the exact moment of a cut between [lo] (known to be before the cut) and
 * [hi] (known to be after it) by halving the interval. [jumped] tells whether the
 * picture at the first time looks like a different shot than at the second.
 * Returns the first time that already shows the new shot.
 */
fun refineCut(lo: Int, hi: Int, resolutionMs: Int = 34, jumped: (Int, Int) -> Boolean): Int {
    var a = lo
    var b = hi
    while (b - a > resolutionMs.coerceAtLeast(1)) {
        val mid = (a + b) ushr 1
        if (jumped(a, mid)) b = mid else a = mid
    }
    return b
}

/**
 * "Edit" montage: like [planMontage], but every piece starts exactly at the start of
 * a shot, so each beat lands on a fresh picture instead of the middle of a take.
 * Clips alternate; a shot that is too short for the beat slot is skipped. When no
 * shot fits anywhere, [loop] starts the material over and, as a last resort, a
 * piece may start inside a shot so the montage never stops early.
 */
fun planShotEdit(beatsMs: List<Int>, clips: List<MontageClip>, minPieceMs: Int = 120, loop: Boolean = true): List<MontagePiece> {
    val cuts = ArrayList<Int>()
    for (beat in beatsMs.sorted()) {
        if (beat >= 0 && (cuts.isEmpty() || beat - cuts.last() >= minPieceMs.coerceAtLeast(1))) cuts.add(beat)
    }
    if (cuts.size < 2 || clips.isEmpty()) return emptyList()
    val spans = clips.map { shotSegments(it.durationMs, it.shotsMs, minPieceMs) }
    val used = IntArray(clips.size)
    val out = ArrayList<MontagePiece>()
    var next = 0
    for (i in 0 until cuts.size - 1) {
        val length = cuts[i + 1] - cuts[i]
        // The take whose length best matches the gap between hits wins: short gaps get short takes and
        // long gaps long ones. Repeating the previous clip is avoided; ties keep the given order.
        fun aligned(): Pair<Int, Span>? = clips.indices.mapNotNull { step ->
            val index = (next + step) % clips.size
            spans[index].firstOrNull { it.start >= used[index] && it.length >= length }?.let { index to it }
        }.minByOrNull { (index, span) ->
            (span.length - length).toFloat() / maxOf(1, length) + if (out.lastOrNull()?.clipId == clips[index].id) 2f else 0f
        }
        fun loose(): Int? = clips.indices.map { (next + it) % clips.size }.firstOrNull { clips[it].durationMs - used[it] >= length }
        var found = aligned()
        if (found == null && loop) {
            used.fill(0)
            found = aligned()
        }
        if (found != null) {
            val (index, span) = found
            out.add(MontagePiece(clips[index].id, cuts[i], span.start, length))
            used[index] = span.end
            next = index + 1
            continue
        }
        val index = loose() ?: if (loop) { used.fill(0); loose() } else null
        if (index == null) break
        out.add(MontagePiece(clips[index].id, cuts[i], used[index], length))
        used[index] += length
        next = index + 1
    }
    return out
}

/** Magnetic close-up: pieces keep their order and lengths, back to back from [originMs]. */
fun List<Span>.closeUp(originMs: Int): List<Span> {
    var at = originMs
    return map { Span(at, at + it.length).also { s -> at = s.end } }
}

/** Where each of [lengths] lands after pulling every clip back to [originMs], with no gaps. */
fun packStarts(lengths: List<Int>, originMs: Int): List<Int> {
    var at = originMs
    return lengths.map { at.also { _ -> at += it } }
}

/**
 * Frame numbers where the picture jumps, from how much each frame differs from the one before.
 * [pixels] is the mean change per pixel (0..255) on a small grid; [tones] is how much the overall
 * brightness spread changed (0..1). A change of shot moves the tones. A jump cut inside one shot
 * barely does, but it is a lone spike far above the movement around it.
 */
fun cutFrames(pixels: FloatArray, tones: FloatArray): List<Int> = pixels.indices.filter { i ->
    if (i == 0) return@filter false
    if (tones[i] > 0.35f) return@filter true
    val around = (maxOf(1, i - 8)..minOf(pixels.size - 1, i + 8)).filter { it != i }.map { pixels[it] }.sorted()
    val usual = if (around.isEmpty()) 0f else around[around.size / 2]
    pixels[i] > 9f && pixels[i] > usual * 2.8f + 4f
}
