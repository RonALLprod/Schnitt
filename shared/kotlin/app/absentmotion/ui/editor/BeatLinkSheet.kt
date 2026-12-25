package app.absentmotion.ui.editor

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.absentmotion.R
import app.absentmotion.audio.BeatAnalysis
import app.absentmotion.audio.BeatBand
import app.absentmotion.audio.BeatHit
import app.absentmotion.audio.BeatMode
import app.absentmotion.audio.soundUri
import app.absentmotion.editor.BeatProperty
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.analyzeLayerBeats
import app.absentmotion.editor.applyBeatLinkHits
import app.absentmotion.editor.beatLinks
import app.absentmotion.editor.unlinkAllBeatLinks
import app.absentmotion.editor.unlinkBeatLink
import app.absentmotion.model.Layer
import app.absentmotion.model.shownName
import app.absentmotion.ui.editor.panels.PanelSwitch
import app.absentmotion.ui.theme.Am
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import app.absentmotion.editor.applyMontage
import app.absentmotion.editor.detectShots
import app.absentmotion.editor.montageClips
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun BeatLinkSheet(state: EditorState, source: Layer, onClose: () -> Unit) {
    val context = LocalContext.current
    val candidates = remember(state.scene) {
        state.scene.layers.filter { it.kind != "audio" && it.kind != "camera" && it.kind != "light" }
    }
    // Beat Sync can read either a dedicated audio layer or the soundtrack embedded
    // in a video clip. Keep the source independent from the visual target.
    val audioSources = remember(state.scene) { state.scene.layers.filter { it.soundUri != null && !it.hidden } }
    var sourceId by remember(state.scene, source.id) { mutableStateOf(source.id) }
    val reference = audioSources.firstOrNull { it.id == sourceId }
        ?: audioSources.firstOrNull { it.id == source.id }
        ?: source
    val modes = listOf(BeatMode.Beats, BeatMode.Hits)
    val bands = listOf(BeatBand.All, BeatBand.Bass, BeatBand.Mid, BeatBand.High)
    val properties = listOf(BeatProperty.Scale, BeatProperty.Position, BeatProperty.Rotation, BeatProperty.Opacity)
    val links = reference.beatLinks
    val firstLink = remember(reference.id) { links.firstOrNull() }
    var targetId by remember(reference.id) { mutableStateOf(firstLink?.targetId) }
    val target = candidates.firstOrNull { it.id == targetId }
        ?: candidates.firstOrNull { it.id == reference.id }
        ?: candidates.lastOrNull()
    var property by remember(reference.id) {
        mutableIntStateOf(firstLink?.let { properties.indexOf(it.property) }?.coerceAtLeast(0) ?: 0)
    }
    var mode by remember(reference.id) {
        mutableIntStateOf(firstLink?.let { modes.indexOf(it.mode) }?.coerceAtLeast(0) ?: 0)
    }
    var band by remember(reference.id) {
        mutableIntStateOf(firstLink?.let { bands.indexOf(it.band) }?.coerceAtLeast(0) ?: 0)
    }
    var sensitivity by remember(reference.id) {
        mutableFloatStateOf(firstLink?.sensitivity ?: 0.5f)
    }
    var strength by remember(reference.id) {
        mutableFloatStateOf((firstLink?.strength ?: 0.6f).coerceIn(0.1f, 2f))
    }
    var markers by remember(reference.id) { mutableStateOf(firstLink?.markers ?: false) }
    var analysis by remember(reference.id) { mutableStateOf<BeatAnalysis?>(null) }
    var error by remember(reference.id) { mutableStateOf<String?>(null) }
    val noSoundText = stringResource(R.string.menu_beats_not_found)
    val noHitsText = stringResource(R.string.beat_no_hits)
    val noCutsText = stringResource(R.string.beat_no_cuts)
    val audioKey = remember(reference.node) { beatAudioKey(reference) }
    LaunchedEffect(reference.id, audioKey) {
        analysis = null
        error = null
        val result = runCatching { analyzeLayerBeats(context, state.scene, reference) }
        (result.exceptionOrNull() as? CancellationException)?.let { throw it }
        analysis = result.getOrNull()
        if (result.isFailure) error = noSoundText
    }
    var drums by remember(reference.id) { mutableIntStateOf(3) }
    var useShots by remember(reference.id) { mutableStateOf(true) }
    var building by remember(reference.id) { mutableStateOf(false) }
    var notice by remember(reference.id) { mutableStateOf("") }
    var tab by remember(reference.id) { mutableIntStateOf(0) }
    val visualSources = remember(state.scene, reference.id) { state.scene.montageClips(reference.id) }
    var selectedClipIds by remember(state.scene, reference.id) { mutableStateOf(visualSources.map { it.id }.toSet()) }
    val scope = rememberCoroutineScope()
    val pickKey = listOf(analysis, mode, band, sensitivity)
    var picked by remember(reference.id) { mutableStateOf<Pair<List<Any?>, List<BeatHit>>?>(null) }
    LaunchedEffect(pickKey) {
        val ready = analysis
        if (ready == null) {
            picked = null
            return@LaunchedEffect
        }
        if (picked != null) delay(120)
        val chosen = withContext(Dispatchers.Default) { ready.pick(bands[band], modes[mode], sensitivity) }
        picked = pickKey to chosen
    }
    val hits = picked?.second.orEmpty()
    val propLabels = listOf(
        stringResource(R.string.panel_size),
        stringResource(R.string.beat_prop_shake),
        stringResource(R.string.a11y_tab_rotate),
        stringResource(R.string.beat_prop_flash),
    )
    val currentAnalysis = analysis
    val status = when {
        error != null -> ""
        currentAnalysis == null || picked == null -> stringResource(R.string.beat_reading)
        hits.isEmpty() -> stringResource(R.string.beat_none)
        currentAnalysis.bpm >= 40.0 -> stringResource(R.string.beat_bpm_count, currentAnalysis.bpm.roundToInt().toString(), hits.size.toString())
        else -> stringResource(R.string.beat_found, hits.size)
    }
    BeatSheetShell(onClose, content = {
        BeatSheetHeader(
            title = stringResource(R.string.beat_link),
            subtitle = reference.shownName(),
            status = status,
            onClose = onClose,
        )
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.beat_audio_reference), color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(5.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (item in audioSources) {
                BeatTagPill(
                    label = item.shownName(),
                    selected = item.id == reference.id,
                ) { sourceId = item.id }
            }
        }
        Spacer(Modifier.height(8.dp))
        val currentAnalysis = analysis
        val playheadMs = currentAnalysis?.let { current ->
            (state.scene.frameTime(state.frame) - reference.startTime).coerceIn(0, current.durationMs.roundToInt())
        }
        // Touching or dragging the wave moves the playhead, to see where each hit lands.
        fun seek(x: Float, width: Int) {
            val length = currentAnalysis?.durationMs ?: return
            if (width <= 0) return
            state.playing = false
            state.frame = state.scene.frameAt(reference.startTime + ((x / width).coerceIn(0f, 1f) * length.toFloat()).toInt())
        }
        Box(
            Modifier.fillMaxWidth()
                .pointerInput(reference.id, currentAnalysis) { detectTapGestures { seek(it.x, size.width) } }
                .pointerInput(reference.id, currentAnalysis) { detectHorizontalDragGestures { change, _ -> seek(change.position.x, size.width) } },
        ) {
            BeatWaveformPreview(currentAnalysis, hits, error, height = 58.dp, playheadMs = playheadMs)
        }
        Spacer(Modifier.height(12.dp))
        BeatSegmentedRow(
            listOf(stringResource(R.string.beat_tab_montage), stringResource(R.string.beat_tab_animate)),
            selected = tab,
            onSelect = { tab = it },
        )
        if (tab == 1) {
        if (links.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.beat_linked), color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                if (links.size > 1) {
                    Text(
                        stringResource(R.string.beat_unlink_all),
                        Modifier.clickable { state.unlinkAllBeatLinks(reference.id) },
                        color = Am.Accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (record in links) {
                    val name = candidates.firstOrNull { it.id == record.targetId }?.shownName() ?: "#${record.targetId}"
                    val propIdx = properties.indexOf(record.property).coerceAtLeast(0)
                    BeatTagPill("$name · ${propLabels[propIdx]}  ×", selected = true) {
                        state.unlinkBeatLink(reference.id, record)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.beat_target), color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        val targetRow = rememberLazyListState(candidates.indexOfFirst { it.id == target?.id }.coerceAtLeast(0))
        LazyRow(Modifier.fillMaxWidth(), state = targetRow, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(candidates) { layer ->
                BeatTagPill(layer.shownName(), selected = layer.id == target?.id) { targetId = layer.id }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.beat_property), color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        BeatSegmentedRow(propLabels, selected = property, onSelect = { property = it })
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.beat_mode), color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        BeatSegmentedRow(
            labels = listOf(stringResource(R.string.beat_mode_beats), stringResource(R.string.beat_mode_hits)),
            selected = mode,
            onSelect = { mode = it },
        )
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.beat_band), color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        BeatSegmentedRow(
            labels = listOf(
                stringResource(R.string.font_source_all),
                stringResource(R.string.beat_bass),
                stringResource(R.string.beat_mid),
                stringResource(R.string.beat_high),
            ),
            selected = band,
            onSelect = { band = it },
        )
        Spacer(Modifier.height(12.dp))
        BeatSliderRow(
            label = stringResource(R.string.beat_sensitivity),
            valueText = "${(sensitivity * 100).roundToInt()}%",
            value = sensitivity,
            onChange = { sensitivity = it },
        )
        Spacer(Modifier.height(8.dp))
        BeatSliderRow(
            label = stringResource(R.string.beat_strength),
            valueText = "${(strength * 100).roundToInt()}%",
            value = ((strength - 0.1f) / 1.9f).coerceIn(0f, 1f),
            onChange = { strength = 0.1f + it * 1.9f },
        )
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Am.Field)
                .clickable { markers = !markers }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.beat_markers), color = Am.OnDark, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            PanelSwitch(markers) { markers = it }
        }
        } else {
            Spacer(Modifier.height(14.dp))
            Text(stringResource(R.string.beat_video_sources), color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            if (visualSources.isEmpty()) {
                Text(stringResource(R.string.beat_no_video_clips), color = Am.OnDarkDim, fontSize = 12.sp)
            } else {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (clip in visualSources) {
                        BeatTagPill(clip.shownName(), selected = clip.id in selectedClipIds) {
                            selectedClipIds = if (clip.id in selectedClipIds) selectedClipIds - clip.id else selectedClipIds + clip.id
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.beat_drums_kick) + " / " + stringResource(R.string.beat_drums_snare), color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BeatTagPill(stringResource(R.string.beat_drums_kick), selected = drums and 1 != 0) { drums = drums xor 1 }
                BeatTagPill(stringResource(R.string.beat_drums_snare), selected = drums and 2 != 0) { drums = drums xor 2 }
                BeatTagPill(stringResource(R.string.beat_detect_shots), selected = useShots) { useShots = !useShots }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Am.Field)
                    .clickable { markers = !markers }.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.beat_markers_montage), color = Am.OnDark, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                PanelSwitch(markers) { markers = it }
            }
            Spacer(Modifier.height(12.dp))
            BeatTagPill(
                if (building) stringResource(R.string.beat_building) else stringResource(R.string.beat_create_montage),
                selected = true,
            ) {
                val ready = analysis
                val kinds = listOf(false, true).filterIndexed { i, _ -> drums and (1 shl i) != 0 }
                if (ready != null && kinds.isNotEmpty() && !building && (selectedClipIds.isNotEmpty() || markers)) {
                    building = true
                    scope.launch {
                        try {
                            val drumHits = withContext(Dispatchers.Default) {
                                kinds.map { snare -> ready.drums(snare, sensitivity).map { it.atMs.roundToInt() } }
                            }
                            val marks = if (markers) sceneMarks(drumHits.flatten(), reference.startTime, reference.endTime) else emptyList()
                            val selectedClips = visualSources.filter { it.id in selectedClipIds }
                            val shots = if (useShots && selectedClips.isNotEmpty()) withContext(Dispatchers.IO) {
                                val decoders = Semaphore(3)
                                selectedClips.map { clip -> async { decoders.withPermit { clip.id to detectShots(context, clip) } } }.awaitAll().toMap()
                            } else emptyMap()
                            val made = if (selectedClipIds.isNotEmpty()) {
                                state.applyMontage(reference.id, drumHits, shots, every = 1, loop = false, seed = 0, clipIds = selectedClipIds)
                            } else 0
                            if (marks.isNotEmpty()) state.edit { it.withBookmarks(marks, beat = true) }
                            if (made > 0 || marks.isNotEmpty()) onClose()
                            else notice = noHitsText
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            notice = noCutsText
                        } finally {
                            building = false
                        }
                    }
                }
            }
            if (notice.isNotEmpty()) Text(notice, color = Am.OnDarkDim, fontSize = 12.sp)
        }
    }, footer = {
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action(stringResource(R.string.cancel), Modifier.weight(1f), onClick = onClose)
            Action(
                label = stringResource(R.string.apply),
                modifier = Modifier.weight(1.4f),
                primary = true,
                enabled = tab == 1 && target != null && analysis != null && picked?.first == pickKey && hits.isNotEmpty(),
            ) {
                val chosen = target ?: return@Action
                state.applyBeatLinkHits(
                    sourceId = reference.id,
                    targetId = chosen.id,
                    hits = hits,
                    band = bands[band],
                    mode = modes[mode],
                    sensitivity = sensitivity,
                    property = properties[property],
                    strength = strength,
                    markers = markers,
                )
                onClose()
            }
        }
    })
}

@Composable
internal fun BeatTagPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Am.Accent else Am.Field)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) Color.White else Am.OnDarkDim,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Hit times of a song, counted from its first sample, as scene times inside the clip. */
internal fun sceneMarks(hits: List<Int>, start: Int, end: Int): List<Int> =
    hits.map { start + it }.filter { it in start..end }.distinct().sorted()
