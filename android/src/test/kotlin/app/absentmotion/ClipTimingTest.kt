package app.absentmotion

import app.absentmotion.editor.endShifts
import app.absentmotion.editor.withClipEdgesAt
import app.absentmotion.editor.withEndsAt
import app.absentmotion.model.*
import org.junit.Assert.*
import org.junit.Test

class ClipTimingTest {
    @Test fun keyframeInterpolationUsesDoubleAcrossTheFullFloatTimeAndValueRange() {
        val start = (-Float.MAX_VALUE).toString()
        val end = Float.MAX_VALUE.toString()
        val property = XmlNode("property", mapOf("loop" to "repeat"), listOf(
            XmlNode("kf", mapOf("t" to start, "v" to start)),
            XmlNode("kf", mapOf("t" to end, "v" to end)),
        ))
        assertEquals(0f, property.valueAt(0f)!!.toFloat(), 1f)

        val speedMap = XmlNode("speedMap", children = listOf(
            XmlNode("kf", mapOf("t" to start, "v" to "1")),
            XmlNode("kf", mapOf("t" to end, "v" to "2")),
        ))
        val layer = Layer(XmlNode("shape", mapOf(
            "id" to "900",
            "startTime" to "0",
            "endTime" to "1000",
        ), listOf(speedMap)))
        val timing = VideoTiming(layer)
        assertTrue(timing.mediaMs(0.0).isFinite())
        assertTrue(timing.mediaMs(500.0).isFinite())
        assertTrue(timing.localMs(0.0).isFinite())
        assertTrue(timing.speed(0.0).isFinite())
        assertTrue(timing.speed(0.0) > 1f && timing.speed(0.0) < 2f)
    }

    @Test fun frameConversionIsExactForNegativeTimesAndSaturatesLongOverflow() {
        assertEquals(64_424_509L, frameOfMs(Int.MAX_VALUE.toLong(), 30))
        assertEquals(-1L, frameOfMs(-1L, 30))
        assertEquals(-3L, frameOfMs(-100L, 30))
        assertEquals(-9_223_372_036_854_776L, frameOfMs(Long.MIN_VALUE, 1))
        assertEquals(9_223_372_036_854_775L, frameOfMs(Long.MAX_VALUE, 1))
        assertEquals(276_701_161_105_643_274L, frameOfMs(Long.MAX_VALUE, 30))
        assertEquals(Long.MAX_VALUE, frameOfMs(Long.MAX_VALUE, Int.MAX_VALUE))
        assertEquals(Long.MIN_VALUE, frameOfMs(Long.MIN_VALUE, Int.MAX_VALUE))
    }
    private val video = """<shape id="5" startTime="0" endTime="3999" fillType="media" fillVideo="clip"/>"""

    private fun group(start: Int, end: Int, children: String = "", inner: String = "", retime: String = "off", out: Int = 0) =
        """<embedScene id="1" startTime="$start" endTime="$end">$children<scene width="100" height="100" fps="30" totalTime="3999" retime="$retime" retimeOut="$out">$inner</scene></embedScene>"""

    private fun scene(vararg layers: String) = Scene.parse("""<scene width="100" height="100" fps="30">${layers.joinToString("")}</scene>""")

    @Test fun splitAndDuplicateInsertDirectlyAboveTheSource() {
        val s = scene("""<shape id="1" startTime="0" endTime="3999"/>""", """<text id="2" startTime="0" endTime="3999"/>""")
        assertEquals(listOf(1L, 3L, 2L), s.withSplit(s.layer(1)!!, 60, 3)!!.layers.map { it.id })
        assertEquals(listOf(1L, 4L, 2L), s.addAbove(Layer(XmlNode("shape", mapOf("id" to "4"))), 1).layers.map { it.id })
        val clash = s.addAbove(Layer(XmlNode("shape", mapOf("id" to "2", "label" to "copy"))), 1).layers
        assertEquals(listOf(1L, 2L), listOf(clash[0].id, clash[2].id))
        assertEquals("copy", clash[1].label)
        assertNotEquals(2L, clash[1].id)
    }

    @Test fun splittingOrTrimmingAGroupCutsItsHeadInsteadOfRestartingIt() {
        val s = scene(group(0, 3999, inner = video))
        val split = s.withSplit(s.layer(1)!!, 60, 2)!!
        val second = split.layer(2)!!
        assertEquals(2000, second.startTime)
        assertEquals(1500.0, split.layer(1)!!.nestedTime(1500.0, 30).ms, 0.0)
        assertEquals(2500.0, second.nestedTime(2500.0, 30).ms, 0.0)
        assertEquals(2500.0, split.layerTracks().single { it.parents.single().first.id == 2L }.timeAt(2500.0, true)!!.ms, 0.0)
        val extended = second.trimmedTo(1000, second.endTime)
        assertEquals(1500.0, extended.nestedTime(1500.0, 30).ms, 0.0)
        assertNull(extended.trimmedTo(0, extended.endTime).node["inTime"])
    }

    @Test fun aSplitElementKeepsItsOutroWhereItWas() {
        val s = scene(group(0, 3999, retime = "freeze", out = 3000))
        val second = s.withSplit(s.layer(1)!!, 60, 2)!!.layer(2)!!
        for (t in listOf(2100.0, 2900.0, 3500.0, 3990.0)) assertEquals(s.layer(1)!!.nestedTime(t, 30).ms, second.nestedTime(t, 30).ms, 0.0)
    }

    @Test fun aGroupsTimeQuantizationStepsTheVideoInsideButNotItsSound() {
        val s = scene(group(0, 3999, children = """<effect id="absent.timequant"><property name="fps" value="5"/></effect>""", inner = video))
        val track = s.layerTracks().single()
        assertEquals(2200.0, track.timeAt(2300.0, true)!!.ms, 0.0)
        assertEquals(2300.0, track.timeAt(2300.0, true, quantize = false)!!.ms, 0.0)
    }

    @Test fun aKeyframedGroupSpeedUsesItsFirstKeyLikeTheEngine() {
        val s = scene(group(0, 3999, children = """<speedMap><kf t="0" v="2"/><kf t="1000000000" v="4"/></speedMap>"""))
        assertEquals(2000.0, s.layer(1)!!.nestedTime(1000.0, 30).ms, 0.0)
        assertEquals(30, Scene.parse("""<scene fps="29.97"/>""").fps)
    }

    @Test fun aGroupWithoutARetimeSettingIsOffLikeInTheEngine() {
        val s = scene("""<embedScene id="1" startTime="0" endTime="3999" speed="2"><scene width="100" height="100" fps="30" totalTime="999"/></embedScene>""")
        assertEquals("off", s.layer(1)!!.nested!!.retime)
        assertEquals(3000.0, s.layer(1)!!.nestedTime(1500.0, 30).ms, 0.0)
    }

    @Test fun aNegativeNestedLengthDoesNotCrash() {
        val s = Scene.parse("""<scene width="100" height="100" fps="30"><embedScene id="1" startTime="0" endTime="999"><scene totalTime="-5000" retime="freeze">
            <shape id="2" startTime="0" endTime="999" fillType="media" fillVideo="v"/></scene></embedScene></scene>""")
        assertEquals(1, s.layerTracks().size)
        assertEquals(16.0, s.layer(1)!!.nestedTime(500.0, 30).ms, 0.0)
    }

    @Test fun keyframesWinOverAStaticValueLikeInTheEngine() {
        val node = XmlNode.parse("""<rotation value="15"><kf t="0" v="30"/><kf t="1" v="45"/></rotation>""")
        assertEquals("30", node.valueAt(0f))
        assertEquals("45", node.valueAt(1f))
        assertEquals("15", XmlNode("rotation", mapOf("value" to "15")).valueAt(0.5f))
    }

    @Test fun selectedClipsEndAtThePlayheadLongerOnesTrimmedShorterOnesExtended() {
        val s = Scene.parse("""<scene width="100" height="100" fps="30"><media uri="v" duration="8000000"/>
            <shape id="1" startTime="0" endTime="4999"/><shape id="2" startTime="0" endTime="4999" fillType="media" fillVideo="v"/><shape id="3" startTime="0" endTime="9999"/></scene>""")
        val ten = s.withEndsAt(listOf(1, 2), 299, s.frameTime(299))
        assertEquals(listOf(s.frameEnd(299), 8000, 9999), listOf(1L, 2L, 3L).map { ten.layer(it)!!.endTime })
        val half = s.withEndsAt(listOf(1, 3), 149, s.frameTime(149))
        assertEquals(listOf(s.frameEnd(149), s.frameEnd(149)), listOf(1L, 3L).map { half.layer(it)!!.endTime })
        assertTrue(s.node === s.withEndsAt(listOf(1, 2), 149, s.frameTime(149)).node)
    }

    @Test fun trimEndCountsOnlyClipsWhoseEndReallyMoves() {
        val s = Scene.parse("""<scene width="100" height="100" fps="30"><media uri="v" duration="5000000"/>
            <shape id="1" startTime="0" endTime="5000" fillType="media" fillVideo="v" outTime="5000"/><shape id="2" startTime="0" endTime="4999"/></scene>""")
        assertEquals(listOf(0), s.endShifts(listOf(1), 240, s.frameTime(240)))
        assertEquals(listOf(0, s.frameEnd(240) - 4999), s.endShifts(listOf(1, 2), 240, s.frameTime(240)))
        assertEquals(listOf(s.frameEnd(60) - 5000), s.endShifts(listOf(1), 60, s.frameTime(60)))
    }

    @Test fun retimingKeyframesAcrossAnIntRangeUsesLongAndKeepsTimesFinite() {
        val layer = Layer(XmlNode("shape", mapOf(
            "id" to "88",
            "startTime" to Int.MIN_VALUE.toString(),
            "endTime" to Int.MAX_VALUE.toString(),
        ), listOf(XmlNode("transform", children = listOf(
            XmlNode("location", children = listOf(
                XmlNode("kf", mapOf("t" to "0.25", "v" to "1,2,3")),
                XmlNode("kf", mapOf("t" to "0.5", "v" to "4,5,6")),
                XmlNode("kf", mapOf("t" to "0.75", "v" to "7,8,9")),
            )),
        )))))
        val moved = layer.withTimes(0, Int.MAX_VALUE)
        val times = moved.element(PropRef.Location)!!.keyframes.map { it.t }
        assertTrue(times.all { it.isFinite() })
        assertEquals(-0.5f, times[0], 0.00001f)
        assertEquals(0f, times[1], 0.00001f)
        assertEquals(0.5f, times[2], 0.00001f)

        val extreme = Layer(XmlNode("shape", mapOf(
            "id" to "89",
            "startTime" to Int.MIN_VALUE.toString(),
            "endTime" to Int.MAX_VALUE.toString(),
        ), listOf(XmlNode("transform", children = listOf(
            XmlNode("location", children = listOf(
                XmlNode("kf", mapOf("t" to Float.MAX_VALUE.toString(), "v" to "0,0,0")),
            )),
        ))))).withTimes(Int.MIN_VALUE, Int.MIN_VALUE + 1)
        assertTrue(extreme.element(PropRef.Location)!!.keyframes.all { it.t.isFinite() })
    }

    @Test fun normalizedClipProgressUsesLongArithmeticAtBothTimelineLimits() {
        assertEquals(0f, app.absentmotion.model.clipProgress(Int.MIN_VALUE, Int.MAX_VALUE, Int.MIN_VALUE), 0f)
        assertEquals(0.5f, app.absentmotion.model.clipProgress(Int.MIN_VALUE, Int.MAX_VALUE, 0), 0.000001f)
        assertEquals(1f, app.absentmotion.model.clipProgress(Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE), 0f)
    }

    @Test fun emptyVideoFrameStampListReturnsAStableFramePair() {
        val layer = Layer(XmlNode("shape", mapOf(
            "id" to "89",
            "startTime" to "0",
            "endTime" to "999",
            "fillType" to "media",
            "fillVideo" to "v",
        )))
        assertEquals(FramePair(0L, 0L, 0f), layer.framePair(0.0, Scene.create("empty", 100, 100, 30, 0), longArrayOf()))
    }

    @Test fun sourceWindowMathSaturatesAtBothIntLimits() {
        val upper = Layer(XmlNode("shape", mapOf(
            "id" to "90",
            "startTime" to (Int.MAX_VALUE - 1000).toString(),
            "endTime" to (Int.MAX_VALUE - 1).toString(),
            "fillType" to "media",
            "fillVideo" to "v",
            "inTime" to "0",
            "outTime" to "2147483647",
        )))
        val extended = upper.trimmedTo(upper.startTime, Int.MAX_VALUE, mediaMs = 2_000_000_000)
        assertEquals(Int.MAX_VALUE, extended.endTime)

        val lower = Layer(XmlNode("shape", mapOf(
            "id" to "91",
            "startTime" to (Int.MIN_VALUE + 1000).toString(),
            "endTime" to (Int.MIN_VALUE + 5000).toString(),
            "fillType" to "media",
            "fillVideo" to "v",
            "inTime" to Int.MAX_VALUE.toString(),
        )))
        val trimmed = lower.trimmedTo(Int.MIN_VALUE, lower.endTime)
        assertEquals(Int.MIN_VALUE, trimmed.startTime)
        assertTrue(trimmed.endTime >= trimmed.startTime)
    }

    @Test fun extendingANestedGroupDoesNotWrapItsInnerClock() {
        val inner = """<scene width="100" height="100" fps="30" totalTime="1000"><shape id="2" startTime="0" endTime="999"/></scene>"""
        val group = Scene.parse("""<scene width="100" height="100" fps="30"><embedScene id="1" startTime="1000" endTime="1999">$inner</embedScene></scene>""")
            .layer(1)!!
        val extended = group.trimmedTo(Int.MIN_VALUE, group.endTime)
        assertEquals(Int.MAX_VALUE, extended.nested!!.totalTime)
    }

    @Test fun nestedTimelineClocksDoNotPropagateNonFiniteTimestamps() {
        val group = Scene.parse("""<scene width="100" height="100" fps="30"><embedScene id="94" startTime="1000" endTime="1999"><scene width="100" height="100" fps="30" totalTime="1000" retime="off"><shape id="95" startTime="0" endTime="999"/></scene></embedScene></scene>""")
            .layer(94)!!
        assertTrue(group.nestedTime(Double.NaN, 30, quantize = false).ms.isFinite())
        assertTrue(group.nestedTime(Double.POSITIVE_INFINITY, 30, quantize = false).ms.isFinite())
        assertTrue(group.nestedHostTime(Double.NaN, 30).isFinite())
        assertTrue(group.nestedHostTime(Double.POSITIVE_INFINITY, 30).isFinite())
        assertTrue(group.shownFrame(Double.NaN, 30) in 0 until group.nested!!.frameCount)
    }

    @Test fun speedChangesKeepAFullRangeClipInsideTheIntDomain() {
        val full = Layer(XmlNode("shape", mapOf(
            "id" to "93",
            "startTime" to Int.MIN_VALUE.toString(),
            "endTime" to Int.MAX_VALUE.toString(),
            "speed" to "1",
        )))
        val halfSpeedDuration = full.withLayerSpeed(2f)
        assertEquals(Int.MIN_VALUE, halfSpeedDuration.startTime)
        assertEquals(0, halfSpeedDuration.endTime)
        assertSame(full, full.withLayerSpeed(0f))
        assertSame(full, full.withLayerSpeed(Float.NaN))
    }

    @Test fun speedMapRebuildKeepsAClipThatSpansTheFullIntDomain() {
        val full = Layer(XmlNode("shape", mapOf(
            "id" to "92",
            "startTime" to Int.MIN_VALUE.toString(),
            "endTime" to Int.MAX_VALUE.toString(),
            "fillType" to "media",
            "fillVideo" to "v",
            "inTime" to "0",
        )))
        val rebuilt = full.withVideoSpeedMap(XmlNode("speedMap", mapOf("value" to "1")))
        assertEquals(Int.MIN_VALUE, rebuilt.startTime)
        assertEquals(Int.MAX_VALUE, rebuilt.endTime)
    }

    @Test fun extendingToThePlayheadOnlyMovesEdgesOutwardAndStopsAtTheSourceEnd() {
        val s = Scene.parse("""<scene width="100" height="100" fps="30"><media uri="v" duration="5000000"/>
            <shape id="1" startTime="0" endTime="4999" fillType="media" fillVideo="v"/><shape id="2" startTime="6000" endTime="7999"/></scene>""")
        val starts = s.withClipEdgesAt(listOf(1, 2), 120, end = false, extend = true)
        assertEquals(0 to 4999, starts.layer(1)!!.let { it.startTime to it.endTime })
        assertEquals(4000 to 7999, starts.layer(2)!!.let { it.startTime to it.endTime })
        assertEquals(4999, s.withClipEdgesAt(listOf(1), 120, end = true, extend = true).layer(1)!!.endTime)
        val ends = s.withClipEdgesAt(listOf(1, 2), 240, end = true, extend = true)
        assertEquals(5000, ends.layer(1)!!.endTime)
        assertEquals("5000", ends.layer(1)!!.node["outTime"])
        assertEquals(8032, ends.layer(2)!!.endTime)
    }
}
