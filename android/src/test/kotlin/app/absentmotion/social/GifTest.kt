package app.absentmotion.social

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GifTest {
    // A 3x2, two-frame GIF: red/green/blue, then a red column over the
    // previous frame with 100 ms and 200 ms delays.
    private val twoFrames = intArrayOf(
        71, 73, 70, 56, 57, 97, 3, 0, 2, 0, 129, 0, 0, 255, 0, 0, 0, 255, 0, 0, 0, 255, 0, 0, 0,
        33, 255, 11, 78, 69, 84, 83, 67, 65, 80, 69, 50, 46, 48, 3, 1, 0, 0, 0,
        33, 249, 4, 4, 10, 0, 0, 0,
        44, 0, 0, 0, 0, 3, 0, 2, 0, 0, 8, 8, 0, 1, 4, 16, 32, 80, 64, 64, 0,
        33, 249, 4, 5, 20, 0, 1, 0,
        44, 0, 0, 0, 0, 3, 0, 2, 0, 129, 255, 0, 0, 255, 255, 255, 0, 0, 0, 0, 0, 0, 8, 8, 0, 3, 0, 8, 32, 48, 64, 64, 0,
        59,
    ).map { it.toByte() }.toByteArray()

    private val red = 0xFFFF0000.toInt()
    private val green = 0xFF00FF00.toInt()
    private val blue = 0xFF0000FF.toInt()

    @Test fun decodesEveryFrameWithItsDelay() {
        val gif = Gif.decode(twoFrames)!!
        assertEquals(3, gif.width)
        assertEquals(2, gif.height)
        assertEquals(listOf(100, 200), gif.frames.map { it.delayMillis })
        assertArrayEquals(intArrayOf(red, green, blue, red, green, blue), gif.frames[0].pixels)
        // The second frame keeps the old pixels where it is transparent.
        assertArrayEquals(intArrayOf(red, red, blue, red, red, blue), gif.frames[1].pixels)
    }

    @Test fun scalesFramesDownToTheTargetSide() {
        val gif = Gif.decode(twoFrames, targetSide = 2)!!
        assertTrue(maxOf(gif.width, gif.height) <= 2)
        assertEquals(gif.width * gif.height, gif.frames[0].pixels.size)
    }

    @Test fun stopsAtTheFrameAndPixelBudget() {
        val one = Gif.decode(twoFrames, maxFrames = 1)!!
        assertEquals(1, one.frames.size)
        val tiny = Gif.decode(twoFrames, maxPixels = 5)!!
        assertEquals(1, tiny.frames.size)
    }

    @Test fun rejectsBytesThatAreNotAGif() {
        assertNull(Gif.decode(byteArrayOf(1, 2, 3)))
        assertNull(Gif.decode(ByteArray(64)))
    }
}
