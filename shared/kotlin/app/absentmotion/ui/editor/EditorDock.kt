package app.absentmotion.ui.editor

import app.absentmotion.audio.soundUri
import app.absentmotion.editor.mainCuts
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.absentmotion.editor.EditorPanel
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.MultiSelect
import app.absentmotion.editor.addText
import app.absentmotion.model.Layer
import app.absentmotion.ui.theme.Am
import app.absentmotion.ui.theme.Presence
import app.absentmotion.ui.tutorial.tutorialGuard
import app.absentmotion.ui.tutorial.tutorialTarget

internal val DockHeight = 56.dp

private const val MEDIA_TAB = 1
private const val AUDIO_TAB = 2

/** Whether the lower area shows only the timeline, so the dock needs its own room under it. */
internal fun dockShown(state: EditorState): Boolean = state.selectedId == null && state.sourcePick == null && !state.addOpen &&
    !state.puppetOpen && !MultiSelect.active && state.drawing !is app.absentmotion.editor.PointMode &&
    !(state.settings.timelineDeckSwitch && state.timelineDeck != 0)

/** The visual clip under the playhead, a video before anything else. */
private fun EditorState.clipHere(): Layer? {
    val here = scene.layers.filter { it.kind != "audio" && it.kind != "camera" && sampleMs in it.startTime..it.endTime && it.node["lock"] == null }
    return here.firstOrNull { it.mediaFill?.video == true } ?: here.firstOrNull { it.mediaFill != null } ?: here.firstOrNull()
}

private class DockItem(val label: String, val icon: ImageVector, val tag: String? = null, val run: () -> Unit)

/** The bar with nothing selected. Each entry picks its own target, so nobody has to select first. */
@Composable
internal fun EditorDock(state: EditorState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(false) }
    var joins by remember { mutableStateOf<List<Pair<Long, Long>>>(emptyList()) }
    var animate by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var silences by remember { mutableStateOf<Layer?>(null) }
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun add(tab: Int) { state.playing = false; state.addTab = tab; state.addOpen = true }
    fun onClip(then: () -> Unit) {
        val clip = state.clipHere() ?: return say("Pon el cabezal sobre un clip")
        state.playing = false
        state.selectedId = clip.id
        then()
    }
    val items = listOf(
        DockItem("Añadir", ChromeIcons.Plus, "add") { state.playing = false; state.addOpen = true },
        DockItem("Editar", PanelIcons.Split) { onClip {} },
        DockItem("Audio", AudioIcons.Note) { add(AUDIO_TAB) },
        DockItem("Texto", ChromeIcons.TextTool) { state.playing = false; state.addText() },
        DockItem("Superponer", ChromeIcons.MediaTab) { add(MEDIA_TAB) },
        DockItem("Efectos", PanelIcons.Effects) { onClip { state.effectIndex = -1; state.panel = EditorPanel.Effects } },
        DockItem("Transiciones", ChromeIcons.Transition) {
            val cuts = state.scene.mainCuts()
            if (cuts.isEmpty()) say("Pon dos clips seguidos") else { state.playing = false; joins = cuts }
        },
        DockItem("Animar todo", ChromeIcons.Transition) {
            val clips = state.scene.layers.filter { it.kind != "audio" && it.mediaFill != null && it.node["lock"] == null }.map { it.id }.toSet()
            if (clips.isEmpty()) say("Añade un clip primero") else { state.playing = false; animate = clips }
        },
        DockItem("Subtítulos", ChromeIcons.Captions) { state.playing = false; state.captionsOpen = true },
        DockItem("Ritmo", AudioIcons.Beat) {
            val songs = state.scene.layers.filter { it.soundUri != null && !it.hidden }
            val song = songs.firstOrNull { state.sampleMs in it.startTime..it.endTime } ?: songs.firstOrNull()
            if (song == null) {
                say("Primero añade una canción")
                add(AUDIO_TAB)
            } else {
                state.playing = false
                state.selectedId = song.id
                state.beatLinkOpen = true
            }
        },
        DockItem("Silencios", PanelIcons.Split) {
            val here = state.clipHere()
            val video = here?.takeIf { it.mediaFill?.video == true && it.soundUri != null }
            if (video == null) say("Pon el cabezal sobre un video con sonido") else { state.playing = false; silences = video }
        },
        DockItem("Ajustes", ChromeIcons.Gear) { state.playing = false; settings = true },
    )
    Box(modifier.fillMaxWidth().height(DockHeight).background(Am.Panel)) {
        Row(Modifier.fillMaxHeight().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp)) {
            for (item in items) {
                val target = item.tag?.let { Modifier.tutorialTarget(it) } ?: Modifier
                Column(
                    target.width(62.dp).fillMaxHeight().tutorialGuard().clickable { item.run() },
                    Arrangement.Center, Alignment.CenterHorizontally,
                ) {
                    Icon(item.icon, null, Modifier.size(22.dp), tint = if (item.tag != null) Am.Accent else Am.OnDark)
                    Text(item.label, color = Am.OnDark, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
        Presence(settings) { ProjectSettingsPopup(state) { settings = false } }
    }
    silences?.let { SilenceDialog(state, it) { silences = null } }
    // From here a choice applies to every cut at once.
    if (joins.isNotEmpty()) TransitionSheet(state, joins) { joins = emptyList() }
    if (animate.isNotEmpty()) AnimationSheet(state, animate) { animate = emptySet() }
}
