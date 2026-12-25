package app.absentmotion.ui.editor

import app.absentmotion.model.Layer
import app.absentmotion.model.XmlNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineRowsTest {
    private fun layer(id: Long, kind: String = "shape", start: Int = 0, main: Boolean = false, end: Int = start + 999): Layer {
        val attrs = linkedMapOf("id" to "$id", "startTime" to "$start", "endTime" to "$end")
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
    @Test fun playheadClipPrefersMagneticMainTrackAndOtherwiseTopmostVisualClip() {
        fun media(id: Long, start: Int, end: Int, main: Boolean = false) = Layer(
            XmlNode("shape", buildMap {
                put("id", "$id")
                put("startTime", "$start")
                put("endTime", "$end")
                put("fillType", "media")
                put("fillVideo", "clip-$id.mp4")
                if (main) put("mainTrack", "true")
            }),
        )
        val magnetic = app.absentmotion.model.Scene(XmlNode(
            "scene", mapOf("width" to "1080", "height" to "1920", "fps" to "30", "totalTime" to "3000"),
            listOf(media(1, 0, 999, main = true).node, media(2, 1000, 1999, main = true).node, media(3, 1000, 1999).node),
        ))
        assertEquals(2L, TimelineMath.clipUnderPlayhead(magnetic, 30))
        val overlays = app.absentmotion.model.Scene(XmlNode(
            "scene", mapOf("width" to "1080", "height" to "1920", "fps" to "30", "totalTime" to "3000"),
            listOf(media(4, 0, 1999).node, media(5, 0, 1999).node),
        ))
        assertEquals(5L, TimelineMath.clipUnderPlayhead(overlays, 15))
    }

    @Test fun magneticRowsExposeOnlyTrueTouchingClipBoundaries() {
        val clips = listOf(
            layer(1, start = 1000, main = true),
            layer(2, start = 0, main = true),
            layer(3, start = 2100, main = true, end = 3099), // gap after clip 1
            layer(4, start = 3100, main = true, end = 4099),
            layer(5, start = 4000, main = true, end = 4999), // overlaps clip 4
        )
        val magnetic = TimelineRows(clips, singleMain = true)
        assertEquals(listOf(1000, 3100), magnetic.touchingBoundaries(magnetic.rowOf(1L)!!))

        val free = TimelineRows(clips, singleMain = false)
        assertTrue((0 until free.size).all { free.touchingBoundaries(it).isEmpty() })
    }

    @Test fun hoverCanSelectTheFirstClipWithoutAnExistingSelection() {
        assertTrue(shouldSelectTimelineClipOnHover(
            editing = true,
            multiSelectActive = false,
            gestureOpen = false,
            selectedId = null,
            hoveredId = 42L,
        ))
    }

    @Test fun hoverChangesClipOnlyInEditableSingleSelectionIdleMode() {
        assertTrue(shouldSelectTimelineClipOnHover(
            editing = true,
            multiSelectActive = false,
            gestureOpen = false,
            selectedId = 1L,
            hoveredId = 2L,
        ))
        assertFalse(shouldSelectTimelineClipOnHover(
            editing = false,
            multiSelectActive = false,
            gestureOpen = false,
            selectedId = 1L,
            hoveredId = 2L,
        ))
        assertFalse(shouldSelectTimelineClipOnHover(
            editing = true,
            multiSelectActive = true,
            gestureOpen = false,
            selectedId = 1L,
            hoveredId = 2L,
        ))
        assertFalse(shouldSelectTimelineClipOnHover(
            editing = true,
            multiSelectActive = false,
            gestureOpen = true,
            selectedId = 1L,
            hoveredId = 2L,
        ))
        assertFalse(shouldSelectTimelineClipOnHover(
            editing = true,
            multiSelectActive = false,
            gestureOpen = false,
            selectedId = 2L,
            hoveredId = 2L,
        ))
        assertFalse(shouldSelectTimelineClipOnHover(
            editing = true,
            multiSelectActive = false,
            gestureOpen = false,
            selectedId = 1L,
            hoveredId = null,
        ))
    }


    @Test fun hoverDoesNotChangeSelectionWhilePickingSourcesOrDrawing() {
        assertFalse(shouldSelectTimelineClipOnHover(
            editing = true,
            multiSelectActive = false,
            gestureOpen = false,
            sourcePicking = true,
            selectedId = 1L,
            hoveredId = 2L,
        ))
        assertFalse(shouldSelectTimelineClipOnHover(
            editing = true,
            multiSelectActive = false,
            gestureOpen = false,
            drawingActive = true,
            selectedId = 1L,
            hoveredId = 2L,
        ))
        assertFalse(shouldSelectTimelineClipOnHover(
            editing = false,
            multiSelectActive = false,
            gestureOpen = false,
            sourcePicking = true,
            drawingActive = true,
            selectedId = null,
            hoveredId = 2L,
        ))
    }


    @Test fun firstDesktopClickKeepsAClipThatWasSelectedByHover() {
        assertFalse(shouldClearDesktopSelectionOnRelease(
            plain = true,
            multiSelectActive = false,
            pressedId = 7L,
            selectedId = 7L,
            selectedByHover = true,
        ))
        assertTrue(shouldClearDesktopSelectionOnRelease(
            plain = true,
            multiSelectActive = false,
            pressedId = 7L,
            selectedId = 7L,
            selectedByHover = false,
        ))
        assertFalse(shouldClearDesktopSelectionOnRelease(
            plain = false,
            multiSelectActive = false,
            pressedId = 7L,
            selectedId = 7L,
            selectedByHover = false,
        ))
        assertFalse(shouldClearDesktopSelectionOnRelease(
            plain = true,
            multiSelectActive = true,
            pressedId = 7L,
            selectedId = 7L,
            selectedByHover = false,
        ))
    }


    @Test fun hoverSelectionOriginSurvivesPointerExitUntilTheSelectionChanges() {
        // Pointer exit/entry does not change selectedId, so the first click still
        // knows the selection came from hover rather than a previous explicit click.
        assertEquals(7L, retainedHoverSelectionId(7L, 7L))
        assertEquals(null, retainedHoverSelectionId(7L, 8L))
        assertEquals(null, retainedHoverSelectionId(7L, null))
    }

}
