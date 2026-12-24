package app.absentmotion.ui.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import app.absentmotion.audio.BeatAnalysis
import app.absentmotion.audio.BeatBand
import app.absentmotion.audio.BeatHit
import app.absentmotion.audio.BeatMode
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.analyzeLayerBeats
import app.absentmotion.editor.applyMontage
import app.absentmotion.editor.closeGaps
import app.absentmotion.editor.cutVideoAfterPlayhead
import app.absentmotion.editor.cutVideoBeforePlayhead
import app.absentmotion.editor.detectShots
import app.absentmotion.editor.montageClips
import app.absentmotion.editor.splitByShots
import app.absentmotion.audio.soundUri
import app.absentmotion.model.Layer
import app.absentmotion.model.shownName
import app.absentmotion.ui.theme.Am
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Songs the edit can follow: audio layers first, then any video that carries sound. */
private fun EditorState.audioSources(): List<Layer> =
    scene.layers.filter { it.soundUri != null && !it.hidden }

/**
 * "Edit" mode: one place for the whole beat-synced edit. Cuts fall on the chosen drum
 * hits; in shot mode every piece also starts exactly where a shot starts. Clips stay
 * magnetic (no gaps), and the tools below keep them that way after hand edits.
 */
@Composable
internal fun EditModeSheet(state: EditorState, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sources = remember(state.scene) { state.audioSources() }
    var songId by remember { mutableStateOf(state.selected?.takeIf { it.soundUri != null }?.id ?: sources.firstOrNull()?.id) }
    val song = sources.firstOrNull { it.id == songId } ?: sources.firstOrNull()
    var analysis by remember(song?.id) { mutableStateOf<BeatAnalysis?>(null) }
    var error by remember(song?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(song?.id) {
        analysis = null
        error = null
        val source = song ?: return@LaunchedEffect
        val result = runCatching { analyzeLayerBeats(context, state.scene, source) }
        (result.exceptionOrNull() as? CancellationException)?.let { throw it }
        analysis = result.getOrNull()
        if (result.isFailure) error = "No se pudo leer el ritmo de esa canción"
    }
    var byShots by remember { mutableStateOf(true) }
    var drums by remember { mutableIntStateOf(3) }
    var sensitivity by remember { mutableFloatStateOf(0.5f) }
    var every by remember { mutableIntStateOf(1) }
    var minPiece by remember { mutableIntStateOf(200) }
    var loop by remember { mutableStateOf(false) }
    var shuffle by remember { mutableStateOf(false) }
    var advanced by remember { mutableStateOf(false) }
    var markers by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    // Bits of [drums]: 808 / kick, snare, hi-hat.
    val chosen = (0..2).filter { drums and (1 shl it) != 0 }
    var hits by remember { mutableStateOf<List<BeatHit>>(emptyList()) }
    LaunchedEffect(analysis, drums, sensitivity) {
        val ready = analysis
        if (ready == null || chosen.isEmpty()) { hits = emptyList(); return@LaunchedEffect }
        delay(120)
        hits = withContext(Dispatchers.Default) { chosen.flatMap { if (it == 2) ready.pick(BeatBand.High, BeatMode.Hits, sensitivity) else ready.drums(it == 1, sensitivity) }.sortedBy { it.atMs } }
    }
    val clipCount = remember(state.scene, song?.id) { state.scene.montageClips(song?.id ?: -1L).size }
    val status = when {
        song == null -> ""
        analysis == null && error == null -> "Leyendo audio…"
        hits.isEmpty() -> "Sin golpes"
        else -> "${hits.size} golpes · $clipCount clips"
    }

    suspend fun shotsOfAll(): Map<Long, List<Int>> = withContext(Dispatchers.IO) {
        // Several clips at once, capped so the phone does not run out of video decoders.
        val decoders = Semaphore(4)
        state.scene.montageClips(song?.id ?: -1L).map { clip -> async { decoders.withPermit { clip.id to detectShots(context, clip) } } }.awaitAll().toMap()
    }

    BeatSheetShell(onClose, content = {
        BeatSheetHeader(title = "Beat Sync", subtitle = song?.shownName() ?: "Selecciona audio de la línea de tiempo", status = status, onClose = onClose)
        Spacer(Modifier.height(10.dp))
        BeatWaveformPreview(analysis, hits, error, height = 58.dp)
        if (sources.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text("Fuente de audio", color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                sources.forEach { s -> BeatTagPill(s.shownName(), selected = s.id == song?.id) { songId = s.id } }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Cómo se corta", color = Am.OnDark, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BeatTagPill("Ritmo + planos", selected = byShots) { byShots = true }
            BeatTagPill("Solo ritmo", selected = !byShots) { byShots = false }
        }
        Text(
            if (byShots) "Cada corte cae en un golpe y el clip nuevo empieza justo donde empieza su plano."
            else "Cada corte cae en un golpe; los clips siguen donde se quedaron.",
            color = Am.OnDarkDim, fontSize = 12.sp,
        )
        Spacer(Modifier.height(12.dp))
        Text("Golpes", color = Am.OnDark, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Bombo", "Caja", "Platos").forEachIndexed { i, name ->
                BeatTagPill(name, selected = drums and (1 shl i) != 0) { drums = drums xor (1 shl i) }
            }
        }
        Spacer(Modifier.height(8.dp))
        BeatSliderRow(label = "Sensibilidad", valueText = "${(sensitivity * 100).roundToInt()}%", value = sensitivity, onChange = { sensitivity = it })
        Spacer(Modifier.height(10.dp))
        BeatTagPill("Más opciones", selected = advanced) { advanced = !advanced }
        if (advanced) {
            Spacer(Modifier.height(8.dp))
            Text("Cadencia y orden", color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 2, 4).forEach { n -> BeatTagPill(if (n == 1) "Cada golpe" else "Cada $n golpes", selected = every == n) { every = n } }
                listOf(120, 200, 350, 500).forEach { ms -> BeatTagPill("Mín. $ms ms", selected = minPiece == ms) { minPiece = ms } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BeatTagPill("Repetir clips", selected = loop) { loop = !loop }
                BeatTagPill("Orden aleatorio", selected = shuffle) { shuffle = !shuffle }
            }
            Spacer(Modifier.height(10.dp))
            Text("Herramientas", color = Am.OnDarkDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BeatTagPill("Dividir por planos", selected = false) {
                    if (busy.isEmpty()) scope.launch {
                        busy = "Detectando planos…"
                        val shots = shotsOfAll()
                        val made = state.splitByShots(shots, minPiece)
                        busy = ""
                        if (made > 0) {
                            state.closeGaps(song?.id ?: -1L)
                            onClose()
                        } else notice = "No encontré cambios de plano en los clips"
                    }
                }
                BeatTagPill("Cerrar huecos", selected = false) {
                    notice = if (state.closeGaps(song?.id ?: -1L)) "Clips juntos, sin huecos" else "No hay huecos que cerrar"
                }
                BeatTagPill("Cortar lo anterior", selected = false) {
                    if (busy.isEmpty() && state.cutVideoBeforePlayhead(song?.id ?: -1L)) onClose() else notice = "Pon el cabezal sobre un clip"
                }
                BeatTagPill("Cortar lo posterior", selected = false) {
                    if (busy.isEmpty() && state.cutVideoAfterPlayhead(song?.id ?: -1L)) onClose() else notice = "Pon el cabezal sobre un clip"
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        BeatTagPill("Añadir marcadores de ritmo", selected = markers) { markers = !markers }
        if (busy.isNotEmpty()) Text(busy, color = Am.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        if (notice.isNotEmpty()) Text(notice, color = Am.OnDarkDim, fontSize = 12.sp)
    }, footer = {
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Cancelar", Modifier.weight(1f), onClick = onClose)
            Action(
                label = if (busy.isNotEmpty()) "Trabajando…" else "Crear montaje",
                modifier = Modifier.weight(1.4f),
                primary = true,
                enabled = song != null && hits.size >= 2 && clipCount > 0 && busy.isEmpty(),
            ) {
                val source = song ?: return@Action
                scope.launch {
                    busy = "Detectando planos…"
                    val shots = shotsOfAll()
                    busy = "Montando…"
                    val made = state.applyMontage(
                        source.id, listOf(hits.map { it.atMs.roundToInt() }), shots, every, loop,
                        if (shuffle) kotlin.random.Random.nextInt(1, Int.MAX_VALUE) else 0, aligned = byShots, minPieceMs = minPiece,
                    )
                    if (markers) {
                        val marks = sceneMarks(hits.map { it.atMs.roundToInt() }, source.startTime, source.endTime)
                        if (marks.isNotEmpty()) state.edit { it.withBookmarks(marks, beat = true) }
                    }
                    busy = ""
                    if (made > 0) onClose() else notice = "Sin cortes: añade clips más largos, baja el mínimo o sube la sensibilidad"
                }
            }
        }
    })
}
