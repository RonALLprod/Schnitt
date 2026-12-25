package app.absentmotion.ui.editor

import app.absentmotion.model.canAnimate
import app.absentmotion.editor.mainCuts
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.absentmotion.editor.EditorPanel
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.deleteSelected
import app.absentmotion.editor.duplicateSelected
import app.absentmotion.editor.inCache
import app.absentmotion.editor.keepCopy
import app.absentmotion.editor.moveClipEdges
import app.absentmotion.editor.split
import app.absentmotion.editor.trimEnd
import app.absentmotion.editor.trimStart
import app.absentmotion.media.mediaDeclaration
import app.absentmotion.model.Layer
import app.absentmotion.model.speedable
import app.absentmotion.model.effects
import app.absentmotion.model.withEffectsPasted
import app.absentmotion.model.withReplacedFill
import app.absentmotion.model.fittedEnd
import app.absentmotion.ai.meanSpeed
import app.absentmotion.ui.editor.panels.px
import app.absentmotion.ui.theme.Am
import app.absentmotion.ui.tutorial.tutorialTarget
import kotlinx.coroutines.launch

private class ClipAction(val label: String, val icon: ImageVector, val main: Boolean = false, val tag: String? = null, val run: () -> Unit)

/**
 * The named, one-thumb row of a selected clip. It only offers what makes sense now: cuts while the
 * playhead is on the clip, "bring it here" while it is not, rhythm first for music.
 */
@Composable
internal fun ClipBar(state: EditorState, layer: Layer?) {
    if (layer == null) return
    val before by remember(state, layer.startTime) { derivedStateOf { state.timeMs < layer.startTime } }
    val past by remember(state, layer.endTime) { derivedStateOf { state.sampleMs > layer.endTime } }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val id = state.selectedId
        val old = state.selected?.mediaFill?.uri
        if (uri != null && id != null && old != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            scope.launch {
                val picked = mediaDeclaration(context, uri) ?: return@launch
                val kept = state.keepCopy(context, picked)
                if (!inCache(context, kept.uri)) state.edit { scene ->
                    scene.update(id, state.sampleMs) {
                        val swapped = it.copy(node = it.node.withReplacedFill(old, kept))
                        if (!kept.type.startsWith("video/")) swapped
                        else swapped.withTimes(it.startTime, fittedEnd(it.startTime, it.endTime, kept.duration / 1000L, it.meanSpeed()))
                    }.withMedia(kept)
                }
            }
        }
    }
    var join by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    join?.let { (a, b) -> TransitionSheet(state, a, b) { join = null } }
    val cut = state.scene.mainCuts().let { cuts -> cuts.firstOrNull { it.first == layer.id } ?: cuts.firstOrNull { it.second == layer.id } }
    var animating by remember { mutableStateOf<Long?>(null) }
    animating?.let { AnimationSheet(state, it) { animating = null } }
    val video = layer.mediaFill?.video == true
    val music = layer.kind == "audio"
    val visual = !music && layer.mediaFill != null
    val rhythm = ClipAction("Ritmo", AudioIcons.Beat, main = music) { state.playing = false; state.beatLinkOpen = true }
    val actions = buildList {
        if (music) add(rhythm)
        if (!before && !past) {
            add(ClipAction("Dividir", PanelIcons.Split, main = !music, tag = "tool_split") { state.split() })
        } else {
            add(ClipAction("Traer aquí", if (past) ChromeIcons.SkipForward else ChromeIcons.SkipBack, main = true, tag = "tool_split") { state.moveClipEdges(past, false) })
            add(ClipAction("Estirar aquí", if (past) PanelIcons.TrimRight else PanelIcons.TrimLeft) { state.moveClipEdges(past, true) })
        }
        if (!music && layer.canAnimate) add(ClipAction("Animación", PanelIcons.Animate, tag = "animate") { state.playing = false; animating = layer.id })
        if (cut != null) add(ClipAction("Transición", ChromeIcons.Transition) { state.playing = false; join = cut })
        val others = state.scene.layers.filter { it.id != layer.id && it.node["mainTrack"] == "true" }.map { it.id }.toSet()
        if (layer.effects.isNotEmpty() && others.isNotEmpty()) add(ClipAction("Efectos a todos", PanelIcons.Effects) {
            // One undo step; every other clip of the main track gets a copy of this clip's effects.
            state.edit { it.withEffectsPasted(others, layer.effects) }
            android.widget.Toast.makeText(context, "Efectos aplicados a ${others.size} clips", android.widget.Toast.LENGTH_SHORT).show()
        })
        if (layer.speedable) add(ClipAction("Velocidad", PanelIcons.Speed) { state.panel = EditorPanel.Speed })
        if (!before && !past) {
            add(ClipAction("Borrar antes", PanelIcons.TrimLeft) { state.trimStart() })
            add(ClipAction("Borrar después", PanelIcons.TrimRight) { state.trimEnd() })
        }
        if (video && app.absentmotion.platform.PlatformFeatures.ai) add(ClipAction("Blur", PanelIcons.Blending) { state.playing = false; state.renderOpen = true })
        if (visual) add(ClipAction("Reemplazar", ChromeIcons.MediaTab) {
            state.playing = false
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        })
        if (music || video) add(ClipAction("Volumen", AudioIcons.Speaker, tag = "tool_volume") { state.volumeOpen = true })
        if (video) add(rhythm)
        add(ClipAction("Duplicar", ChromeIcons.Duplicate) { state.duplicateSelected() })
        add(ClipAction("Eliminar", ChromeIcons.Trash) { state.deleteSelected() })
    }
    Row(Modifier.fillMaxWidth().height(125.px).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.px)) {
        for (action in actions) {
            val tint = if (action.main) Am.Accent else Am.OnDark
            val target = action.tag?.let { Modifier.tutorialTarget(it) } ?: Modifier
            Column(
                target.width(220.px).fillMaxHeight().clip(RoundedCornerShape(4.dp)).background(Am.Field).clickable { action.run() },
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Icon(action.icon, null, Modifier.size(19.dp), tint = tint)
                Text(action.label, color = tint, fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}
