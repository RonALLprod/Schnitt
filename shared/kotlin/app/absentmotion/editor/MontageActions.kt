package app.absentmotion.editor

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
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
internal fun Scene.rebuild(originals: List<Layer>, pieces: List<MontagePiece>): Scene {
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
    every: Int = 1, loop: Boolean = true, seed: Int = 0, aligned: Boolean = false, minPieceMs: Int = 120,
    clipIds: Set<Long>? = null,
): Int {
    val audio = scene.layer(audioId)?.takeIf { it.soundUri != null } ?: return 0
    val originals = scene.montageClips(audioId).filter { clipIds == null || it.id in clipIds }
    val cuts = paceCuts(mergeCuts(drumHitsMs, minPieceMs), every).map { scene.frameStart(scene.frameAt(audio.startTime + it)) }
    val ordered = if (seed == 0) originals else originals.shuffled(kotlin.random.Random(seed))
    val clips = ordered.map { MontageClip(it.id, it.endTime - it.startTime + 1, shots[it.id].orEmpty()) }
    val pieces = if (aligned) planShotEdit(cuts, clips, minPieceMs, loop) else planMontage(cuts, clips, minPieceMs, loop)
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

/** Coarse 24x24 look of a frame: 16 brightness bins plus a 4x4x4 colour grid. */
private fun lookOf(frame: android.graphics.Bitmap): IntArray {
    val look = IntArray(16 + 64)
    for (y in 0 until 24) for (x in 0 until 24) {
        val c = frame.getPixel(x * frame.width / 24, y * frame.height / 24)
        val r = c shr 16 and 255
        val g = c shr 8 and 255
        val b = c and 255
        look[((r * 3 + g * 6 + b) / 10) / 16]++
        look[16 + (r shr 6) * 16 + (g shr 6) * 4 + (b shr 6)]++
    }
    return look
}

private fun lookGap(a: IntArray, b: IntArray): Int = a.indices.sumOf { abs(a[it] - b[it]) }

/**
 * Shot changes of a video layer, in ms from the layer start. Decodes the trimmed
 * part once, front to back, and compares the brightness of a small grid about
 * ten times a second. Blocking; call off the UI thread.
 */
internal fun detectShots(context: Context, layer: Layer): List<Int> {
    val uri = layer.soundUri ?: return emptyList()
    val timing = VideoTiming(layer)
    val length = layer.endTime - layer.startTime
    val fromUs = timing.mediaMs(0.0).roundToInt() * 1000L
    val toUs = timing.mediaMs(length.toDouble()).roundToInt() * 1000L
    val extractor = MediaExtractor()
    var codec: MediaCodec? = null
    val out = ArrayList<Int>()
    try {
        extractor.setDataSource(context, android.net.Uri.parse(uri), null)
        val track = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
        } ?: return out
        extractor.selectTrack(track)
        extractor.seekTo(fromUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val format = extractor.getTrackFormat(track)
        val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec = decoder
        decoder.configure(format, null, null, 0)
        decoder.start()
        val info = MediaCodec.BufferInfo()
        var fed = false
        var last: IntArray? = null
        var lastGrid: IntArray? = null
        val pixels = ArrayList<Float>()
        val tones = ArrayList<Float>()
        val times = ArrayList<Int>()
        var idle = 0
        while (idle < 500) {
            if (!fed) {
                val index = decoder.dequeueInputBuffer(2000)
                if (index >= 0) {
                    val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                    if (size < 0 || extractor.sampleTime > toUs + 500_000) {
                        decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        fed = true
                    } else {
                        decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val index = decoder.dequeueOutputBuffer(info, 2000)
            if (index < 0) {
                idle++
                continue
            }
            idle = 0
            val time = info.presentationTimeUs
            // Every frame is compared: a jump cut can sit between any two of them.
            if (time >= fromUs && time <= toUs && info.size > 0) {
                decoder.getOutputImage(index)?.use { image ->
                    val plane = image.planes[0]
                    val histogram = IntArray(16)
                    val grid = IntArray(32 * 32)
                    for (y in 0 until 32) for (x in 0 until 32) {
                        val at = (y * image.height / 32) * plane.rowStride + (x * image.width / 32) * plane.pixelStride
                        // 10-bit video keeps the high byte second.
                        val luma = plane.buffer.get(at + if (plane.pixelStride == 2) 1 else 0).toInt() and 255
                        grid[y * 32 + x] = luma
                        histogram[luma / 16]++
                    }
                    val before = last
                    val beforeGrid = lastGrid
                    pixels.add(if (beforeGrid == null) 0f else grid.indices.sumOf { abs(grid[it] - beforeGrid[it]) } / 1024f)
                    tones.add(if (before == null) 0f else histogram.indices.sumOf { abs(histogram[it] - before[it]) } / 2048f)
                    times.add(timing.localMs(time / 1000.0).roundToInt().coerceIn(0, length))
                    last = histogram
                    lastGrid = grid
                }
            }
            decoder.releaseOutputBuffer(index, false)
            if (time >= toUs || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        for (i in cutFrames(pixels.toFloatArray(), tones.toFloatArray())) out.add(times[i])
    } catch (e: Exception) {
        android.util.Log.i("AMShots", "shot detection stopped: ${e.message}")
    } finally {
        runCatching { codec?.stop() }
        codec?.release()
        extractor.release()
    }
    return out
}

/** Video clips in time order, with their length (end inclusive, like the rest of the montage code). */
private fun Layer.lengthMs(): Int = endTime - startTime + 1

/**
 * Magnetic timeline: pulls every video clip back so none leaves a gap, keeping order
 * and lengths. Returns false when nothing was out of place.
 */
internal fun EditorState.closeGaps(audioId: Long = -1L): Boolean {
    val clips = scene.montageClips(audioId)
    val origin = clips.firstOrNull()?.startTime ?: return false
    val starts = packStarts(clips.map { it.lengthMs() }, origin)
    if (clips.zip(starts).all { (l, s) -> l.startTime == s }) return false
    edit { scene ->
        var out = scene
        for ((layer, start) in clips.zip(starts)) out = out.update(layer.id) { it.withTimes(start, start + layer.lengthMs() - 1) }
        out
    }
    return true
}

/** Deletes the selected video clip and pulls every later clip back over the hole. */
internal fun EditorState.rippleDelete(layerId: Long): Boolean {
    val clips = scene.montageClips(-1L)
    val target = clips.firstOrNull { it.id == layerId } ?: return false
    val gone = target.lengthMs()
    edit { scene ->
        var out = scene.remove(target.id)
        for (layer in clips) if (layer.startTime > target.startTime) out = out.update(layer.id) { it.withTimes(layer.startTime - gone, layer.endTime - gone) }
        out
    }
    return true
}

/** Cuts at the playhead and removes everything after it; the music is untouched. */
internal fun EditorState.cutVideoAfterPlayhead(audioId: Long): Boolean {
    val clips = scene.montageClips(audioId)
    if (clips.isEmpty()) return false
    val head = scene.frameStart(frame)
    if (clips.none { it.endTime >= head }) return false
    val pieces = clips.mapNotNull { l ->
        val keep = (head - l.startTime).coerceAtMost(l.lengthMs())
        if (keep <= 0) null else MontagePiece(l.id, l.startTime, 0, keep)
    }
    edit { it.rebuild(clips, pieces) }
    return true
}

/** Splits every given clip at its shot changes (pieces stay where they were, back to back). Returns the new piece count. */
internal fun EditorState.splitByShots(shots: Map<Long, List<Int>>, minShotMs: Int = 200): Int {
    val clips = scene.montageClips(-1L).filter { shots[it.id].orEmpty().isNotEmpty() }
    val pieces = ArrayList<MontagePiece>()
    val changed = ArrayList<Layer>()
    for (layer in clips) {
        val spans = shotSegments(layer.lengthMs(), shots[layer.id].orEmpty(), minShotMs)
        if (spans.size < 2) continue
        changed.add(layer)
        for (s in spans) pieces.add(MontagePiece(layer.id, layer.startTime + s.start, s.start, s.length))
    }
    if (pieces.isEmpty()) return 0
    edit { it.rebuild(changed, pieces) }
    return pieces.size
}

/**
 * Keeps only [spans] (start, length, relative to the clip) of one video clip, packed together,
 * and pulls every later video clip back over what was removed. One undo step.
 */
internal fun EditorState.keepSpans(layerId: Long, spans: List<Pair<Int, Int>>): Boolean {
    val clips = scene.montageClips(-1L)
    val target = clips.firstOrNull { it.id == layerId } ?: return false
    val removed = target.lengthMs() - spans.sumOf { it.second }
    if (spans.isEmpty() || removed <= 0) return false
    var at = target.startTime
    val pieces = spans.map { (from, length) -> MontagePiece(target.id, at, from, length).also { at += length } }
    val later = clips.filter { it.startTime > target.startTime }
    edit { scene ->
        var out = scene
        for (layer in later) out = out.update(layer.id) { it.withTimes(layer.startTime - removed, layer.endTime - removed) }
        out.rebuild(listOf(target), pieces)
    }
    return true
}
