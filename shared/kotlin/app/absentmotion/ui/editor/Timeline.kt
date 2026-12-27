package app.absentmotion.ui.editor

import app.absentmotion.ui.tr
import app.absentmotion.model.mediaLengthMs
import app.absentmotion.model.withEdgeMotions
import app.absentmotion.ui.adaptive.deskLayout
import app.absentmotion.ui.tutorial.tutorialGuard
import app.absentmotion.model.Scene
import app.absentmotion.model.shownName
import app.absentmotion.model.defaultCameraId
import androidx.compose.ui.unit.DpSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.drawWithContent
import app.absentmotion.model.mediaUris
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.quadraticTo
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import app.absentmotion.platform.PlatformFeatures
import app.absentmotion.platform.resizeCursor
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.absentmotion.R
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import app.absentmotion.platform.SystemClock
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import app.absentmotion.editor.hasMainTrack
import app.absentmotion.editor.renameLayer
import app.absentmotion.editor.copySelected
import app.absentmotion.editor.deleteChosen
import app.absentmotion.editor.duplicateChosen
import app.absentmotion.editor.pasteLayer
import app.absentmotion.editor.canPaste
import app.absentmotion.editor.split
import app.absentmotion.editor.rippleDelete
import app.absentmotion.editor.closeGaps
import app.absentmotion.editor.groupLayersCentred
import app.absentmotion.editor.chosenLayers
import app.absentmotion.editor.isPlainGroup
import app.absentmotion.editor.askUngroup
import app.absentmotion.editor.canUngroup
import app.absentmotion.editor.EditorPanel
import app.absentmotion.editor.MultiSelect
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.PreviewCache
import app.absentmotion.editor.beatLinks
import app.absentmotion.editor.toggleBookmark
import app.absentmotion.editor.removeAllBookmarks
import app.absentmotion.editor.toggleHidden
import app.absentmotion.editor.toggleLock
import app.absentmotion.editor.setLock
import app.absentmotion.editor.selectAll
import app.absentmotion.editor.deselectLayer
import app.absentmotion.editor.clearSelection
import app.absentmotion.editor.switchLayer
import app.absentmotion.media.VideoProxies
import app.absentmotion.media.videoUris
import app.absentmotion.model.LabelColour
import app.absentmotion.model.Layer
import app.absentmotion.model.videoTiming
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import app.absentmotion.ai.trimmedClip
import app.absentmotion.ai.withClip
import app.absentmotion.model.KeyScope
import app.absentmotion.model.withKeyframesMoved
import app.absentmotion.ui.theme.Am
import app.absentmotion.ui.theme.Motion
import app.absentmotion.ui.tutorial.TourFacts
import app.absentmotion.ui.tutorial.kindOf
import app.absentmotion.ui.tutorial.tutorialRegion
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext
import app.absentmotion.ui.home.DialogPill
import app.absentmotion.desk.DeskJump
import app.absentmotion.editor.jumpAlong

private val RulerHeight = 42.dp
private val RowHeight get() = if (deskLayout) 30.dp else 28.dp

/**
 * True when the host layout puts the layer panel outside the timeline
 * (landscape phone: inspector is a side column, nothing overlays the
 * timeline's bottom). The portrait phone panel does overlay the timeline,
 * which is what TimelineView's `covered` truncation models; applying that
 * truncation in landscape collapses the lane area (panelTop goes above the
 * ruler on compact timelines) and every row vanishes on selection.
 */
internal val LocalTimelineUncovered = compositionLocalOf { false }


private val PlayheadWidth = 1.5.dp
private val TickWidth = 1.dp
private val TickShort = 5.dp
private val TickHalfSecond = 12.dp
private val TickSecond = 18.dp
private const val MIN_TICK_GAP_DP = 3f

private val PillWidth = 70.dp
private val PillTop = 17.8.dp
private val PillHeight = 16.7.dp
private val PillNotch = 5.dp

private val ReadoutHalfWidth = PillWidth / 2 + 12.dp
private val KeyNavWidth = 72.dp
private val KeyNavGap = 6.dp
private val NoteGap = 3.dp
private val NotePad = 5.dp
private val PillInset = 2.dp
private const val SelectedRowShade = 0.16f
private val ReadoutTop = PillTop + PillHeight / 2 - 24.dp

private val BookmarkColor get() = Am.Bookmark
private const val BOOKMARK_ALPHA = 0.58f
private val BookmarkLineWidth = 0.7.dp
private val BookmarkFlagTop = 2.1.dp
private val BookmarkFlagBottom = 5.dp
private val BookmarkFlagSide = 2.1.dp
private val BookmarkPeakHalf = 2.5.dp
private val PillOutline = 1.1.dp

private var lockReveal by mutableFloatStateOf(0f)
internal val HeaderWidth: Dp get() = 62.dp + LockZone * lockReveal
private val HeaderInset = 1.dp
private val TagStripWidth = 2.1.dp
private val EyeZone = 36.dp
private val EyeCentre = 17.dp
private val LockZone = 22.dp
private val LockCentre = 45.dp
private val ThumbLeft: Dp get() = EyeZone + LockZone * lockReveal
private val ThumbSize = 16.dp
private val ClipTrim = 8.dp
private val DeskClipTrim = 12.dp
private const val HIDDEN_ALPHA = 0.55f

private val BarInset = 2.5.dp
private val BarRadius get() = if (deskLayout) 4.dp else 2.dp
private val BarShadowHeight = 2.dp
private val LabelInset = 14.dp
private val MaxLabel get() = if (deskLayout) 240.dp else 120.dp

private val ProxyLineHeight = 2.dp
private val ProxyLineInset = 1.dp

private val GripZone = 30.dp
private val GripGap = 1.8.dp

private val HandleInset = 9.dp
private val HandleZone = 22.dp

private val MultiBarHeight = 48.dp

private val SnapZone = 8.dp
private val SnapLine = 1.dp
private val ScrubSnapEscape = 500.dp

private const val LIFT_SCALE = 1.02f
private const val LIFT_DIM = 0.3f
private const val LIFT_SHADOW_ALPHA = 0.07f
private val LiftShadowStep = 1.5.dp
private const val LIFT_MS = 100
private const val SLIDE_MS = 120
private const val DROP_MS = 150
private val PushZone get() = if (deskLayout) 28.dp else 56.dp
private const val PUSH_SLOWEST_ROWS = 1f
private const val PUSH_FASTEST_ROWS = 12f
private const val PUSH_MAX_STEP_S = 0.1f

private const val MIN_ZOOM = 10f
private const val FAR_OUT_MS = 600_000f
private const val MAX_ZOOM = 1000f

private val TickColor get() = Am.Line
private val CacheBarColor = Color(0xFF45C46A)
private val CacheBarHeight = 3.dp
private val RulerMajor get() = Am.Inactive
private val RulerMinor get() = Am.Inactive.copy(alpha = 0.7f)
private val RetimeMarkColor get() = Am.Gold.copy(alpha = 0.67f)
private val PillColor get() = Am.Button
private val HeaderFill get() = Am.Button
private val HeaderEdge get() = Am.Line
private val BarStripe get() = Am.LayerBarStripe
private val TextBar get() = Am.TextBar
private val TextStripe get() = Am.TextBarStripe
private val CameraBar = Color(0xFFC32F5B)
private val CameraStripe = Color(0xFFC83D66)
private val BarShadow get() = Am.PreviewBg
private val GripColor get() = Am.Inactive
private val HandleColor get() = Am.Inactive
private val LimitColor get() = Am.Warning


private class TimelineStyles(font: androidx.compose.ui.text.font.FontFamily?, val accent: androidx.compose.ui.graphics.Color = Am.Accent) {
    val ruler = TextStyle(color = Am.OnDarkDim, fontSize = 12.sp, fontFamily = font)
    val timecode = TextStyle(color = Am.OnDark, fontSize = 14.sp, fontFamily = font)
    val label = TextStyle(color = Am.OnBar, fontSize = if (deskLayout) 12.sp else 11.sp, fontWeight = if (deskLayout) androidx.compose.ui.text.font.FontWeight.SemiBold else null, fontFamily = font, textDirection = androidx.compose.ui.text.style.TextDirection.Content)
    val mediaLabel = label.copy(color = Color.White, fontWeight = null)
    val audioLabel = label.copy(color = Am.OnAudioBar)
    val header = TextStyle(color = Am.OnDark, fontSize = 13.sp, fontFamily = font)
    val hiddenHeader = TextStyle(color = Am.OnDarkDim, fontSize = 13.sp, fontFamily = font)
    val keyNote = TextStyle(color = Am.Accent, fontSize = 12.sp, fontFamily = font, fontFeatureSettings = "tnum")
}

@Composable
fun Timeline(state: EditorState, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val focus = LocalFocusManager.current
    val wide = LocalWide.current
    val uncovered = LocalTimelineUncovered.current
    val view = remember(state, density) {
        TimelineView(state, density, scope).also { v ->
            v.onTick = { if (state.settings.vibration) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
        }
    }
    view.wide = wide
    view.rail = LocalRail.current
    view.uncovered = uncovered
    val measurer = rememberTextMeasurer(cacheSize = if (deskLayout) 512 else 256)
    val font = androidx.compose.material3.LocalTextStyle.current.fontFamily
    val extensionRevision = app.absentmotion.extensions.ExtensionRuntime.revision
    val autoScroll = remember(extensionRevision) { app.absentmotion.extensions.ExtensionRuntime.autoScroll() }
    val timelineStyle = remember(extensionRevision) { app.absentmotion.extensions.ExtensionRuntime.timelineStyle() }
    val accent = remember(timelineStyle, Am.palette) {
        val hex = timelineStyle?.optString("accent").orEmpty()
        if (hex.isBlank()) Am.Accent else app.absentmotion.extensions.ExtensionCss.apply(Am.palette, "--Accent: $hex").Accent
    }
    val styles = remember(Am.palette, font, accent) { TimelineStyles(font, accent) }
    val eye = rememberVectorPainter(TimelineIcons.Eye)
    val eyeOff = rememberVectorPainter(TimelineIcons.EyeOff)
    val locks = listOf(rememberVectorPainter(TimelineIcons.LockOpen), rememberVectorPainter(TimelineIcons.Lock), rememberVectorPainter(TimelineIcons.LockTiming))
    val outline = remember { Path() }
    val strips by remember(view) { derivedStateOf { view.stripWindow() } }
    val proxies by VideoProxies.progress.collectAsState()
    val proxyRevision by VideoProxies.revision.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val videos = remember(state.scene.node) { state.scene.videoUris() }
    val proxied by produceState(emptySet<String>(), videos, proxyRevision) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { VideoProxies.among(context, videos) }
    }
    val mediaPictures = buildMap {
        for (layer in strips.rows.flatMap { view.rows.clips(it) }) {
            if (layer.mediaFill == null) continue
            val info = layer.mediaFill?.let { state.scene.media(it.uri) }
            val turned = info?.orientation == 90 || info?.orientation == 270
            val width = (if (turned) info.height else info?.width)?.coerceAtLeast(1) ?: 1
            val height = (if (turned) info.width else info?.height)?.coerceAtLeast(1) ?: 1
            val tileMs = 23f * width / height * 1000 / view.dpPerSecond
            key(layer.id) { mediaStripPicture(layer, state.scene, state.engine, strips.fromMs, strips.toMs, tileMs)?.let { put(layer.id, it) } }
        }
    }

    LoadWaveforms(state.scene)
    // view.size is a key so a resize (rotation, timeline resize, right pane
    // appearing) re-centres the selected row in the new lane area instead of
    // leaving it scrolled out of the visible rows.
    LaunchedEffect(view, state.selectedId, state.revealCount, view.size) { if (deskLayout) view.revealRow() else view.revealSelected() }
    if (deskLayout) LaunchedEffect(view, view.layers.isEmpty()) { view.refit() }
    val appear = remember(state.selectedId) { Animatable(if (state.selectedId == null) 1f else 0f) }
    LaunchedEffect(appear) { appear.animateTo(1f, Motion.enter()) }
    LaunchedEffect(view, state.playing) { if (state.playing) view.followPlayback() }
    LaunchedEffect(view, state.playing, autoScroll, extensionRevision) {
        if (!state.playing || autoScroll == null) return@LaunchedEffect
        snapshotFlow {
            if (autoScroll.mode == "selected") state.selectedId
            else app.absentmotion.extensions.AutoScroll.targetLayerId(state.scene, state.frame, view.fps, autoScroll)
        }.filterNotNull().distinctUntilChanged().collect { id ->
            view.rowOf(id)?.let { row -> view.followLayer(row, autoScroll) }
        }
    }
    // In edit mode (a clip is selected) the selection moves with the playhead.
    LaunchedEffect(view) {
        var last = state.frame
        snapshotFlow { state.frame }.collect { frame ->
            if (frame != last) { last = frame; view.followClipAtPlayhead(frame) }
        }
    }
    if (deskLayout) LaunchedEffect(view) {
        snapshotFlow { state.frame to state.playing }.collect { (_, playing) -> if (playing) view.pagePlayback() else view.revealPlayhead() }
    }
    if (deskLayout) app.absentmotion.platform.BackHandler(view.desktopDragging || (state.drawing !is app.absentmotion.editor.PointMode && (state.selectedId != null || MultiSelect.active))) {
        if (!view.cancelDesktopDrag()) state.clearSelection()
    }
    if (deskLayout) app.absentmotion.platform.BackHandler(view.menuAt != null) { view.menuAt = null }
    if (deskLayout) app.absentmotion.platform.BackHandler(view.renameId != null) { view.renameId = null }
    if (deskLayout) DisposableEffect(view) {
        val zoom: (Float) -> Unit = { view.zoomBy(it) }
        val fit = { view.fit() }
        val frameAt: (Offset) -> Int? = { point -> view.frameAtWindow(point) }
        val slotAt: (Offset) -> Int? = { point -> view.slotAtWindow(point) }
        val before = Triple(DeskTimelineControls.zoom, DeskTimelineControls.fit, DeskDrop.frameAt)
        val slotBefore = DeskDrop.slotAt
        DeskTimelineControls.zoom = zoom
        DeskTimelineControls.fit = fit
        DeskDrop.frameAt = frameAt
        DeskDrop.slotAt = slotAt
        onDispose {
            if (DeskTimelineControls.zoom === zoom) DeskTimelineControls.zoom = before.first
            if (DeskTimelineControls.fit === fit) DeskTimelineControls.fit = before.second
            if (DeskDrop.frameAt === frameAt) DeskDrop.frameAt = before.third
            if (DeskDrop.slotAt === slotAt) DeskDrop.slotAt = slotBefore
        }
    }

    TimelineSurface(
        view,
        modifier
            .then(if (deskLayout) Modifier else app.absentmotion.platform.wheel { delta, at, zoom ->
                if (zoom) return@wheel view.zoomBy(1.1f.pow(-delta.y))
                view.stopMotion(); state.playing = false
                val horizontal = kotlin.math.abs(delta.x) > kotlin.math.abs(delta.y) || at.y < view.rulerH
                view.dragBy(if (horizontal) Drag.Scrub else Drag.Scroll, if (horizontal) Offset(-(if (delta.x != 0f) delta.x else delta.y) * 18f, 0f) else Offset(0f, -delta.y * 18f), at)
                view.finishWheelScrub()
            })
            .onSizeChanged { view.resizeViewport(it) }
            .then(if (deskLayout) Modifier.onGloballyPositioned { view.coordinates = it } else Modifier)
            .tutorialRegion("ruler") { listOf(Rect(0f, 0f, view.size.width.toFloat(), view.rulerH)) }
            .tutorialRegion("clip") { view.clipRows(media = false) }
            .tutorialRegion("clip_media") { view.clipRows(media = true) }
            .pointerInput(view) {
                if (deskLayout) desktopTimelineGestures(view, focus)
                else timelineGestures(view) { if (state.settings.vibration) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
            }
            .pointerInput(view) {
                if (!deskLayout) awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: continue
                        if (change.type != PointerType.Mouse || change.pressed) continue
                        when (event.type) {
                            PointerEventType.Enter, PointerEventType.Move -> view.hover(change.position)
                            PointerEventType.Exit -> view.hover(null)
                            else -> Unit
                        }
                    }
                }
            }
            .drawBehind { drawTimeline(view, measurer, styles, eye, eyeOff, locks, outline, mediaPictures, proxies, proxied, appear.value) },
    ) {
        HeaderPictures(view) { drawLifted(view, measurer, styles, eye, eyeOff, locks, outline, mediaPictures, appear.value) }
        RowSemantics(view)
        TimingStrip(view)
        KeyNav(view, androidx.compose.ui.platform.LocalConfiguration.current.locales[0])
        TouchEditToolbar(view)
        if (view.timingId == null && !state.lookOnly) {
            Row(
                Modifier.align(Alignment.TopEnd).zIndex(3f)
                    .padding(start = 6.dp, top = 6.dp, bottom = 6.dp, end = if (!deskLayout && view.layers.isNotEmpty()) KeyNavWidth + 10.dp else 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val modeLabels = listOf(
                    stringResource(R.string.trim_mode_standard), stringResource(R.string.trim_mode_ripple),
                    stringResource(R.string.trim_mode_rolling), stringResource(R.string.trim_mode_slip),
                )
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(Am.Field).clickable {
                        if (state.settings.vibration) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                        state.settings.trimMode = (state.settings.trimMode + 1) % 4
                    }.padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(modeLabels[state.settings.trimMode], color = Am.OnDark, fontSize = 11.sp, maxLines = 1)
                }
                if (state.settings.beatSnap) Box(
                    Modifier.clip(RoundedCornerShape(50))
                        .background(Am.Accent)
                        .clickable {
                            if (state.settings.vibration) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            state.settings.beatSnap = false
                        }.padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Text(
                        stringResource(R.string.beat_snap),
                        color = Am.OnAccent, fontSize = 11.sp, maxLines = 1,
                    )
                }
            }
        }
        LockMenu(view)
        if (!state.lookOnly) LaunchedEffect(view) {
            val reveal = Animatable(lockReveal)
            snapshotFlow { state.selectedId != null || MultiSelect.active && MultiSelect.ids.isNotEmpty() }.collectLatest { on ->
                reveal.animateTo(if (on) 1f else 0f, tween(180)) { lockReveal = value }
            }
        }
        if (deskLayout) {
            DesktopTimelineMenu(view)
            DesktopTimelineRename(view)
        }
    }
}

@Composable
private fun BoxScope.KeyNav(view: TimelineView, locale: java.util.Locale) {
    val state = view.state
    if (view.layers.isEmpty() || state.lookOnly || view.timingId != null) return
    val keys by remember(view) { derivedStateOf { DeskJump.keyFrames(state) } }
    val back by remember(view) { derivedStateOf { keys.any { it < state.frame } } }
    val ahead by remember(view) { derivedStateOf { keys.any { it > state.frame } } }
    val note by remember(view, locale) { derivedStateOf { view.keyNote(locale)?.let { TimelineMath.timecode(state.frame, view.fps) + " " + it } } }
    val place = if (deskLayout) Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopLeft).absoluteOffset(x = view.headerDp.dp - KeyNavWidth - KeyNavGap)
    else Modifier.align(androidx.compose.ui.AbsoluteAlignment.TopRight)
    val previous = stringResource(R.string.desk_key_previous_keyframe)
    val next = stringResource(R.string.desk_key_next_keyframe)
    val previousHint = if (deskLayout) deskShortcut(R.string.desk_key_previous_keyframe, deskKeys("PreviousKeyframe", "J")) else null
    val nextHint = if (deskLayout) deskShortcut(R.string.desk_key_next_keyframe, deskKeys("NextKeyframe", "K")) else null
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        androidx.compose.foundation.layout.Row(
            place.zIndex(2f).width(KeyNavWidth).height(RulerHeight).background(if (deskLayout) Am.Panel else Am.TimelineBg)
                .semantics { note?.let { stateDescription = it } },
        ) {
            val cell = Modifier.weight(1f).fillMaxHeight()
            BarButton(ChromeIcons.KeyPrevious, previous, cell, enabled = back, iconSize = DpSize(20.dp, 20.dp), hint = previousHint) { DeskJump.previousKey(state) }
            BarButton(ChromeIcons.KeyNext, next, cell, enabled = ahead, iconSize = DpSize(20.dp, 20.dp), hint = nextHint) { DeskJump.nextKey(state) }
        }
    }
}

@Composable
private fun TimingStrip(view: TimelineView) {
    val id = view.timingId ?: return
    val base = view.timingBase ?: return
    val layer = view.state.scene.layer(id) ?: return
    val fps = view.fps
    fun code(ms: Double, sign: Boolean = false): String {
        val frames = TimelineMath.nearestFrame(abs(ms).toFloat(), fps)
        return (if (!sign) "" else if (ms < 0 && frames > 0) "-" else "+") + TimelineMath.timecode(frames, fps)
    }
    val span = TimelineMath.layerSpanMs(layer).toDouble()
    val media = layer.mediaFill != null
    val inMs = if (media) layer.videoTiming.mediaMs(0.0) else 0.0
    val outMs = if (media) layer.videoTiming.mediaMs(span) else span
    val cells = listOf(
        stringResource(R.string.timing_start) to code(layer.startTime.toDouble()), stringResource(R.string.timing_end) to code(TimelineMath.edgeMs(layer, start = false).toDouble()),
        stringResource(R.string.mediainfo_duration) to code(span), stringResource(R.string.timing_in) to code(inMs),
        stringResource(R.string.timing_out) to code(outMs), stringResource(R.string.timing_change) to code(span - TimelineMath.layerSpanMs(base).toDouble(), sign = true),
    )
    val label = TextStyle(color = Am.OnDarkDim, fontSize = 12.sp)
    val value = TextStyle(color = Am.OnDark, fontSize = 12.sp, fontFeatureSettings = "tnum")
    androidx.compose.foundation.layout.Row(
        Modifier.zIndex(3f).fillMaxWidth().height(RulerHeight).background(Am.TimelineBg).padding(horizontal = 12.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (column in 0 until 3) androidx.compose.foundation.layout.Column {
            for (line in 0 until 2) {
                val (name, text) = cells[line * 3 + column]
                androidx.compose.foundation.layout.Row {
                    Text(name, style = label, maxLines = 1)
                    Text(text, style = value, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun TimelineSurface(view: TimelineView, modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val cursor = if (!deskLayout) Modifier else if (view.resizeHover) Modifier.resizeCursor() else Modifier.pointerHoverIcon(if (view.handHover) PointerIcon.Hand else PointerIcon.Default)
    Box(modifier.then(cursor), content = content)
}

@Composable
private fun DesktopTimelineMenu(view: TimelineView) {
    var stretch by remember { mutableStateOf<Set<Long>?>(null) }
    var styleAt by remember { mutableStateOf<Offset?>(null) }
    val scope = rememberCoroutineScope()
    stretch?.let { StretchSheet(view.state, it) { stretch = null } }
    styleAt?.let { p -> Box(Modifier.offset { IntOffset(p.x.roundToInt(), p.y.roundToInt()) }) { PasteStyleMenu(view.state, chosen = MultiSelect.active) { styleAt = null } } }
    val at = view.menuAt ?: return
    val state = view.state
    val id = view.menuId
    val layer = id?.let { state.scene.layer(it) }
    val menuColors = MenuDefaults.itemColors(textColor = Am.OnDark, disabledTextColor = Am.OnDark.copy(alpha = 0.38f))
    Box(Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = { view.menuAt = null }, containerColor = Am.Field) {
            fun close(action: () -> Unit) { view.menuAt = null; action() }
            if (id != null) {
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.timeline_cut), fontSize = 14.sp) }, onClick = { close { state.copySelected(); state.deleteChosen() } })
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.crash_copy), fontSize = 14.sp) }, onClick = { close { state.copySelected() } })
            }
            DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.downloader_paste), fontSize = 14.sp) }, enabled = state.canPaste, onClick = { close { state.pasteLayer() } })
            if (id != null) DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.menu_paste_style), fontSize = 14.sp) }, enabled = state.canPaste, onClick = { close { styleAt = at } },
                trailingIcon = { Icon(ChromeIcons.ChevronRight, null, Modifier.size(16.dp), tint = Am.OnDarkDim) })
            if (id != null) {
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.home_duplicate), fontSize = 14.sp) }, onClick = { close { state.duplicateChosen() } })
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.timeline_split), fontSize = 14.sp) }, onClick = { close { state.split() } })
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.delete), fontSize = 14.sp) }, onClick = { close { state.deleteChosen() } })
                DropdownMenuItem(colors = menuColors, text = { Text(tr("Delete and close gap", "Borrar y juntar clips"), fontSize = 14.sp) }, onClick = { close { state.rippleDelete(id) } })
                DropdownMenuItem(colors = menuColors, text = { Text(tr("Close gaps", "Cerrar huecos"), fontSize = 14.sp) }, onClick = { close { state.closeGaps() } })
                if (MultiSelect.active && MultiSelect.ids.size > 1) DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.structure_group), fontSize = 14.sp) }, onClick = { close { scope.launch { state.groupLayersCentred(MultiSelect.ids) } } })
                if (MultiSelect.active && MultiSelect.ids.size > 1) DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.multi_stretch_timing), fontSize = 14.sp) }, enabled = state.chosenLayers.any { it.endTime > it.startTime }, onClick = { close { state.playing = false; stretch = MultiSelect.ids } })
                if (layer?.isPlainGroup == true && !MultiSelect.active) {
                    DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.layer_tool_edit_group), fontSize = 14.sp) }, onClick = { close { state.enterGroup(id) } })
                    DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.layer_tool_ungroup), fontSize = 14.sp) }, enabled = layer.canUngroup, onClick = { close { state.askUngroup() } })
                }
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(if (layer?.hidden == true) R.string.a11y_show_layer else R.string.a11y_hide_layer), fontSize = 14.sp) }, onClick = { close { state.toggleHidden(id) } })
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.rename), fontSize = 14.sp) }, enabled = !MultiSelect.active, onClick = { close { view.renameId = id } })
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.timeline_bring_forward), fontSize = 14.sp) }, onClick = { close { state.edit { scene -> scene.reorder(id, (scene.layers.indexOfFirst { it.id == id } + 1).coerceAtMost(scene.layers.lastIndex)) } } })
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.timeline_send_backward), fontSize = 14.sp) }, onClick = { close { state.edit { scene -> scene.reorder(id, (scene.layers.indexOfFirst { it.id == id } - 1).coerceAtLeast(0)) } } })
                layer?.mediaFill?.takeIf { it.video && !MultiSelect.active }?.let { video ->
                    val context = androidx.compose.ui.platform.LocalContext.current
                    val proxied = rememberProxied(video.uri)
                    DropdownMenuItem(colors = menuColors, text = { Text(stringResource(if (proxied) R.string.menu_remove_proxy else R.string.menu_create_proxy), fontSize = 14.sp) },
                        onClick = { close { toggleProxy(context, video.uri, proxied) } }, enabled = proxied || rememberProxyMakeable(video.uri))
                }
            } else {
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.timeline_add_bookmark), fontSize = 14.sp) }, onClick = { close { if (state.scene.bookmarks.none { state.scene.frameAt(it) == state.frame }) state.toggleBookmark() } })
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.menu_remove_all_bookmarks), fontSize = 14.sp) }, enabled = state.scene.bookmarks.isNotEmpty(), onClick = { close { state.removeAllBookmarks() } })
                DropdownMenuItem(colors = menuColors, text = { Text(stringResource(R.string.menu_select_all_layers), fontSize = 14.sp) }, onClick = { close { state.selectAll() } })
            }
        }
    }
}

@Composable
private fun LockMenu(view: TimelineView) {
    val (id, at) = view.lockMenu ?: return
    val state = view.state
    val current = state.scene.layer(id)?.node?.get("lock")
    val colors = MenuDefaults.itemColors(textColor = Am.OnDark)
    Box(Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }) {
        DropdownMenu(expanded = true, onDismissRequest = { view.lockMenu = null }, containerColor = Am.Field) {
            listOf("all" to R.string.layer_lock, "timing" to R.string.layer_lock_timing, null to R.string.layer_unlock).forEach { (lock, label) ->
                DropdownMenuItem(text = { Text(stringResource(label), fontSize = 14.sp) }, trailingIcon = { if (current == lock) Text("✓", color = Am.Accent) }, colors = colors, onClick = { view.lockMenu = null; state.setLock(id, lock) })
            }
        }
    }
}

@Composable
private fun DesktopTimelineRename(view: TimelineView) {
    val id = view.renameId ?: return
    val layer = view.state.scene.layer(id) ?: return
    var name by remember(id) { mutableStateOf(layer.label) }
    val focus = remember(id) { FocusRequester() }
    fun confirm() {
        if (name.trim() != layer.label) view.state.renameLayer(id, name.trim())
        view.renameId = null
    }
    AlertDialog(
        onDismissRequest = { view.renameId = null },
        title = { Text(stringResource(R.string.rename)) },
        text = {
            OutlinedTextField(name, { name = it }, Modifier.focusRequester(focus), singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { confirm() }))
            LaunchedEffect(id) { focus.requestFocus() }
        },
        confirmButton = { DialogPill(stringResource(R.string.ok), enabled = name.isNotBlank()) { confirm() } },
        dismissButton = { DialogPill(stringResource(R.string.cancel), primary = false) { view.renameId = null } },
    )
}

@Composable
private fun RowSemantics(view: TimelineView) {
    val rows by remember(view) { derivedStateOf { view.visibleRows() } }
    val select = stringResource(R.string.a11y_select_layer)
    val hide = stringResource(R.string.a11y_hide_layer)
    val show = stringResource(R.string.a11y_show_layer)
    val hidden = stringResource(R.string.a11y_layer_hidden)
    val lock = stringResource(R.string.layer_lock)
    val unlock = stringResource(R.string.layer_unlock)
    val locked = stringResource(R.string.a11y_layer_locked)
    val timingLocked = stringResource(R.string.a11y_layer_timing_locked)
    Box(Modifier.fillMaxSize().padding(top = RulerHeight).clipToBounds()) {
        for (row in rows) {
            val layer = view.layerAt(row) ?: continue
            key(layer.id) {
                val chosen = layer.id == view.state.selectedId || layer.id in MultiSelect.ids
                Box(Modifier.offset { IntOffset(0, (view.rowTop(row) - view.rulerH).roundToInt()) }.fillMaxWidth().height(RowHeight).tutorialGuard(any = true).semantics {
                    contentDescription = layer.shownName()
                    selected = chosen
                    listOfNotNull(hidden.takeIf { layer.hidden }, if (layer.locked) locked else timingLocked.takeIf { layer.timingLocked }).takeIf { it.isNotEmpty() }?.let { stateDescription = it.joinToString(", ") }
                    onClick(select) { view.tap(Hit.Header(layer.id)); true }
                    customActions = if (app.absentmotion.ui.tutorial.Tutorial.running || view.state.lookOnly) emptyList() else listOf(
                        CustomAccessibilityAction(if (layer.hidden) show else hide) { view.state.toggleHidden(layer.id); true },
                        CustomAccessibilityAction(if (layer.node["lock"] == null) lock else unlock) { view.state.toggleLock(layer.id); true },
                    )
                })
            }
        }
    }
}

@Composable
private fun HeaderPictures(view: TimelineView, drawLift: DrawScope.() -> Unit) {
    val rows by remember(view) { derivedStateOf { view.visibleRows() } }
    Box(Modifier.fillMaxSize().padding(top = RulerHeight).clipToBounds()) {
        for (row in rows) {
            val layer = view.layerAt(row)
            if (layer != null) {
                key(layer.id) {
                    val lifted = layer.id == view.liftId
                    if (deskLayout) {
                        val eyeLabel = stringResource(if (layer.hidden) R.string.a11y_show_layer else R.string.a11y_hide_layer)
                        Box(Modifier.offset { IntOffset(0, (view.rowTop(row) - view.rulerH).roundToInt()) }) {
                            app.absentmotion.platform.Hint(eyeLabel) { Box(Modifier.size(28.dp).pointerHoverIcon(PointerIcon.Hand)) }
                        }
                        val lockLabel = stringResource(if (layer.node["lock"] == null) R.string.layer_lock else R.string.layer_unlock)
                        if (lockReveal > 0.5f) Box(Modifier.offset { IntOffset(EyeZone.roundToPx(), (view.rowTop(row) - view.rulerH).roundToInt()) }) {
                            app.absentmotion.platform.Hint(lockLabel) { Box(Modifier.size(LockZone, 28.dp).pointerHoverIcon(PointerIcon.Hand)) }
                        }
                    }
                    LayerThumbnail(
                        layer, view.state.engine,
                        Modifier
                            .zIndex(if (lifted) 2f else 0f)
                            .offset {
                                val top = view.shownTop(row, layer.id) - view.rulerH + (RowHeight - ThumbSize).toPx() / 2
                                IntOffset(ThumbLeft.roundToPx(), top.roundToInt())
                            }
                            .then(if (lifted && !deskLayout) Modifier.graphicsLayer {
                                val grow = 1 + (LIFT_SCALE - 1) * view.liftAmount
                                scaleX = grow
                                scaleY = grow
                                transformOrigin = TransformOrigin((view.size.width / 2f - ThumbLeft.toPx()) / ThumbSize.toPx(), 0.5f)
                            } else Modifier)
                            .size(ThumbSize)
                            .then(if (layer.usesMissing(view.state.missingMedia)) Modifier.drawWithContent {
                                drawContent()
                                drawRect(Color.Black, alpha = 0.5f)
                                drawNoEntry(center, size.minDimension * 0.28f)
                            } else Modifier)
                            .alpha(if (layer.hidden) HIDDEN_ALPHA else 1f),
                    )
                }
            }
        }
        if (view.liftId != null && !deskLayout) Box(Modifier.fillMaxSize().zIndex(1f).drawBehind(drawLift))
    }
}

internal object TimelineMath {
    fun timeToX(timeMs: Float, nowMs: Float, originX: Float, pxPerMs: Float): Float = originX + (timeMs - nowMs) * pxPerMs

    fun xToTime(x: Float, nowMs: Float, originX: Float, pxPerMs: Float): Float = nowMs + (x - originX) / pxPerMs

    fun frameTimeMs(frame: Int, fps: Int): Float = frame * 1000f / fps

    /** Exclusive end frame for a project; saturates instead of wrapping at Int.MAX_VALUE. */
    fun exclusiveFrameLimit(lastFrame: Int): Int {
        if (lastFrame < 0) return 0
        return if (lastFrame == Int.MAX_VALUE) Int.MAX_VALUE else lastFrame + 1
    }

    /** Stripe width and gap in pixels: mode 1 uses fixed dp width and gap, mode 0 mirrors the zoomed frame pairing. */
    fun stripeSpan(mode: Int, frameStripe: Float, widthDp: Int, gapDp: Int, density: Float): FloatArray =
        if (mode == 1) floatArrayOf(widthDp * density, gapDp * density) else floatArrayOf(frameStripe, frameStripe)

    fun nearestFrame(timeMs: Float, fps: Int): Int = (timeMs * fps / 1000f).roundToInt()

    fun timecode(frame: Int, fps: Int): String {
        fun two(n: Int) = n.toString().padStart(2, '0')
        return "${two(frame / fps / 60)}:${two(frame / fps % 60)}:${two(frame % fps)}"
    }

    /** Main-track clip takes priority; without one, choose the topmost visual media clip. */
    fun clipUnderPlayhead(scene: Scene, frame: Int): Long? {
        val at = scene.frameTime(frame)
        val active = scene.layers.asReversed().filter { layer ->
            layer.mediaFill != null && !layer.hidden && at in layer.startTime..layer.endTime
        }
        return active.firstOrNull { it.node["mainTrack"] == "true" }?.id ?: active.firstOrNull()?.id
    }

    fun keyPercent(offsetMs: Long, spanMs: Long, locale: java.util.Locale): String =
        "(" + String.format(locale, "%.1f", offsetMs.toDouble() * 100.0 / spanMs.coerceAtLeast(1L).toDouble()) + "%)"

    fun tickStep(fps: Int, dpPerSecond: Float): Int =
        (1..fps).firstOrNull { fps % it == 0 && it * dpPerSecond / fps >= MIN_TICK_GAP_DP } ?: fps

    fun rowsBottom(height: Float, panelTop: Float?, barHeight: Float): Float = min(panelTop ?: height, height - barHeight)

    fun maxScroll(rows: Int, rowH: Float, top: Float, bottom: Float): Float = max(0f, rows * rowH - (bottom - top))

    fun centredScroll(row: Int, rowH: Float, top: Float, bottom: Float): Float = (row + 0.5f) * rowH - (bottom - top) / 2

    fun visibleRows(rows: Int, rowH: Float, top: Float, bottom: Float, scroll: Float): IntRange =
        max(0, floor(scroll / rowH).toInt())..min(rows - 1, ceil((bottom - top + scroll) / rowH).toInt() - 1)

    /** First stripe start that is at or overlaps [from], for stripes [width] wide every width+gap from [left]. */
    fun stripeStart(left: Float, from: Float, width: Float, gap: Float): Float {
        val pitch = width + gap
        var x = left + gap + pitch * floor((from - left - gap) / pitch)
        if (x + width <= from) x += pitch
        return x
    }

    /** Indices of the time-sorted [frames] whose x falls in [minX, maxX]; binary search. */
    fun visibleFrames(frames: List<Int>, x: (Int) -> Float, minX: Float, maxX: Float): IntRange {
        var lo = 0
        var hi = frames.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (x(frames[mid]) < minX) lo = mid + 1 else hi = mid
        }
        val first = lo
        hi = frames.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (x(frames[mid]) <= maxX) lo = mid + 1 else hi = mid
        }
        return first until lo
    }

    fun released(end: PointerInputChange?): Boolean = end == null || !end.isConsumed

    fun aboveAddMenu(y: Float, height: Float, menu: Float, ruler: Float): Boolean = y >= 0f && y < minOf(height - menu, ruler)

    fun snapFrame(wantedMs: Float, targets: Collection<Int>, fps: Int, zoneMs: Float): Int? {
        val best = targets.minByOrNull { abs(frameTimeMs(it, fps) - wantedMs) } ?: return null
        return best.takeIf { abs(frameTimeMs(it, fps) - wantedMs) <= zoneMs }
    }

    fun bookmarkFrames(scene: Scene): Set<Int> = scene.bookmarks.mapTo(HashSet()) { scene.frameAt(it) }

    fun scrubSnapTargets(scene: Scene, desk: Boolean, enabled: Boolean): Set<Int> = if (desk || !enabled) emptySet() else bookmarkFrames(scene)

    fun scrubTarget(wantedMs: Float, bookmarks: Collection<Int>, fps: Int, zoneMs: Float, lastFrame: Int): MoveTarget {
        val limit = exclusiveFrameLimit(lastFrame)
        val clamped = wantedMs.coerceIn(0f, frameTimeMs(limit, fps))
        var best = -1
        var bestGap = Float.POSITIVE_INFINITY
        for (frame in bookmarks) {
            if (frame !in 0..limit) continue
            val gap = abs(frameTimeMs(frame, fps) - clamped)
            if (gap <= zoneMs && gap < bestGap) {
                best = frame
                bestGap = gap
            }
        }
        return if (best >= 0) MoveTarget(best, best) else MoveTarget(nearestFrame(clamped, fps).coerceIn(0, limit), null)
    }

    /** Sorted frame index: built once at drag start, then queried in O(log n) per pointer move. */
    private fun lowerBound(frames: IntArray, value: Int): Int {
        var low = 0
        var high = frames.size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (frames[middle] < value) low = middle + 1 else high = middle
        }
        return low
    }

    fun moveTarget(wantedMs: Float, spanMs: Float, spanFrames: Int, targets: IntArray, fps: Int, zoneMs: Float): MoveTarget {
        val rate = fps.coerceAtLeast(1)
        var bestFrame = -1
        var bestSnap = -1
        var bestGap = Float.POSITIVE_INFINITY

        fun inspect(offsetMs: Float, offsetFrames: Int) {
            if (targets.isEmpty()) return
            val firstValid = lowerBound(targets, offsetFrames.coerceAtLeast(0))
            if (firstValid >= targets.size) return
            val wantedEdgeMs = wantedMs + offsetMs
            var low = firstValid
            var high = targets.size
            while (low < high) {
                val middle = (low + high) ushr 1
                if (frameTimeMs(targets[middle], rate) < wantedEdgeMs) low = middle + 1 else high = middle
            }
            // The closest value in a sorted frame list must be one of the neighbours
            // around the insertion point.
            fun consider(index: Int) {
                if (index < firstValid || index !in targets.indices) return
                val hit = targets[index]
                val start = hit.toLong() - offsetFrames.toLong()
                if (start !in 0L..Int.MAX_VALUE.toLong()) return
                val gap = abs(frameTimeMs(hit, rate) - wantedEdgeMs)
                if (gap <= zoneMs && gap < bestGap) {
                    bestGap = gap
                    bestFrame = start.toInt()
                    bestSnap = hit
                }
            }
            consider(low - 1)
            consider(low)
        }

        inspect(0f, 0)
        inspect(spanMs, spanFrames)
        return if (bestFrame >= 0) MoveTarget(bestFrame, bestSnap)
        else MoveTarget(nearestFrame(wantedMs, rate).coerceAtLeast(0), null)
    }

    /** Compatibility overload for callers that do not already keep a sorted snap index. */
    fun moveTarget(wantedMs: Float, spanMs: Float, spanFrames: Int, targets: Collection<Int>, fps: Int, zoneMs: Float): MoveTarget =
        moveTarget(wantedMs, spanMs, spanFrames, targets.distinct().sorted().toIntArray(), fps, zoneMs)

    fun movedStart(scene: Scene, layer: Layer, frame: Int): Int =
        if (frame == scene.firstShownFrame(layer.startTime)) layer.startTime else scene.frameStart(frame)

    fun snapTargets(scene: Scene, skip: Long, playhead: Int): Set<Int> = snapTargets(scene, setOf(skip), playhead)

    fun snapTargets(scene: Scene, skip: Set<Long>, playhead: Int): Set<Int> = buildSet {
        add(playhead)
        scene.bookmarks.forEach { add(scene.firstShownFrame(it)) }
        for (layer in scene.layers) if (layer.id !in skip) {
            add(scene.firstShownFrame(layer.startTime))
            add(exclusiveFrameLimit(scene.lastShownFrame(layer.endTime)))
            layer.keyframeTimes().forEach { add(scene.frameAt(it)) }
        }
    }

    /** Beat-link marker frames across the scene (magnetic beat grid). */
    fun beatFrames(scene: Scene): Set<Int> = buildSet {
        for (layer in scene.layers) for (link in layer.beatLinks) addAll(link.beats)
    }

    fun groupTarget(scene: Scene, grabbed: Layer, others: List<Layer>, found: MoveTarget): MoveTarget {
        if (others.isEmpty()) return found
        val first = scene.firstShownFrame(grabbed.startTime)
        val lowest = minOf(first, others.minOf { scene.firstShownFrame(it.startTime) })
        return if (found.frame.toLong() - first.toLong() >= -lowest.toLong()) found else
            MoveTarget((first.toLong() - lowest.toLong()).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(), null)
    }

    fun movedClips(scene: Scene, grabbed: Layer, others: List<Layer>, frame: Int): Scene {
        val shift = frame.toLong() - scene.firstShownFrame(grabbed.startTime).toLong()
        return (listOf(grabbed) + others).fold(scene) { acc, layer ->
            acc.update(layer.id) {
                val nextFrame = (acc.firstShownFrame(layer.startTime).toLong() + shift).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                acc.movedClip(layer, movedStart(acc, layer, nextFrame))
            }
        }
    }

    /** Layer edge in milliseconds; the end edge is exclusive and may be Int.MAX_VALUE + 1. */
    fun edgeMs(layer: Layer, start: Boolean): Long =
        if (start) layer.startTime.toLong() else layer.endTime.toLong() + 1L

    fun layerSpanMs(layer: Layer): Long = edgeMs(layer, start = false) - edgeMs(layer, start = true)

    /**
     * Finds the clip at the opposite side of a rolling cut on the magnetic main track.
     * Overlay and audio layers are independent rows, not a shared sequence; pairing them
     * by proximity would silently trim an unrelated layer.
     *
     * The neighbour must be on the correct side of the cut and closest in time. Scene
     * insertion order is not a reliable proxy because overlays can be interleaved in XML.
     * Equidistant candidates are ambiguous, so leave the cut unpaired.
     */
    fun rollingNeighbour(from: Scene, base: Layer, start: Boolean, toleranceMs: Int): Layer? {
        if (toleranceMs < 0 || base.node["mainTrack"] != "true") return null
        val target = if (start) base.startTime.toLong() else base.endTime.toLong() + 1L
        var nearest: Layer? = null
        var nearestDistance = Long.MAX_VALUE
        var ambiguous = false

        for (candidate in from.layers) {
            if (candidate.id == base.id || candidate.node["mainTrack"] != "true") continue

            val edge = if (start) candidate.endTime.toLong() + 1L else candidate.startTime.toLong()
            val offset = edge - target
            // A start trim rolls against the preceding clip; an end trim rolls
            // against the following clip. An overlap on the opposite side is not a cut.
            if (start && offset > 0L || !start && offset < 0L) continue
            val distance = kotlin.math.abs(offset)
            if (distance > toleranceMs.toLong()) continue

            when {
                distance < nearestDistance -> {
                    nearest = candidate
                    nearestDistance = distance
                    ambiguous = false
                }
                distance == nearestDistance -> ambiguous = true
            }
        }
        return nearest.takeUnless { ambiguous }
    }

    /**
     * Slides a source window without changing its duration or overflowing Int.
     * Invalid source windows are normalized to the available media range first.
     */
    fun slipWindow(inTime: Int, outTime: Int, mediaLengthMs: Long, deltaMs: Int): SlipWindow {
        val mediaEnd = mediaLengthMs.coerceIn(0L, Int.MAX_VALUE.toLong())
        val length = (outTime.toLong() - inTime.toLong()).coerceIn(0L, mediaEnd)
        val maxIn = mediaEnd - length
        val nextIn = (inTime.toLong() + deltaMs.toLong()).coerceIn(0L, maxIn)
        return SlipWindow(nextIn.toInt(), (nextIn + length).toInt())
    }

    fun trimmedEdge(from: Scene, base: Layer, start: Boolean, wantedMs: Float): EdgeTrim {
        val frame = nearestFrame(wantedMs, from.fps)
        val firstFrame = from.firstShownFrame(base.startTime).coerceAtLeast(0)
        val edge = if (start) {
            frame.coerceIn(0, from.lastShownFrame(base.endTime).coerceAtLeast(0))
        } else {
            // Keep the exclusive edge in the Int-millisecond domain. This is the
            // overflow-safe equivalent of max(frame - 1, firstFrame) + 1.
            val maxEdge = (((Int.MAX_VALUE.toLong() + 1L) * from.fps.toLong() - 1L) / 1000L)
                .coerceIn(1L, Int.MAX_VALUE.toLong())
            val minEdge = (firstFrame.toLong() + 1L).coerceAtMost(maxEdge)
            frame.toLong().coerceIn(minEdge, maxEdge).toInt()
        }
        val time = if (start) from.frameStart(edge) else from.frameEnd(edge - 1)
        val trimmed = from.withEdgeMotions(base, if (start) from.trimmedClip(base, time, base.endTime) else from.trimmedClip(base, base.startTime, time))
        return EdgeTrim(trimmed, edge, time, if (start) trimmed.startTime > time else trimmed.endTime < time)
    }

    fun trimmedEdges(from: Scene, grabbed: Layer, others: List<Layer>, start: Boolean, wantedMs: Float): List<EdgeTrim> {
        val anchor = edgeMs(grabbed, start)
        return (listOf(grabbed) + others).map { trimmedEdge(from, it, start, wantedMs + (edgeMs(it, start) - anchor).toFloat()) }
    }
}

internal data class MoveTarget(val frame: Int, val snap: Int?)

internal class EdgeTrim(val layer: Layer, val edge: Int, val time: Int, val limited: Boolean)

internal data class SlipWindow(val inTime: Int, val outTime: Int)

private data class StripWindow(val rows: IntRange, val fromMs: Float, val toMs: Float)

private const val STRIP_WINDOW_MS = 2000f

private class TimeScale(val nowMs: Float, val originX: Float, val pxPerMs: Float) {
    fun x(timeMs: Float) = TimelineMath.timeToX(timeMs, nowMs, originX, pxPerMs)
    fun time(x: Float) = TimelineMath.xToTime(x, nowMs, originX, pxPerMs)
    fun slid(dx: Float) = TimeScale(nowMs, originX + dx, pxPerMs)
}

private sealed interface Hit {
    data object Ruler : Hit
    data object Corner : Hit
    data object Empty : Hit

    data object Readout : Hit
    data class Eye(val id: Long) : Hit
    data class Lock(val id: Long) : Hit
    data class Locked(val id: Long) : Hit

    data class Bar(val id: Long) : Hit
    data class Key(val id: Long, val frame: Int) : Hit
    data class Header(val id: Long) : Hit
    data class Grip(val id: Long, val start: Boolean) : Hit
    data class Handle(val id: Long) : Hit
    data class Row(val id: Long) : Hit
}

private enum class Drag(val edit: Boolean = false) { Scrub, Scroll, Pinch, Spent, Select, TrimStart(true), TrimEnd(true), Reorder(true), Lift(true), Key(true) }

internal enum class TouchClipTool { TrimStart, Move, TrimEnd }

internal object TouchEditToolbarMath {
    fun position(anchor: Offset, viewport: IntSize, width: Float, height: Float, topInset: Float, margin: Float): IntOffset {
        val maxX = (viewport.width - width - margin).coerceAtLeast(margin)
        val x = (anchor.x - width / 2f).coerceIn(margin, maxX)
        val maxY = (viewport.height - height - margin).coerceAtLeast(topInset)
        val above = anchor.y - height - margin
        val y = if (above >= topInset) above.coerceAtMost(maxY) else (anchor.y + margin).coerceIn(topInset, maxY)
        return IntOffset(x.roundToInt(), y.roundToInt())
    }
}

private const val KEY_MOVE = "keyframe-move"
private const val MOVE_EDIT = "clip-move"


private class TimelineView(val state: EditorState, density: Density, private val scope: CoroutineScope) {
    var wide = false
    var rail = false
    var uncovered = false
    private val scale = density.density
    private val Dp.px get() = value * scale
    private val decay = splineBasedDecay<Float>(density)

    val rulerH = RulerHeight.px
    val rowH = RowHeight.px
    var coordinates: LayoutCoordinates? = null
    var headerDp by mutableFloatStateOf(DeskTimelineControls.headerDp)
    val headerWidth: Float get() = if (deskLayout) headerDp * scale else HeaderWidth.px
    private var viewStartMs by mutableFloatStateOf(0f)
    var desktopCancel by mutableStateOf(false)
    var rubber by mutableStateOf<Rect?>(null)
    var resizingHeader by mutableStateOf(false)
    var hoveredId by mutableStateOf<Long?>(null)
    private var hoverSelectedId: Long? = null
    var resizeHover by mutableStateOf(false)
    var handHover by mutableStateOf(false)
    var hoveredKey by mutableStateOf<Pair<Long, Int>?>(null)
    var menuAt by mutableStateOf<Offset?>(null)
    var menuId by mutableStateOf<Long?>(null)
    var renameId by mutableStateOf<Long?>(null)
    var lockMenu by mutableStateOf<Pair<Long, Offset>?>(null)
    var touchToolbarLayerId by mutableStateOf<Long?>(null)
        private set
    var touchToolbarAt by mutableStateOf(Offset.Zero)
        private set
    var touchTool by mutableStateOf(TouchClipTool.Move)
        private set
    var snapDisabled = false
    private var lockHint: Int? = null

    var size by mutableStateOf(IntSize.Zero)
        private set
    private var initialFit = false
    fun resizeViewport(value: IntSize) {
        size = value
        if (deskLayout && value.width > headerWidth && value.height > 0) {
            if (!initialFit) { initialFit = true; fit() } else refit()
        }
    }

    val dpPerSecond: Float get() = state.timelineZoom
    private var scrollPx by mutableFloatStateOf(0f)

    private var scrubMs by mutableStateOf<Float?>(null)
    private var scrubRawMs: Float? = null
    private var scrubFrame = 0
    private var motion: Job? = null

    private var dragId = 0L
    private var edgeMs = 0f
    private var trimBase: Layer? = null
    private var slipEdge0 = 0f
    private var trimScene: Scene? = null
    private var trimGroup: List<Layer> = emptyList()
    var limits by mutableStateOf<Map<Long, Boolean>>(emptyMap())
        private set
    var onTick: () -> Unit = {}
    var snapAt by mutableStateOf<Int?>(null)
        private set
    private var snapTargets = emptySet<Int>()
    private var moveSnapTargetsSorted = IntArray(0)

    private class Slide(val from: Float, val at: Long)

    private var selectAnchor: Long? = null
    private var selectBase = emptySet<Long>()
    private var selectAdd = true
    private var selectStart = 0f
    private var selectFinger = 0f
    private var selectSlop = 0f
    private var selectPush = true
    private var selectArmed = false
    private var selectRows = 1

    var liftId by mutableStateOf<Long?>(null)
        private set
    var timingId by mutableStateOf<Long?>(null)
        private set
    var timingBase: Layer? = null
        private set
    private var liftTop by mutableFloatStateOf(0f)
    private var frameMs by mutableLongStateOf(0L)
    private var liftJob: Job? = null
    private var liftAt = 0L
    private var liftGrab = 0f
    private var liftFinger = 0f
    private var liftStart = 0f
    private var liftSlop = 0f
    private var liftArmed = false
    private var liftPush = true
    private var dropping = false
    private var dropAt = 0L
    private var dropFrom = 0f
    private val slides = HashMap<Long, Slide>()

    var keyId by mutableStateOf<Long?>(null)
        private set
    var keyFrame by mutableIntStateOf(0)
        private set
    private var keyFrom = 0
    private var keyMs = 0f
    private var keyLayer: Layer? = null
    private var keyScope: KeyScope? = null

    var moveId by mutableStateOf<Long?>(null)
        private set
    var moveSlide by mutableFloatStateOf(0f)
        private set
    private var moveLayer: Layer? = null
    private var moveGroup: List<Layer> = emptyList()
    private var moveGroupIds: Set<Long> = emptySet()
    private var moveBase: Scene? = null
    private var moveDx = 0f
    private var moveArmed = false
    private var liftMoves = false
    private var liftStartX = 0f

    val liftMoved: Boolean get() = liftArmed || moveArmed

    private val layersState = derivedStateOf(referentialEqualityPolicy()) { state.scene.layers }

    val layers: List<Layer> get() = layersState.value
    private val rowsState = derivedStateOf(referentialEqualityPolicy()) { TimelineRows(layersState.value, !deskLayout && state.settings.magneticEdit) }
    val rows: TimelineRows get() = rowsState.value
    val fps: Int get() = state.scene.fps.coerceAtLeast(1)

    private val nowMs: Float
        get() = scrubMs?.takeIf { state.playheadFrame == scrubFrame } ?: TimelineMath.frameTimeMs(state.playheadFrame, fps)

    fun timeScale(): TimeScale {
        val pxPerMs = dpPerSecond * scale / 1000f
        val origin = if (deskLayout) headerWidth + (nowMs - viewStartMs) * pxPerMs else (size.width - PlayheadWidth.px) / 2f
        return TimeScale(nowMs, origin, pxPerMs)
    }

    private fun dropRow(point: Offset): Int? {
        val local = coordinates?.takeIf { it.isAttached }?.windowToLocal(point) ?: return null
        if (local.x < 0f || local.x >= size.width || local.y < rulerH || local.y >= size.height) return null
        return rowAt(local.y).coerceIn(0, layers.size)
    }

    fun slotAtWindow(point: Offset): Int? = dropRow(point)?.let { layers.size - it }

    fun dropLineAt(point: Offset): Float? = dropRow(point)?.let { rulerH + it * rowH - scroll }

    fun frameAtWindow(point: Offset): Int? {
        val local = coordinates?.takeIf { it.isAttached }?.windowToLocal(point) ?: return null
        if (local.x < headerWidth || local.x >= size.width || local.y < rulerH || local.y >= rowsBottom) return null
        return TimelineMath.nearestFrame(timeScale().time(local.x), fps).coerceAtLeast(0)
    }

    private val maxZoom: Float get() = fps * 40f

    private val fitZoom: Float
        get() = ((size.width - headerWidth).coerceAtLeast(1f) / scale * 1000f / TimelineMath.frameTimeMs(TimelineMath.exclusiveFrameLimit(state.scene.lastFrame), fps).coerceAtLeast(1f)).coerceAtMost(maxZoom)

    private val minZoom: Float get() = min(fitZoom / 2f, (size.width - headerWidth).coerceAtLeast(1f) / scale * 1000f / FAR_OUT_MS)

    private val endMs: Float
        get() = max(TimelineMath.frameTimeMs(TimelineMath.exclusiveFrameLimit(state.scene.lastFrame), fps), (layers.maxOfOrNull { TimelineMath.edgeMs(it, start = false) } ?: 0L).toFloat())

    private val visibleMs: Float get() = (size.width - headerWidth).coerceAtLeast(0f) / timeScale().pxPerMs

    private var followFit = true

    val rowsEnd: Float get() = rowsBottom
    val maxScroll: Float get() = TimelineMath.maxScroll(rows.size, rowH, rulerH, rowsBottom)
    private val panMax: Float get() = (endMs - visibleMs / 2f).coerceAtLeast(0f)
    val panSpan: Float get() = (visibleMs / (panMax + visibleMs).coerceAtLeast(1f)).coerceIn(0f, 1f)
    val panFraction: Float get() = if (panMax > 0f) viewStartMs / panMax else 0f

    private fun setViewStart(value: Float) {
        viewStartMs = value.coerceIn(0f, panMax)
    }

    fun refit() {
        if (followFit && size.width > headerWidth) fit()
    }

    fun pagePlayback() {
        if (size.width <= headerWidth) return
        val x = timeScale().originX
        if (x >= size.width || x < headerWidth) setViewStart(nowMs)
    }

    fun revealRow() {
        val row = state.selectedId?.let { rowOf(it) } ?: return
        if (desktopDragging) return
        val top = rowTop(row)
        val bottom = top + rowH
        if (top < rulerH) scrollPx = scroll - (rulerH - top) else if (bottom > rowsBottom) scrollPx = scroll + (bottom - rowsBottom)
    }

    fun revealPlayhead() {
        if (size.width <= headerWidth || desktopDragging) return
        val x = timeScale().originX
        if (x > size.width || x < headerWidth) setViewStart(nowMs - visibleMs * 0.1f)
    }

    fun pan(dx: Float) {
        setViewStart(viewStartMs + dx / timeScale().pxPerMs)
    }

    fun seek(x: Float) {
        state.playing = false
        state.stepTo(TimelineMath.nearestFrame(timeScale().time(x.coerceIn(headerWidth, size.width.toFloat().coerceAtLeast(headerWidth))), fps).coerceIn(0, TimelineMath.exclusiveFrameLimit(state.scene.lastFrame)))
        scrubMs = null
        scrubRawMs = null
    }

    fun seekDrag(at: Offset) {
        seek(at.x)
        autoEdge(at, Drag.Scrub)
    }

    fun fit() {
        state.timelineZoom = fitZoom
        followFit = true
        viewStartMs = 0f
    }

    fun wheel(delta: Offset, at: Offset, zoom: Boolean, sideways: Boolean) {
        stopMotion()
        when {
            zoom -> zoomBy(1.12f.pow(-delta.y), at.x)
            sideways || abs(delta.x) > abs(delta.y) -> pan((if (delta.x != 0f) delta.x else delta.y) * 48.dp.px)
            else -> scrollBy(-delta.y * 32.dp.px)
        }
    }

    fun hover(at: Offset?) {
        val hit = at?.let { hitAt(it) }
        hoveredId = hit?.let { clipId(it) }
        // Hover is a mouse-only input path. Select clip bodies, trim edges and keyframes,
        // but never steal a multi-selection or interrupt an in-progress gesture.
        val selectableId = when (hit) {
            is Hit.Bar -> hit.id
            is Hit.Grip -> hit.id
            is Hit.Key -> hit.id
            is Hit.Handle -> hit.id
            else -> null
        }
        // Keep the origin marker while the pointer leaves the clip/window.
        // It is cleared only when the selected id changes or an explicit action consumes it.
        hoverSelectedId = retainedHoverSelectionId(hoverSelectedId, state.selectedId)
        selectableId?.takeIf { candidate ->
            shouldSelectTimelineClipOnHover(
                editing = !state.lookOnly,
                multiSelectActive = MultiSelect.active,
                gestureOpen = state.gestureOpen,
                sourcePicking = state.sourcePick != null,
                drawingActive = state.drawing != null,
                selectedId = state.selectedId,
                hoveredId = candidate,
            )
        }?.let {
            state.selectedId = it
            hoverSelectedId = it
        }
        resizeHover = hit is Hit.Grip || at != null && nearHeaderEdge(at.x)
        handHover = hit is Hit.Eye || hit is Hit.Lock || hit is Hit.Locked || hit is Hit.Header || hit is Hit.Bar || hit is Hit.Key || hit == Hit.Readout || hit == Hit.Ruler
        hoveredKey = (hit as? Hit.Key)?.let { it.id to it.frame }
    }

    /** True only when the current selection was created by hover, not by a prior click. */
    fun consumeHoverSelection(id: Long?): Boolean {
        val fromHover = id != null && hoverSelectedId == id && state.selectedId == id
        hoverSelectedId = null
        return fromHover
    }

    fun clipId(hit: Hit): Long? = when (hit) {
        is Hit.Bar -> hit.id
        is Hit.Grip -> hit.id
        is Hit.Key -> hit.id
        is Hit.Header -> hit.id
        is Hit.Handle -> hit.id
        else -> null
    }

    fun cancelDesktopDrag(): Boolean {
        if (!desktopDragging) return false
        desktopCancel = true
        snapDisabled = false
        cancelAction?.invoke()
        cancelAction = null
        desktopDragging = false
        return true
    }

    var cancelAction: (() -> Unit)? = null
    var desktopDragging by mutableStateOf(false)
    private var desktopAnchor: Long? = null
    fun selectDesktop(id: Long, toggle: Boolean, range: Boolean) {
        hoverSelectedId = null
        val anchor = state.selectedId ?: desktopAnchor?.takeIf { it in MultiSelect.ids } ?: MultiSelect.ids.firstOrNull()
        val a = if (range) anchor?.let { rowOf(it) } else null
        if (a == null) desktopAnchor = id
        if (a != null) {
            val b = rowOf(id) ?: return
            MultiSelect.ids = (min(a, b)..max(a, b)).mapNotNull { layerAt(it)?.takeUnless { it.locked }?.id }.toSet()
            MultiSelect.active = true
            state.deselectLayer()
        } else if (toggle) {
            val chosen = MultiSelect.ids + listOfNotNull(state.selectedId)
            MultiSelect.ids = if (id in chosen) chosen - id else chosen + id
            MultiSelect.active = MultiSelect.ids.isNotEmpty()
            state.deselectLayer()
        } else if (range || !(MultiSelect.active && id in MultiSelect.ids)) {
            MultiSelect.clear()
            state.switchLayer(id)
        }
    }

    private var rubberTime = 0f
    private var rubberY = 0f
    private var rubberAt: Offset? = null
    private var rubberJob: Job? = null
    private var rubberKeep = emptySet<Long>()

    fun rubberStart(at: Offset, keep: Set<Long> = emptySet()) {
        rubberTime = timeScale().time(max(at.x, headerWidth))
        rubberY = at.y + scroll
        rubberKeep = keep
    }

    fun rubberTo(at: Offset) {
        rubberAt = at
        rubberRefresh()
        if (rubberJob?.isActive != true) rubberJob = scope.launch { rubberLoop() }
    }

    fun rubberEnd() {
        rubberAt = null
        rubber = null
    }

    fun rubberRefresh() {
        val at = rubberAt ?: return
        val time = timeScale()
        val x = at.x.coerceIn(headerWidth, size.width.toFloat().coerceAtLeast(headerWidth))
        val y = at.y.coerceIn(rulerH, rowsBottom.coerceAtLeast(rulerH))
        val startX = time.x(rubberTime)
        val startY = rubberY - scroll
        val rect = Rect(min(startX, x), min(startY, y), max(startX, x), max(startY, y))
        rubberSelect(rect)
        rubber = rect.intersect(Rect(headerWidth, rulerH, size.width.toFloat(), rowsBottom))
    }

    private suspend fun rubberLoop() {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val step = min((now - last) / 1e9f, 0.05f)
            last = now
            val at = rubberAt ?: break
            val zone = 32.dp.px
            val down = when {
                at.y > rowsBottom - zone -> (at.y - (rowsBottom - zone)) / zone
                at.y < rulerH + zone -> -(rulerH + zone - at.y) / zone
                else -> 0f
            }.coerceIn(-1.5f, 1.5f)
            val right = when {
                at.x > size.width - zone -> (at.x - (size.width - zone)) / zone
                at.x < headerWidth + zone -> -(headerWidth + zone - at.x) / zone
                else -> 0f
            }.coerceIn(-1.5f, 1.5f)
            if (down == 0f && right == 0f) break
            if (down != 0f) scrollBy(-down * 600.dp.px * step)
            if (right != 0f) pan(right * 700.dp.px * step)
            rubberRefresh()
        }
    }

    fun rubberSelect(rect: Rect) {
        val time = timeScale()
        val ids = layers.indices.mapNotNull { row ->
            val layer = layerAt(row) ?: return@mapNotNull null
            val clip = Rect(time.x(layer.startTime.toFloat()), rowTop(row), time.x(layer.endTime + 1f), rowTop(row) + rowH)
            layer.id.takeIf { clip.overlaps(rect) && !layer.locked }
        }.toSet() + rubberKeep
        state.deselectLayer()
        MultiSelect.ids = ids
        MultiSelect.active = ids.isNotEmpty()
    }

    fun resizeHeader(x: Float) { headerDp = (x / scale).coerceIn(120f, 320f); DeskTimelineControls.headerDp = headerDp; refit() }
    fun nearHeaderEdge(x: Float) = x <= headerWidth && x >= headerWidth - 5.dp.px

    // Portrait only: the bottom panel overlays the timeline when a layer is
    // selected. Landscape hosts set `uncovered` (panel lives in a side
    // column), so selection must never truncate the lane area there.
    private val covered: Boolean get() = !uncovered && !wide && !deskLayout && state.selectedId != null

    private val multiBar: Float get() = when {
        deskLayout || rail -> 0f
        state.sourcePick != null -> SourcePickBarHeight.px
        MultiSelect.active -> MultiBarHeight.px
        else -> 0f
    }

    private val panelTop: Float get() = size.height - PanelHeight.px

    private val rowsBottom: Float
        get() {
            val raw = TimelineMath.rowsBottom(size.height.toFloat(), if (covered) panelTop else null, multiBar)
            // Defensive: never let the covering panel collapse the lane area
            // below one row. On short timelines panelTop can rise above the
            // ruler, which made visibleRows() an empty range and hid every
            // row (including the selected one) on selection. Keeping at
            // least one row means revealSelected() centres that row in view.
            val oneRow = minOf(size.height.toFloat(), rulerH + rowH)
            return maxOf(raw, oneRow)
        }

    val scroll: Float
        get() = scrollPx.coerceIn(0f, TimelineMath.maxScroll(rows.size, rowH, rulerH, rowsBottom))

    /** The clip that stands for a row in its header: the selected one, else the first. */
    fun layerAt(row: Int): Layer? {
        val clips = rows.clips(row)
        return if (clips.size < 2) clips.firstOrNull() else clips.firstOrNull { it.id == state.selectedId } ?: clips.first()
    }

    /** The clip a touch at [x] means: the selected one with its trim handles first, then the one under the finger. */
    private fun clipAt(row: Int, x: Float): Layer? {
        val clips = rows.clips(row)
        if (clips.size < 2) return clips.firstOrNull()
        val time = timeScale()
        fun covers(layer: Layer, reach: Float) = x >= time.x(layer.startTime.toFloat()) - reach && x <= time.x(layer.endTime + 1f) + reach
        return clips.firstOrNull { (it.id == state.selectedId || it.id in MultiSelect.ids) && covers(it, GripZone.px) }
            ?: clips.firstOrNull { covers(it, 0f) } ?: layerAt(row)
    }

    fun rowTop(row: Int): Float = rulerH + row * rowH - scroll

    private fun rowAt(y: Float): Int = floor((y - rulerH + scroll) / rowH).toInt()

    fun visibleRows(): IntRange = TimelineMath.visibleRows(rows.size, rowH, rulerH, rowsBottom, scroll)

    fun clipRows(media: Boolean): List<Rect> {
        val time = timeScale()
        val from = headerWidth
        val to = size.width.toFloat()
        return visibleRows().mapNotNull { row ->
            val layer = layerAt(row) ?: return@mapNotNull null
            val kind = kindOf(layer)
            val top = maxOf(rowTop(row), rulerH)
            val bottom = minOf(rowTop(row) + rowH, rowsBottom)
            val left = maxOf(time.x(layer.startTime.toFloat()), from)
            val right = minOf(time.x(layer.endTime + 1f), to)
            if (bottom > top && right > left && (kind == TourFacts.MEDIA || !media && kind == TourFacts.TEXT)) Rect(left, top, right, bottom) else null
        }
    }

    fun stripWindow(): StripWindow {
        val time = timeScale()
        return StripWindow(visibleRows(), floor(time.time(0f) / STRIP_WINDOW_MS) * STRIP_WINDOW_MS,
            ceil(time.time(size.width.toFloat()) / STRIP_WINDOW_MS) * STRIP_WINDOW_MS)
    }

    private val keyFrames = HashMap<Pair<Long, KeyScope?>, List<Int>>()
    private val keyFrameNodes = HashMap<Pair<Long, KeyScope?>, app.absentmotion.model.XmlNode>()

    private val NonEffectScope = KeyScope(nonEffect = true)

    // Only the open effect/property scope (state.keyScope) may capture timeline
    // keyframe drags. With no effect scope, transform/property keys drag via a
    // non-effect scope; effect keys render dimmed (otherKeyFrames) and never move.
    fun dragScope(layerId: Long): KeyScope =
        if (layerId == state.selectedId) state.keyScope ?: NonEffectScope else NonEffectScope

    private fun scopeOf(layer: Layer): KeyScope = dragScope(layer.id)

    private var keyFramesFps = 0

    fun keyFrames(layer: Layer): List<Int> {
        val fps = state.scene.fps
        if (keyFramesFps != fps || keyFrames.size > layers.size * 4 + 16) {
            keyFrames.clear()
            keyFrameNodes.clear()
            keyFramesFps = fps
        }
        val scope = scopeOf(layer)
        val key = layer.id to scope
        val cached = keyFrames[key]
        if (cached != null && keyFrameNodes[key] === layer.node) return cached
        return layer.keyframeTimes(scope).map { state.scene.frameAt(it) }.distinct().also {
            keyFrames[key] = it
            keyFrameNodes[key] = layer.node
        }
    }

    private var othersNode: app.absentmotion.model.XmlNode? = null
    private var othersScope: KeyScope? = null
    private var othersFps = 0
    private var others: List<Int> = emptyList()

    fun otherKeyFrames(layer: Layer): List<Int> {
        if (layer.id != state.selectedId) return emptyList()
        val scope = dragScope(layer.id)
        val fps = state.scene.fps
        if (othersNode === layer.node && othersScope == scope && othersFps == fps) return others
        val shown = keyFrames(layer).toSet()
        others = layer.otherKeyframeTimes(scope).map { state.scene.frameAt(it) }.distinct().filterNot { it in shown }
        othersNode = layer.node
        othersScope = scope
        othersFps = fps
        return others
    }

    private var stepsFps = 0
    private var stepsZoom = 0f
    private var stepsCache: DeskRuler.Steps? = null
    private var labelFps = 0
    private var labelMajor = 0
    private val rulerLabels = HashMap<Int, String>()

    fun rulerSteps(): DeskRuler.Steps {
        val cached = stepsCache
        if (cached != null && stepsFps == fps && stepsZoom == dpPerSecond) return cached
        stepsFps = fps
        stepsZoom = dpPerSecond
        return DeskRuler.steps(fps, dpPerSecond / fps).also { stepsCache = it }
    }

    fun rulerLabel(frame: Int, major: Int): String {
        if (labelFps != fps || labelMajor != major || rulerLabels.size > 512) {
            rulerLabels.clear()
            labelFps = fps
            labelMajor = major
        }
        return rulerLabels.getOrPut(frame) { DeskRuler.label(frame, fps, major) }
    }

    private var scrollBeforeSelect: Float? = null

    fun revealSelected() {
        val id = state.selectedId
        if (id == null) {
            scrollBeforeSelect?.takeUnless { MultiSelect.active }?.let { scrollPx = it }
            scrollBeforeSelect = null
            return
        }
        val row = rowOf(id) ?: return
        if (scrollBeforeSelect == null) scrollBeforeSelect = scrollPx
        scrollPx = TimelineMath.centredScroll(row, rowH, rulerH, rowsBottom)
    }

    fun isCovered(at: Offset): Boolean = (covered && at.y >= maxOf(panelTop, rowsBottom)) ||
        (multiBar > 0f && at.y >= size.height - multiBar) || overKeyNav(at) || overTouchToolbar(at)

    private fun overKeyNav(at: Offset): Boolean {
        if (layers.isEmpty() || state.lookOnly || at.y >= rulerH || timingId != null) return false
        val right = if (deskLayout) headerWidth - KeyNavGap.px else size.width.toFloat()
        return at.x in right - KeyNavWidth.px..right
    }

    fun keyNote(locale: java.util.Locale): String? {
        if (state.atEnd) return null
        val layer = state.scene.layer(state.selectedId ?: return null) ?: return null
        val span = TimelineMath.layerSpanMs(layer)
        if (span <= 0L || state.frame !in keyFrames(layer)) return null
        val ms = layer.keyframeTimes(scopeOf(layer)).firstOrNull { state.scene.frameAt(it) == state.frame } ?: return null
        return TimelineMath.keyPercent(ms.toLong() - layer.startTime.toLong(), span, locale)
    }

    fun dismissZone(at: Offset): Boolean = state.addOpen && TimelineMath.aboveAddMenu(at.y, size.height.toFloat(), AddPopupHeight.px, rulerH)

    fun dismissAddMenu(): Boolean {
        if (!state.addOpen) return false
        state.addOpen = false
        return true
    }

    fun hitAt(at: Offset): Hit {
        if (at.y < rulerH) {
            if (deskLayout && at.x < headerWidth) return Hit.Corner
            val origin = timeScale().originX
            if (deskLayout && origin < headerWidth) return Hit.Ruler
            val centre = (origin + PlayheadWidth.px / 2).let { if (deskLayout) maxOf(it, headerWidth + PillInset.px + PillWidth.px / 2) else it }
            return if (at.y >= ReadoutTop.px && abs(at.x - centre) <= ReadoutHalfWidth.px) Hit.Readout else Hit.Ruler
        }
        val layer = clipAt(rowAt(at.y), at.x) ?: return Hit.Empty
        val time = timeScale()
        val left = time.x(layer.startTime.toFloat())
        val right = time.x(layer.endTime + 1f)
        val selected = layer.id == state.selectedId
        val gripped = selected || !deskLayout && layer.id in MultiSelect.ids
        val key = if ((selected || deskLayout) && at.x in left..right) keyNear(layer, at.x, time) else null
        val zone = edgeZone(left, right)
        val keyX = if (deskLayout && key != null) time.x(state.scene.frameStart(key).toFloat()) else null
        val startReach = if (keyX != null && abs(keyX - left) <= zone) min(zone, GripStub.px) else zone
        val endReach = if (keyX != null && abs(keyX - right) <= zone) min(zone, GripStub.px) else zone
        return when {
            at.x < EyeZone.px -> Hit.Eye(layer.id)
            lockReveal > 0f && at.x < ThumbLeft.px -> Hit.Lock(layer.id)
            at.x < headerWidth -> Hit.Header(layer.id)
            deskLayout && at.x - left in -zone..startReach -> Hit.Grip(layer.id, start = true)
            deskLayout && right - at.x in -zone..endReach -> Hit.Grip(layer.id, start = false)
            key != null -> Hit.Key(layer.id, key)
            !deskLayout && gripped && at.x in left - GripZone.px..left -> Hit.Grip(layer.id, start = true)
            !deskLayout && gripped && at.x in right..right + GripZone.px -> Hit.Grip(layer.id, start = false)
            !deskLayout && !gripped && at.x >= size.width - HandleZone.px -> Hit.Handle(layer.id)
            at.x in left..right -> Hit.Bar(layer.id)
            else -> Hit.Row(layer.id)
        }.let { if (layer.locked && state.sourcePick == null && (it is Hit.Header || it is Hit.Bar || it is Hit.Key || it is Hit.Grip || it is Hit.Handle)) Hit.Locked(layer.id) else it }
    }

    fun openLockMenu(id: Long) {
        lockMenu = id to Offset(EyeZone.px, rowTop(rowOf(id) ?: return) + rowH)
    }

    private fun showLockHint() {
        lockHint?.let { lockHint = null; state.hint(it) }
    }

    private fun edgeZone(left: Float, right: Float) = min(6.dp.px, (right - left) / 3f)

    fun tap(hit: Hit, at: Offset = Offset.Zero) {
        hoverSelectedId = null
        if (state.lookOnly) return
        when (hit) {
            is Hit.Eye -> if (MultiSelect.active) select(hit.id) else state.toggleHidden(hit.id)
            is Hit.Lock -> state.toggleLock(hit.id)
            is Hit.Locked -> state.hint(R.string.layer_locked_hint)
            is Hit.Header -> { closeTouchToolbar(); select(hit.id, toggle = true) }
            is Hit.Bar -> {
                // The first tap only selects; tapping the selected clip again brings the finger tools.
                if (!deskLayout && state.selectedId == hit.id && !MultiSelect.active) {
                    if (touchToolbarLayerId == hit.id) closeTouchToolbar() else showTouchToolbar(hit.id, at)
                } else {
                    closeTouchToolbar()
                    select(hit.id, toggle = true)
                }
            }
            is Hit.Key -> { closeTouchToolbar(); select(hit.id) }
            Hit.Readout -> state.toggleBookmark()
            Hit.Empty, Hit.Ruler, is Hit.Row -> { closeTouchToolbar(); state.clearSelection() }
            is Hit.Grip -> if (!deskLayout) state.scene.layer(hit.id)?.let { state.jumpAlong(it, later = !hit.start) }
            Hit.Corner, is Hit.Handle -> Unit
        }
    }

    fun showTouchToolbar(id: Long, at: Offset) {
        if (deskLayout || state.lookOnly || MultiSelect.active || state.scene.layer(id)?.locked == true) return
        if (touchToolbarLayerId != id) touchTool = TouchClipTool.Move
        touchToolbarLayerId = id
        touchToolbarAt = at
    }

    fun closeTouchToolbar() {
        touchToolbarLayerId = null
    }

    fun chooseTouchTool(id: Long, tool: TouchClipTool) {
        if (touchToolbarLayerId == id && state.selectedId == id) touchTool = tool
    }

    fun touchHit(hit: Hit): Hit {
        if (deskLayout || state.lookOnly || MultiSelect.active) return hit
        val id = touchToolbarLayerId ?: return hit
        if (state.selectedId != id || state.scene.layer(id)?.locked == true) return hit
        val matches = when (hit) {
            is Hit.Bar -> hit.id == id
            is Hit.Grip -> hit.id == id
            else -> false
        }
        if (!matches) return hit
        return when (touchTool) {
            TouchClipTool.TrimStart -> Hit.Grip(id, start = true)
            TouchClipTool.Move -> Hit.Bar(id)
            TouchClipTool.TrimEnd -> Hit.Grip(id, start = false)
        }
    }

    fun followTouchToolbar(at: Offset) {
        val id = touchToolbarLayerId ?: return
        if (state.selectedId == id && !MultiSelect.active && !deskLayout) touchToolbarAt = at
    }

    private fun touchToolbarSize(): Pair<Float, Float> = 252f * scale to 58f * scale

    fun touchToolbarPosition(): IntOffset {
        val (width, height) = touchToolbarSize()
        return TouchEditToolbarMath.position(
            touchToolbarAt, size, minOf(width, (size.width - 12f * scale).coerceAtLeast(0f)), height,
            rulerH + 8f * scale, 6f * scale,
        )
    }

    private fun overTouchToolbar(at: Offset): Boolean {
        if (deskLayout || touchToolbarLayerId != state.selectedId || state.selectedId == null) return false
        val (rawWidth, height) = touchToolbarSize()
        val width = minOf(rawWidth, (size.width - 12f * scale).coerceAtLeast(0f))
        if (width < 176f * scale) return false
        val topLeft = touchToolbarPosition()
        return at.x in topLeft.x.toFloat()..(topLeft.x + width) &&
            at.y in topLeft.y.toFloat()..(topLeft.y + height)
    }

    private fun select(id: Long, toggle: Boolean = false) {
        if (state.scene.layer(id)?.locked == true) return state.hint(R.string.layer_locked_hint)
        if (MultiSelect.active) MultiSelect.toggle(id) else if (toggle && state.selectedId == id) state.clearSelection() else {
            state.switchLayer(id)
        }
    }

    fun followClipAtPlayhead(frame: Int) {
        if (!state.settings.autoSelectClipAtPlayhead || MultiSelect.active || state.gestureOpen) return
        // With nothing selected the main toolbar must stay, so only an existing selection moves.
        val chosen = state.selectedId?.let(state.scene::layer) ?: return
        // Text, audio and overlays stay selected: only a clip of the main sequence hands over.
        if (chosen.mediaFill == null || chosen.kind == "audio" || state.scene.hasMainTrack && chosen.node["mainTrack"] != "true") return
        if (state.scene.frameTime(frame) in chosen.startTime..chosen.endTime) return
        TimelineMath.clipUnderPlayhead(state.scene, frame)?.let { state.selectedId = it }
    }

    private fun keyNear(layer: Layer, x: Float, time: TimeScale): Int? {
        val scene = state.scene
        fun distance(frame: Int) = abs(time.x(scene.frameStart(frame).toFloat()) - x)
        return keyFrames(layer).minByOrNull(::distance)?.takeIf { distance(it) <= KeyGrab.px }
    }

    fun grabKey(hit: Hit.Key, scope: KeyScope = dragScope(hit.id)) {
        state.playing = false
        keyLayer = state.scene.layer(hit.id)
        keyScope = scope
        keyFrom = hit.frame
        keyFrame = hit.frame
        keyMs = TimelineMath.frameTimeMs(hit.frame, fps)
        keyId = hit.id
        snapTargets = TimelineMath.snapTargets(state.scene, hit.id, state.playheadFrame) + keyLayer?.let(::otherKeyFrames).orEmpty()
    }

    private fun snapNear(ms: Float): Int? =
        if (!state.settings.timelineSnap || (deskLayout && snapDisabled)) null
        else TimelineMath.snapFrame(ms, snapTargets, fps, SnapZone.px / timeScale().pxPerMs)

    private fun showSnap(snap: Int?, landed: Int) {
        val shown = snap?.takeIf { it == landed }
        if (shown != null && shown != snapAt) onTick()
        snapAt = shown
    }

    private fun keyBy(dx: Float) {
        val original = keyLayer ?: return
        val scene = state.scene
        keyMs += dx / timeScale().pxPerMs
        val snap = snapNear(keyMs)
        val frame = (snap ?: TimelineMath.nearestFrame(keyMs, fps)).coerceIn(scene.frameAt(original.startTime), scene.frameAt(original.endTime))
        showSnap(snap, frame)
        if (frame == keyFrame) return
        keyFrame = frame
        state.edit(KEY_MOVE) { s -> s.update(original.id) { original.withKeyframesMoved(keyFrom, frame, s, keyScope) } }
    }

    private fun dropTrim(key: String) {
        val base = trimBase ?: return
        if ((listOf(base) + trimGroup).all { state.scene.layer(it.id)?.node == it.node }) state.cancelGesture(key)
    }

    private fun dropKey(commit: Boolean) {
        val original = keyLayer
        if (!commit || original == null || state.scene.layer(original.id)?.node == original.node) state.cancelGesture(KEY_MOVE)
        keyLayer = null
        keyId = null
    }

    fun longPress(hit: Hit, y: Float, slop: Float): Boolean {
        if (hit is Hit.Lock) openLockMenu(hit.id)
        val id = when (hit) { is Hit.Eye -> hit.id; is Hit.Header -> hit.id; else -> return false }
        if (state.scene.layer(id)?.locked == true) { state.hint(R.string.layer_locked_hint); return false }
        state.deselectLayer()
        if (MultiSelect.active) MultiSelect.toggle(id) else {
            MultiSelect.ids = setOf(id)
            MultiSelect.active = true
        }
        selectAnchor = id
        selectBase = MultiSelect.ids
        selectAdd = id in selectBase
        selectStart = y
        selectFinger = y
        selectSlop = slop
        selectPush = true
        selectArmed = false
        selectRows = 1
        liftJob?.cancel()
        liftJob = scope.launch { liftLoop() }
        return true
    }

    fun selectDrag(y: Float, pushing: Boolean) {
        selectFinger = y
        selectPush = pushing
        if (abs(y - selectStart) > selectSlop) selectArmed = true
        selectUpdate()
    }

    fun endSelect() {
        selectAnchor = null
        liftJob?.cancel()
    }

    private fun selectUpdate() {
        val anchor = rowOf(selectAnchor ?: return) ?: return
        val finger = if (selectArmed) RowDrag.fingerRow(selectFinger, rowH, rulerH, rowsBottom, scroll, rows.size) else anchor
        val count = abs(finger - anchor) + 1
        if (count > selectRows) onTick()
        selectRows = count
        val picked = if (!rows.merged) RowDrag.slideSelection(selectBase, layers.asReversed().map { it.id }, anchor, finger, selectAdd) else {
            val swept = (min(anchor, finger)..max(anchor, finger)).flatMap { row -> rows.clips(row).map { it.id } }.toSet()
            if (selectAdd) selectBase + swept else selectBase - swept
        }
        MultiSelect.ids = picked - layers.filter { it.locked }.map { it.id }.toSet()
    }

    fun beginDrag(hit: Hit, moved: Offset, from: Offset = Offset.Zero, touchSlop: Float = 0f): Drag {
        dragFrom = from
        if (!deskLayout && hit is Hit.Bar && touchToolbarLayerId == hit.id &&
            state.selectedId == hit.id && touchTool == TouchClipTool.Move) {
            return if (lift(hit.id, from, touchSlop, moves = true)) Drag.Lift else Drag.Spent
        }
        return when {
            hit is Hit.Grip && !state.lookOnly -> {
                state.playing = false
                val layer = layers.firstOrNull { it.id == hit.id }
                dragId = hit.id
                trimBase = layer
                trimScene = state.scene
                trimGroup = if (MultiSelect.active && hit.id in MultiSelect.ids) layers.filter { it.id in MultiSelect.ids && it.id != hit.id } else emptyList()
                if ((listOfNotNull(layer) + trimGroup).any { it.timingLocked }) {
                    lockHint = R.string.layer_timing_locked_hint
                    return Drag.Spent
                }
                edgeMs = layer?.let { TimelineMath.edgeMs(it, hit.start).toFloat() } ?: 0f
                timingBase = layer
                timingId = layer?.id
                slipEdge0 = edgeMs
                snapTargets = TimelineMath.snapTargets(state.scene, trimGroup.map { it.id }.toSet() + hit.id, state.playheadFrame) +
                    if (state.settings.beatSnap) TimelineMath.beatFrames(state.scene) else emptySet()
                if (hit.start) Drag.TrimStart else Drag.TrimEnd
            }
            hit is Hit.Handle && !state.lookOnly -> {
                dragId = hit.id
                Drag.Reorder
            }
            abs(moved.x) > abs(moved.y) -> {
                state.playing = false
                scrubRawMs = null
                snapTargets = TimelineMath.scrubSnapTargets(state.scene, deskLayout, state.settings.scrubSnap)
                Drag.Scrub
            }
            else -> Drag.Scroll
        }
    }

    fun dragBy(drag: Drag, delta: Offset, at: Offset) {
        if (drag == Drag.Spent) showLockHint()
        if (drag == Drag.TrimStart || drag == Drag.TrimEnd) followTouchToolbar(at)
        when (drag) {
            Drag.Scrub -> { state.transitionButtonDismissed = false; scrubBy(delta.x) }
            Drag.Scroll -> scrollBy(delta.y)
            Drag.TrimStart, Drag.TrimEnd -> {
                trimBy(delta.x, start = drag == Drag.TrimStart)
                autoEdge(at, drag)
            }
            Drag.Reorder -> {
                reorderTo(at.y)
                autoEdge(at, drag)
            }
            Drag.Key -> keyBy(delta.x)
            Drag.Pinch, Drag.Spent, Drag.Lift, Drag.Select -> Unit
        }
    }

    fun endDrag(drag: Drag?, velocity: Velocity, lifted: Boolean = true) {
        val snappedScrub = drag == Drag.Scrub && snapAt != null
        timingId = null
        lockHint = null
        autoStop()
        limits = emptyMap()
        snapAt = null
        scrubRawMs = null
        if (drag == Drag.Lift) drop()
        if (drag == Drag.Lift) dropMove(lifted)
        if (drag == Drag.Select) endSelect()
        if (drag == Drag.Key) dropKey(lifted)
        if (drag == Drag.TrimStart || drag == Drag.TrimEnd) {
            val key = if (drag == Drag.TrimStart) "trim-start" else "trim-end"
            if (deskLayout && !lifted) state.cancelGesture(key) else dropTrim(key)
        }
        if (drag?.edit == true) state.endGesture()
        motion = scope.launch {
            if (drag == Drag.Scroll) launch { fling(velocity.y, ::scrollBy) }
            if (drag == Drag.Scrub && !(snappedScrub && abs(velocity.x) < ScrubSnapEscape.px)) {
                fling(velocity.x) { state.frame == scrubFrame && scrubBy(it, snap = false) }
            }
            settle()
        }
    }

    fun stopMotion() {
        motion?.cancel()
    }

    fun followPlayback() {
        stopMotion()
        scrubMs = null
        scrubRawMs = null
    }

    private var autoScrollJob: Job? = null

    /** Vertical follow used by the Auto Scroll extension. It only changes the
     *  timeline scroll, never the scene, playhead or playback clock. */
    fun followLayer(row: Int, config: app.absentmotion.extensions.AutoScrollConfig) {
        if (!state.playing || row !in 0 until rows.size) return
        val top = rowTop(row)
        val bottom = top + rowH
        val bandTop = rulerH + (rowsBottom - rulerH) * 0.24f
        val bandBottom = rulerH + (rowsBottom - rulerH) * 0.76f
        val wanted = when {
            config.snap -> TimelineMath.centredScroll(row, rowH, rulerH, rowsBottom)
            top < bandTop -> scroll - (bandTop - top)
            bottom > bandBottom -> scroll + (bottom - bandBottom)
            else -> scroll
        }.coerceIn(0f, TimelineMath.maxScroll(rows.size, rowH, rulerH, rowsBottom))
        if (kotlin.math.abs(wanted - scroll) < 0.5f) return
        val duration = (config.smoothness / config.speed.coerceIn(0.1f, 4f)).roundToInt().coerceIn(60, 4000)
        autoScrollJob?.cancel()
        autoScrollJob = scope.launch {
            animate(scroll, wanted, animationSpec = tween(duration)) { value, _ -> scrollPx = value }
        }
    }

    fun zoomBy(factor: Float, anchor: Float = timeScale().originX) {
        if (deskLayout) {
            val at = anchor.coerceIn(headerWidth, max(size.width.toFloat(), headerWidth))
            val before = timeScale().time(at)
            val far = if (dpPerSecond >= fitZoom) 1f else (ln(dpPerSecond / minZoom) / ln(fitZoom / minZoom)).coerceIn(0f, 1f)
            state.timelineZoom = (dpPerSecond * factor.pow(0.3f + 0.7f * far)).coerceIn(minZoom, maxZoom)
            followFit = abs(state.timelineZoom - fitZoom) <= fitZoom * 0.001f
            setViewStart(before - (at - headerWidth) / timeScale().pxPerMs)
        } else state.timelineZoom = (dpPerSecond * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    private fun scrubBy(dx: Float, snap: Boolean = !deskLayout): Boolean {
        val time = timeScale()
        val maxMs = TimelineMath.frameTimeMs(TimelineMath.exclusiveFrameLimit(state.scene.lastFrame), fps)
        val wanted = (if (snap) scrubRawMs ?: time.nowMs else time.nowMs) - dx / time.pxPerMs
        val to = wanted.coerceIn(0f, maxMs)
        if (snap) {
            scrubRawMs = to
            val target = TimelineMath.scrubTarget(to, snapTargets, fps, SnapZone.px / time.pxPerMs, state.scene.lastFrame)
            scrubFrame = target.frame
            scrubMs = target.snap?.let { TimelineMath.frameTimeMs(it, fps) } ?: to
            showSnap(target.snap, scrubFrame)
        } else {
            scrubFrame = TimelineMath.nearestFrame(to, fps)
            scrubMs = to
        }
        state.stepTo(scrubFrame)
        return to == wanted
    }

    private fun scrollBy(dy: Float): Boolean {
        autoScrollJob?.cancel()
        val wanted = scroll - dy
        scrollPx = wanted
        return scroll == wanted
    }

    fun finishWheelScrub() { motion = scope.launch { kotlinx.coroutines.delay(120); settle() } }

    private suspend fun settle() {
        val from = scrubMs ?: return
        if (state.playheadFrame == scrubFrame) {
            animate(from, TimelineMath.frameTimeMs(scrubFrame, fps), animationSpec = tween(120)) { value, _ -> scrubMs = value }
        }
        scrubMs = null
    }

    private suspend fun fling(velocity: Float, move: (Float) -> Boolean) {
        var last = 0f
        AnimationState(0f, velocity).animateDecay(decay) {
            if (!move(value - last)) cancelAnimation()
            last = value
        }
    }

    private fun trimBy(dx: Float, start: Boolean) {
        edgeMs += dx / timeScale().pxPerMs
        val shown = state.scene
        if (shown.layer(dragId) == null) return
        val base = trimBase ?: return
        val from = trimScene ?: return
        val mode = state.settings.trimMode
        if (mode == 3) {
            // Slip: slide the source window inside fixed timeline edges.
            val delta = (edgeMs - slipEdge0).roundToInt()
            if (delta != 0) {
                val bases = listOf(base) + trimGroup
                val slipped = bases.map { layer ->
                    val mediaMs = from.mediaLengthMs(layer)
                    val inT = layer.node["inTime"]?.toIntOrNull() ?: 0
                    val outT = layer.node["outTime"]?.toIntOrNull() ?: mediaMs
                    val window = TimelineMath.slipWindow(inT, outT, mediaMs.toLong(), delta)
                    layer.copy(node = layer.node.with("inTime", window.inTime.toString()).with("outTime", window.outTime.toString()))
                }
                val changedIdx = bases.indices.filter { i -> shown.layer(bases[i].id)?.node != slipped[i].node }
                if (changedIdx.isNotEmpty()) state.edit("slip") { s -> changedIdx.fold(s) { acc, i -> acc.withClip(bases[i].id, slipped[i], from) } }
            }
            return
        }
        val snap = snapNear(edgeMs)
        val bases = listOf(base) + trimGroup
        val trims = TimelineMath.trimmedEdges(from, base, trimGroup, start, snap?.let { TimelineMath.frameTimeMs(it, fps) } ?: edgeMs)
        // Rolling: the grabbed edge is a shared cut — move the neighbour's
        // touching edge by the same amount so total duration is preserved.
        var rollingTrim: EdgeTrim? = null
        if (mode == 2) {
            val tolerance = (1000f / fps).roundToInt().coerceAtLeast(1)
            val neighbour = TimelineMath.rollingNeighbour(from, base, start, tolerance)
            if (neighbour != null) rollingTrim = TimelineMath.trimmedEdge(from, neighbour, !start, trims[0].time.toFloat())
        }
        val changed = bases.indices.filter { i -> shown.layer(bases[i].id)?.let { trims[i].time != if (start) it.startTime else it.endTime } == true }
        val rollChanged = rollingTrim != null &&
            shown.layer(rollingTrim.layer.id)?.let { rollingTrim.time != if (!start) it.startTime else it.endTime } == true
        if (changed.isNotEmpty() || rollChanged) {
            state.edit(if (start) "trim-start" else "trim-end") { s ->
                var acc = changed.fold(s) { a, i -> a.withClip(bases[i].id, trims[i].layer, from) }
                if (rollChanged) {
                    val rt = checkNotNull(rollingTrim)
                    acc = acc.withClip(rt.layer.id, rt.layer, from)
                }
                if (mode == 1 && changed.isNotEmpty()) {
                    // Ripple: everything after the trimmed edge follows by
                    // the same delta so no gap/overlap opens up.
                    val delta = trims[0].time - (if (start) base.startTime else base.endTime)
                    if (delta != 0) {
                        val baseIds = bases.map { it.id }.toSet()
                        for (layer in from.layers) {
                            if (layer.id in baseIds) continue
                            val after = if (start) layer.startTime >= base.startTime else layer.startTime >= base.endTime
                            if (after) acc = acc.withClip(layer.id, layer.withTimes(layer.startTime + delta, layer.endTime + delta), from)
                        }
                    }
                }
                acc
            }
        }
        val hits = bases.indices.filter { trims[it].limited }.associate { bases[it].id to start }
        if (hits.isNotEmpty() && limits.isEmpty()) onTick()
        limits = hits
        showSnap(snap.takeUnless { trims[0].limited }, trims[0].edge)
    }

    private var dragFrom = Offset.Zero
    private var autoAt: Offset? = null
    private var autoFrom = Offset.Zero
    private var autoDrag = Drag.Lift
    private var autoJob: Job? = null
    private var panBias = 0f

    private fun autoEdge(at: Offset, drag: Drag, from: Offset = dragFrom) {
        autoAt = at
        autoFrom = from
        autoDrag = drag
        if (autoJob?.isActive != true) autoJob = scope.launch { autoLoop() }
    }

    private var edgeHeld = 0f

    private fun autoStop() {
        edgeHeld = 0f
        autoAt = null
        panBias = 0f
    }

    private fun push(at: Float, from: Float, low: Float, high: Float) = RowDrag.push(at, from, low, high, PushZone.px, PUSH_SLOWEST_ROWS * rowH, PUSH_FASTEST_ROWS * rowH)

    private suspend fun autoLoop() {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val step = min((now - last) / 1e9f, 0.05f)
            last = now
            val at = autoAt ?: break
            if (autoDrag == Drag.Reorder) {
                val speed = push(at.y, autoFrom.y, rulerH, rowsBottom)
                if (speed != 0f) {
                    scrollBy(-speed * step)
                    reorderTo(at.y)
                }
                continue
            }
            val moved = if (deskLayout) {
                val x = at.x
                val zone = 48.dp.px
                val over = when {
                    x > size.width - zone -> (x - (size.width - zone)) / zone
                    x < headerWidth + zone -> -(headerWidth + zone - x) / zone
                    else -> 0f
                }.coerceIn(-1.5f, 1.5f)
                edgeHeld = if (over == 0f || autoDrag != Drag.Scrub) 0f else edgeHeld + step
                val before = viewStartMs
                if (over != 0f) pan(over * 700.dp.px * step * 2f.pow(min(edgeHeld / 0.75f, 5f)))
                viewStartMs - before
            } else {
                val speed = push(at.x, autoFrom.x, headerWidth, size.width.toFloat())
                val before = nowMs
                if (speed != 0f) scrubBy(-speed * step, snap = false)
                nowMs - before
            }
            if (autoDrag == Drag.Scrub) {
                if (moved != 0f) seek(at.x)
                continue
            }
            if (moved == 0f) continue
            if (autoDrag == Drag.Lift) {
                panBias += moved
                moveApply()
            } else {
                edgeMs += moved
                trimBy(0f, autoDrag == Drag.TrimStart)
            }
        }
    }

    private fun moveBegin(id: Long): Boolean {
        panBias = 0f
        val layer = state.scene.layer(id) ?: return false
        moveLayer = layer
        moveGroup = if (MultiSelect.active && id in MultiSelect.ids) state.scene.layers.filter { it.id in MultiSelect.ids && it.id != id } else emptyList()
        moveGroupIds = moveGroup.map { it.id }.toSet()
        moveBase = state.scene
        moveId = id
        moveDx = 0f
        moveSlide = 0f
        moveArmed = false
        snapTargets = TimelineMath.snapTargets(state.scene, moveGroupIds + id, state.playheadFrame)
        moveSnapTargetsSorted = snapTargets.toIntArray().sortedArray()
        return true
    }

    private fun moveApply() {
        val original = moveLayer ?: return
        state.playing = false
        val scene = state.scene
        val pxPerMs = timeScale().pxPerMs
        val wanted = original.startTime + moveDx / pxPerMs + panBias
        val spanFrames = scene.lastShownFrame(original.endTime) + 1 - scene.firstShownFrame(original.startTime)
        val spanMs = TimelineMath.layerSpanMs(original).toFloat()
        val targets = if (deskLayout && snapDisabled) IntArray(0) else moveSnapTargetsSorted
        val found = TimelineMath.moveTarget(wanted, spanMs, spanFrames, targets, fps, SnapZone.px / pxPerMs)
        val target = TimelineMath.groupTarget(scene, original, moveGroup, found)
        val start = TimelineMath.movedStart(scene, original, target.frame)
        showSnap(target.snap, target.snap ?: target.frame)
        moveSlide = if (target.snap != null || target != found || wanted <= 0f) 0f else (wanted - start) * pxPerMs
        val group = moveGroup
        if (scene.layer(original.id)?.startTime != start) state.edit(MOVE_EDIT) { TimelineMath.movedClips(it, original, group, target.frame) }
    }

    private fun dropMove(commit: Boolean) {
        if (!commit || state.scene == moveBase) state.cancelGesture(MOVE_EDIT)
        moveId = null
        moveLayer = null
        moveGroup = emptyList()
        moveGroupIds = emptySet()
        moveBase = null
        moveSnapTargetsSorted = IntArray(0)
        moveSlide = 0f
    }

    fun timeFor(id: Long, time: TimeScale) = if (id == moveId || id in moveGroupIds) time.slid(moveSlide) else time

    private fun reorderTo(y: Float) {
        val layers = layers
        if (layers.isEmpty()) return
        val id = dragId
        if (rows.sharesRow(id)) return
        val index = rows.layerIndex(rows.dragTarget(id, rowAt(y).coerceIn(0, maxOf(rows.size - 1, 0))))
        val group = if (MultiSelect.active && id in MultiSelect.ids) MultiSelect.ids.toSet() else emptySet()
        if (group.size > 1) { if (state.scene.reorderBlock(group, id, index).layers.map { it.id } != layers.map { it.id }) state.edit("reorder") { it.reorderBlock(group, id, index) } }
        else if (layers[index].id != id) state.edit("reorder") { it.reorder(id, index) }
    }

    fun rowOf(id: Long): Int? = rows.rowOf(id)

    private fun progress(ms: Long, total: Int) = Motion.EaseOut.transform((ms / total.toFloat()).coerceIn(0f, 1f))

    val liftAmount: Float
        get() {
            val now = frameMs
            return if (dropping) dropFrom * (1 - progress(now - dropAt, DROP_MS)) else progress(now - liftAt, LIFT_MS)
        }

    fun shownTop(row: Int, id: Long): Float {
        val now = frameMs
        val top = rowTop(row)
        if (id == liftId) return if (dropping) liftTop + (top - liftTop) * progress(now - dropAt, DROP_MS) else liftTop
        val slide = slides[id] ?: return top
        return top + slide.from * (1 - progress(now - slide.at, SLIDE_MS)) * rowH
    }

    fun lift(id: Long, at: Offset, slop: Float, moves: Boolean): Boolean {
        val row = rowOf(id) ?: return false
        if (state.scene.layer(id)?.locked == true) { state.hint(R.string.layer_locked_hint); return false }
        if (!moveBegin(id)) return false
        liftMoves = moves && (listOfNotNull(moveLayer) + moveGroup).none { it.timingLocked }
        if (moves && !liftMoves) lockHint = R.string.layer_timing_locked_hint
        if (liftMoves) {
            timingBase = moveLayer
            timingId = id
        }
        liftStartX = at.x
        liftJob?.cancel()
        liftAt = SystemClock.uptimeMillis()
        liftGrab = at.y - rowTop(row)
        liftFinger = at.y
        liftStart = at.y
        liftSlop = slop
        liftArmed = false
        liftPush = true
        dropping = false
        liftTop = rowTop(row)
        liftId = id
        liftJob = scope.launch { liftLoop() }
        liftUpdate()
        return true
    }

    fun liftDrag(at: Offset, pushing: Boolean) {
        followTouchToolbar(at)
        liftFinger = at.y
        liftPush = pushing
        if (abs(at.y - liftStart) > liftSlop) liftArmed = true
        if (deskLayout && !liftArmed) liftFinger = liftStart
        if (!liftMoves && abs(at.x - liftStartX) > liftSlop) showLockHint()
        if (liftMoves) {
            if (abs(at.x - liftStartX) > liftSlop) moveArmed = true
            if (moveArmed) {
                moveDx = at.x - liftStartX
                moveApply()
                autoEdge(at, Drag.Lift, Offset(liftStartX, liftStart))
            }
        }
        liftUpdate()
    }

    fun grabScroll(dy: Float) {
        scrollBy(dy)
    }

    fun liftScroll(dy: Float) {
        scrollBy(dy)
        liftUpdate()
        selectUpdate()
    }

    private fun drop() {
        if (liftId == null || dropping) return
        dropFrom = liftAmount
        dropAt = SystemClock.uptimeMillis()
        dropping = true
    }

    private fun liftUpdate() {
        val id = liftId ?: return
        if (dropping) return
        val layers = layers
        val from = rowOf(id) ?: return
        // A clip of the shared main row only moves along it: the magnet reorders it by time.
        if (rows.sharesRow(id)) {
            liftTop = rowTop(from)
            return
        }
        liftTop = RowDrag.clampTop(liftFinger - liftGrab, rowH, rulerH, rowsBottom, scroll, rows.size)
        val to = rows.dragTarget(id, RowDrag.slot(liftTop, rowH, rulerH, scroll, rows.size))
        if (to == from) return
        val target = rows.layerIndex(to)
        val now = SystemClock.uptimeMillis()
        val before = layers.associate { it.id to rows.rowOf(it.id) }
        val group = moveGroupIds
        state.edit(MOVE_EDIT) { if (group.isEmpty()) it.reorder(id, target) else it.reorderBlock(group + id, id, target) }
        for (layer in state.scene.layers) {
            val shift = (rows.rowOf(layer.id) ?: continue) - (before[layer.id] ?: continue)
            if (shift == 0) continue
            val left = slides[layer.id]?.let { it.from * (1 - progress(now - it.at, SLIDE_MS)) } ?: 0f
            slides[layer.id] = Slide(left - shift, now)
        }
        onTick()
    }

    private fun edgeSpeed(y: Float) = RowDrag.edgeSpeed(y, rulerH, rowsBottom, PushZone.px, PUSH_SLOWEST_ROWS * rowH, PUSH_FASTEST_ROWS * rowH)

    private suspend fun liftLoop() {
        val me = coroutineContext.job
        var last = SystemClock.uptimeMillis()
        try {
            while (true) {
                val now = withFrameNanos { SystemClock.uptimeMillis() }
                val step = min((now - last) / 1000f, PUSH_MAX_STEP_S)
                last = now
                frameMs = now
                slides.values.removeAll { now - it.at >= SLIDE_MS }
                if (dropping) {
                    if (now - dropAt >= DROP_MS && slides.isEmpty()) break
                } else if (selectAnchor != null) {
                    val speed = RowDrag.toward(edgeSpeed(selectFinger), selectFinger, selectStart, selectSlop)
                    if (selectPush && speed != 0f) {
                        scrollBy(-speed * step)
                        selectUpdate()
                    }
                } else if (liftArmed && liftPush) {
                    val speed = edgeSpeed(liftFinger)
                    if (speed != 0f) {
                        scrollBy(-speed * step)
                        liftUpdate()
                    }
                }
            }
        } finally {
            if (liftJob === me) {
                liftId = null
                timingId = null
                dropping = false
                slides.clear()
            }
        }
    }
}

private val KeyFaint = DpSize(6.4.dp, 9.6.dp)
private val KeyOther = DpSize(9.25.dp, 14.6.dp)
private val KeyHere = DpSize(12.1.dp, 18.5.dp)
private val KeyGrab = 14.dp
private val GripStub = 2.5.dp

private val MacOs = System.getProperty("os.name").orEmpty().lowercase().contains("mac")

private suspend fun PointerInputScope.desktopTimelineGestures(view: TimelineView, focus: androidx.compose.ui.focus.FocusManager) {
    awaitPointerEventScope {
        var down: Offset? = null
        var hit: Hit? = null
        var drag: Drag? = null
        var resizing = false
        var rubbering = false
        var boxing = false
        var moved = false
        var previous = Offset.Zero
        var lastClickId: Long? = null
        var wasSelected = false
        var lastHeaderId: Long? = null
        var lastClickTime = 0L
        var grab: Offset? = null
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull() ?: continue
            val at = change.position
            val modifiers = event.keyboardModifiers
            val command = if (MacOs) modifiers.isMetaPressed else modifiers.isCtrlPressed
            val plain = !command && !modifiers.isShiftPressed
            when (event.type) {
                PointerEventType.Scroll -> {
                    if (drag == null) view.wheel(change.scrollDelta, at, modifiers.isCtrlPressed || modifiers.isMetaPressed, modifiers.isShiftPressed)
                    if (rubbering) view.rubberRefresh()
                    if (down == null) view.hover(at)
                    change.consume()
                    continue
                }
                PointerEventType.Exit -> if (down == null) view.hover(null)
                PointerEventType.Enter, PointerEventType.Move -> if (down == null) view.hover(at)
                else -> Unit
            }
            if (grab != null) {
                if (event.buttons.isTertiaryPressed) {
                    val last = grab
                    view.pan(last.x - at.x)
                    view.grabScroll(at.y - last.y)
                    grab = at
                } else grab = null
                change.consume()
                continue
            }
            if (event.type == PointerEventType.Press && event.buttons.isTertiaryPressed && down == null) {
                view.stopMotion()
                app.absentmotion.platform.dragPastEdgeNow()
                grab = at
                change.consume()
                continue
            }
            if (event.type == PointerEventType.Press && down == null && app.absentmotion.platform.textFieldFocused()) focus.clearFocus()
            if (event.type == PointerEventType.Press && (event.buttons.isSecondaryPressed || MacOs && modifiers.isCtrlPressed) && down == null && !view.state.lookOnly) {
                val pressed = view.hitAt(at)
                if (pressed is Hit.Lock) view.openLockMenu(pressed.id)
                else if (pressed is Hit.Locked) view.openLockMenu(pressed.id)
                else {
                    val id = view.clipId(pressed)
                    if (id != null) view.selectDesktop(id, false, false)
                    view.menuId = id
                    view.menuAt = at
                }
                change.consume()
                continue
            }
            val primary = event.buttons.isPrimaryPressed || change.type == PointerType.Touch || change.type == PointerType.Stylus
            val lock = if (event.type == PointerEventType.Press && primary && down == null && !view.state.lookOnly && !view.isCovered(at)) view.hitAt(at) as? Hit.Lock else null
            if (lock != null) {
                change.consume()
                val held = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { while (awaitPointerEvent().changes.onEach { it.consume() }.any { it.pressed }) {} } == null
                if (held) view.openLockMenu(lock.id) else view.state.toggleLock(lock.id)
                continue
            }
            if (event.type == PointerEventType.Press && primary && down == null && !view.isCovered(at)) {
                view.stopMotion()
                down = at
                previous = at
                hit = view.hitAt(at).takeIf { !view.state.lookOnly || it == Hit.Ruler }
                moved = false
                resizing = view.nearHeaderEdge(at.x)
                view.resizingHeader = resizing
                rubbering = false
                boxing = !plain && (hit is Hit.Bar || hit is Hit.Header)
                val keep = if (command) MultiSelect.ids + listOfNotNull(view.state.selectedId) else emptySet()
                view.desktopCancel = false
                view.desktopDragging = true
                val pressedId = (hit as? Hit.Bar)?.id ?: (hit as? Hit.Header)?.id
                val selectedByHover = view.consumeHoverSelection(pressedId)
                wasSelected = shouldClearDesktopSelectionOnRelease(
                    plain = plain,
                    multiSelectActive = MultiSelect.active,
                    pressedId = pressedId,
                    selectedId = view.state.selectedId,
                    selectedByHover = selectedByHover,
                )
                if (!resizing) when (val h = hit) {
                    is Hit.Eye -> view.state.toggleHidden(h.id)
                    is Hit.Locked -> view.state.hint(R.string.layer_locked_hint)
                    is Hit.Grip -> { view.selectDesktop(h.id, false, false); drag = view.beginDrag(h, Offset.Zero) }
                    is Hit.Key -> {
                        view.selectDesktop(h.id, false, false)
                        view.grabKey(h, view.dragScope(h.id))
                        drag = Drag.Key
                    }
                    is Hit.Bar -> {
                        if (plain) { view.selectDesktop(h.id, false, false); if (view.lift(h.id, at, 4.dp.toPx(), true)) drag = Drag.Lift }
                        else view.selectDesktop(h.id, command, modifiers.isShiftPressed)
                    }
                    is Hit.Header -> {
                        view.selectDesktop(h.id, command, modifiers.isShiftPressed)
                        if (plain && view.lift(h.id, at, 4.dp.toPx(), false)) drag = Drag.Lift
                    }
                    Hit.Ruler -> { view.state.transitionButtonDismissed = false; view.seek(at.x) }
                    Hit.Empty, is Hit.Row -> view.rubberStart(at, keep)
                    else -> Unit
                }
                if (boxing) view.rubberStart(at, keep)
                view.cancelAction = { view.endDrag(drag, Velocity.Zero, false); view.rubberEnd(); drag = null }
                change.consume()
                continue
            }
            val start = down ?: continue
            if (view.desktopCancel) {
                if (!change.pressed) { down = null; hit = null; view.desktopCancel = false; view.resizingHeader = false }
                change.consume()
                continue
            }
            if (change.pressed) {
                if ((at - start).getDistance() > 2f) moved = true
                view.snapDisabled = modifiers.isAltPressed
                when {
                    resizing -> view.resizeHeader(at.x)
                    drag == Drag.Lift -> view.liftDrag(at, true)
                    drag != null -> drag?.let { view.dragBy(it, at - previous, at) }
                    hit == Hit.Ruler || hit == Hit.Readout && moved -> view.seekDrag(at)
                    moved && (hit == Hit.Empty || hit is Hit.Row || boxing) -> {
                        rubbering = true
                        view.rubberTo(at)
                    }
                }
                previous = at
                change.consume()
            } else {
                if (!moved && !resizing && !rubbering) when (val h = hit) {
                    is Hit.Bar -> {
                        if (plain && MultiSelect.active) { MultiSelect.clear(); view.state.selectedId = h.id; view.state.panel = EditorPanel.Tools }
                        if (plain && lastClickId == h.id && change.uptimeMillis - lastClickTime <= viewConfiguration.doubleTapTimeoutMillis) {
                            val layer = view.state.scene.layer(h.id)
                            if (layer?.isPlainGroup == true) view.state.enterGroup(h.id)
                            else {
                                view.state.selectedId = h.id
                                MultiSelect.clear()
                                view.state.panel = if (layer?.kind == "text") EditorPanel.EditText else EditorPanel.Tools
                            }
                            lastClickId = null
                        } else {
                            if (wasSelected) view.state.clearSelection()
                            lastClickId = h.id; lastHeaderId = null; lastClickTime = change.uptimeMillis
                        }
                    }
                    is Hit.Header -> {
                        if (plain && MultiSelect.active) { MultiSelect.clear(); view.state.selectedId = h.id; view.state.panel = EditorPanel.Tools }
                        if (lastHeaderId == h.id && change.uptimeMillis - lastClickTime <= viewConfiguration.doubleTapTimeoutMillis) {
                            if (plain && view.state.scene.layer(h.id)?.isPlainGroup == true) view.state.enterGroup(h.id)
                            lastHeaderId = null
                        } else {
                            if (wasSelected) view.state.clearSelection()
                            lastHeaderId = h.id; lastClickId = null; lastClickTime = change.uptimeMillis
                        }
                    }
                    Hit.Readout -> view.tap(h)
                    Hit.Empty, is Hit.Row -> view.state.clearSelection()
                    else -> Unit
                }
                view.endDrag(drag, Velocity.Zero, true)
                view.rubberEnd()
                rubbering = false
                view.desktopDragging = false
                view.resizingHeader = false
                view.cancelAction = null
                view.snapDisabled = false
                down = null
                hit = null
                drag = null
                change.consume()
            }
        }
    }
}

private suspend fun PointerInputScope.timelineGestures(view: TimelineView, onLongPress: () -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    view.stopMotion()
    if (view.isCovered(down.position)) return@awaitEachGesture
    val hit = view.touchHit(view.hitAt(down.position))
    val tracker = VelocityTracker().apply { addPointerInputChange(down) }
    var drag: Drag? = null
    var lifted = false
    var held = false
    var last: PointerInputChange? = null
    var finger = down.position
    var second: PointerId? = null
    val dismissing = view.dismissZone(down.position)
    val holdable = !view.state.lookOnly && !dismissing &&
        (hit is Hit.Eye || hit is Hit.Lock || hit is Hit.Locked || hit is Hit.Header || hit is Hit.Row || hit is Hit.Key || hit is Hit.Bar)
    val deadline = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
    try {
        while (true) {
            val event = if (holdable && drag == null && !held) {
                withTimeoutOrNull((deadline - SystemClock.uptimeMillis()).coerceAtLeast(1)) { awaitPointerEvent() }
            } else awaitPointerEvent()
            if (event == null) {
                when {
                    hit is Hit.Key -> {
                        view.grabKey(hit)
                        drag = Drag.Key
                    }
                    hit is Hit.Locked -> {
                        view.openLockMenu(hit.id)
                        held = true
                    }
                    hit is Hit.Row && view.lift(hit.id, finger, viewConfiguration.touchSlop, moves = false) -> drag = Drag.Lift
                    hit is Hit.Bar && view.lift(hit.id, finger, viewConfiguration.touchSlop, moves = true) -> drag = Drag.Lift
                    view.longPress(hit, finger.y, viewConfiguration.touchSlop) -> drag = Drag.Select
                    else -> held = true
                }
                onLongPress()
                continue
            }
            val fingers = event.changes.count { it.pressed }
            val first = event.changes.firstOrNull { it.id == down.id }
            last = first
            if (first != null) {
                tracker.addPointerInputChange(first)
                finger = first.position
            }
            when {
                fingers == 0 -> break
                drag == Drag.Lift || drag == Drag.Select -> {
                    if (first == null || !first.pressed) break
                    for (change in event.changes) {
                        if (change.id == down.id) continue
                        if (second == null && change.changedToDown() && change.position.y >= view.rulerH) second = change.id
                        if (change.id != second) continue
                        if (change.pressed) view.liftScroll(change.position.y - change.previousPosition.y) else second = null
                    }
                    if (drag == Drag.Lift) view.liftDrag(first.position, pushing = second == null)
                    else view.selectDrag(first.position.y, pushing = second == null)
                    event.changes.forEach { it.consume() }
                }
                fingers > 1 && drag == Drag.Key -> {
                    view.endDrag(Drag.Key, Velocity.Zero, lifted = false)
                    drag = Drag.Spent
                }
                fingers > 1 && drag?.edit != true -> {
                    drag = Drag.Pinch
                    view.zoomBy(event.calculateZoom())
                    event.changes.forEach { it.consume() }
                }
                drag == Drag.Pinch || drag == Drag.Spent -> drag = Drag.Spent
                first == null || !first.pressed -> break
                drag == null -> {
                    val moved = first.position - down.position
                    if (moved.getDistance() > viewConfiguration.touchSlop) {
                        drag = view.beginDrag(hit, moved, down.position, viewConfiguration.touchSlop)
                        first.consume()
                    }
                }
                else -> {
                    view.dragBy(drag, first.position - first.previousPosition, first.position)
                    first.consume()
                }
            }
        }
        lifted = TimelineMath.released(last)
    } finally {
        if (lifted && (drag == null && !held || drag == Drag.Lift && hit is Hit.Bar && !view.liftMoved)) {
            if (dismissing) view.dismissAddMenu() else view.tap(hit, down.position)
        }
        view.endDrag(drag, if (lifted) tracker.calculateVelocity() else Velocity.Zero, lifted)
    }
}

@Composable
private fun BoxScope.TouchEditToolbar(view: TimelineView) {
    if (deskLayout || view.state.lookOnly) return
    val id = view.touchToolbarLayerId ?: return
    if (view.state.selectedId != id || MultiSelect.active || view.state.scene.layer(id)?.locked == true) return
    val density = LocalDensity.current
    val width = with(density) { minOf(252.dp, (view.size.width.toDp() - 12.dp).coerceAtLeast(0.dp)) }
    if (width < 176.dp) return
    val height = 58.dp
    val position = with(density) {
        TouchEditToolbarMath.position(
            view.touchToolbarAt, view.size, width.toPx(), height.toPx(),
            view.rulerH + 8.dp.toPx(), 6.dp.toPx(),
        )
    }
    Row(
        Modifier.offset { position }.width(width).height(height).zIndex(8f)
            .clip(RoundedCornerShape(18.dp)).background(Am.Panel.copy(alpha = 0.97f)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TouchToolButton(view, id, TouchClipTool.TrimStart, ChromeIcons.TrimStart, stringResource(R.string.timeline_touch_trim_start))
        TouchToolButton(view, id, TouchClipTool.Move, ChromeIcons.MoveClip, stringResource(R.string.timeline_touch_move))
        TouchToolButton(view, id, TouchClipTool.TrimEnd, ChromeIcons.TrimEnd, stringResource(R.string.timeline_touch_trim_end))
    }
}

@Composable
private fun RowScope.TouchToolButton(
    view: TimelineView,
    id: Long,
    tool: TouchClipTool,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
) {
    val active = view.touchTool == tool
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(13.dp))
            .background(if (active) Am.Accent else Am.Field)
            .clickable { view.chooseTouchTool(id, tool) }
            .padding(horizontal = 2.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = if (active) Am.OnAccent else Am.OnDark)
        Text(label, color = if (active) Am.OnAccent else Am.OnDark, fontSize = 10.sp, maxLines = 1)
    }
}

private fun DrawScope.drawTimeline(view: TimelineView, measurer: TextMeasurer, styles: TimelineStyles, eye: Painter, eyeOff: Painter, locks: List<Painter>, outline: Path, pictures: Map<Long, StripPicture>, proxies: Map<String, Float>, proxied: Set<String>, appear: Float = 1f, note: String? = null) {
    val state = view.state
    val fps = view.fps
    val time = view.timeScale()
    val step = TimelineMath.tickStep(fps, view.dpPerSecond)
    val desktop = deskLayout
    if (desktop) drawDeskRuler(view, time, measurer, styles)
    else {
        if (view.layers.isNotEmpty()) drawRuler(time, fps, state.scene.lastFrame, step, if (state.settings.beatSnap) TimelineMath.beatFrames(state.scene) else emptySet(), styles.accent)
        if (view.layers.isNotEmpty() && (state.scene.isElement || state.inGroup)) drawRetimeMarks(state.scene, time)
    }
    if (view.layers.isNotEmpty() && !state.inGroup) drawCacheBar(state, time, fps, if (desktop) view.headerWidth else 0f, view.rulerH)
    val settings = state.settings
    val stripe = TimelineMath.stripeSpan(settings.stripeMode, TimelineMath.frameTimeMs(2 * step, fps) * time.pxPerMs, settings.stripeWidthDp, settings.stripeGapDp, density)
    fun paint(row: Int, layer: Layer, chrome: Boolean = true) {
        val rowTime = view.timeFor(layer.id, time)
        drawRow(layer, layer.id == state.selectedId, view.shownTop(row, layer.id), rowTime, stripe[0], stripe[1], measurer, styles, if (layer.hidden) eyeOff else eye, locks.of(layer), outline, state.scene, state.frame, pictures[layer.id], view.keyFrames(layer), appear, view.keyFrame.takeIf { layer.id == view.keyId }, view.limits[layer.id], view.headerWidth, layer.id == view.hoveredId, view.hoveredKey?.takeIf { it.first == layer.id }?.second, view.otherKeyFrames(layer), state.sourcePick?.let { layer.id in it.usable }, layer.usesMissing(state.missingMedia), chrome)
        layer.mediaFill?.takeIf { it.video }?.uri?.let { uri ->
            val done = proxies[uri]
            if (done != null) drawProxyProgress(rowTime.x(layer.startTime.toFloat()), rowTime.x(layer.endTime + 1f), view.shownTop(row, layer.id), done, styles.accent)
            else if (uri in proxied) drawProxyBadge(rowTime.x(layer.startTime.toFloat()), rowTime.x(layer.endTime + 1f), view.shownTop(row, layer.id), styles.accent)
        }
    }
    clipRect(top = view.rulerH) {
        for (row in view.visibleRows()) {
            val head = view.layerAt(row) ?: continue
            val rowClips = view.rows.clips(row)
            // The other clips of a shared row go first, so the row's header stays on top of them.
            for (clip in rowClips) if (clip.id != head.id && clip.id != view.liftId) paint(row, clip, chrome = false)
            if (head.id != view.liftId) paint(row, head)
            // A magnetic join gets its own high-contrast seam. Hide it during movement so
            // the separator never lags behind a clip being dragged or lifted.
            if (rowClips.size > 1 && view.moveId == null && view.liftId == null) {
                drawMagneticSeams(view.rows.touchingBoundaries(row), time, view.rowTop(row))
            }
        }
        if (desktop) {
            view.liftId?.let { id -> view.rowOf(id)?.let { row -> view.layerAt(row)?.let { layer ->
                drawLiftShadow(view.shownTop(row, id), view.rowH)
                paint(row, layer)
            } } }
        }
    }
    if (desktop) drawDeskFrame(view, time, styles.accent)
    view.snapAt?.let { frame ->
        val half = SnapLine.toPx() / 2
        drawRect(styles.accent, Offset(time.x(state.scene.frameStart(frame).toFloat()) - half, view.rulerH), Size(2 * half, size.height - view.rulerH))
    }
    if (desktop) {
        view.rubber?.let { rect ->
            drawRect(styles.accent.copy(alpha = 0.14f), rect.topLeft, rect.size)
            drawRect(styles.accent, rect.topLeft, rect.size, style = Stroke(1.dp.toPx()))
        }
        if ((DeskDrop.item != null || DeskDrop.outside) && DeskDrop.at.isSpecified) view.frameAtWindow(DeskDrop.at)?.let { frame ->
            val x = time.x(state.scene.frameStart(frame).toFloat())
            drawLine(styles.accent, Offset(x, view.rulerH), Offset(x, size.height), 2.dp.toPx())
            view.dropLineAt(DeskDrop.at)?.let { y -> drawLine(styles.accent, Offset(0f, y), Offset(size.width, y), 2.dp.toPx()) }
        }
    }
    val marks = state.scene.bookmarks
    val onBookmark = marks.any { state.scene.frameAt(it) == state.frame }
    if (desktop) {
        clipRect(left = view.headerWidth) { for (ms in marks) drawBookmark(time.x(ms.toFloat()), outline) }
        if (time.originX in view.headerWidth..size.width) drawPlayhead(time.originX, TimelineMath.timecode(state.playheadFrame, fps), measurer, styles, outline, onBookmark, view.headerWidth + PillInset.toPx(), note)
    } else {
        for (ms in marks) drawBookmark(time.x(ms.toFloat()), outline)
        drawPlayhead(time.originX, TimelineMath.timecode(state.playheadFrame, fps), measurer, styles, outline, onBookmark, note = note)
    }
}

private fun DrawScope.drawMagneticSeams(boundaries: List<Int>, time: TimeScale, top: Float) {
    if (boundaries.isEmpty()) return
    val topY = top + BarInset.toPx()
    val bottomY = top + (RowHeight - BarInset).toPx()
    if (bottomY <= topY) return

    val seamWidth = 3.dp.toPx()
    val highlightWidth = 0.75.dp.toPx()
    val inset = 1.dp.toPx()
    // Boundaries are time-sorted, so binary-search the viewport instead of scanning
    // every clip on every frame of the timeline draw loop.
    val visible = TimelineMath.visibleFrames(
        boundaries,
        { time.x(it.toFloat()) },
        -seamWidth,
        size.width + seamWidth,
    )
    for (index in visible) {
        val x = time.x(boundaries[index].toFloat())
        // The background-coloured core separates touching fills; the fine edge keeps
        // the split legible over thumbnails and solid clips without introducing a gap.
        drawLine(Am.TimelineBg, Offset(x, topY), Offset(x, bottomY), seamWidth)
        drawLine(
            Am.OnDark.copy(alpha = 0.68f),
            Offset(x + seamWidth / 2f, topY + inset),
            Offset(x + seamWidth / 2f, bottomY - inset),
            highlightWidth,
        )
    }
}

private fun DrawScope.drawLiftShadow(top: Float, rowH: Float) {
    val step = LiftShadowStep.toPx()
    for (i in 1..4) {
        val alpha = LIFT_SHADOW_ALPHA * (5 - i)
        drawRect(Color.Black, Offset(0f, top - i * step), Size(size.width, step), alpha = alpha)
        drawRect(Color.Black, Offset(0f, top + rowH + (i - 1) * step), Size(size.width, step), alpha = alpha)
    }
}

private fun DrawScope.drawDeskFrame(view: TimelineView, time: TimeScale, accent: androidx.compose.ui.graphics.Color) {
    val headerWidth = view.headerWidth
    val end = max(time.x(view.state.scene.totalTime.toFloat()), headerWidth)
    if (end < size.width) drawRect(Am.PreviewBg.copy(alpha = 0.5f), Offset(end, view.rulerH), Size(size.width - end, size.height - view.rulerH))
    val line = 1.dp.toPx()
    drawRect(if (view.resizeHover || view.resizingHeader) accent else Am.Button, Offset(headerWidth - line, 0f), Size(line, size.height))
    val thick = 4.dp.toPx()
    val gap = 2.dp.toPx()
    val minThumb = 24.dp.toPx()
    val colour = Am.Inactive.copy(alpha = 0.7f)
    val viewH = view.rowsEnd - view.rulerH
    if (view.maxScroll > 0f) {
        val track = viewH - 2 * gap - thick
        val thumb = max(minThumb, track * viewH / (viewH + view.maxScroll))
        drawRoundRect(colour, Offset(size.width - thick - gap, view.rulerH + gap + (track - thumb) * view.scroll / view.maxScroll), Size(thick, thumb), CornerRadius(thick / 2))
    }
    if (view.panSpan < 0.995f) {
        val track = size.width - headerWidth - 2 * gap - thick
        val thumb = max(minThumb, track * view.panSpan)
        drawRoundRect(colour, Offset(headerWidth + gap + (track - thumb) * view.panFraction, size.height - thick - gap), Size(thumb, thick), CornerRadius(thick / 2))
    }
}

private fun DrawScope.drawDeskRuler(view: TimelineView, time: TimeScale, measurer: TextMeasurer, styles: TimelineStyles) {
    val headerWidth = view.headerWidth
    val rulerH = view.rulerH
    val fps = view.fps
    drawRect(Am.Panel, Offset.Zero, Size(headerWidth, size.height))
    drawRect(Am.Line, Offset(headerWidth, rulerH - 1.dp.toPx()), Size(size.width - headerWidth, 1.dp.toPx()))
    if (view.layers.isEmpty()) return
    val steps = view.rulerSteps()
    val first = floor(time.time(headerWidth) * fps / 1000f).toInt().coerceAtLeast(0) / steps.minor * steps.minor
    val last = ceil(time.time(size.width) * fps / 1000f).toInt()
    val width = TickWidth.toPx()
    clipRect(left = headerWidth) {
        var frame = first
        while (frame <= last) {
            val x = time.x(TimelineMath.frameTimeMs(frame, fps))
            if (frame % steps.major == 0) {
                drawRect(RulerMajor, Offset(x, 3.dp.toPx()), Size(width, rulerH - 4.dp.toPx()))
                val text = measurer.measure(view.rulerLabel(frame, steps.major), styles.ruler)
                drawText(text, topLeft = Offset(x + 4.dp.toPx(), 2.dp.toPx()))
            } else {
                val height = if (steps.major / steps.minor % 2 == 0 && frame % (steps.major / 2) == 0) 9.dp else 5.dp
                drawRect(RulerMinor, Offset(x, rulerH - 1.dp.toPx() - height.toPx()), Size(width, height.toPx()))
            }
            frame += steps.minor
        }
        if (view.state.scene.isElement || view.state.inGroup) drawRetimeMarks(view.state.scene, time)
    }
}

private fun DrawScope.drawLifted(view: TimelineView, measurer: TextMeasurer, styles: TimelineStyles, eye: Painter, eyeOff: Painter, locks: List<Painter>, outline: Path, pictures: Map<Long, StripPicture>, appear: Float) {
    val id = view.liftId ?: return
    val row = view.rowOf(id) ?: return
    val layer = view.layerAt(row) ?: return
    val state = view.state
    val settings = state.settings
    val time = view.timeScale()
    val frameStripe = TimelineMath.frameTimeMs(2 * TimelineMath.tickStep(view.fps, view.dpPerSecond), view.fps) * time.pxPerMs
    val stripe = TimelineMath.stripeSpan(settings.stripeMode, frameStripe, settings.stripeWidthDp, settings.stripeGapDp, density)
    val amount = view.liftAmount
    val rowH = view.rowH
    drawRect(Am.TimelineBg, alpha = LIFT_DIM * amount)
    translate(top = -view.rulerH) {
        val top = view.shownTop(row, id)
        val grow = 1 + (LIFT_SCALE - 1) * amount
        scale(grow, grow, Offset(size.width / 2, top + rowH / 2)) {
            val step = LiftShadowStep.toPx()
            for (i in 1..4) drawRect(Color.Black, Offset(-i * step, top - i * step + step), Size(size.width + 2 * i * step, rowH + 2 * i * step), alpha = LIFT_SHADOW_ALPHA * amount)
            drawRect(Am.TimelineBg, Offset(0f, top), Size(size.width, rowH), alpha = amount)
            drawRow(layer, id == state.selectedId, top, view.timeFor(id, time), stripe[0], stripe[1], measurer, styles, if (layer.hidden) eyeOff else eye, locks.of(layer), outline, state.scene, state.frame, pictures[id], view.keyFrames(layer), appear, headerWidth = view.headerWidth, hovered = id == view.hoveredId, usable = state.sourcePick?.let { id in it.usable }, missing = layer.usesMissing(state.missingMedia))
        }
    }
}

private fun List<Painter>.of(layer: Layer): Painter = this[if (layer.locked) 1 else if (layer.timingLocked) 2 else 0]

private fun DrawScope.drawProxyProgress(left: Float, right: Float, top: Float, done: Float, accent: androidx.compose.ui.graphics.Color) {
    val from = max(left, 0f)
    val to = min(right, size.width)
    if (from >= to) return
    val height = ProxyLineHeight.toPx()
    val y = top + (RowHeight - BarInset).toPx() - height - ProxyLineInset.toPx()
    drawRect(Color.Black.copy(alpha = 0.35f), Offset(from, y), Size(to - from, height))
    drawRect(accent, Offset(from, y), Size((to - from) * done.coerceIn(0f, 1f), height))
}

private fun DrawScope.drawProxyBadge(left: Float, right: Float, top: Float, accent: androidx.compose.ui.graphics.Color) {
    val bottom = top + (RowHeight - BarInset).toPx()
    val side = (RowHeight - BarInset * 2).toPx() * 0.44f
    val x = min(right, size.width) - side - 8.dp.toPx()
    if (x < max(left, 0f) + side) return
    val y = bottom - side - 3.dp.toPx()
    drawRoundRect(accent, Offset(x, y), Size(side, side), CornerRadius(side * 0.25f))
    val stroke = max(1.2f, side * 0.13f)
    val stem = x + side * 0.36f
    val from = y + side * 0.24f
    val to = y + side * 0.78f
    val r = side * 0.15f
    val bowl = stem + side * 0.14f
    drawLine(Am.OnAccent, Offset(stem, from), Offset(stem, to), stroke, StrokeCap.Round)
    drawLine(Am.OnAccent, Offset(stem, from), Offset(bowl, from), stroke)
    drawLine(Am.OnAccent, Offset(stem, from + 2 * r), Offset(bowl, from + 2 * r), stroke)
    drawArc(Am.OnAccent, -90f, 180f, false, Offset(bowl - r, from), Size(2 * r, 2 * r), style = Stroke(stroke))
}

private fun DrawScope.drawBookmark(x: Float, outline: Path) {
    if (x < -10.dp.toPx() || x > size.width + 10.dp.toPx()) return
    val colour = BookmarkColor.copy(alpha = BOOKMARK_ALPHA)
    val half = BookmarkLineWidth.toPx() / 2
    drawRect(colour, Offset(x - half, 0f), Size(2 * half, RulerHeight.toPx()))
    outline.rewind()
    if (deskLayout) {
        val side = 7.dp.toPx()
        val bottom = 11.dp.toPx()
        outline.moveTo(x + half, 1.dp.toPx())
        outline.lineTo(x + half, bottom)
        outline.quadraticTo(x + half - side * 0.85f, bottom, x + half - side, 1.dp.toPx())
    } else {
        outline.moveTo(x + half, BookmarkFlagTop.toPx())
        outline.lineTo(x + half, BookmarkFlagBottom.toPx())
        outline.lineTo(x + half - BookmarkFlagSide.toPx(), BookmarkFlagBottom.toPx())
    }
    outline.close()
    drawPath(outline, colour)
}

private fun DrawScope.drawCacheBar(state: EditorState, time: TimeScale, fps: Int, left: Float, rulerH: Float) {
    PreviewCache.revision
    val runs = PreviewCache.runsFor(state)
    if (runs.isEmpty()) return
    val height = CacheBarHeight.toPx()
    val top = rulerH - height - 1.dp.toPx()
    clipRect(left = left) {
        for (run in runs) {
            val start = time.x(TimelineMath.frameTimeMs(run.first, fps))
            val end = time.x(TimelineMath.frameTimeMs(TimelineMath.exclusiveFrameLimit(run.last), fps))
            if (end < left || start > size.width) continue
            drawRect(CacheBarColor, Offset(start, top), Size(end - start, height))
        }
    }
}

private fun DrawScope.drawRuler(time: TimeScale, fps: Int, lastFrame: Int, tickFrames: Int, beatFrames: Set<Int> = emptySet(), accent: androidx.compose.ui.graphics.Color = Am.Accent) {
    val width = TickWidth.toPx()
    val firstSecond = floor(time.time(0f) / 1000f).toInt().coerceAtLeast(0)
    val lastSecond = min(floor(time.time(size.width) / 1000f).toInt(), lastFrame / fps)
    for (second in firstSecond..lastSecond) {
        for (i in 0 until fps step tickFrames) {
            val frame = second * fps + i
            if (frame > lastFrame) return
            val height = when {
                i == 0 -> TickSecond
                i * 2 == fps -> TickHalfSecond
                else -> TickShort
            }
            drawRect(TickColor, Offset(time.x(TimelineMath.frameTimeMs(frame, fps)), 0f), Size(width, height.toPx()))
        }
    }
    // Magnetic beat grid: accent ticks at beat-link marker frames.
    if (beatFrames.isNotEmpty()) {
        for (frame in beatFrames) {
            if (frame < 0 || frame > lastFrame) continue
            val x = time.x(TimelineMath.frameTimeMs(frame, fps))
            if (x < 0f || x > size.width) continue
            drawRect(accent.copy(alpha = 0.85f), Offset(x, 0f), Size(width, TickSecond.toPx()))
        }
    }
}

private fun DrawScope.drawRetimeMarks(scene: Scene, time: TimeScale) {
    val width = TickWidth.toPx()
    val flag = TickShort.toPx()
    fun mark(ms: Int, direction: Float) {
        val x = time.x(scene.frameTime(scene.frameAt(ms)).toFloat())
        drawLine(RetimeMarkColor, Offset(x, 0f), Offset(x, flag * 2), width)
        drawLine(RetimeMarkColor, Offset(x, 0f), Offset(x + direction * flag / 2, 0f), width)
    }
    if (scene.retimeIn > 0) mark(scene.retimeIn, 1f)
    if (scene.retimeOut > 0) mark(scene.retimeOut, -1f)
}

private fun DrawScope.drawRow(
    layer: Layer, selected: Boolean, top: Float, time: TimeScale, stripeWidth: Float, stripeGap: Float,
    measurer: TextMeasurer, styles: TimelineStyles, eye: Painter, lock: Painter, outline: Path, scene: Scene, frame: Int, picture: StripPicture?, keyFrames: List<Int>, appear: Float = 1f, held: Int? = null, limit: Boolean? = null, headerWidth: Float = 0f, hovered: Boolean = false, hoverKey: Int? = null, otherKeys: List<Int> = emptyList(), usable: Boolean? = null, missing: Boolean = false, chrome: Boolean = true,
) {
    val barTop = top + BarInset.toPx()
    val barBottom = top + (RowHeight - BarInset).toPx()
    val centre = top + RowHeight.toPx() / 2
    val left = time.x(layer.startTime.toFloat())
    val right = time.x(layer.endTime + 1f)

    if (chrome && layer.kind == "camera" && layer.id == scene.defaultCameraId) drawRect(CameraBar.copy(alpha = 0.1f), Offset(0f, top), Size(size.width, RowHeight.toPx()))
    if (deskLayout && (selected || layer.id in MultiSelect.ids)) drawRect(Color.Black, Offset(headerWidth, top), Size(size.width - headerWidth, RowHeight.toPx()), alpha = SelectedRowShade)
    if (layer.kind == "audio") {
        drawAudioBar(outline, layer, left, right, barTop, barBottom, time.pxPerMs)
    } else {
        drawBar(outline, left, right, barTop, barBottom, stripeWidth, stripeGap, picture, layer.startTime, time.pxPerMs, layer.kind == "text", layer.kind == "camera")
        // Distinguish touching clips on the magnetic track without adding gaps.
        val edge = 1.dp.toPx()
        if (right - left > edge * 2) {
            drawRoundRect(
                Color.White.copy(alpha = if (selected) 0.48f else 0.28f),
                Offset(left + edge / 2, barTop + edge / 2),
                Size(right - left - edge, barBottom - barTop - edge),
                CornerRadius(BarRadius.toPx()),
                style = Stroke(edge),
            )
        }
    }
    layer.labelColour?.let { drawTagCorner(outline, left, barTop, (barBottom - barTop) / 2, Color(it.start)) }
    val mediaLabel = deskLayout && picture != null
    val labelStyle = if (mediaLabel || missing) styles.mediaLabel else if (layer.kind == "audio") styles.audioLabel else styles.label
    val labelLeft = if (deskLayout) max(left, headerWidth) else left
    drawLabel(layer.shownName(), measurer, if (missing && right > left) drawMissingBar(outline, left, right, barTop, barBottom, labelLeft) else labelLeft, right, barTop, barBottom, labelStyle, mediaLabel)
    drawOtherKeys(otherKeys, scene, time, left, right, centre, outline)
    drawKeyframes(keyFrames, scene, selected, frame, time, left, right, centre, outline, styles.accent, appear, held, hoverKey)
    if (deskLayout) {
        val chosen = selected || layer.id in MultiSelect.ids
        drawDeskClipFrame(left, right, barTop, barBottom, headerWidth, chosen, hovered, limit)
        drawDeskHeader(layer, chosen, hovered, top, headerWidth, eye, lock, measurer, styles, layer.node["clippingMask"] == "true")
    } else {
        if (selected || layer.id in MultiSelect.ids) {
            drawGrip(outline, left, barTop, barBottom, start = true, appear, limit == true)
            drawGrip(outline, right, barTop, barBottom, start = false, appear, limit == false)
        } else if (chrome) {
            drawGrabLines(Offset(size.width - HandleInset.toPx(), centre))
        }
        if (chrome) drawHeader(top, eye, lock, layer.locked || layer.timingLocked, layer.labelColour, layer.id in MultiSelect.ids, layer.node["clippingMask"] == "true", styles.accent)
    }
    if (usable == false && chrome) drawRect(Am.TimelineBg, Offset(0f, top), Size(size.width, RowHeight.toPx()), alpha = 0.7f)
    else if (usable == true && right > left) drawRoundRect(styles.accent, Offset(left + 1.dp.toPx(), barTop + 1.dp.toPx()), Size(right - left - 2.dp.toPx(), barBottom - barTop - 2.dp.toPx()), CornerRadius(BarRadius.toPx()), style = Stroke(2.dp.toPx()))
}

private fun DrawScope.drawDeskClipFrame(left: Float, right: Float, top: Float, bottom: Float, headerWidth: Float, chosen: Boolean, hovered: Boolean, limit: Boolean?) {
    val from = max(left, headerWidth)
    val to = min(right, size.width)
    if (to <= from || !chosen && !hovered) return
    val stroke = (if (chosen) 2.dp else 1.dp).toPx()
    val inset = stroke / 2
    drawRoundRect(if (chosen) Am.SelectionBorder else Color.White.copy(alpha = 0.65f), Offset(from + inset, top + inset), Size(to - from - stroke, bottom - top - stroke), CornerRadius(BarRadius.toPx()), style = Stroke(stroke))
    if (!chosen) return
    val width = 3.dp.toPx()
    val height = (bottom - top) * 0.5f
    for (i in 0..1) {
        val start = i == 0
        val edge = if (start) left else right
        if (edge < headerWidth || edge > size.width) continue
        val x = if (start) edge + 3.dp.toPx() else edge - 3.dp.toPx() - width
        drawRoundRect(if (limit == start) LimitColor else Am.SelectionHandle, Offset(x, (top + bottom - height) / 2), Size(width, height), CornerRadius(width / 2))
    }
}

private fun DrawScope.drawDeskHeader(layer: Layer, chosen: Boolean, hovered: Boolean, top: Float, width: Float, eye: Painter, lock: Painter, measurer: TextMeasurer, styles: TimelineStyles, clipped: Boolean = false) {
    val height = RowHeight.toPx()
    drawRect(Am.TimelineBg, Offset(0f, top), Size(width, height))
    val pillHeight = height - HeaderInset.toPx() * 2
    val pillTop = Offset(-pillHeight, top + HeaderInset.toPx())
    val trim = if (clipped) DeskClipTrim.toPx() else 0f
    val pill = Size(width - 2.dp.toPx() - trim + pillHeight, pillHeight)
    if (clipped) drawClipHook(width - 2.dp.toPx() - trim + 1.dp.toPx(), top + height / 2)
    val radius = CornerRadius(pillHeight / 2)
    drawRoundRect(HeaderFill, pillTop, pill, radius)
    if (chosen) drawRoundRect(styles.accent.copy(alpha = 0.28f), pillTop, pill, radius)
    else if (hovered) drawRoundRect(Am.Field, pillTop, pill, radius)
    drawRoundRect(HeaderEdge, pillTop, pill, radius, style = Stroke(0.5.dp.toPx()))
    if (chosen) drawRect(styles.accent, Offset(0f, pillTop.y), Size(3.dp.toPx(), pillHeight))
    layer.labelColour?.let { drawRect(Color(it.start), Offset(0f, pillTop.y), Size(3.dp.toPx(), pillHeight)) }
    val icon = eye.intrinsicSize
    translate(EyeCentre.toPx() - icon.width / 2, top + (height - icon.height) / 2) { with(eye) { draw(icon) } }
    drawPadlock(lock, layer.locked || layer.timingLocked, top, height)
    val left = (ThumbLeft + ThumbSize + 4.dp).toPx()
    val room = (width - trim - left - pillHeight / 2 - 4.dp.toPx()).toInt()
    if (room < 1) return
    val text = measurer.measure(layer.shownName(), if (layer.hidden) styles.hiddenHeader else styles.header, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = room))
    drawText(text, topLeft = Offset(left, top + (height - text.size.height) / 2))
}

internal fun Layer.usesMissing(missing: Set<String>) = missing.isNotEmpty() && node.mediaUris().any { it in missing }

private val MissingShade = Color(0xF0595959)

private fun DrawScope.drawMissingBar(outline: Path, left: Float, right: Float, top: Float, bottom: Float, labelLeft: Float): Float {
    outline.rewind()
    outline.addRoundRect(RoundRect(left, top, right, bottom, CornerRadius(BarRadius.toPx())))
    clipPath(outline) { drawRect(MissingShade, Offset(left, top), Size(right - left, bottom - top)) }
    val r = (bottom - top) * 0.22f
    val c = Offset(max(labelLeft, left) + 6.dp.toPx() + r, (top + bottom) / 2)
    drawNoEntry(c, r)
    return c.x + r + 2.dp.toPx()
}

internal fun DrawScope.drawNoEntry(c: Offset, r: Float) {
    val w = max(1.5f, r * 0.3f)
    drawCircle(Color.White, r, c, style = Stroke(w))
    drawLine(Color.White, Offset(c.x - r * 1.2f, c.y + r * 1.2f), Offset(c.x + r * 1.2f, c.y - r * 1.2f), w, StrokeCap.Round)
}

private fun DrawScope.drawBar(outline: Path, left: Float, right: Float, top: Float, bottom: Float, stripeWidth: Float, stripeGap: Float, picture: StripPicture?, startTime: Int, pxPerMs: Float, text: Boolean = false, camera: Boolean = false) {
    val radius = BarRadius.toPx()
    val from = max(left, -2 * radius)
    val to = min(right, size.width + 2 * radius)
    if (from >= to) return
    drawRect(BarShadow, Offset(from, bottom - radius), Size(to - from, radius + BarShadowHeight.toPx()))
    outline.rewind()
    outline.addRoundRect(RoundRect(from, top, to, bottom, CornerRadius(radius)))
    clipPath(outline) {
        drawRect(if (camera) CameraBar else if (text) TextBar else Am.LayerBar, Offset(from, top), Size(to - from, bottom - top))
        if (picture != null) {
            val tileHeight = (bottom - top).roundToInt().coerceAtLeast(1)
            val tileWidth = (tileHeight.toFloat() * picture.size.width / picture.size.height).roundToInt().coerceAtLeast(1)
            var x = left + tileWidth * floor((from - left) / tileWidth)
            // Frames are sorted by time and x only grows, so step the index
            // instead of scanning the list for every tile.
            val frames = picture.frames
            var index = -1
            while (x < to) {
                val projectTime = startTime + (x - left) / pxPerMs
                while (index + 1 < frames.size && frames[index + 1].first <= projectTime + 1) index++
                val frame = frames.getOrNull(index)?.second
                val bitmap = frame ?: picture.bitmap
                drawImage(bitmap, srcOffset = if (frame == null) picture.offset else IntOffset.Zero,
                    srcSize = if (frame == null) picture.size else IntSize(bitmap.width, bitmap.height),
                    dstOffset = IntOffset(x.roundToInt(), top.roundToInt()), dstSize = IntSize(tileWidth, tileHeight))
                x += tileWidth
            }
        } else {
            if (stripeWidth > 0f && stripeWidth + stripeGap > 0f) {
                val pitch = stripeWidth + stripeGap
                var x = TimelineMath.stripeStart(left, from, stripeWidth, stripeGap)
                while (x < to) {
                    drawRect(if (camera) CameraStripe else if (text) TextStripe else BarStripe, Offset(x, top), Size(stripeWidth, bottom - top))
                    x += pitch
                }
            }
        }
    }
    // A dark edge keeps two clips that touch apart.
    drawPath(outline, androidx.compose.ui.graphics.Color.Black, style = Stroke(2.dp.toPx()))
}

private fun DrawScope.drawKeyframes(frames: List<Int>, scene: Scene, selected: Boolean, frame: Int, time: TimeScale, left: Float, right: Float, centre: Float, outline: Path, accent: androidx.compose.ui.graphics.Color, appear: Float = 1f, held: Int? = null, hoverKey: Int? = null) {
    if (frames.isEmpty()) return
    val grabbed = held?.let { h -> frames.minByOrNull { abs(it - h) } }
    // Frames are ordered and x grows with time, so only the on-screen slice is walked.
    val pad = maxOf(KeyHere.width, KeyOther.width, KeyFaint.width).toPx() * 1.25f + 2.dp.toPx()
    val visible = TimelineMath.visibleFrames(frames, { time.x(scene.frameStart(it).toFloat()) }, -pad, size.width + pad)
    clipRect(left = max(left, 0f), right = min(right, size.width)) {
        for (i in visible) {
            val keyFrame = frames[i]
            val x = time.x(scene.frameStart(keyFrame).toFloat())
            if (x < -KeyHere.width.toPx() || x > size.width + KeyHere.width.toPx()) continue
            val here = selected && (keyFrame == frame || keyFrame == grabbed)
            val grow = (if (selected) 0.7f + 0.3f * appear else 1f) * if (deskLayout && keyFrame == hoverKey) 1.25f else 1f
            val half = (if (here) KeyHere else if (selected) KeyOther else KeyFaint).let { Offset(it.width.toPx() / 2 * grow, it.height.toPx() / 2 * grow) }
            outline.rewind()
            outline.moveTo(x, centre - half.y)
            outline.lineTo(x + half.x, centre)
            outline.lineTo(x, centre + half.y)
            outline.lineTo(x - half.x, centre)
            outline.close()
            if (!selected) {
                drawPath(outline, Color.White.copy(alpha = 0.7f))
                continue
            }
            if (here) drawPath(outline, accent, style = Stroke(3.55.dp.toPx()))
            drawPath(outline, Color.Black, style = Stroke(1.4.dp.toPx()))
            drawPath(outline, if (keyFrame == grabbed) accent else Color.White)
        }
    }
}

private fun DrawScope.drawOtherKeys(frames: List<Int>, scene: Scene, time: TimeScale, left: Float, right: Float, centre: Float, outline: Path) {
    if (frames.isEmpty()) return
    val half = Offset(KeyFaint.width.toPx() / 2, KeyFaint.height.toPx() / 2)
    clipRect(left = max(left, 0f), right = min(right, size.width)) {
        val visible = TimelineMath.visibleFrames(frames, { time.x(scene.frameStart(it).toFloat()) }, -half.x, size.width + half.x)
        for (i in visible) {
            val keyFrame = frames[i]
            val x = time.x(scene.frameStart(keyFrame).toFloat())
            if (x < -half.x || x > size.width + half.x) continue
            outline.rewind()
            outline.moveTo(x, centre - half.y)
            outline.lineTo(x + half.x, centre)
            outline.lineTo(x, centre + half.y)
            outline.lineTo(x - half.x, centre)
            outline.close()
            drawPath(outline, Color.White.copy(alpha = 0.4f))
        }
    }
}

private fun DrawScope.drawTagCorner(outline: Path, left: Float, top: Float, side: Float, colour: Color) {
    outline.rewind()
    outline.moveTo(left, top + side)
    outline.lineTo(left, top)
    outline.lineTo(left + side, top)
    outline.close()
    drawPath(outline, colour)
}

private fun DrawScope.drawLabel(label: String, measurer: TextMeasurer, left: Float, right: Float, top: Float, bottom: Float, style: TextStyle, backdrop: Boolean = false) {
    val inset = LabelInset.toPx()
    val room = min((right - left - 2 * inset).toInt(), MaxLabel.roundToPx())
    if (room < 1 || left + inset > size.width || left + inset + room < 0) return
    val whole = measurer.measure(label, style, TextOverflow.Ellipsis, maxLines = 1)
    val text = if (whole.size.width <= room) whole else measurer.measure(label, style, TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = room))
    val textTop = (top + bottom - text.size.height) / 2
    if (backdrop) drawRoundRect(Color.Black.copy(alpha = 0.65f), Offset(left + inset - 3.dp.toPx(), textTop), Size(text.size.width + 6.dp.toPx(), text.size.height.toFloat()), CornerRadius(3.dp.toPx()))
    drawText(text, topLeft = Offset(left + inset, textTop))
}

private fun DrawScope.drawGrip(outline: Path, edge: Float, top: Float, bottom: Float, start: Boolean, appear: Float = 1f, limit: Boolean = false) {
    val width = (GripZone - GripGap * 2).toPx()
    val left = if (start) edge - GripGap.toPx() - width else edge + GripGap.toPx()
    if (left > size.width || left + width < 0) return
    val far = CornerRadius((bottom - top) / 2)
    val near = CornerRadius(1.dp.toPx())
    val rect = Rect(left, top, left + width, bottom)
    outline.rewind()
    outline.addRoundRect(
        if (start) RoundRect(rect, topLeft = far, bottomLeft = far, topRight = near, bottomRight = near)
        else RoundRect(rect, topLeft = near, bottomLeft = near, topRight = far, bottomRight = far),
    )
    drawPath(outline, if (limit) LimitColor else GripColor, alpha = appear)

    val centre = rect.center
    val reach = 1.95.dp.toPx() * if (start) 1 else -1
    val rise = 4.1.dp.toPx()
    val tip = Offset(centre.x - reach, centre.y)
    for (side in intArrayOf(-1, 1)) {
        drawLine(Am.TimelineBg, Offset(centre.x + reach, centre.y + side * rise), tip, 1.5.dp.toPx(), StrokeCap.Round, alpha = appear)
    }
}

private fun DrawScope.drawGrabLines(centre: Offset) {
    val half = 4.dp.toPx()
    for (line in -1..1) {
        val y = centre.y + line * 2.85.dp.toPx()
        drawLine(HandleColor, Offset(centre.x - half, y), Offset(centre.x + half, y), 0.7.dp.toPx())
    }
}

private fun DrawScope.drawPadlock(lock: Painter, locked: Boolean, top: Float, height: Float) {
    val icon = lock.intrinsicSize
    if (lockReveal > 0f) translate(LockCentre.toPx() - icon.width / 2, top + (height - icon.height) / 2) { with(lock) { draw(icon, alpha = lockReveal) } }
    if (locked && lockReveal < 1f) {
        val small = icon * 0.7f
        translate((ThumbLeft + ThumbSize).toPx() - small.width * 0.6f, top + height / 2) { with(lock) { draw(small, alpha = 1f - lockReveal) } }
    }
}

private fun DrawScope.drawHeader(top: Float, eye: Painter, lock: Painter, locked: Boolean, tag: LabelColour?, checked: Boolean, clipped: Boolean = false, accent: androidx.compose.ui.graphics.Color = Am.Accent) {
    val height = (RowHeight - HeaderInset * 2).toPx()
    val topLeft = Offset(-height, top + HeaderInset.toPx())
    val trim = if (clipped) ClipTrim.toPx() else 0f
    val pill = Size(HeaderWidth.toPx() + height - trim, height)
    if (clipped) drawClipHook(HeaderWidth.toPx() - trim + 1.dp.toPx(), top + RowHeight.toPx() / 2)
    val radius = CornerRadius(height / 2)
    drawRoundRect(if (checked) accent else HeaderFill, topLeft, pill, radius)
    drawRoundRect(HeaderEdge, topLeft, pill, radius, style = Stroke(0.5.dp.toPx()))
    if (tag != null) drawRect(Color(tag.start), Offset(0f, topLeft.y + 0.7.dp.toPx()), Size(TagStripWidth.toPx(), height - 1.8.dp.toPx()))
    drawPadlock(lock, locked, top, RowHeight.toPx())
    if (MultiSelect.active) {
        if (checked) {
            val centre = Offset(EyeCentre.toPx(), top + RowHeight.toPx() / 2)
            drawCircle(HeaderFill, 7.5.dp.toPx(), centre)
            val path = Path().apply {
                moveTo(centre.x - 3.5.dp.toPx(), centre.y)
                lineTo(centre.x - 1.dp.toPx(), centre.y + 2.5.dp.toPx())
                lineTo(centre.x + 4.dp.toPx(), centre.y - 3.dp.toPx())
            }
            drawPath(path, accent, style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round))
        }
        return
    }
    val icon = eye.intrinsicSize
    translate(EyeCentre.toPx() - icon.width / 2, top + (RowHeight.toPx() - icon.height) / 2) {
        with(eye) { draw(icon) }
    }
}

private val hookPath = Path()

private fun DrawScope.drawClipHook(x: Float, y: Float) {
    val bend = 3.dp.toPx()
    val end = x + 8.dp.toPx()
    val tip = y + 11.dp.toPx()
    val head = 3.dp.toPx()
    val hook = hookPath.apply {
        rewind()
        moveTo(x, y)
        lineTo(end - bend, y)
        quadraticTo(end, y, end, y + bend)
        lineTo(end, tip)
        moveTo(end - head, tip - head)
        lineTo(end, tip)
        lineTo(end + head, tip - head)
    }
    drawPath(hook, Color.Black.copy(alpha = 0.45f), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(hook, Am.OnDark, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private fun DrawScope.drawPlayhead(originX: Float, timecode: String, measurer: TextMeasurer, styles: TimelineStyles, outline: Path, onBookmark: Boolean, minLeft: Float = Float.NEGATIVE_INFINITY, note: String? = null) {
    val width = PlayheadWidth.toPx()
    drawRect(if (onBookmark) BookmarkColor else Am.OnDark, Offset(originX, 0f), Size(width, size.height))
    if (onBookmark) {
        val centre = originX + width / 2
        outline.rewind()
        if (deskLayout) {
            val peak = 5.dp.toPx()
            val tip = 11.dp.toPx()
            outline.moveTo(centre - peak, 0f)
            outline.lineTo(centre + peak, 0f)
            outline.quadraticTo(centre + peak, tip * 0.65f, centre, tip)
            outline.quadraticTo(centre - peak, tip * 0.65f, centre - peak, 0f)
        } else {
            outline.moveTo(centre, 0f)
            outline.lineTo(centre + BookmarkPeakHalf.toPx(), BookmarkFlagBottom.toPx())
            outline.lineTo(centre - BookmarkPeakHalf.toPx(), BookmarkFlagBottom.toPx())
        }
        outline.close()
        drawPath(outline, BookmarkColor)
    }

    val left = maxOf(minLeft, originX + (width - PillWidth.toPx()) / 2)
    val right = left + PillWidth.toPx()
    val top = PillTop.toPx()
    val bottom = top + PillHeight.toPx()
    val notch = PillNotch.toPx()
    val round = (if (deskLayout) 4.dp else 1.dp).toPx()
    outline.rewind()
    outline.moveTo(left + notch, top)
    outline.lineTo(right - round, top)
    outline.quadraticTo(right, top, right, top + round)
    outline.lineTo(right, bottom - round)
    outline.quadraticTo(right, bottom, right - round, bottom)
    outline.lineTo(left + round, bottom)
    outline.quadraticTo(left, bottom, left, bottom - round)
    outline.lineTo(left, top + notch)
    outline.close()
    drawPath(outline, PillColor)
    if (onBookmark) clipPath(outline) { drawPath(outline, BookmarkColor, style = Stroke(2 * PillOutline.toPx())) }

    val text = measurer.measure(timecode, styles.timecode)
    drawText(text, topLeft = Offset((left + right - text.size.width) / 2, (top + bottom - text.size.height) / 2))
    if (app.absentmotion.ui.theme.Am.palette.christmas) {
        val starCentreX = originX + width / 2
        val starR = 7.dp.toPx()
        val starCentreY = top + starR * 0.4f
        outline.rewind()
        for (i in 0 until 8) {
            val ang = -kotlin.math.PI / 2.0 + i * kotlin.math.PI / 4.0
            val rad = if (i % 2 == 0) starR else starR * 0.45f
            val px = starCentreX + (kotlin.math.cos(ang) * rad).toFloat()
            val py = starCentreY + (kotlin.math.sin(ang) * rad).toFloat()
            if (i == 0) outline.moveTo(px, py) else outline.lineTo(px, py)
        }
        outline.close()
        drawPath(outline, androidx.compose.ui.graphics.Color(0xFFE8C979))
    }
}
