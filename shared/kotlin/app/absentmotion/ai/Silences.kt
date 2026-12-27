package app.absentmotion.ai

import android.content.Context
import app.absentmotion.audio.OfflineMix
import app.absentmotion.audio.Resampler
import app.absentmotion.model.Scene
import java.io.Closeable
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val WINDOW_MS = 20
private const val SHORTEST_SILENCE_MS = 500
private const val PADDING_MS = 120

/**
 * The parts of [pcm] to keep, as (start, length) in milliseconds. A pause is cut only when it lasts
 * half a second or more, and some air is left on both sides so words are not clipped.
 */
internal fun audibleSpans(pcm: FloatArray, rate: Int, lengthMs: Int): List<Pair<Int, Int>> {
    val size = rate * WINDOW_MS / 1000
    val levels = FloatArray(lengthMs / WINDOW_MS) { w ->
        val from = w * size
        val to = minOf(pcm.size, from + size)
        var sum = 0.0
        for (i in from until to) sum += pcm[i] * pcm[i]
        if (to > from) sqrt(sum / (to - from)).toFloat() else 0f
    }
    if (levels.isEmpty()) return listOf(0 to lengthMs)
    // Quiet is measured against this clip's own loud parts, with a floor for near-silent recordings.
    val loud = levels.sorted()[(levels.size - 1) * 95 / 100]
    val threshold = maxOf(loud * 0.08f, 0.004f)
    val cuts = ArrayList<Pair<Int, Int>>()
    var quietFrom = -1
    for (w in 0..levels.size) {
        val quiet = w < levels.size && levels[w] < threshold
        if (quiet && quietFrom < 0) quietFrom = w
        if (!quiet && quietFrom >= 0) {
            val start = quietFrom * WINDOW_MS
            val end = if (w == levels.size) lengthMs else w * WINDOW_MS
            if (end - start >= SHORTEST_SILENCE_MS) {
                val from = if (start == 0) 0 else start + PADDING_MS
                val to = if (end == lengthMs) lengthMs else end - PADDING_MS
                if (to > from) cuts += from to to
            }
            quietFrom = -1
        }
    }
    val keep = ArrayList<Pair<Int, Int>>()
    var at = 0
    for ((from, to) in cuts) {
        if (from > at) keep += at to from - at
        at = to
    }
    if (at < lengthMs) keep += at to lengthMs - at
    return keep
}

/** Listens to one layer and returns what [audibleSpans] would keep of it. Nothing leaves the device. */
internal suspend fun layerAudibleSpans(context: Context, scene: Scene, layerId: Long): List<Pair<Int, Int>> {
    val input = scene.captionInput(layerId)
    val length = input.endMs - input.startMs
    check(length <= CAPTION_WINDOW_MS) { "El clip dura más de 10 minutos; divídelo primero" }
    val mix = withContext(Dispatchers.IO) { OfflineMix.of(context, input.scene, Resampler.ULTRA) } ?: error("Este clip no tiene sonido")
    return try {
        withContext(Dispatchers.IO) { audibleSpans(speechPcm(mix, input.startMs, input.endMs) {}, SPEECH_RATE, length) }
    } finally {
        (mix as? Closeable)?.close()
    }
}
