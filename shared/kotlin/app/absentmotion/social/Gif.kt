package app.absentmotion.social

/** One composited GIF frame: ARGB pixels and how long it stays on screen. */
class GifFrame(val pixels: IntArray, val delayMillis: Int)

class DecodedGif(val width: Int, val height: Int, val frames: List<GifFrame>)

/**
 * A small GIF decoder, enough to animate avatars and banners on every
 * platform: LZW frames, transparency, interlacing and the three disposal
 * modes. Frames are composited first and then downscaled, so a long GIF
 * cannot exhaust memory.
 */
object Gif {
    private const val MAX_SOURCE_PIXELS = 16_000_000L

    /**
     * Decodes [bytes] into at most [maxFrames] frames. [targetSide] scales the
     * stored frames down (0 keeps the original size) and [maxPixels] caps the
     * total stored pixels across all frames.
     */
    fun decode(bytes: ByteArray, maxFrames: Int = 120, targetSide: Int = 0, maxPixels: Long = 40_000_000): DecodedGif? {
        if (bytes.size < 13 || bytes[0] != 'G'.code.toByte() || bytes[1] != 'I'.code.toByte() || bytes[2] != 'F'.code.toByte()) return null
        var p = 6
        val width = le16(bytes, p)
        val height = le16(bytes, p + 2)
        p += 4
        if (width <= 0 || height <= 0 || width.toLong() * height > MAX_SOURCE_PIXELS) return null
        val packed = bytes[p++].toInt() and 0xFF
        p += 2 // background colour index and pixel aspect ratio
        var global: IntArray? = null
        if (packed and 0x80 != 0) {
            val entries = 1 shl ((packed and 7) + 1)
            global = palette(bytes, p, entries)
            p += entries * 3
        }
        val scale = if (targetSide > 0 && maxOf(width, height) > targetSide) targetSide.toFloat() / maxOf(width, height) else 1f
        val shownWidth = (width * scale).toInt().coerceAtLeast(1)
        val shownHeight = (height * scale).toInt().coerceAtLeast(1)

        var canvas = IntArray(width * height)
        val frames = ArrayList<GifFrame>()
        var stored = 0L
        var delay = 100
        var transparent = -1
        var disposal = 0
        while (p < bytes.size) {
            when (val marker = bytes[p++].toInt() and 0xFF) {
                0x21 -> {
                    if (p >= bytes.size) break
                    val label = bytes[p++].toInt() and 0xFF
                    if (label == 0xF9 && p < bytes.size) {
                        val size = bytes[p++].toInt() and 0xFF
                        if (size >= 4 && p + size <= bytes.size) {
                            val flags = bytes[p].toInt() and 0xFF
                            delay = le16(bytes, p + 1).let { if (it <= 1) 100 else it * 10 }
                            transparent = if (flags and 1 != 0) bytes[p + 3].toInt() and 0xFF else -1
                            disposal = (flags shr 2) and 7
                        }
                        p += size
                        p = skipSubBlocks(bytes, p)
                    } else {
                        p = skipSubBlocks(bytes, p)
                    }
                }
                0x2C -> {
                    if (p + 9 > bytes.size) break
                    val left = le16(bytes, p)
                    val top = le16(bytes, p + 2)
                    val iw = le16(bytes, p + 4)
                    val ih = le16(bytes, p + 6)
                    val flags = bytes[p + 8].toInt() and 0xFF
                    p += 9
                    if (iw <= 0 || ih <= 0) break
                    var local: IntArray? = null
                    if (flags and 0x80 != 0) {
                        val entries = 1 shl ((flags and 7) + 1)
                        local = palette(bytes, p, entries)
                        p += entries * 3
                    }
                    if (p >= bytes.size) break
                    val minCode = bytes[p++].toInt() and 0xFF
                    val (data, next) = readSubBlocks(bytes, p)
                    p = next
                    val indices = lzw(data, minCode, iw * ih) ?: break
                    val before = if (disposal == 3) canvas.copyOf() else null
                    draw(canvas, width, height, left, top, iw, ih, indices, local ?: global, transparent, flags and 0x40 != 0)
                    if (frames.size < maxFrames) {
                        val scaled = scaleFrame(canvas, width, height, shownWidth, shownHeight)
                        // Always keep the first frame: a budget below one frame
                        // must still show something rather than nothing.
                        if (frames.isEmpty() || stored + scaled.size <= maxPixels) {
                            frames += GifFrame(scaled, delay)
                            stored += scaled.size
                        }
                    }
                    when (disposal) {
                        2 -> clear(canvas, width, height, left, top, iw, ih)
                        3 -> before?.let { canvas = it }
                    }
                    if (frames.size >= maxFrames && stored >= maxPixels) break
                }
                0x3B -> return if (frames.isEmpty()) null else DecodedGif(shownWidth, shownHeight, frames)
                else -> if (marker != 0) return if (frames.isEmpty()) null else DecodedGif(shownWidth, shownHeight, frames)
            }
        }
        return if (frames.isEmpty()) null else DecodedGif(shownWidth, shownHeight, frames)
    }

    private fun le16(bytes: ByteArray, at: Int): Int =
        if (at + 1 < bytes.size) (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8) else 0

    private fun palette(bytes: ByteArray, start: Int, entries: Int): IntArray {
        val out = IntArray(entries)
        for (i in 0 until entries) {
            val o = start + i * 3
            if (o + 2 >= bytes.size) break
            val r = bytes[o].toInt() and 0xFF
            val g = bytes[o + 1].toInt() and 0xFF
            val b = bytes[o + 2].toInt() and 0xFF
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return out
    }

    private fun skipSubBlocks(bytes: ByteArray, start: Int): Int {
        var p = start
        while (p < bytes.size) {
            val n = bytes[p++].toInt() and 0xFF
            if (n == 0) break
            p += n
        }
        return p
    }

    private fun readSubBlocks(bytes: ByteArray, start: Int): Pair<ByteArray, Int> {
        val out = java.io.ByteArrayOutputStream()
        var p = start
        while (p < bytes.size) {
            val n = bytes[p++].toInt() and 0xFF
            if (n == 0) break
            val end = minOf(p + n, bytes.size)
            out.write(bytes, p, end - p)
            p = end
        }
        return out.toByteArray() to p
    }

    private fun draw(
        canvas: IntArray, cw: Int, ch: Int,
        left: Int, top: Int, iw: Int, ih: Int,
        indices: IntArray, palette: IntArray?, transparent: Int, interlaced: Boolean,
    ) {
        if (palette == null) return
        var i = 0
        for (row in 0 until ih) {
            val y = top + rowAt(row, ih, interlaced)
            for (x in 0 until iw) {
                val index = indices[i++]
                if (index == transparent) continue
                val cx = left + x
                if (y < 0 || y >= ch || cx < 0 || cx >= cw) continue
                canvas[y * cw + cx] = if (index < palette.size) palette[index] else 0
            }
        }
    }

    /** Interlaced GIFs store rows in four passes; maps a stored row to its real row. */
    private fun rowAt(row: Int, height: Int, interlaced: Boolean): Int {
        if (!interlaced) return row
        val offsets = intArrayOf(0, 4, 2, 1)
        val steps = intArrayOf(8, 8, 4, 2)
        var seen = 0
        for (pass in 0..3) {
            val count = if (height > offsets[pass]) (height - offsets[pass] + steps[pass] - 1) / steps[pass] else 0
            if (row < seen + count) return offsets[pass] + (row - seen) * steps[pass]
            seen += count
        }
        return row
    }

    private fun clear(canvas: IntArray, cw: Int, ch: Int, left: Int, top: Int, iw: Int, ih: Int) {
        for (y in top until top + ih) {
            if (y < 0 || y >= ch) continue
            for (x in left until left + iw) {
                if (x < 0 || x >= cw) continue
                canvas[y * cw + x] = 0
            }
        }
    }

    private fun scaleFrame(src: IntArray, w: Int, h: Int, nw: Int, nh: Int): IntArray {
        if (nw == w && nh == h) return src.copyOf()
        val out = IntArray(nw * nh)
        for (y in 0 until nh) {
            val sy = y * h / nh
            for (x in 0 until nw) out[y * nw + x] = src[sy * w + x * w / nw]
        }
        return out
    }

    private fun lzw(data: ByteArray, minCodeSize: Int, expected: Int): IntArray? {
        val clear = 1 shl minCodeSize
        val end = clear + 1
        var codeSize = minCodeSize + 1
        var next = end + 1
        val prefix = IntArray(4096)
        val suffix = IntArray(4096)
        for (i in 0 until clear) suffix[i] = i
        val stack = IntArray(4097)
        val out = IntArray(expected)
        var o = 0
        var old = -1
        var first = 0
        var bits = 0
        var bitCount = 0
        var pos = 0
        while (o < expected) {
            while (bitCount < codeSize) {
                if (pos >= data.size) return null
                bits = bits or ((data[pos++].toInt() and 0xFF) shl bitCount)
                bitCount += 8
            }
            val code = bits and ((1 shl codeSize) - 1)
            bits = bits ushr codeSize
            bitCount -= codeSize
            if (code == clear) {
                codeSize = minCodeSize + 1
                next = end + 1
                old = -1
                continue
            }
            if (code == end) break
            if (old == -1) {
                if (code >= clear) return null
                out[o++] = suffix[code]
                old = code
                first = suffix[code]
                continue
            }
            if (code > next) return null
            var c = code
            var sp = 0
            if (code == next) {
                stack[sp++] = first
                c = old
            }
            while (c >= clear) {
                stack[sp++] = suffix[c]
                c = prefix[c]
            }
            first = suffix[c]
            stack[sp++] = first
            if (next < 4096) {
                prefix[next] = old
                suffix[next] = first
                next++
                if (next == (1 shl codeSize) && codeSize < 12) codeSize++
            }
            old = code
            while (sp > 0 && o < expected) out[o++] = stack[--sp]
        }
        return if (o == expected) out else null
    }
}
