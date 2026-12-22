package app.absentmotion.editor

import android.media.MediaMetadataRetriever
import app.absentmotion.audio.soundUri
import app.absentmotion.model.Layer
import app.absentmotion.model.Scene
import app.absentmotion.model.VideoTiming
import app.absentmotion.model.isMask
import app.absentmotion.model.trimmedTo
import app.absentmotion.platform.Context
import kotlin.math.abs
import kotlin.math.roundToInt

/** Masks depend on layer order, so masks and masked layers are left untouched. */
private fun Scene.isMaskedOrMask(id: Long): Boolean {
    val list = layers
    val i = list.indexOfFirst { it.id == id }
    return i >= 0 && (list.isMask(i) || (i + 1 < list.size && list.isMask(i + 1)))
}

/** Video layers the montage may cut up, in timeline order. */
internal fun Scene.montageClips(audioId: Long): List<Layer> =
    layers.filter { it.id != audioId && it.kind != "audio" && it.mediaFill?.video == true && !isMaskedOrMask(it.id) }
        .sortedBy { it.startTime }

/** Replaces [originals] with trimmed copies placed as [pieces] say. */
private fun Scene.rebuild(originals: List<Layer>, pieces: List<MontagePiece>): Scene {
    val byId = originals.associateBy { it.id }
    var out = this
    for (layer in originals) out = out.remove(layer.id)
    for (piece in pieces) {
        val base = byId[piece.clipId] ?: continue
        val from = base.startTime + piece.sourceInMs
        val cut = base.trimmedTo(from, from + piece.durationMs - 1)
        val clean = cut.copy(node = cut.node.copy(children = cut.node.children.filterNot { it.name == "beatLink" }))
        out = out.add(clean.withId(out.freeLayerId()).withTimes(piece.startMs, piece.startMs + piece.durationMs - 1))
    }
    return out
}

/** Builds the montage from drum hits (times relative to the audio layer). Returns the piece count. */
internal fun EditorState.applyMontage(audioId: Long, drumHitsMs: List<List<Int>>, shots: Map<Long, List<Int>>,
    every: Int = 1, loop: Boolean = true, seed: Int = 0,
): Int {
    val audio = scene.layer(audioId)?.takeIf { it.soundUri != null } ?: return 0
    val originals = scene.montageClips(audioId)
    val cuts = paceCuts(mergeCuts(drumHitsMs), every).map { scene.frameStart(scene.frameAt(audio.startTime + it)) }
    val ordered = if (seed == 0) originals else originals.shuffled(kotlin.random.Random(seed))
    val clips = ordered.map { MontageClip(it.id, it.endTime - it.startTime + 1, shots[it.id].orEmpty()) }
    val pieces = planMontage(cuts, clips, loop = loop)
    if (pieces.isEmpty()) return 0
    edit { it.rebuild(originals, pieces) }
    return pieces.size
}

/** Removes all video before the playhead and pulls the rest back, without gaps. */
internal fun EditorState.cutVideoBeforePlayhead(audioId: Long): Boolean {
    val originals = scene.montageClips(audioId)
    if (originals.isEmpty()) return false
    var at = originals.first().startTime
    val packed = originals.map { l ->
        val length = l.endTime - l.startTime + 1
        MontagePiece(l.id, at, 0, length).also { at += length }
    }
    val head = scene.frameStart(frame)
    val skip = originals.zip(packed).sumOf { (l, p) -> (head - l.startTime).coerceIn(0, p.durationMs) }
    if (skip <= 0) return false
    val pieces = packed.cutBefore(packed.first().startMs + skip)
    edit { it.rebuild(originals, pieces) }
    return true
}

/**
 * Shot changes of a video layer, in ms from the layer start: samples small frames
 * and marks a cut where the brightness histogram jumps. Blocking; call off the UI thread.
 */
internal fun detectShots(context: Context, layer: Layer, stepMs: Int = 200): List<Int> {
    val uri = layer.soundUri ?: return emptyList()
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, android.net.Uri.parse(uri))
        val timing = VideoTiming(layer)
        val out = ArrayList<Int>()
        var last: IntArray? = null
        for (local in 0..(layer.endTime - layer.startTime) step stepMs) {
            val timeUs = timing.mediaMs(local.toDouble()).roundToInt() * 1000L
            val frame = retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, 96, 96) ?: continue
            val histogram = IntArray(16)
            for (y in 0 until 24) for (x in 0 until 24) {
                val c = frame.getPixel(x * frame.width / 24, y * frame.height / 24)
                val luma = ((c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255)) / 10
                histogram[luma / 16]++
            }
            val before = last
            if (before != null && histogram.indices.sumOf { abs(histogram[it] - before[it]) } > 24 * 24 * 7 / 10) out.add(local)
            last = histogram
        }
        out
    } catch (e: Exception) {
        emptyList()
    } finally {
        retriever.release()
    }
}
