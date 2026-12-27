package app.absentmotion.ui.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize

import app.absentmotion.model.KeyScope
import app.absentmotion.model.Layer
import app.absentmotion.model.Scene
import app.absentmotion.model.SpeedRamp
import app.absentmotion.model.SpeedRef
import app.absentmotion.model.VideoTiming
import app.absentmotion.model.XmlNode
import app.absentmotion.model.layerTracks
import app.absentmotion.model.nestedHostTime
import app.absentmotion.model.nestedTime
import app.absentmotion.model.withPinnedClock
import app.absentmotion.model.curve
import app.absentmotion.model.withSpeedCurve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineMoveTest {
    private val fps = 30
    private val second = 1000f
    private val zone = 20f

    private fun move(wantedMs: Float, targets: Set<Int> = emptySet(), spanFrames: Int = 30, zoneMs: Float = zone) =
        TimelineMath.moveTarget(wantedMs, spanFrames * second / fps, spanFrames, targets, fps, zoneMs)

    private fun sceneWith(clip: XmlNode, rate: Int = fps) =
        Scene.create("t", 1080, 1080, rate, 0).let { Scene(it.node.copy(children = it.node.children + clip)) }

    @Test fun withNothingToSnapToTheStartLandsOnTheNearestFrame() {
        assertEquals(MoveTarget(30, null), move(1010f))
        assertEquals(MoveTarget(31, null), move(1020f))
        assertEquals(MoveTarget(29, null), move(980f))
    }

    @Test fun theStartNeverGoesBelowZero() {
        assertEquals(MoveTarget(0, null), move(-250f))
        assertEquals(MoveTarget(0, null), move(-0.4f))
        val tailWouldNeedANegativeStart = TimelineMath.frameTimeMs(10, fps) - second
        assertEquals(MoveTarget(0, null), move(tailWouldNeedANegativeStart, setOf(10)))
    }

    @Test fun theLeadingEdgeSnapsToATargetInsideTheZone() {
        val at = TimelineMath.frameTimeMs(60, fps)
        assertEquals(MoveTarget(60, 60), move(at + 5f, setOf(60)))
        assertEquals(MoveTarget(60, 60), move(at - 15f, setOf(60)))
        assertEquals(MoveTarget(62, null), move(at + 70f, setOf(60)))
    }

    @Test fun theTrailingEdgeSnapsAndTheClipKeepsItsLengthInFrames() {
        val start = TimelineMath.frameTimeMs(60, fps)
        assertEquals(MoveTarget(60, 90), move(start + 6f, setOf(90)))
        assertEquals(MoveTarget(70, 100), move(TimelineMath.frameTimeMs(70, fps) - 9f, setOf(100)))
    }

    @Test fun theEdgeNearerToItsTargetWins() {
        val start = TimelineMath.frameTimeMs(60, fps)
        val targets = setOf(60, 91)
        assertEquals(MoveTarget(60, 60), move(start + 10f, targets, zoneMs = 40f))
        assertEquals(MoveTarget(61, 91), move(start + 30f, targets, zoneMs = 40f))
    }

    @Test fun binaryMoveSnapIndexMatchesTheReferenceAcrossDenseKeyframeSets() {
        val targets = buildSet {
            for (frame in 0..12_000 step 7) add(frame)
            add(1)
            add(29)
            add(30)
            add(31)
            add(12_001)
        }
        val sorted = targets.sorted().toIntArray()
        val spanFrames = 37
        val spanMs = TimelineMath.frameTimeMs(spanFrames, fps)

        fun reference(wantedMs: Float, zoneMs: Float): MoveTarget {
            var best: MoveTarget? = null
            var bestGap = Float.POSITIVE_INFINITY
            for ((offsetMs, offsetFrames) in listOf(0f to 0, spanMs to spanFrames)) {
                for (hit in targets.sorted()) {
                    val start = hit.toLong() - offsetFrames.toLong()
                    if (start !in 0L..Int.MAX_VALUE.toLong()) continue
                    val gap = kotlin.math.abs(TimelineMath.frameTimeMs(hit, fps) - wantedMs - offsetMs)
                    if (gap <= zoneMs && gap < bestGap) {
                        bestGap = gap
                        best = MoveTarget(start.toInt(), hit)
                    }
                }
            }
            return best ?: MoveTarget(TimelineMath.nearestFrame(wantedMs, fps).coerceAtLeast(0), null)
        }

        for (frame in -20..12_100 step 113) {
            val wanted = TimelineMath.frameTimeMs(frame, fps) + (frame % 19) * 1.3f
            for (zoneMs in listOf(0f, 4f, 18f, 45f)) {
                assertEquals(
                    "frame=$frame, zone=$zoneMs",
                    reference(wanted, zoneMs),
                    TimelineMath.moveTarget(wanted, spanMs, spanFrames, sorted, fps, zoneMs),
                )
            }
        }
    }

    @Test fun movingKeepsTheLengthAndCarriesTheKeyframesAlong() {
        val key = { t: String -> XmlNode("kf", mapOf("t" to t, "v" to "0,0,0")) }
        val clip = XmlNode("shape", mapOf("id" to "1", "startTime" to "0", "endTime" to "999"),
            listOf(XmlNode("transform", children = listOf(XmlNode("location", children = listOf(key("0"), key("0.3")))))))
        val scene = sceneWith(clip)
        val layer = scene.layers.single()
        assertEquals(listOf(0, 300), layer.keyframeTimes())
        for (frame in listOf(0, 1, 7, 100)) {
            val start = TimelineMath.movedStart(scene, layer, frame)
            val moved = layer.movedTo(start)
            assertEquals(layer.endTime - layer.startTime, moved.endTime - moved.startTime)
            assertEquals(frame, scene.firstShownFrame(moved.startTime))
            assertEquals(frame + 29, scene.lastShownFrame(moved.endTime))
            assertEquals(layer.keyframeTimes().map { it + start }, moved.keyframeTimes())
        }
    }

    @Test fun aStartOffTheFrameGridComesBackExactlyWhenTheClipReturnsToItsFrame() {
        val layer = Layer(XmlNode("shape", mapOf("id" to "1", "startTime" to "3482", "endTime" to "3981")))
        val scene = sceneWith(layer.node, rate = 60)
        val home = scene.firstShownFrame(layer.startTime)
        assertEquals(209, home)
        assertEquals(3482, TimelineMath.movedStart(scene, layer, home))
        assertEquals(scene.frameStart(210), TimelineMath.movedStart(scene, layer, home + 1))
        val away = layer.movedTo(TimelineMath.movedStart(scene, layer, home + 40))
        assertEquals(layer.startTime, away.movedTo(TimelineMath.movedStart(scene, layer, home)).startTime)
        assertEquals(layer.endTime, away.movedTo(TimelineMath.movedStart(scene, layer, home)).endTime)
    }

    @Test fun aNearestEndTargetThatWouldStartBeforeZeroDoesNotHideAValidOne() {
        assertEquals(MoveTarget(0, 30), move(-25f, setOf(29, 30), zoneMs = 40f))
    }

    @Test fun aZeroSnapZoneSnapsOnlyToAnExactEdge() {
        assertEquals(MoveTarget(60, 60), move(2000f, setOf(60), zoneMs = 0f))
        assertEquals(MoveTarget(60, null), move(2001f, setOf(60), zoneMs = 0f))
    }

    @Test fun everyTargetKeepsTheStartOnTheTimelineAndSnapsOnlyToAnEdgeOfTheClip() {
        val targets = setOf(0, 5, 29, 30, 31, 60)
        for (wanted in -2000..2500 step 3) {
            val target = move(wanted.toFloat(), targets)
            assertTrue("$wanted", target.frame >= 0)
            assertTrue("$wanted", target.snap == null || target.snap == target.frame || target.snap == target.frame + 30)
        }
    }

    @Test fun aClipWithAnOddLengthKeepsItsLengthOnEveryFrame() {
        val layer = Layer(XmlNode("shape", mapOf("id" to "1", "startTime" to "500", "endTime" to "1733")))
        val scene = sceneWith(layer.node)
        for (frame in listOf(0, 3, 15, 50)) {
            val moved = layer.movedTo(TimelineMath.movedStart(scene, layer, frame))
            assertEquals(1233, moved.endTime - moved.startTime)
            assertEquals(frame, scene.firstShownFrame(moved.startTime))
        }
    }

    @Test fun draggingOneOfSeveralSelectedClipsMovesThemAllByTheSameFrames() {
        val a = Layer(XmlNode("shape", mapOf("id" to "1", "startTime" to "1000", "endTime" to "1999")))
        val b = Layer(XmlNode("shape", mapOf("id" to "2", "startTime" to "2500", "endTime" to "3482")))
        val c = Layer(XmlNode("shape", mapOf("id" to "3", "startTime" to "4000", "endTime" to "4999")))
        val scene = Scene.create("t", 1080, 1080, fps, 0).let { Scene(it.node.copy(children = it.node.children + a.node + b.node + c.node)) }
        val moved = TimelineMath.movedClips(scene, a, listOf(b), 60)
        assertEquals(2000, moved.layer(1)!!.startTime)
        assertEquals(scene.firstShownFrame(b.startTime) + 30, moved.firstShownFrame(moved.layer(2)!!.startTime))
        assertEquals(b.endTime - b.startTime, moved.layer(2)!!.let { it.endTime - it.startTime })
        assertEquals(c, moved.layer(3))
        assertEquals(scene.layers, TimelineMath.movedClips(scene, a, listOf(b), scene.firstShownFrame(a.startTime)).layers)
        val far = MoveTarget(0, 0)
        assertEquals(MoveTarget(scene.firstShownFrame(b.startTime) - scene.firstShownFrame(a.startTime), null), TimelineMath.groupTarget(scene, b, listOf(a), far))
        assertEquals(far, TimelineMath.groupTarget(scene, a, listOf(b), far))
        assertEquals(far, TimelineMath.groupTarget(scene, b, emptyList(), far))
        val targets = TimelineMath.snapTargets(scene, setOf(1L, 2L), 0)
        assertEquals(setOf(0, scene.firstShownFrame(c.startTime), scene.lastShownFrame(c.endTime) + 1), targets)
    }

    @Test fun touchToolbarStaysNearTheFingerAndInsideTheViewport() {
        val viewport = IntSize(1080, 1920)
        val width = 252f
        val height = 58f
        val above = TouchEditToolbarMath.position(Offset(540f, 900f), viewport, width, height, 120f, 24f)
        assertEquals(414, above.x)
        assertEquals(818, above.y)
        val below = TouchEditToolbarMath.position(Offset(540f, 100f), viewport, width, height, 120f, 24f)
        assertEquals(124, below.y)
        val rightEdge = TouchEditToolbarMath.position(Offset(1075f, 500f), viewport, width, height, 120f, 24f)
        assertTrue(rightEdge.x + width <= viewport.width - 24f)
        val leftEdge = TouchEditToolbarMath.position(Offset(1f, 500f), viewport, width, height, 120f, 24f)
        assertEquals(24, leftEdge.x)
    }

    @Test fun aSpeedRampKeepsItsMediaPositionsWhenTheClipMoves() {
        val clip = Layer(XmlNode("shape", linkedMapOf("id" to "1", "startTime" to "1000", "endTime" to "4999",
            "fillType" to "media", "fillVideo" to "content://v", "inTime" to "500")))
        val scene = sceneWith(clip.withSpeedCurve(SpeedRamp.Hero.curve.map { it.copy(ease = null) }).node)
        val layer = scene.layers.single()
        val moved = layer.movedTo(TimelineMath.movedStart(scene, layer, 40))
        val shift = moved.startTime - layer.startTime
        val speed = KeyScope(SpeedRef)
        assertEquals(4, layer.keyframeTimes(speed).size)
        assertEquals(layer.keyframeTimes(speed).map { it + shift }, moved.keyframeTimes(speed))
        for (offset in listOf(0, 250, 1500, 3999)) {
            assertEquals(VideoTiming(layer).mediaMs(offset.toDouble()), VideoTiming(moved).mediaMs(offset.toDouble()), 1e-6)
        }
    }

    @Test fun trimmingAtEitherLimitKeepsAtLeastOneVisibleFrame() {
        val clip = Layer(XmlNode("shape", mapOf("id" to "1", "startTime" to "1000", "endTime" to "1999")))
        val scene = sceneWith(clip.node)

        val startAtEnd = TimelineMath.trimmedEdge(scene, clip, start = true, wantedMs = 1_000_000f).layer
        assertEquals(scene.frameStart(scene.lastShownFrame(clip.endTime)), startAtEnd.startTime)
        assertTrue(scene.showsAnyFrame(startAtEnd.startTime, startAtEnd.endTime))

        val endAtStart = TimelineMath.trimmedEdge(scene, clip, start = false, wantedMs = -1_000_000f).layer
        assertEquals(scene.frameEnd(scene.firstShownFrame(clip.startTime)), endAtStart.endTime)
        assertTrue(scene.showsAnyFrame(endAtStart.startTime, endAtStart.endTime))
    }

    @Test fun trimmingASelectionGroupKeepsTheOriginalEdgeSpacing() {
        val first = Layer(XmlNode("shape", mapOf("id" to "1", "startTime" to "1000", "endTime" to "1999")))
        val second = Layer(XmlNode("shape", mapOf("id" to "2", "startTime" to "3000", "endTime" to "3999")))
        val scene = sceneWith(first.node).let { Scene(it.node.copy(children = it.node.children + second.node)) }

        val trims = TimelineMath.trimmedEdges(scene, first, listOf(second), start = true, wantedMs = 1200f)
        assertEquals(1200, trims[0].time)
        assertEquals(3200, trims[1].time)
        assertEquals(2000, trims[1].time - trims[0].time)
        assertTrue(trims.all { scene.showsAnyFrame(it.layer.startTime, it.layer.endTime) })
    }


    @Test fun visibleFrameSearchIncludesViewportEdgesAndSkipsOffscreenFrames() {
        val frames = listOf(0, 10, 20, 30, 40)
        val visible = TimelineMath.visibleFrames(frames, { it * 10f }, 100f, 300f)
        assertEquals(1..3, visible)

        val outside = TimelineMath.visibleFrames(frames, { it * 10f }, 410f, 500f)
        assertTrue(outside.isEmpty())
    }


    @Test fun rollingStartTrimChoosesTheNearestMainTrackNeighbourNotTheFirstMatch() {
        fun clip(id: Long, start: Int, end: Int, main: Boolean) = Layer(XmlNode(
            "shape",
            buildMap {
                put("id", "$id")
                put("startTime", "$start")
                put("endTime", "$end")
                if (main) put("mainTrack", "true")
            },
        ))
        val base = clip(10, 2000, 2999, main = true)
        val farther = clip(11, 0, 1979, main = true) // 20 ms from the cut
        val nearest = clip(12, 0, 1994, main = true) // 5 ms from the cut
        val otherTrack = clip(13, 0, 1999, main = false) // exact time, but not the main track
        val scene = Scene.create("t", 1080, 1080, fps, 0).let {
            Scene(it.node.copy(children = listOf(otherTrack.node, farther.node, base.node, nearest.node)))
        }

        assertEquals(nearest.id, TimelineMath.rollingNeighbour(scene, base, start = true, toleranceMs = 30)?.id)
        assertEquals(null, TimelineMath.rollingNeighbour(scene, base, start = true, toleranceMs = 4))
    }

    @Test fun rollingEndTrimChoosesTheNearestFollowingClipAndKeepsAudioSeparate() {
        fun clip(id: Long, kind: String, start: Int, end: Int, main: Boolean = false) = Layer(XmlNode(
            kind,
            buildMap {
                put("id", "$id")
                put("startTime", "$start")
                put("endTime", "$end")
                if (main) put("mainTrack", "true")
            },
        ))
        val base = clip(20, "shape", 2000, 2999, main = true)
        val farther = clip(21, "shape", 3025, 4000, main = true)
        val nearest = clip(22, "shape", 3004, 4000, main = true)
        val otherTrack = clip(23, "shape", 3000, 4000)
        val audio = clip(24, "audio", 3000, 4000)
        val scene = Scene.create("t", 1080, 1080, fps, 0).let {
            Scene(it.node.copy(children = listOf(otherTrack.node, audio.node, farther.node, base.node, nearest.node)))
        }

        assertEquals(nearest.id, TimelineMath.rollingNeighbour(scene, base, start = false, toleranceMs = 30)?.id)

        val audioBase = clip(25, "audio", 1000, 1999)
        val audioNeighbour = clip(26, "audio", 2000, 2999)
        val visualNeighbour = clip(27, "shape", 2000, 2999)
        val audioScene = Scene.create("t", 1080, 1080, fps, 0).let {
            Scene(it.node.copy(children = listOf(visualNeighbour.node, audioBase.node, audioNeighbour.node)))
        }
        assertEquals(null, TimelineMath.rollingNeighbour(audioScene, audioBase, start = false, toleranceMs = 30))

        val overlayBase = clip(28, "shape", 1000, 1999)
        val overlayNeighbour = clip(29, "shape", 2000, 2999)
        val overlayScene = Scene.create("t", 1080, 1080, fps, 0).let {
            Scene(it.node.copy(children = listOf(overlayBase.node, overlayNeighbour.node)))
        }
        assertEquals(null, TimelineMath.rollingNeighbour(overlayScene, overlayBase, start = false, toleranceMs = 30))
    }


    @Test fun rollingStartTrimRejectsOverlappingAndEquidistantCandidates() {
        fun clip(id: Long, start: Int, end: Int) = Layer(XmlNode(
            "shape",
            mapOf("id" to "$id", "startTime" to "$start", "endTime" to "$end", "mainTrack" to "true"),
        ))
        val base = clip(30, 2000, 2999)
        val preceding = clip(31, 0, 1994) // edge at 1995
        val overlapping = clip(32, 1500, 2004) // edge at 2005, after the cut
        val scene = Scene.create("t", 1080, 1080, fps, 0).let {
            Scene(it.node.copy(children = listOf(overlapping.node, base.node, preceding.node)))
        }
        assertEquals(preceding.id, TimelineMath.rollingNeighbour(scene, base, start = true, toleranceMs = 30)?.id)

        val tiedA = clip(33, 0, 1989)
        val tiedB = clip(34, 500, 1989)
        val ambiguous = Scene.create("t", 1080, 1080, fps, 0).let {
            Scene(it.node.copy(children = listOf(tiedA.node, base.node, tiedB.node)))
        }
        assertEquals(null, TimelineMath.rollingNeighbour(ambiguous, base, start = true, toleranceMs = 30))

        val onlyOverlap = Scene.create("t", 1080, 1080, fps, 0).let {
            Scene(it.node.copy(children = listOf(base.node, overlapping.node)))
        }
        assertEquals(null, TimelineMath.rollingNeighbour(onlyOverlap, base, start = true, toleranceMs = 30))
    }

    @Test fun rollingEndTrimDoesNotChooseAClipThatStartsBeforeTheCut() {
        fun clip(id: Long, start: Int, end: Int) = Layer(XmlNode(
            "shape",
            mapOf("id" to "$id", "startTime" to "$start", "endTime" to "$end", "mainTrack" to "true"),
        ))
        val base = clip(40, 2000, 2999)
        val overlapping = clip(41, 2995, 3500)
        val following = clip(42, 3004, 4000)
        val scene = Scene.create("t", 1080, 1080, fps, 0).let {
            Scene(it.node.copy(children = listOf(following.node, overlapping.node, base.node)))
        }
        assertEquals(following.id, TimelineMath.rollingNeighbour(scene, base, start = false, toleranceMs = 30)?.id)
    }


    @Test fun trimmingTheEndAtAnExtremeNegativeTimeCannotUnderflowTheFrameIndex() {
        val clip = Layer(XmlNode("shape", mapOf("id" to "50", "startTime" to "1000", "endTime" to "1999")))
        val scene = sceneWith(clip.node)
        val firstFrame = scene.firstShownFrame(clip.startTime)

        val result = TimelineMath.trimmedEdge(scene, clip, start = false, wantedMs = -Float.MAX_VALUE)

        assertEquals(firstFrame + 1, result.edge)
        assertEquals(scene.frameEnd(firstFrame), result.time)
        assertEquals(scene.frameEnd(firstFrame), result.layer.endTime)
        assertTrue(scene.showsAnyFrame(result.layer.startTime, result.layer.endTime))

        val maxEdge = (((Int.MAX_VALUE.toLong() + 1L) * scene.fps.toLong() - 1L) / 1000L).toInt()
        val resultAtMaximum = TimelineMath.trimmedEdge(scene, clip, start = false, wantedMs = Float.MAX_VALUE)
        assertEquals(maxEdge, resultAtMaximum.edge)
        assertEquals(scene.frameStart(maxEdge) - 1, resultAtMaximum.time)
        assertTrue(resultAtMaximum.time <= Int.MAX_VALUE)
        assertTrue(scene.showsAnyFrame(resultAtMaximum.layer.startTime, resultAtMaximum.layer.endTime))
    }

    @Test fun slipWindowPositiveExtremeDeltaStopsAtTheMediaTail() {
        assertEquals(
            SlipWindow(1_600_000_000, 1_700_000_000),
            TimelineMath.slipWindow(
                inTime = 1_500_000_000,
                outTime = 1_600_000_000,
                mediaLengthMs = 1_700_000_000L,
                deltaMs = Int.MAX_VALUE,
            ),
        )
    }

    @Test fun slipWindowNegativeExtremeDeltaStopsAtTheMediaHead() {
        assertEquals(
            SlipWindow(0, 100_000_000),
            TimelineMath.slipWindow(
                inTime = 1_500_000_000,
                outTime = 1_600_000_000,
                mediaLengthMs = 1_700_000_000L,
                deltaMs = Int.MIN_VALUE,
            ),
        )
    }

    @Test fun slipWindowNormalizesMalformedRangesBeforeApplyingTheDelta() {
        assertEquals(
            SlipWindow(0, 5_000),
            TimelineMath.slipWindow(
                inTime = Int.MIN_VALUE,
                outTime = Int.MAX_VALUE,
                mediaLengthMs = 5_000L,
                deltaMs = Int.MIN_VALUE,
            ),
        )
        assertEquals(
            SlipWindow(0, 0),
            TimelineMath.slipWindow(inTime = 100, outTime = 200, mediaLengthMs = -1L, deltaMs = Int.MAX_VALUE),
        )
    }

    @Test fun sceneFrameConversionsAndLayerMovesSaturateInsteadOfWrapping() {
        val oneFps = Scene.create("bounds", 1080, 1080, 1, 0)
        assertEquals(Int.MAX_VALUE, oneFps.frameStart(Int.MAX_VALUE))
        assertEquals(Int.MIN_VALUE, oneFps.frameStart(Int.MIN_VALUE))
        assertEquals(Int.MAX_VALUE, oneFps.frameTime(Int.MAX_VALUE))
        assertEquals(Int.MAX_VALUE, oneFps.frameEnd(Int.MAX_VALUE))
        assertEquals(Int.MAX_VALUE, oneFps.endTimeFor(Int.MAX_VALUE, 1))
        assertTrue(oneFps.firstShownFrame(Int.MAX_VALUE) >= 0)
        assertTrue(oneFps.lastShownFrame(Int.MAX_VALUE) >= 0)
        assertEquals(4_294_967, oneFps.drawnFrames(Int.MIN_VALUE, Int.MAX_VALUE))

        val fullSpan = Layer(XmlNode("shape", mapOf(
            "id" to "800",
            "startTime" to Int.MIN_VALUE.toString(),
            "endTime" to Int.MAX_VALUE.toString(),
        )))
        assertEquals(Int.MAX_VALUE, fullSpan.movedTo(Int.MAX_VALUE).endTime)

        val extremeRate = Scene.create("high-rate", 1080, 1080, Int.MAX_VALUE, 0)
        val extremeLayer = Layer(XmlNode("shape", mapOf(
            "id" to "801",
            "startTime" to "0",
            "endTime" to Int.MAX_VALUE.toString(),
        )))
        val targets = TimelineMath.snapTargets(
            Scene(extremeRate.node.copy(children = listOf(extremeLayer.node))),
            skip = emptySet(),
            playhead = 0,
        )
        assertTrue(Int.MAX_VALUE in targets)
        assertTrue(Int.MIN_VALUE !in targets)
    }

    @Test fun nestedAndVideoClocksKeepFullIntRangeDurations() {
        val inner = XmlNode("scene", mapOf("fps" to "30", "totalTime" to "1000", "retime" to "off"))
        val group = Layer(XmlNode("embedScene", mapOf(
            "id" to "803",
            "startTime" to Int.MIN_VALUE.toString(),
            "endTime" to Int.MAX_VALUE.toString(),
            "inTime" to "1000",
        ), listOf(inner)))
        val origin = Int.MIN_VALUE.toDouble() - 1000.0
        assertEquals(0.0, group.nestedTime(origin, 30, quantize = false).ms, 0.0)
        assertEquals(origin, group.nestedHostTime(0.0, 30), 0.0)
        assertEquals(Int.MAX_VALUE.toString(), group.withPinnedClock().node["retimeLength"])

        val remap = XmlNode("timeRemap", children = listOf(
            XmlNode("kf", mapOf("t" to "0", "v" to "0")),
            XmlNode("kf", mapOf("t" to "1", "v" to "1")),
        ))
        val timedLayer = Layer(XmlNode("shape", mapOf(
            "id" to "804",
            "startTime" to Int.MIN_VALUE.toString(),
            "endTime" to Int.MAX_VALUE.toString(),
        ), listOf(remap)))
        assertEquals(500.0, VideoTiming(timedLayer).mediaMs(2_147_483_647.5), 0.1)

        val speedMap = XmlNode("speedMap", children = listOf(
            XmlNode("kf", mapOf("t" to "4000000000000", "v" to "1")),
        ))
        val speedLayer = Layer(XmlNode("shape", mapOf(
            "id" to "805",
            "startTime" to Int.MAX_VALUE.toString(),
            "endTime" to Int.MAX_VALUE.toString(),
        ), listOf(speedMap)))
        assertEquals(listOf(Int.MAX_VALUE), speedLayer.keyframeTimes(KeyScope(SpeedRef)))

        val edgeLayer = Layer(XmlNode("shape", mapOf(
            "id" to "806",
            "startTime" to "0",
            "endTime" to Int.MAX_VALUE.toString(),
        )))
        val edgeScene = Scene.create("edge", 1080, 1080, 30, 0).let {
            Scene(it.node.copy(children = it.node.children + edgeLayer.node))
        }
        assertEquals(Int.MAX_VALUE, edgeScene.layerTracks().single().endMs)
    }

    @Test fun layerSamplingUsesLongRangesAndHandlesNonFiniteTimeValues() {
        val layer = Layer(XmlNode("shape", mapOf(
            "id" to "802",
            "startTime" to Int.MIN_VALUE.toString(),
            "endTime" to Int.MAX_VALUE.toString(),
        )))

        val atStart = layer.at(Int.MIN_VALUE, 30)
        val atEnd = layer.at(Int.MAX_VALUE, 30)
        assertEquals(0f, atStart.t, 0f)
        assertEquals(1f, atEnd.t, 0.000001f)
        assertTrue(atStart.snap.start.isFinite() && atStart.snap.endInclusive.isFinite())
        assertTrue(atEnd.snap.start.isFinite() && atEnd.snap.endInclusive.isFinite())

        assertEquals(Int.MIN_VALUE, layer.timeOf(0f))
        assertEquals(Int.MAX_VALUE, layer.timeOf(1f))
        assertEquals(Int.MAX_VALUE, layer.timeOf(Float.POSITIVE_INFINITY))
        assertEquals(Int.MIN_VALUE, layer.timeOf(Float.NEGATIVE_INFINITY))
        assertEquals(Int.MIN_VALUE, layer.timeOf(Float.NaN))

        val highRate = layer.at(Int.MAX_VALUE, Int.MAX_VALUE)
        assertTrue(highRate.snap.start.isFinite() && highRate.snap.endInclusive.isFinite())

        assertEquals("(100.0%)", TimelineMath.keyPercent(4_294_967_295L, 4_294_967_295L, java.util.Locale.US))

        val oneFrame = TimelineMath.frameTimeMs(1, 30)
        val belowMinimum = TimelineMath.frameTimeMs(Int.MIN_VALUE, 30)
        val move = TimelineMath.moveTarget(
            wantedMs = belowMinimum - oneFrame,
            spanMs = oneFrame,
            spanFrames = 1,
            targets = setOf(Int.MIN_VALUE),
            fps = 30,
            zoneMs = 100f,
        )
        assertEquals(MoveTarget(0, null), move)
    }

    @Test fun exclusiveFrameLimitDoesNotOverflowAtProjectBoundaries() {
        assertEquals(0, TimelineMath.exclusiveFrameLimit(Int.MIN_VALUE))
        assertEquals(0, TimelineMath.exclusiveFrameLimit(-1))
        assertEquals(1, TimelineMath.exclusiveFrameLimit(0))
        assertEquals(43, TimelineMath.exclusiveFrameLimit(42))
        assertEquals(Int.MAX_VALUE, TimelineMath.exclusiveFrameLimit(Int.MAX_VALUE))
    }

    @Test fun exclusiveClipEdgesAndDurationsUseLongArithmetic() {
        val maxEnd = Layer(XmlNode("shape", mapOf(
            "id" to "70",
            "startTime" to "0",
            "endTime" to Int.MAX_VALUE.toString(),
        )))
        assertEquals(Int.MAX_VALUE.toLong() + 1L, TimelineMath.edgeMs(maxEnd, start = false))
        assertEquals(Int.MAX_VALUE.toLong() + 1L, TimelineMath.layerSpanMs(maxEnd))

        val fullIntRange = Layer(XmlNode("shape", mapOf(
            "id" to "71",
            "startTime" to Int.MIN_VALUE.toString(),
            "endTime" to Int.MAX_VALUE.toString(),
        )))
        assertEquals(4_294_967_296L, TimelineMath.layerSpanMs(fullIntRange))
        assertEquals(Int.MIN_VALUE.toLong(), TimelineMath.edgeMs(fullIntRange, start = true))
    }

}
