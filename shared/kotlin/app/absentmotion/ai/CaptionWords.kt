package app.absentmotion.ai

/** Words with timing for a reviewed transcript. Real timings are kept while a caption's word count is unchanged. */
internal fun captionWords(chunks: List<Chunk>, known: List<Word>): List<Word> = chunks.flatMap { chunk ->
    val tokens = chunk.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val inside = known.filter { (it.startMs + it.endMs) / 2 in chunk.startMs until chunk.endMs }
    if (inside.size == tokens.size) tokens.mapIndexed { i, t -> Word(t, maxOf(inside[i].startMs, chunk.startMs), minOf(inside[i].endMs, chunk.endMs)) }
    else spreadWords(tokens, chunk.startMs, chunk.endMs)
}

/** Divides a span between words in proportion to their length. */
internal fun spreadWords(tokens: List<String>, startMs: Int, endMs: Int): List<Word> {
    val total = tokens.sumOf { it.length }.coerceAtLeast(1).toLong()
    var before = 0L
    return tokens.map { t ->
        val from = startMs + ((endMs - startMs) * before / total).toInt()
        before += t.length
        Word(t, from, startMs + ((endMs - startMs) * before / total).toInt())
    }
}

/** Captions of at most [most] words. Skipped captions are left exactly as they were. */
internal fun regroupCaptions(chunks: List<Chunk>, excluded: Set<Int>, known: List<Word>, most: Int): CaptionTranscriptEdit {
    val out = ArrayList<Chunk>()
    val skipped = HashSet<Int>()
    val run = ArrayList<Chunk>()
    fun flush() {
        captionWords(run, known).chunked(most.coerceAtLeast(1)).forEach { group ->
            out += Chunk(group.joinToString(" ") { it.text }, group.first().startMs, maxOf(group.last().endMs, group.first().startMs + 1))
        }
        run.clear()
    }
    chunks.forEachIndexed { i, chunk ->
        if (i in excluded) { flush(); skipped += out.size; out += chunk } else run += chunk
    }
    flush()
    return CaptionTranscriptEdit(out, skipped)
}

/** Splits the caption at [index] before its word number [word]. */
internal fun splitCaptionAt(chunks: List<Chunk>, excluded: Set<Int>, known: List<Word>, index: Int, word: Int): CaptionTranscriptEdit? {
    val chunk = chunks.getOrNull(index) ?: return null
    val words = captionWords(listOf(chunk), known)
    if (word <= 0 || word >= words.size) return null
    val cut = words[word].startMs.coerceIn(chunk.startMs + 1, maxOf(chunk.startMs + 1, chunk.endMs - 1))
    val left = Chunk(words.take(word).joinToString(" ") { it.text }, chunk.startMs, cut)
    val right = Chunk(words.drop(word).joinToString(" ") { it.text }, cut, chunk.endMs)
    val skipped = excluded.flatMap { if (it < index) listOf(it) else if (it == index) listOf(it, it + 1) else listOf(it + 1) }.toSet()
    return CaptionTranscriptEdit(chunks.take(index) + left + right + chunks.drop(index + 1), skipped)
}

/** Moves a caption's start or end, never past its neighbours and never below 100 ms long. */
internal fun nudgeCaption(chunks: List<Chunk>, index: Int, start: Boolean, byMs: Int): List<Chunk> {
    val c = chunks.getOrNull(index) ?: return chunks
    val next = if (start) {
        val low = chunks.getOrNull(index - 1)?.endMs ?: 0
        c.copy(startMs = (c.startMs + byMs).coerceIn(minOf(low, c.startMs), maxOf(c.startMs, c.endMs - 100)))
    } else {
        val high = chunks.getOrNull(index + 1)?.startMs ?: Int.MAX_VALUE
        c.copy(endMs = (c.endMs + byMs).coerceIn(minOf(c.endMs, c.startMs + 100), maxOf(high, c.endMs)))
    }
    return chunks.toMutableList().also { it[index] = next }
}

/**
 * Puts the person's own [lyrics] on the times Gemini found. The lyric text is never changed.
 * Words Gemini could not place are spread over the gap between the placed neighbours.
 */
internal fun alignedWords(lyrics: String, times: Map<Int, Pair<Int, Int>>, lengthMs: Int): List<Word> {
    val tokens = lyrics.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val out = ArrayList<Word>(tokens.size)
    var i = 0
    var floor = 0
    while (i < tokens.size) {
        val t = times[i]?.takeIf { it.first >= floor && it.second > it.first && it.first < lengthMs }
        if (t != null) {
            out += Word(tokens[i], t.first, minOf(t.second, lengthMs))
            floor = t.first
            i++
            continue
        }
        var j = i + 1
        while (j < tokens.size && times[j]?.let { it.first >= floor && it.second > it.first && it.first < lengthMs } != true) j++
        val from = out.lastOrNull()?.endMs ?: 0
        val to = if (j < tokens.size) times.getValue(j).first else minOf(lengthMs, from + 400 * (j - i))
        out += spreadWords(tokens.subList(i, j), from, maxOf(from + (j - i), to))
        i = j
    }
    return out
}
