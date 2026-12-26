package app.absentmotion.ui.editor

import app.absentmotion.ui.tr
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.absentmotion.Feature
import app.absentmotion.Tier
import app.absentmotion.ai.AiAction
import app.absentmotion.ai.AiKind
import app.absentmotion.ai.AiTools
import app.absentmotion.ai.aiMarks
import app.absentmotion.ai.smoothPlan
import app.absentmotion.ai.smoothSource
import app.absentmotion.ai.withoutAiMark
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.setVideoSpeed
import app.absentmotion.export.FrameInterpolation
import app.absentmotion.export.MotionBlur
import app.absentmotion.export.SmoothLevel
import app.absentmotion.export.Smoothing
import app.absentmotion.model.Layer
import app.absentmotion.model.VideoTiming
import app.absentmotion.model.shownName
import app.absentmotion.ui.theme.Am
import kotlin.math.roundToInt

private val SlowSpeeds = listOf(1f, 0.5f, 0.25f, 0.1f, 0.05f)

/**
 * "Render": bakes motion blur and slow motion into the clip in one go and swaps the clip
 * for the rendered video, keeping the original so it can be restored. Slow motion has
 * three qualities: plain frames, optical flow (CapCut style) and the best flow / AI.
 */
@Composable
internal fun RenderSheet(state: EditorState, layer: Layer, ai: AiTools, onClose: () -> Unit) {
    val hasAi = Tier.has(Feature.AiSmooth)
    var quality by remember(layer.id) { mutableIntStateOf(1) }
    var blur by remember(layer.id) { mutableIntStateOf(MotionBlur.entries.indexOf(MotionBlur.Off)) }
    var blurStrength by remember(layer.id) { mutableFloatStateOf(4f) }
    var cinematic by remember(layer.id) { mutableStateOf(false) }
    val rendered = layer.aiMarks.any { it.kind == AiKind.Smooth }
    val speed = remember(layer) { VideoTiming(layer).speed(0.0) }
    val smoothing = when (quality) {
        0 -> Smoothing(FrameInterpolation.Off, SmoothLevel.Medium, MotionBlur.entries[blur], blurStrength, cinematic)
        1 -> Smoothing(FrameInterpolation.Flow, SmoothLevel.Medium, MotionBlur.entries[blur], blurStrength, cinematic)
        2 -> Smoothing(FrameInterpolation.Flow, SmoothLevel.High, MotionBlur.entries[blur], blurStrength, cinematic)
        else -> Smoothing(FrameInterpolation.Ai, SmoothLevel.High, MotionBlur.entries[blur], blurStrength, cinematic)
    }
    val previous = layer.aiMarks.firstOrNull { it.kind == AiKind.Smooth }
    val media = previous?.media ?: layer.mediaFill?.uri?.let(state.scene::media)
    val plan = media?.let { smoothPlan(layer.smoothSource(previous), it, state.scene.fps, smoothing) }
    val note = when {
        media == null -> "No encuentro el video de este clip"
        plan == null -> "Con estos ajustes no hay nada que renderizar: elige un blur o una cámara lenta"
        else -> "${plan.frames} fotogramas a ${plan.fps} fps · ${plan.width}×${plan.height} · ~${plan.bytes / 1_000_000 + 1} MB"
    }
    BeatSheetShell(onClose, content = {
        BeatSheetHeader(
            title = tr("Render clip", "Render del clip"),
            subtitle = layer.shownName(),
            status = if (rendered) "Ya renderizado" else "",
            onClose = onClose,
        )
        Spacer(Modifier.height(10.dp))
        Text(tr("Slow motion", "Cámara lenta"), color = Am.OnDark, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SlowSpeeds.forEach { s ->
                BeatTagPill(if (s == 1f) "Normal" else "${(s * 100).roundToInt()}%", selected = kotlin.math.abs(speed - s) < 0.01f) { state.setVideoSpeed(s, layer) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(tr("Quality of new frames", "Calidad de los fotogramas nuevos"), color = Am.OnDark, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BeatTagPill("Normal", selected = quality == 0) { quality = 0 }
            BeatTagPill("Mejor · optical flow", selected = quality == 1) { quality = 1 }
            BeatTagPill("Máxima", selected = quality == 2) { quality = 2 }
            if (hasAi) BeatTagPill("IA", selected = quality == 3) { quality = 3 }
        }
        Text(
            when (quality) {
                0 -> "Repite fotogramas: rápido, ideal si solo quieres el blur."
                1 -> "Crea los fotogramas intermedios con optical flow, como CapCut."
                2 -> "Más detalle en bordes y movimientos rápidos; tarda más."
                else -> "Interpolación con red neuronal; la más suave y la más lenta."
            },
            color = Am.OnDarkDim, fontSize = 12.sp,
        )
        Spacer(Modifier.height(10.dp))
        Text(tr("Motion blur (optional)", "Desenfoque de movimiento (opcional)"), color = Am.OnDark, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MotionBlur.entries.forEachIndexed { i, level -> BeatTagPill(stringResource(level.label), selected = blur == i) { blur = i } }
        }
        if (blur != MotionBlur.entries.indexOf(MotionBlur.Off)) {
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BeatTagPill("Estela nítida", selected = !cinematic) { cinematic = false }
                BeatTagPill("Cinemático", selected = cinematic) { cinematic = true }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(tr("Trail strength", "Intensidad del rastro"), color = Am.OnDark, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text("${(blurStrength * 10).roundToInt() / 10f}×", color = Am.OnDark, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            Slider(
                value = blurStrength,
                onValueChange = { blurStrength = it },
                valueRange = 0.25f..12f,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("0.25×", color = Am.OnDarkDim, fontSize = 11.sp)
                Text("12×", color = Am.OnDarkDim, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(note, color = if (plan == null) Am.Warning else Am.OnDarkDim, fontSize = 12.sp)
        if (rendered) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BeatTagPill("Volver al original", selected = false) {
                    state.edit { it.withoutAiMark(layer.id, AiKind.Smooth) }
                    onClose()
                }
            }
        }
    }, footer = {
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Cancelar", Modifier.weight(1f), onClick = onClose)
            Action("Renderizar y reemplazar", Modifier.weight(1.6f), primary = true, enabled = plan != null && ai.running == null) {
                ai.smoothing = smoothing
                ai.apply(AiAction.Smooth, confirmed = true, target = layer.id)
                onClose()
            }
        }
    })
}
