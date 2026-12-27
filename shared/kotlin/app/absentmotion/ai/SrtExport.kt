package app.absentmotion.ai

/** SubRip text of the captions that are not skipped. */
internal fun toSrt(chunks: List<Chunk>, excluded: Set<Int>): String {
    fun time(ms: Int) = "%02d:%02d:%02d,%03d".format(java.util.Locale.ROOT, ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
    return chunks.filterIndexed { i, c -> i !in excluded && c.text.isNotBlank() }
        .mapIndexed { n, c -> "${n + 1}\n${time(c.startMs)} --> ${time(c.endMs)}\n${c.text.trim().replace(Regex("\\n\\s*\\n"), "\n")}\n" }
        .joinToString("\n")
}
