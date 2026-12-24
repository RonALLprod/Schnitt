package app.absentmotion.audio

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class DrumHitsTest {
    private val rate = Beats.ANALYSIS_RATE
    private val pcm = FloatArray(rate * 8)
    private val noise = Random(7)
    private val bass = (0 until 8).map { 500 + it * 900 }
    private val snares = (0 until 7).map { 950 + it * 900 }
    private val hats = (0 until 7).map { 1250 + it * 900 }

    private fun put(atMs: Int, lengthMs: Int, decayMs: Int, sample: (Double) -> Double) {
        val from = atMs * rate / 1000
        for (i in 0 until lengthMs * rate / 1000) {
            if (from + i >= pcm.size) return
            val t = i.toDouble() / rate
            val envelope = exp(-t * 1000 / decayMs) * minOf(1.0, i / (rate * 0.003))
            pcm[from + i] += (sample(t) * envelope).toFloat()
        }
    }

    /** Noise with the lows removed, as a cymbal or a snare wire has. */
    private fun hiss(order: Int): () -> Double {
        val last = DoubleArray(order)
        return {
            var v = noise.nextDouble() * 2 - 1
            for (i in 0 until order) {
                val next = (v - last[i]) / 2
                last[i] = v
                v = next
            }
            v
        }
    }

    private fun analysis(): BeatAnalysis {
        for (at in bass) put(at, 300, 110) { 0.7 * sin(2 * PI * 55 * it) }
        for (at in snares) {
            val wire = hiss(1)
            put(at, 160, 45) { 0.35 * sin(2 * PI * 200 * it) + 0.6 * wire() }
        }
        for (at in hats) {
            val metal = hiss(4)
            put(at, 60, 15) { 0.8 * metal() }
        }
        return Beats.analyze(pcm, rate)
    }

    private fun near(hits: List<BeatHit>, atMs: Int) = hits.any { abs(it.atMs - atMs) <= 70 }

    @Test fun findsThe808AndNotTheHats() {
        val hits = analysis().drums(snare = false)
        assertTrue("808 missed in $hits", bass.all { near(hits, it) })
        assertTrue("hi-hat taken for an 808 in $hits", hats.none { near(hits, it) })
    }

    @Test fun findsTheSnareAndNeitherHatsNorBass() {
        val hits = analysis().drums(snare = true)
        assertTrue("snare missed in $hits", snares.all { near(hits, it) })
        assertTrue("hi-hat taken for a snare in $hits", hats.none { near(hits, it) })
        assertTrue("808 taken for a snare in $hits", bass.none { near(hits, it) })
    }
}
