package app.absentmotion.ui.editor

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.absentmotion.ai.layerAudibleSpans
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.keepSpans
import app.absentmotion.model.Layer
import app.absentmotion.ui.theme.Am
import app.absentmotion.ui.tr
import kotlinx.coroutines.CancellationException

/** Shows what silence removal would do to one clip before anything changes. */
@Composable
internal fun SilenceDialog(state: EditorState, clip: Layer, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var spans by remember(clip.id) { mutableStateOf<List<Pair<Int, Int>>?>(null) }
    var problem by remember(clip.id) { mutableStateOf("") }
    val scene = remember(clip.id) { state.scene }
    LaunchedEffect(clip.id) {
        try {
            spans = layerAudibleSpans(context, scene, clip.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = e.message ?: tr("Could not read the audio", "No se pudo leer el audio")
        }
    }
    val found = spans
    val removed = if (found == null) 0 else clip.endTime - clip.startTime + 1 - found.sumOf { it.second }
    val text = when {
        problem.isNotEmpty() -> problem
        found == null -> tr("Listening…", "Escuchando…")
        found.isEmpty() -> tr("The clip is all silence", "El clip es todo silencio")
        removed <= 0 -> tr("No pauses of half a second or more", "No hay pausas de medio segundo o más")
        else -> {
            val seconds = "%.1f".format(removed / 1000f)
            tr("Removes $seconds s and leaves ${found.size} pieces.", "Quita $seconds s y deja ${found.size} trozos.")
        }
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = Am.Panel,
        title = { Text(tr("Cut silences", "Cortar silencios"), color = Am.OnDark) },
        text = { Text(text, color = Am.OnDarkDim) },
        confirmButton = {
            TextButton(
                enabled = !found.isNullOrEmpty() && removed > 0,
                // The project may have changed while listening; the clip must still be the same length.
                onClick = {
                    if (state.scene == scene && found != null) state.keepSpans(clip.id, found)
                    onClose()
                },
            ) { Text(tr("Cut", "Cortar"), color = Am.Accent) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancel", "Cancelar"), color = Am.OnDark) } },
    )
}
