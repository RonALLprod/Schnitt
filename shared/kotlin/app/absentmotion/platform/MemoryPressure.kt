package app.absentmotion.platform

/**
 * The running platform's cache purge. The Android host installs the real one
 * (preview frames, thumbnails, picture cache, model copies, native trim), so
 * shared UI can ask for memory back without depending on Android classes.
 */
internal object MemoryPressure {
    var purge: ((level: Int) -> Long)? = null

    /** Drops rebuildable caches and returns the bytes that were actually freed. */
    fun purgeNow(level: Int = 10): Long = runCatching { purge?.invoke(level) }.getOrNull() ?: 0L
}
