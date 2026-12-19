package app.absentmotion.ui.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineRowsTest {
    private val rowH = 28f
    private val top = 42f
    private val height = 280f
    private val bar = 48f
    private val panel = 80f

    private fun rowBottom(row: Int, scroll: Float) = top + (row + 1) * rowH - scroll

    @Test fun multiSelectBarShortensTheRowArea() {
        assertEquals(height, TimelineMath.rowsBottom(height, null, 0f), 0f)
        assertEquals(height - bar, TimelineMath.rowsBottom(height, null, bar), 0f)
        assertEquals(panel, TimelineMath.rowsBottom(height, panel, 0f), 0f)
        assertEquals(panel, TimelineMath.rowsBottom(height, panel, bar), 0f)
    }

    @Test fun lastRowScrollsClearOfTheMultiSelectBar() {
        val rows = 20
        val bottom = TimelineMath.rowsBottom(height, null, bar)
        val scroll = TimelineMath.maxScroll(rows, rowH, top, bottom)
        assertEquals(bottom, rowBottom(rows - 1, scroll), 0.001f)
        assertTrue(TimelineMath.maxScroll(rows, rowH, top, height) < scroll)
    }

    @Test fun nothingScrollsWhenTheRowsFit() {
        assertEquals(0f, TimelineMath.maxScroll(3, rowH, top, height - bar), 0f)
        assertEquals(0f, TimelineMath.maxScroll(0, rowH, top, height), 0f)
    }

    @Test fun visibleRowsStopAtTheUncoveredBottom() {
        assertEquals(0..5, TimelineMath.visibleRows(20, rowH, top, top + 6 * rowH, 0f))
        assertEquals(0..6, TimelineMath.visibleRows(20, rowH, top, top + 6 * rowH + 1f, 0f))
        assertEquals(0..1, TimelineMath.visibleRows(20, rowH, top, panel, 0f))
        assertEquals(0..7, TimelineMath.visibleRows(20, rowH, top, height - bar, 14f))
        assertEquals(1..7, TimelineMath.visibleRows(20, rowH, top, height - bar, 28f))
        assertEquals(17..19, TimelineMath.visibleRows(20, rowH, top, height, 500f))
        assertTrue(TimelineMath.visibleRows(0, rowH, top, height, 0f).isEmpty())
    }

    @Test fun visibleRowsCoverEveryRowThatShows() {
        val bottom = TimelineMath.rowsBottom(height, null, bar)
        for (scroll in listOf(0f, 3f, 27.5f, 28f, 100f, 300f)) {
            val shown = TimelineMath.visibleRows(20, rowH, top, bottom, scroll)
            for (row in 0 until 20) {
                val rowTop = top + row * rowH - scroll
                val shows = rowTop < bottom && rowTop + rowH > top
                assertEquals("scroll $scroll row $row", shows, row in shown)
            }
        }
    }

    @Test fun visibleFramesMatchTheLinearScan() {
        val frames = (0..200).toList()
        val x = { f: Int -> f * 2f - 100f }
        val slices = listOf(-20f to 130f, -500f to -300f, 250f to 1000f, -200f to 500f, -100f to -100f, 300f to 300f)
        for ((minX, maxX) in slices) {
            val shown = TimelineMath.visibleFrames(frames, x, minX, maxX)
            val expected = frames.indices.filter { x(frames[it]) in minX..maxX }
            assertEquals("window $minX..$maxX", expected, shown.toList())
        }
        assertTrue(TimelineMath.visibleFrames(emptyList(), x, -1f, 1f).isEmpty())
        // Non-decreasing x (two frames at the same x) never drops a frame.
        val flat = listOf(0, 1, 2, 3)
        val same = TimelineMath.visibleFrames(flat, { 5f }, -10f, 10f)
        assertEquals(listOf(0, 1, 2, 3), same.toList())
    }

    @Test fun stripeSpanFollowsMode() {
        assertArrayEquals(floatArrayOf(6f, 6f), TimelineMath.stripeSpan(0, 6f, 3, 4, 2f), 0.001f)
        assertArrayEquals(floatArrayOf(6f, 8f), TimelineMath.stripeSpan(1, 5f, 3, 4, 2f), 0.001f)
    }

    @Test fun stripeStartKeepsTheOldFramePairingAndFixedSpans() {
        // width == gap reproduces the former frame-pair stripes: gap, stripe, gap, ...
        val frame = listOf(-5f, 0f, 5.9f, 6f, 10f, 12f, 17.9f, 18f).map { TimelineMath.stripeStart(0f, it, 6f, 6f) }
        assertEquals(listOf(-6f, 6f, 6f, 6f, 6f, 18f, 18f, 18f), frame)
        // Fixed width and gap: stripes at 8..12, 20..24, so a view starting at 13 shows 20 next.
        assertEquals(20f, TimelineMath.stripeStart(0f, 13f, 4f, 8f), 0f)
        assertEquals(20f, TimelineMath.stripeStart(0f, 21f, 4f, 8f), 0f)
        assertEquals(8f, TimelineMath.stripeStart(0f, 7f, 4f, 8f), 0f)
        // A stripe that starts left of the bar still shows its visible part.
        assertEquals(-6f, TimelineMath.stripeStart(0f, -5f, 6f, 6f), 0f)
    }

    private fun up(consumed: Boolean) = PointerInputChange(
        PointerId(0), 120, Offset(10f, 60f), false, 100, Offset(10f, 60f), true, consumed)

    @Test fun aCancelledPointerIsNotARelease() {
        assertTrue(TimelineMath.released(up(consumed = false)))
        assertFalse(TimelineMath.released(up(consumed = true)))
    }
}
