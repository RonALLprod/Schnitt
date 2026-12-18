package app.absentmotion.audio

import java.util.function.IntConsumer

/**
 * The native BS-RoFormer bridge. Loaded on first use; every call is made from
 * a worker thread, and [nativeProcess] polls the cancel callback through the
 * progress listener so a cancelled job stops inside the engine.
 */
internal object StemsNative {
    @Volatile private var loaded = false

    fun load(): Boolean {
        if (loaded) return true
        return runCatching { app.absentmotion.platform.loadStemsLibrary(); loaded = true }.isSuccess
    }

    external fun nativeLoad(path: String): Long
    external fun nativeDefaults(handle: Long): IntArray?
    external fun nativeProcess(handle: Long, pcm: FloatArray, chunk: Int, overlap: Int, progress: IntConsumer): Array<FloatArray>?
    external fun nativeCancel(handle: Long)
    external fun nativeClose(handle: Long)
}
