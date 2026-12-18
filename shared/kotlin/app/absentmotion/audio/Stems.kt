package app.absentmotion.audio

import androidx.annotation.StringRes
import app.absentmotion.R
import app.absentmotion.platform.Context
import java.io.File
import java.io.RandomAccessFile

/**
 * Splits an audio file into the part both channels share (vocals, the centre)
 * and the part they do not (instrumental, the sides). Real separation of drums,
 * bass, guitar or other needs a separation model, which the app does not ship.
 */
object Stems {
    enum class Stem(@StringRes val label: Int) {
        Vocals(R.string.stem_vocals), Instrumental(R.string.stem_instrumental),
        Drums(R.string.stem_drums), Bass(R.string.stem_bass), Guitar(R.string.stem_guitar), Other(R.string.stem_other),
    }

    /** The stems the app can really produce today. */
    val available = setOf(Stem.Vocals, Stem.Instrumental)

    fun split(context: Context, uri: String, stems: Set<Stem>, folder: File, progress: (Float) -> Unit = {}): Map<Stem, File> {
        val wanted = stems.filterTo(LinkedHashSet()) { it in available }
        if (wanted.isEmpty()) return emptyMap()
        folder.mkdirs()
        val files = wanted.associateWith { File(folder, "${it.name.lowercase()}-${System.nanoTime()}.wav") }
        val writers = files.mapValues { (_, file) -> WavWriter(file) }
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
        progress(1f)
        return files
    }

    /** 16-bit stereo WAV: a placeholder header first, patched with the real sizes on close. */
    private class WavWriter(file: File) : java.io.Closeable {
        private val out = RandomAccessFile(file, "rw")
        private var rate = 0
        private var data = 0L

        init {
            out.write(ByteArray(44))
        }

        fun write(rate: Int, pcm: ShortArray, frames: Int) {
            if (this.rate == 0) this.rate = rate
            val buffer = ByteArray(frames * 4)
            for (i in 0 until frames * 2) {
                buffer[4 * i] = (pcm[i].toInt() and 0xff).toByte()
                buffer[4 * i + 1] = ((pcm[i].toInt() shr 8) and 0xff).toByte()
            }
            out.write(buffer)
            data += buffer.size
        }

        override fun close() {
            try {
                out.seek(0)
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
