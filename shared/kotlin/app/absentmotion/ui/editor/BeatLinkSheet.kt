package app.absentmotion.ui.editor

import app.absentmotion.ui.tr
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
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

/**
 * One place for everything rhythm: pick the audio, pick which hits count, then mark them, cut
 * clips to them and animate with them. Each action is optional and "Aplicar" is one undo step.
 */
@Composable
internal fun BeatLinkSheet(state: EditorState, source: Layer, onClose: () -> Unit) {
    val context = LocalContext.current
    val audioSources = remember(state.scene) { state.scene.layers.filter { it.soundUri != null && !it.hidden } }
    var sourceId by remember(source.id) { mutableStateOf(source.id) }
    val reference = audioSources.firstOrNull { it.id == sourceId } ?: audioSources.firstOrNull() ?: source
    val properties = listOf(BeatProperty.Scale, BeatProperty.Position, BeatProperty.Rotation, BeatProperty.Opacity)
    val links = reference.beatLinks
    val firstLink = remember(reference.id) { links.firstOrNull() }

    var analysis by remember(reference.id) { mutableStateOf<BeatAnalysis?>(null) }
    var error by remember(reference.id) { mutableStateOf<String?>(null) }
    val noSoundText = stringResource(R.string.menu_beats_not_found)
    val audioKey = remember(reference.node) { beatAudioKey(reference) }
    LaunchedEffect(reference.id, audioKey) {
        analysis = null
        error = null
        val result = runCatching { analyzeLayerBeats(context, state.scene, reference) }
        (result.exceptionOrNull() as? CancellationException)?.let { throw it }
        analysis = result.getOrNull()
        if (result.isFailure) error = noSoundText
    }

    // Which hits count: 1 = 808, 2 = snare, 4 = the steady pulse of the song.
    var kinds by remember { mutableIntStateOf(3) }
    var custom by remember { mutableStateOf(false) }
    var sensitivity by remember { mutableFloatStateOf(firstLink?.sensitivity ?: 0.5f) }
    var picked by remember(reference.id) { mutableStateOf<List<BeatHit>?>(null) }
    LaunchedEffect(analysis, kinds, sensitivity) {
        val ready = analysis ?: run { picked = null; return@LaunchedEffect }
        delay(120)
        picked = withContext(Dispatchers.Default) {
            buildList {
                if (kinds and 1 != 0) addAll(ready.drums(false, sensitivity))
                if (kinds and 2 != 0) addAll(ready.drums(true, sensitivity))
                if (kinds and 4 != 0) addAll(ready.pick(BeatBand.All, BeatMode.Beats, sensitivity))
            }.sortedBy { it.atMs }
        }
    }
    val hits = picked.orEmpty()

    var mark by remember { mutableStateOf(true) }
    var cut by remember { mutableStateOf(false) }
    var animate by remember { mutableStateOf(links.isNotEmpty()) }
    var atShots by remember { mutableStateOf(true) }
    var loop by remember { mutableStateOf(false) }

    val visualSources = remember(state.scene, reference.id) { state.scene.montageClips(reference.id) }
    var chosenClips by remember(reference.id) { mutableStateOf<Set<Long>?>(null) }
    val clipIds = visualSources.map { it.id }.filter { chosenClips?.contains(it) != false }.toSet()

    // A clip that is about to be cut gets a new identity, so it cannot also be the animation target.
    val targets = state.scene.layers.filter { it.kind != "audio" && it.kind != "camera" && it.kind != "light" && !(cut && it.id in clipIds) }
    var targetId by remember(reference.id) { mutableStateOf(firstLink?.targetId ?: EveryClip) }
    val everyClip = targetId == EveryClip
    val target = if (everyClip) null else targets.firstOrNull { it.id == targetId } ?: targets.firstOrNull { it.id == reference.id } ?: targets.lastOrNull()
    // Read again while applying: cutting replaces the clips with new ones.
    fun pictureClips() = state.scene.layers.filter { it.kind != "audio" && it.mediaFill != null && !it.hidden && it.node["lock"] == null }
    var property by remember { mutableIntStateOf(firstLink?.let { properties.indexOf(it.property) }?.coerceAtLeast(0) ?: 0) }
    var strength by remember { mutableFloatStateOf((firstLink?.strength ?: 0.6f).coerceIn(0.1f, 2f)) }

    var building by remember { mutableStateOf(false) }
    var notice by remember(reference.id) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val propLabels = listOf(
        stringResource(R.string.panel_size),
        stringResource(R.string.beat_prop_shake),
        stringResource(R.string.a11y_tab_rotate),
        stringResource(R.string.beat_prop_flash),
    )
    val status = when {
        error != null -> ""
        picked == null -> stringResource(R.string.beat_reading)
        hits.isEmpty() -> stringResource(R.string.beat_none)
        else -> stringResource(R.string.beat_found, hits.size)
    }
    val canApply = !building && hits.isNotEmpty() && (mark || (cut && clipIds.isNotEmpty()) || (animate && (target != null || everyClip && pictureClips().isNotEmpty())))

    fun apply() {
        building = true
        notice = ""
        scope.launch {
            try {
                val times = hits.map { it.atMs.roundToInt() }
                val shots = if (cut && atShots) withContext(Dispatchers.IO) {
                    // Capped so the phone does not run out of video decoders.
                    val decoders = Semaphore(3)
                    visualSources.filter { it.id in clipIds }.map { clip -> async { decoders.withPermit { clip.id to detectShots(context, clip) } } }.awaitAll().toMap()
                } else emptyMap()
                var made = 0
                state.oneStep {
                    if (cut && clipIds.isNotEmpty()) {
                        made = state.applyMontage(reference.id, listOf(times), shots, every = 1, loop = loop, seed = 0, aligned = atShots, clipIds = clipIds)
                    }
                    if (animate) for (clip in if (everyClip) pictureClips() else listOfNotNull(target)) {
                        state.applyBeatLinkHits(
                            sourceId = reference.id, targetId = clip.id, hits = hits, band = BeatBand.All, mode = BeatMode.Hits,
                            sensitivity = sensitivity, property = properties[property], strength = strength, markers = false,
                        )
                    }
                    if (mark) {
                        val marks = sceneMarks(times, reference.startTime, reference.endTime)
                        if (marks.isNotEmpty()) state.edit { it.withBookmarks(marks, beat = true) }
                    }
                }
                if (cut && made == 0) notice = "Marcas y animación listas, pero no salieron cortes: sube la sensibilidad o usa clips más largos"
                else onClose()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                notice = "No se pudo aplicar: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                building = false
            }
        }
    }

    DisposableEffect(Unit) { onDispose { state.playing = false } }

    BeatSheetShell(onClose, content = {
        BeatSheetHeader(title = tr("Rhythm", "Ritmo"), subtitle = reference.shownName(), status = status, onClose = onClose)
        Spacer(Modifier.height(10.dp))
        if (audioSources.isNotEmpty()) {
            BeatLabel(stringResource(R.string.beat_audio_reference))
            BeatPills { for (item in audioSources) BeatTagPill(item.shownName(), selected = item.id == reference.id) { sourceId = item.id } }
            Spacer(Modifier.height(8.dp))
        }
        val current = analysis
        val playheadMs = current?.let { (state.scene.frameTime(state.frame) - reference.startTime).coerceIn(0, it.durationMs.roundToInt()) }
        // Touching or dragging the wave moves the playhead, to see where each hit lands.
        fun seek(x: Float, width: Int) {
            val length = current?.durationMs ?: return
            if (width <= 0) return
            state.playing = false
            state.frame = state.scene.frameAt(reference.startTime + ((x / width).coerceIn(0f, 1f) * length.toFloat()).toInt())
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            // Listen while the line runs over the wave, starting at the song when the playhead is elsewhere.
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(Am.Field).clickable {
                    val length = current?.durationMs ?: return@clickable
                    val at = state.scene.frameTime(state.frame) - reference.startTime
                    if (!state.playing && (at < 0 || at > length - 100)) state.frame = state.scene.frameAt(reference.startTime)
                    state.playing = !state.playing
                },
                Alignment.Center,
            ) { Icon(if (state.playing) ChromeIcons.Pause else ChromeIcons.Play, stringResource(R.string.beat_audio_reference), Modifier.size(18.dp), tint = Am.OnDark) }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.weight(1f)
                    .pointerInput(reference.id, current) { detectTapGestures { seek(it.x, size.width) } }
                    .pointerInput(reference.id, current) { detectHorizontalDragGestures { change, _ -> seek(change.position.x, size.width) } },
            ) { BeatWaveformPreview(current, hits, error, height = 58.dp, playheadMs = playheadMs) }
        }
        Spacer(Modifier.height(8.dp))
        // One tap sets which hits count, how many and how hard they move; everything stays adjustable.
        BeatPills {
            for (profile in RhythmProfiles) BeatTagPill(profile.name, selected = kinds == profile.kinds && sensitivity == profile.sensitivity && strength == profile.strength) {
                kinds = profile.kinds
                sensitivity = profile.sensitivity
                strength = profile.strength
            }
        }
        Spacer(Modifier.height(6.dp))
        // The detailed controls stay out of the way until asked for.
        BeatPills { BeatTagPill(tr("Customize", "Personalizar"), selected = custom) { custom = !custom } }
        if (custom) {
            Spacer(Modifier.height(6.dp))
            BeatPills {
                listOf(tr("Kick", "Bombo"), tr("Snare", "Caja"), tr("Pulse", "Pulso")).forEachIndexed { i, name ->
                    BeatTagPill(name, selected = kinds and (1 shl i) != 0) { kinds = kinds xor (1 shl i) }
                }
            }
            Spacer(Modifier.height(8.dp))
            BeatSliderRow(label = stringResource(R.string.beat_sensitivity), valueText = "${(sensitivity * 100).roundToInt()}%", value = sensitivity, onChange = { sensitivity = it })
        }
        Spacer(Modifier.height(10.dp))

        BeatToggle(tr("Mark on the timeline", "Marcar en la línea de tiempo"), mark) { mark = !mark }
        Spacer(Modifier.height(6.dp))
        BeatToggle(tr("Cut clips to the beat", "Cortar clips al ritmo"), cut) { cut = !cut }
        if (cut) {
            Spacer(Modifier.height(6.dp))
            if (visualSources.isEmpty()) BeatLabel(stringResource(R.string.beat_no_video_clips))
            else BeatPills {
                for (clip in visualSources) BeatTagPill(clip.shownName(), selected = clip.id in clipIds) {
                    chosenClips = if (clip.id in clipIds) clipIds - clip.id else clipIds + clip.id
                }
            }
            Spacer(Modifier.height(6.dp))
            BeatPills {
                BeatTagPill(tr("Start at shot changes", "Empezar en cambios de plano"), selected = atShots) { atShots = !atShots }
                BeatTagPill(tr("Repeat clips", "Repetir clips"), selected = loop) { loop = !loop }
            }
        }
        Spacer(Modifier.height(6.dp))
        BeatToggle(tr("Animate on every hit", "Animar con cada golpe"), animate) { animate = !animate }
        if (links.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            BeatLabel(stringResource(R.string.beat_linked))
            BeatPills {
                if (links.size > 3) BeatTagPill("Quitar las animaciones de ritmo (${links.size})  ×", selected = true) { state.unlinkAllBeatLinks(reference.id) }
                else for (record in links) {
                    val name = state.scene.layer(record.targetId)?.shownName() ?: "#${record.targetId}"
                    BeatTagPill("$name · ${propLabels[properties.indexOf(record.property).coerceAtLeast(0)]}  ×", selected = true) {
                        state.unlinkBeatLink(reference.id, record)
                    }
                }
            }
        }
        if (animate) {
            Spacer(Modifier.height(6.dp))
            BeatPills {
                BeatTagPill(tr("All clips", "Todos los clips"), selected = everyClip) { targetId = EveryClip }
                for (layer in targets) BeatTagPill(layer.shownName(), selected = layer.id == target?.id) { targetId = layer.id }
            }
            Spacer(Modifier.height(6.dp))
            BeatSegmentedRow(propLabels, selected = property, onSelect = { property = it })
            Spacer(Modifier.height(8.dp))
            BeatSliderRow(
                label = stringResource(R.string.beat_strength), valueText = "${(strength * 100).roundToInt()}%",
                value = ((strength - 0.1f) / 1.9f).coerceIn(0f, 1f), onChange = { strength = 0.1f + it * 1.9f },
            )
        }
        if (notice.isNotEmpty()) Text(notice, color = Am.OnDarkDim, fontSize = 12.sp)
    }, footer = {
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action(stringResource(R.string.cancel), Modifier.weight(1f), onClick = onClose)
            Action(
                label = if (building) stringResource(R.string.beat_building) else stringResource(R.string.apply),
                modifier = Modifier.weight(1.4f), primary = true, enabled = canApply, onClick = ::apply,
            )
        }
    })
}

@Composable
private fun BeatLabel(text: String) {
    Text(text, Modifier.padding(bottom = 5.dp), color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
}

@Composable
private fun BeatPills(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
private fun BeatToggle(label: String, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Am.Field).clickable(onClick = onToggle).padding(horizontal = 12.dp, vertical = 9.dp),
        Arrangement.SpaceBetween, Alignment.CenterVertically,
    ) {
        Text(label, color = Am.OnDark, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        PanelSwitch(on) { onToggle() }
    }
}

private const val EveryClip = -1L

private class RhythmProfile(val name: String, val kinds: Int, val sensitivity: Float, val strength: Float)

private val RhythmProfiles = listOf(
    RhythmProfile("Suave", 1, 0.3f, 0.35f),
    RhythmProfile("Equilibrado", 3, 0.5f, 0.6f),
    RhythmProfile("Intenso", 7, 0.75f, 1.1f),
)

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
