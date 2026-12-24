package app.absentmotion.ui.editor

import app.absentmotion.model.Layer
import app.absentmotion.model.XmlNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TimelineRowsTest {
    private fun layer(id: Long, kind: String = "shape", start: Int = 0, main: Boolean = false): Layer {
        val attrs = linkedMapOf("id" to "$id", "startTime" to "$start", "endTime" to "${start + 999}")
        if (main) attrs["mainTrack"] = "true"
        return Layer(XmlNode(kind, attrs))
    }

    private fun TimelineRows.ids() = (0 until size).map { row -> clips(row).map { it.id } }

    // Bottom of the stack first, as a scene keeps them.
    private val scene = listOf(layer(1, start = 1000, main = true), layer(2, "audio"), layer(3, start = 0, main = true), layer(4, "text"))

    @Test fun withoutTheMagnetEveryClipHasItsOwnRow() {
        val rows = TimelineRows(scene, singleMain = false)
        assertFalse(rows.merged)
        assertEquals(listOf(listOf(4L), listOf(3L), listOf(2L), listOf(1L)), rows.ids())
        assertEquals(3, rows.layerIndex(0))
    }

    @Test fun theMainTrackIsOneRowInPlayingOrderAboveTheAudio() {
        val rows = TimelineRows(scene, singleMain = true)
        assertEquals(listOf(listOf(4L), listOf(3L, 1L), listOf(2L)), rows.ids())
        assertEquals(1, rows.rowOf(1L))
        assertEquals(0, rows.layerIndex(1))
    }

    @Test fun aSingleMainClipChangesNothing() {
        assertFalse(TimelineRows(listOf(layer(1, main = true), layer(2, "audio")), singleMain = true).merged)
    }

    @Test fun draggingKeepsAudioAndPictureApart() {
        val rows = TimelineRows(scene, singleMain = true)
        assertEquals(1, rows.dragTarget(4L, 9))
        assertEquals(2, rows.dragTarget(2L, 0))
    }
}
