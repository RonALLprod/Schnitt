package app.absentmotion.ai

/** Hesitation sounds only. Real words such as "este", "pues", "um" (Portuguese) or "mm" are never removed. */
private val Hesitation = Regex("""(?iu)(?<![\p{L}\p{N}'’-])(?:e+h+|e+m{2,}|m{3,}|h+m+|u+h+m*|u+m{2,}|a+h{2,})(?![\p{L}\p{N}'’-])(?:\s*(?:,|\.{3}|…))?""")
private val Spaces = Regex("""\s+""")
private val SpaceBeforeMark = Regex("""\s+([,.;:!?…])""")
private val LeftoverComma = Regex("""^[,;:\s]+|([¿¡])[,;:\s]+""")

/**
 * Removes hesitations, tidies spacing and capitalises the start of each sentence.
 * A caption left with no words keeps its text and is marked as skipped, so nothing is lost.
 */
internal fun cleanCaptionTranscript(chunks: List<Chunk>, excluded: Set<Int>): CaptionTranscriptEdit {
    val skipped = excluded.toMutableSet()
    var sentenceStart = true
    val result = chunks.mapIndexed { index, chunk ->
        if (index in excluded) return@mapIndexed chunk
        var text = chunk.text.replace(Hesitation, "").replace(Spaces, " ").trim()
        text = text.replace(SpaceBeforeMark, "$1").replace(LeftoverComma, "$1")
        if (text.none { it.isLetterOrDigit() }) {
            skipped += index
            return@mapIndexed chunk
        }
        if (sentenceStart) {
            val first = text.indexOfFirst { it.isLetterOrDigit() }
            text = text.substring(0, first) + text[first].uppercaseChar() + text.substring(first + 1)
        }
        sentenceStart = text.last() in ".!?…"
        chunk.copy(text = text)
    }
    return CaptionTranscriptEdit(result, skipped)
}
