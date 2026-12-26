package app.absentmotion

import app.absentmotion.editor.magneticStarts
import app.absentmotion.editor.enableMainTrack
import app.absentmotion.editor.joinedMainTrack
import app.absentmotion.editor.packedMainTrack
import app.absentmotion.model.Layer
import app.absentmotion.model.Scene
import app.absentmotion.model.XmlNode
import org.junit.Assert.assertEquals
import org.junit.Test

class MainTrackTest {
    private fun video(id: Long, start: Int, end: Int) = Layer(
        XmlNode("shape", mapOf(
            "id" to "$id", "startTime" to "$start", "endTime" to "$end",
            "fillType" to "media", "fillVideo" to "video-$id.mp4",
        )),
    )

    private fun scene(vararg layers: Layer) = Scene(XmlNode(
        "scene", mapOf("width" to "1080", "height" to "1920", "fps" to "30", "totalTime" to "5000"),
        layers.map { it.node },
    ))

    @Test fun enablingMagnetGroupsSequentialVideoWithoutChangingTimingAndLeavesOverlaysFree() {
        val before = scene(video(1, 0, 999), video(2, 1000, 1999), video(3, 500, 1500))
        val after = before.enableMainTrack()
        assertEquals(listOf(true, true, false), after.layers.sortedBy { it.id }.map { it.node["mainTrack"] == "true" })
        assertEquals(before.layers.map { it.startTime to it.endTime }, after.layers.map { it.startTime to it.endTime })
        assertEquals(after, after.enableMainTrack())
    }

    @Test fun newlyAddedNonOverlappingVideoJoinsMagnetButOverlapStaysOverlay() {
        val main = video(1, 0, 999).let { it.copy(node = it.node.with("mainTrack", "true")) }
        val withNext = scene(main, video(2, 1000, 1999))
        val joined = withNext.joinedMainTrack(setOf(1L))
        assertEquals("true", joined.layer(2)!!.node["mainTrack"])
        val withOverlay = scene(main, video(3, 500, 1499))
        val checked = withOverlay.joinedMainTrack(setOf(1L))
        assertEquals(null, checked.layer(3)!!.node["mainTrack"])
    }

    @Test fun closesGapsKeepingTheOrderOnScreen() =
        assertEquals(listOf(100, 0), magneticStarts(listOf(900 to 50, 200 to 100)))

    @Test fun magneticStartsDoesNotWrapWhenThePackedLengthExceedsIntMax() {
        assertEquals(
            listOf(0, Int.MAX_VALUE),
            magneticStarts(
                listOf(Int.MIN_VALUE to Int.MAX_VALUE, Int.MAX_VALUE to 100),
            ),
        )
    }

    @Test fun packingKeepsAnUnplaceableLongClipInsteadOfCollapsingItsDuration() {
        val first = video(10, 0, Int.MAX_VALUE).copy(node = video(10, 0, Int.MAX_VALUE).node.with("mainTrack", "true"))
        val second = video(11, Int.MAX_VALUE - 999, Int.MAX_VALUE).copy(node = video(11, Int.MAX_VALUE - 999, Int.MAX_VALUE).node.with("mainTrack", "true"))
        val packed = scene(first, second).packedMainTrack()
        assertEquals(0, packed.layer(10)!!.startTime)
        assertEquals(Int.MAX_VALUE, packed.layer(10)!!.endTime)
        assertEquals(Int.MAX_VALUE - 999, packed.layer(11)!!.startTime)
        assertEquals(Int.MAX_VALUE, packed.layer(11)!!.endTime)
    }
}
