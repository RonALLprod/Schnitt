package app.absentmotion.audio

import android.content.Context
import android.net.Uri
import app.absentmotion.ai.AiModel
import app.absentmotion.platform.Log
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs the real BS-RoFormer model through the JNI bridge and the segment
 * pipeline. Skipped unless the GGUF is available (AM_STEM_MODEL, or the
 * default ai-test folder).
 */
class DeskStemsTest {
    private val model = System.getenv("AM_STEM_MODEL")?.let(::File)
        ?: File("../build/ai-test/models/ai/bs-roformer/BSRoformer-anvuew-Q8_0.gguf")

    @Test
    fun theModelSplitsAndTheTwoStemsAddUpToTheMix() = runBlocking {
        assumeTrue("no stem model at $model", model.isFile)
        // <root>/models/ai/bs-roformer/<model>.gguf
        val root = model.parentFile.parentFile.parentFile.parentFile
        val app = object : Context() {
            override val filesDir get() = root
            override val cacheDir get() = File(root, "cache").also { it.mkdirs() }
        }
        assumeTrue("the model is not installed in $root", AiModel.StemModel.installed(app))

        val work = File(root, "stems-test").apply { mkdirs() }
        val input = File(work, "input.wav")
        writeWav(input, 44_100, voice(1.5f))

        val started = System.nanoTime()
        val output = Stems.split(app, Uri.fromFile(input).toString(), setOf(Stems.Stem.Vocals, Stems.Stem.Instrumental), work) {}
        Log.i("AMStemsTest", "split took ${(System.nanoTime() - started) / 1_000_000} ms")

        val mix = read(app, input)
        val vocals = read(app, output.getValue(Stems.Stem.Vocals))
        val instrumental = read(app, output.getValue(Stems.Stem.Instrumental))
        assertEquals(mix.size, vocals.size)
        assertEquals(mix.size, instrumental.size)

        var worst = 0f
        for (i in mix.indices) worst = maxOf(worst, abs(mix[i] - (vocals[i] + instrumental[i])))
        // instrumental is the mix minus the vocals, so the pair reconstructs
        // the mix; only 16-bit rounding separates them. (The vocals themselves
        // can be near-silent: this synthetic tone is not a voice, and the
        // model is a vocal separator.)
        assertTrue("stems differ from the mix by $worst", worst < 2e-4f)
    }

    /** A harmonic voice-like centre plus a quiet side, stereo interleaved. */
    private fun voice(seconds: Float): ShortArray {
        val frames = (44_100 * seconds).toInt()
        return ShortArray(frames * 2) { k ->
            val t = (k / 2) / 44_100.0
            val centre = (1..6).sumOf { h -> sin(2 * PI * 160 * h * t) / h } * 0.15
            val side = sin(2 * PI * 3.1 * t) * 0.02
            val value = centre + if (k % 2 == 0) side else -side
            (value.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
        }
    }

    private fun writeWav(file: File, rate: Int, pcm: ShortArray) {
        val data = pcm.size * 2
        val head = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        head.put("RIFF".toByteArray()); head.putInt(36 + data); head.put("WAVE".toByteArray())
        head.put("fmt ".toByteArray()); head.putInt(16); head.putShort(1); head.putShort(2)
        head.putInt(rate); head.putInt(rate * 4); head.putShort(4); head.putShort(16)
        head.put("data".toByteArray()); head.putInt(data)
        val samples = ByteArray(data)
        for (i in pcm.indices) {
            samples[2 * i] = (pcm[i].toInt() and 0xff).toByte()
            samples[2 * i + 1] = ((pcm[i].toInt() shr 8) and 0xff).toByte()
        }
        file.outputStream().use { it.write(head.array()); it.write(samples) }
    }

    private fun read(app: Context, file: File): FloatArray {
        val out = ArrayList<Float>()
        PcmDecoder(app, Uri.fromFile(file).toString()).use { decoder ->
            while (true) {
                val chunk = decoder.next() ?: break
                assertEquals(44_100, chunk.rate)
                for (i in 0 until chunk.frames * 2) out += chunk.pcm[i] / 32768f
            }
        }
        return out.toFloatArray()
    }
}
