package app.absentmotion.audio

import androidx.annotation.StringRes
import app.absentmotion.R
import app.absentmotion.ai.AiModel
import app.absentmotion.i18n.AppText
import app.absentmotion.platform.Context
import java.io.File
import java.io.RandomAccessFile
import java.util.function.IntConsumer
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.isActive

/**
 * Splits an audio file into stems. With the BS-RoFormer model installed this is
 * real model separation (vocals against the rest); without it, the part both
 * channels share (vocals, the centre) and the part they do not (instrumental,
 * the sides) are the only honest split available. Drums, bass, guitar and other
 * need a model that separates them, which the app does not ship.
 */
object Stems {
    enum class Stem(@StringRes val label: Int) {
        Vocals(R.string.stem_vocals), Instrumental(R.string.stem_instrumental),
        Drums(R.string.stem_drums), Bass(R.string.stem_bass), Guitar(R.string.stem_guitar), Other(R.string.stem_other),
    }

    /** The stems the app can really produce today. */
    val available = setOf(Stem.Vocals, Stem.Instrumental)

    const val RATE = 44100
    private const val SEGMENT_SECONDS = 24
    private const val OVERLAP_SECONDS = 2
    private const val MOBILE_CHUNK = 176400

    fun modelInstalled(context: Context): Boolean = AiModel.StemModel.installed(context)

    fun modelFile(context: Context): File? = AiModel.StemModel.files.firstOrNull()
        ?.let { AiModel.StemModel.file(context, it.name) }?.takeIf { it.isFile }

    fun modelBytes(): Long = AiModel.StemModel.bytes

    suspend fun split(context: Context, uri: String, stems: Set<Stem>, folder: File, progress: (Float) -> Unit = {}): Map<Stem, File> {
        val wanted = stems.filterTo(LinkedHashSet()) { it in available }
        if (wanted.isEmpty()) return emptyMap()
        folder.mkdirs()
        val model = modelFile(context)
        return if (model != null && StemsNative.load()) splitModel(context, uri, wanted, folder, model, progress)
        else splitCentre(context, uri, wanted, folder, progress)
    }

    // ------------------------------------------------------------- centre split

    private fun splitCentre(context: Context, uri: String, wanted: Set<Stem>, folder: File, progress: (Float) -> Unit): Map<Stem, File> {
        val stamp = System.nanoTime()
        val files = wanted.associateWith { File(folder, "${it.name.lowercase()}-$stamp.wav") }
        val writers = files.mapValues { (_, file) -> WavWriter(file) }
        var stereo = false
        try {
            PcmDecoder(context, uri).use { decoder ->
                val total = decoder.durationUs.coerceAtLeast(1)
                while (true) {
                    val chunk = decoder.next() ?: break
                    val vocals = ShortArray(chunk.frames * 2)
                    val instrumental = ShortArray(chunk.frames * 2)
                    for (i in 0 until chunk.frames) {
                        val left = chunk.pcm[2 * i].toInt()
                        val right = chunk.pcm[2 * i + 1].toInt()
                        if (left != right) stereo = true
                        val middle = ((left + right) / 2).toShort()
                        val side = ((left - right) / 2).toShort()
                        vocals[2 * i] = middle
                        vocals[2 * i + 1] = middle
                        instrumental[2 * i] = side
                        instrumental[2 * i + 1] = side
                    }
                    writers[Stem.Vocals]?.write(chunk.rate, vocals, chunk.frames)
                    writers[Stem.Instrumental]?.write(chunk.rate, instrumental, chunk.frames)
                    progress((chunk.ptsUs.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        } finally {
            writers.values.forEach { runCatching { it.close() } }
        }
        if (!stereo) {
            files.values.forEach { it.delete() }
            error(AppText.get(R.string.split_audio_needs_stereo))
        }
        progress(1f)
        return files
    }

    // -------------------------------------------------------------- model split

    /**
     * Runs the model on overlapping segments so a long song never holds more
     * than one segment of audio in memory, and crossfades segment joins.
     */
    private suspend fun splitModel(context: Context, uri: String, wanted: Set<Stem>, folder: File, model: File, progress: (Float) -> Unit): Map<Stem, File> {
        val handle = StemsNative.nativeLoad(model.path)
        if (handle == 0L) error(AppText.get(R.string.ai_model_failed))
        val stamp = System.nanoTime()
        val files = wanted.associateWith { File(folder, "${it.name.lowercase()}-$stamp.wav") }
        val writers = files.mapValues { (_, file) -> WavWriter(file, RATE) }
        val segment = SEGMENT_SECONDS * RATE
        val overlap = OVERLAP_SECONDS * RATE
        val step = segment - overlap
        val defaults = StemsNative.nativeDefaults(handle)
        val chunk = (defaults?.getOrNull(0) ?: MOBILE_CHUNK).coerceIn(RATE, MOBILE_CHUNK)
        val passes = (defaults?.getOrNull(1) ?: 2).coerceIn(1, 2)
        val alive = coroutineContext
        val samples = Samples()
        val resampler = SincResampler()
        var start = 0L
        var tailVocals: FloatArray? = null
        var tailInstrumental: FloatArray? = null
        // Overall progress across the whole song: one bar that only moves forward,
        // instead of one full sweep per 24-second segment.
        var shown = 0f
        fun report(processed: Double, totalFrames: Double) {
            val value = stemProgress(processed, totalFrames)
            if (value > shown) {
                shown = value
                progress(value)
            }
        }
        try {
            PcmDecoder(context, uri).use { decoder ->
                val totalFrames = if (decoder.durationUs > 0) decoder.durationUs * RATE / 1_000_000.0 else 0.0
                var ended = false
                while (true) {
                    if (samples.frames < segment && !ended) {
                        val next = decoder.next()
                        if (next == null) {
                            ended = true
                            resampler.finish { frame -> samples.add(frame[0], frame[1]) }
                        } else {
                            resampler.feed(next.pcm, next.frames, next.rate) { frame -> samples.add(frame[0], frame[1]) }
                        }
                        report((start + samples.frames).toDouble(), totalFrames)
                        continue
                    }
                    val take = minOf(segment, samples.frames)
                    if (take < RATE / 4) break
                    val block = samples.take(take)
                    app.absentmotion.platform.Log.i("AMStems", "segment at ${start / RATE}s, $take frames, chunk $chunk")
                    val out = StemsNative.nativeProcess(handle, block, chunk, passes, IntConsumer { value ->
                        if (!alive.isActive) StemsNative.nativeCancel(handle)
                        report(start + take * value / 1000.0, totalFrames)
                    })
                    if (out == null) {
                        if (!alive.isActive) throw kotlinx.coroutines.CancellationException()
                        error(AppText.get(R.string.ai_model_failed))
                    }
                    val vocals = out.getOrNull(0) ?: error(AppText.get(R.string.ai_model_failed))
                    val instrumental = out.getOrNull(1) ?: FloatArray(block.size) { block[it] - vocals[it] }
                    val blend = if (tailVocals != null && tailInstrumental != null) minOf(overlap, take, tailVocals.size / 2) else 0
                    val voc = writers[Stem.Vocals]
                    val ins = writers[Stem.Instrumental]
                    if (blend > 0) {
                        val blendedV = vocals.copyOf(blend * 2)
                        val blendedI = instrumental.copyOf(blend * 2)
                        for (i in 0 until blend) {
                            val t = (i + 0.5f) / blend
                            for (c in 0..1) {
                                blendedV[2 * i + c] = tailVocals!![2 * i + c] * (1 - t) + vocals[2 * i + c] * t
                                blendedI[2 * i + c] = tailInstrumental!![2 * i + c] * (1 - t) + instrumental[2 * i + c] * t
                            }
                        }
                        voc?.overwrite(start, blendedV, blend)
                        ins?.overwrite(start, blendedI, blend)
                        voc?.append(vocals, blend, take - blend)
                        ins?.append(instrumental, blend, take - blend)
                    } else {
                        voc?.append(vocals, 0, take)
                        ins?.append(instrumental, 0, take)
                    }
                    val keep = minOf(overlap, take)
                    tailVocals = vocals.copyOfRange((take - keep) * 2, take * 2)
                    tailInstrumental = instrumental.copyOfRange((take - keep) * 2, take * 2)
                    start += minOf(step, samples.frames)
                    samples.drop(minOf(step, samples.frames))
                    if (ended && samples.frames == 0) break
                }
            }
        } finally {
            writers.values.forEach { runCatching { it.close() } }
            StemsNative.nativeClose(handle)
        }
        progress(1f)
        app.absentmotion.library.Achievements.add(context, app.absentmotion.library.Achievement.Counter.Stems)
        return files
    }

    // ------------------------------------------------------------------ helpers

    /**
     * Overall progress of the model split in 0..0.98, where 1 is reserved for the
     * end. With a known length it is processed frames over total frames; without
     * one it eases towards the cap so the bar still moves with the work done.
     */
    internal fun stemProgress(processed: Double, total: Double): Float =
        if (total > 0) (processed / total).toFloat().coerceIn(0f, 0.98f)
        else (1.0 - kotlin.math.exp(-processed / (RATE * 120.0))).toFloat().coerceIn(0f, 0.98f)

    /** A growable stereo interleaved float buffer. */
    private class Samples {
        var data = FloatArray(RATE * 2 * 4)
            private set
        var size = 0
            private set

        val frames get() = size / 2

        private fun room(frames: Int) {
            if (2 * frames <= data.size) return
            var wanted = data.size
            while (wanted < 2 * frames) wanted *= 2
            data = data.copyOf(wanted)
        }

        fun add(left: Float, right: Float) {
            room(frames + 1)
            data[size++] = left
            data[size++] = right
        }

        fun take(frames: Int): FloatArray = data.copyOfRange(0, frames * 2)

        fun drop(frames: Int) {
            size -= frames * 2
            System.arraycopy(data, frames * 2, data, 0, size)
        }
    }

    /** Streaming stereo resampler to 44.1 kHz using the app's sinc kernel. */
    private class SincResampler {
        private var from = 0
        private var step = 1.0
        private val sinc = SincBank()
        private val pair = FloatArray(2)
        private var window = FloatArray((8192 + 4 * Resampler.TAPS) * 2)
        private var base = -2L * Resampler.TAPS
        private var filled = 2 * Resampler.TAPS
        private var position = 0.0
        private var fed = 0L
        private var emitted = 0L

        fun feed(pcm: ShortArray, frames: Int, rate: Int, sink: (FloatArray) -> Unit) {
            if (rate != from) {
                from = rate
                step = from.toDouble() / RATE
            }
            fed += frames
            var read = 0
            while (read < frames) {
                val room = window.size / 2 - filled
                if (room <= 0) {
                    compact(true)
                    continue
                }
                val take = minOf(room, frames - read)
                for (i in 0 until take) {
                    window[2 * (filled + i)] = pcm[2 * (read + i)] / 32768f
                    window[2 * (filled + i) + 1] = pcm[2 * (read + i) + 1] / 32768f
                }
                filled += take
                read += take
                while (true) {
                    val j = position.toLong()
                    if (j + Resampler.TAPS >= base + filled) break
                    Resampler.sample(window, (j - base).toInt(), (position - j).toFloat(), Resampler.ULTRA, step, pair, sinc)
                    sink(pair)
                    emitted++
                    position += step
                }
                compact(false)
            }
        }

        /** Emits the last frames, which need silence past the end of the input. */
        fun finish(sink: (FloatArray) -> Unit) {
            if (from == 0) return
            val total = (fed * RATE + from / 2) / from
            while (emitted < total) {
                val j = position.toLong()
                if (j + Resampler.TAPS >= base + filled) {
                    val room = window.size / 2 - filled
                    if (room <= 0) { compact(true); continue }
                    val take = minOf(room, 64)
                    window.fill(0f, 2 * filled, 2 * (filled + take))
                    filled += take
                    continue
                }
                Resampler.sample(window, (j - base).toInt(), (position - j).toFloat(), Resampler.ULTRA, step, pair, sinc)
                sink(pair)
                emitted++
                position += step
                compact(false)
            }
        }

        private fun compact(grow: Boolean) {
            val keep = (position.toLong() - Resampler.TAPS - base).toInt().coerceIn(0, filled)
            if (keep <= 0) {
                if (grow) window = window.copyOf(window.size * 2)
                return
            }
            System.arraycopy(window, 2 * keep, window, 0, 2 * (filled - keep))
            base += keep
            filled -= keep
        }
    }

    /** 16-bit stereo WAV: a placeholder header first, patched with the real sizes on close. */
    private class WavWriter(file: File, initialRate: Int = 0) : java.io.Closeable {
        private val out = RandomAccessFile(file, "rw")
        private var rate = initialRate
        private var frames = 0L

        init {
            out.write(ByteArray(44))
        }

        fun append(pcm: FloatArray, from: Int, count: Int) {
            out.seek(44 + frames * 4)
            write(pcm, from, count)
            frames += count
        }

        /** Rewrites frames already in the file, for the overlap crossfade. */
        fun overwrite(frame: Long, pcm: FloatArray, count: Int) {
            out.seek(44 + frame * 4)
            write(pcm, 0, count)
        }

        private fun write(pcm: FloatArray, from: Int, count: Int) {
            val buffer = ByteArray(count * 4)
            for (i in 0 until count * 2) {
                val value = (pcm[from * 2 + i] * 32767f).toInt().coerceIn(-32768, 32767)
                buffer[2 * i] = (value and 0xff).toByte()
                buffer[2 * i + 1] = ((value shr 8) and 0xff).toByte()
            }
            out.write(buffer)
        }

        fun write(rate: Int, pcm: ShortArray, count: Int) {
            if (this.rate == 0) this.rate = rate
            out.seek(44 + frames * 4)
            val buffer = ByteArray(count * 4)
            for (i in 0 until count * 2) {
                buffer[2 * i] = (pcm[i].toInt() and 0xff).toByte()
                buffer[2 * i + 1] = ((pcm[i].toInt() shr 8) and 0xff).toByte()
            }
            out.write(buffer)
            frames += count
        }

        override fun close() {
            try {
                out.seek(0)
                val data = frames * 4
                val head = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                head.put("RIFF".toByteArray())
                head.putInt((36 + data).toInt())
                head.put("WAVE".toByteArray())
                head.put("fmt ".toByteArray())
                head.putInt(16)
                head.putShort(1)
                head.putShort(2)
                head.putInt(rate)
                head.putInt(rate * 4)
                head.putShort(4)
                head.putShort(16)
                head.put("data".toByteArray())
                head.putInt(data.toInt())
                out.write(head.array())
            } finally {
                out.close()
            }
        }
    }
}
