package app.absentmotion.ui.editor

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.absentmotion.R
import app.absentmotion.ai.AiModel
import app.absentmotion.audio.Stems
import app.absentmotion.audio.soundUri
import app.absentmotion.editor.EditorState
import app.absentmotion.ui.home.DialogPill
import app.absentmotion.ui.theme.Am
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Splits the selected audio layer into stems; only the stems the app can really produce are selectable. */
@Composable
internal fun SplitAudioSheet(state: EditorState, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Audio layers keep their sound in node["src"]; video layers in mediaFill.
    val uri = state.selected?.soundUri
    var picked by remember { mutableStateOf(setOf(Stems.Stem.Vocals)) }
    var installed by remember { mutableStateOf(Stems.modelInstalled(context)) }
    var busy by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var problem by remember { mutableStateOf<String?>(null) }
    val working = busy || downloading

    fun download() {
        if (working) return
        downloading = true
        problem = null
        progress = 0f
        job = scope.launch {
            try {
                AiModel.StemModel.download(context) { progress = it }
                installed = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem = e.message ?: context.getString(R.string.ai_model_download_failed)
            } finally {
                downloading = false
                progress = 0f
                job = null
            }
        }
    }

    fun split() {
        if (picked.isEmpty() || working) return
        if (uri == null) {
            problem = context.getString(R.string.ai_select_audio_layer)
            return
        }
        busy = true
        problem = null
        progress = 0f
        job = scope.launch {
            try {
                val files = withContext(Dispatchers.IO) {
                    Stems.split(context, uri, picked, File(context.cacheDir, "stems")) { progress = it }
                }
                state.addingMedia = true
                try {
                    // video stays null so the WAVs take the audio branch, not the image one.
                    for (file in files.values) state.addPicked(context, Uri.fromFile(file), alwaysCopy = true, mime = "audio/wav")
                } finally {
                    state.addingMedia = false
                }
                onClose()
            } catch (e: CancellationException) {
                problem = context.getString(R.string.ai_cancelled)
            } catch (e: Exception) {
                problem = e.message ?: context.getString(R.string.split_audio_failed)
            } finally {
                busy = false
                progress = 0f
                job = null
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!working) onClose() },
        title = { Text(stringResource(R.string.split_audio), color = Am.Navy) },
        text = {
            Column {
                Stems.Stem.entries.forEach { stem ->
                    val available = stem in Stems.available
                    Row(
                        Modifier.fillMaxWidth().height(38.dp)
                            .clickable(enabled = available && !working) { picked = if (stem in picked) picked - stem else picked + stem },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = stem in picked, onCheckedChange = null, enabled = available)
                        Text(stringResource(stem.label), color = if (available) Am.Navy else Am.HomeDim, fontSize = 14.sp)
                    }
                }
                if (!installed) Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.ai_download_once, formatBytes(Stems.modelBytes())),
                        Modifier.weight(1f), color = Am.HomeDim, fontSize = 12.sp, lineHeight = 16.sp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.update_download),
                        Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = !working) { download() }
                            .background(Am.Accent).padding(horizontal = 10.dp, vertical = 5.dp),
                        color = Am.OnAccent, fontSize = 12.sp,
                    )
                }
                Text(stringResource(R.string.split_audio_model_note), Modifier.padding(top = 6.dp), color = Am.HomeDim, fontSize = 12.sp, lineHeight = 16.sp)
                if (working) LinearProgressIndicator(
                    progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(3.dp)), color = Am.Accent,
                )
                problem?.let { Text(it, Modifier.padding(top = 8.dp), color = Am.Accent, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            DialogPill(stringResource(R.string.split_audio_start), primary = !working) { split() }
        },
        dismissButton = {
            DialogPill(stringResource(R.string.cancel), primary = false) {
                if (working) job?.cancel() else onClose()
            }
        },
        containerColor = Am.Card,
    )
}

private fun formatBytes(bytes: Long): String =
    if (bytes < 1L shl 30) "%.0f MB".format(bytes / 1048576.0) else "%.1f GB".format(bytes / 1073741824.0)
