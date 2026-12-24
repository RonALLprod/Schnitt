package app.absentmotion.ui.editor

import app.absentmotion.editor.deleteSelected
import app.absentmotion.editor.duplicateSelected
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.horizontalScroll
import app.absentmotion.ui.theme.pressShape
import app.absentmotion.ui.adaptive.deskLayout
import app.absentmotion.ui.tutorial.tutorialTarget
import app.absentmotion.ui.tutorial.tutorialGuard
import app.absentmotion.model.finiteFloat
import app.absentmotion.platform.BackHandler
import androidx.annotation.StringRes
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import app.absentmotion.editor.KeyTarget
import app.absentmotion.editor.toggleKeyframe
import app.absentmotion.editor.openEasing
import app.absentmotion.editor.keyframedRefs
import app.absentmotion.editor.beatLinks
import app.absentmotion.editor.unlinkAllBeatLinks
import app.absentmotion.audio.gain
import app.absentmotion.model.PropRef
import app.absentmotion.model.contours
import app.absentmotion.model.ShapeCatalog
import app.absentmotion.model.isShapeTemplate
import app.absentmotion.ui.editor.panels.SpeedPanel
import app.absentmotion.model.formatColor
import app.absentmotion.ui.editor.panels.EasingPanel
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import app.absentmotion.editor.isPlainGroup
import app.absentmotion.editor.picksFrames
import app.absentmotion.model.addMasterInstance
import app.absentmotion.model.detachMasterInstance
import app.absentmotion.model.isMasterComponent
import app.absentmotion.model.isMasterInstance
import app.absentmotion.model.makeMasterComponent
import app.absentmotion.model.syncMasterComponent
import app.absentmotion.model.unmakeMasterComponent
import app.absentmotion.model.FrameRef
import app.absentmotion.model.formatFloats
import app.absentmotion.model.shownFrame
import app.absentmotion.model.speedable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import app.absentmotion.ai.aiMarks
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import app.absentmotion.ai.AiAction
import app.absentmotion.ai.reverseMark
import app.absentmotion.ui.editor.effects.AiProgressDialog
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import app.absentmotion.editor.EditorPanel
import app.absentmotion.editor.EditorState
import app.absentmotion.editor.KeypadRequest
import app.absentmotion.editor.editDrawing
import app.absentmotion.editor.paintOnLayer
import app.absentmotion.model.paintable
import app.absentmotion.model.Layer
import app.absentmotion.model.effects
import app.absentmotion.model.addEffect
import app.absentmotion.editor.requestPoints
import app.absentmotion.editor.canCrop
import android.widget.Toast
import kotlinx.coroutines.launch
import app.absentmotion.editor.screenshotFrame
import app.absentmotion.editor.canScreenshot
import app.absentmotion.editor.openCrop
import app.absentmotion.editor.moveClipEdges
import app.absentmotion.editor.split
import app.absentmotion.editor.stepBack
import app.absentmotion.editor.trimEnd
import app.absentmotion.editor.trimStart
import app.absentmotion.ui.editor.panels.BlendingPanel
import app.absentmotion.ui.editor.panels.BorderShadowPanel
import app.absentmotion.ui.editor.panels.CameraPanel
import app.absentmotion.ui.editor.panels.LightPanel
import app.absentmotion.ui.editor.panels.BorderShadowTabs
import app.absentmotion.ui.editor.panels.OpacityRef
import app.absentmotion.ui.editor.panels.borderShadowTarget
import app.absentmotion.ui.editor.panels.ColorFillPanel
import app.absentmotion.ui.editor.panels.EditShapePanel
import app.absentmotion.ui.editor.panels.ModelPanel
import app.absentmotion.ui.editor.panels.MoveTransformPanel
import app.absentmotion.ui.editor.panels.PanelDark
import app.absentmotion.ui.editor.panels.keypadChar
import app.absentmotion.ui.editor.panels.keypadOutside
import app.absentmotion.ui.editor.panels.keypadRange
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import app.absentmotion.ui.editor.panels.PanelGreen
import app.absentmotion.ui.editor.panels.PanelIcon
import app.absentmotion.ai.cutoutEdge
import app.absentmotion.ui.editor.panels.PanelShape
import app.absentmotion.ui.editor.panels.dimmed
import app.absentmotion.ui.editor.panels.formatPlain
import app.absentmotion.ui.editor.panels.px
import app.absentmotion.ui.editor.panels.MovePadGroup
import app.absentmotion.ui.editor.panels.MovePadState
import app.absentmotion.ui.editor.panels.Turn
import app.absentmotion.ui.editor.panels.movePadKeyTarget
import app.absentmotion.ui.editor.panels.turnFor
import app.absentmotion.ui.theme.Am
import app.absentmotion.ui.theme.animatedColor
import app.absentmotion.ui.theme.Presence
import app.absentmotion.ui.theme.Swap
import app.absentmotion.ui.theme.TilePress
import app.absentmotion.ui.theme.fadeBackground
import app.absentmotion.ui.theme.pressScale
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.LocalIndication
import androidx.compose.ui.res.stringResource
import app.absentmotion.R
import app.absentmotion.editor.markBeatsNote
import app.absentmotion.ui.HoldName

private class Quick(val label: String, val icon: ImageVector? = null, val glyph: String = "", val main: Boolean = false, val tag: String? = null, val run: () -> Unit)

/**
 * The one-thumb row of a selected clip. It only offers what makes sense now: cuts when the playhead
 * is on the clip, "bring it here" when it is not, rhythm first for music and speed first for video.
 */
@Composable
internal fun SmartBar(state: EditorState, layer: Layer?) {
    if (layer == null) return
    val inside by remember(state, layer.startTime, layer.endTime) { derivedStateOf { state.sampleMs in layer.startTime..layer.endTime } }
    val past by remember(state, layer.endTime) { derivedStateOf { state.sampleMs > layer.endTime } }
    val video = layer.mediaFill?.video == true
    val music = layer.kind == "audio"
    val actions = buildList {
        if (music) add(Quick("Ritmo", glyph = "♫", main = true) { state.playing = false; state.beatLinkOpen = true })
        if (inside) {
            add(Quick("Dividir", PanelIcons.Split, main = !music, tag = "tool_split") { state.split() })
            add(Quick("Borrar antes", PanelIcons.TrimLeft) { state.trimStart() })
            add(Quick("Borrar después", PanelIcons.TrimRight) { state.trimEnd() })
        } else {
            add(Quick("Traer aquí", if (past) ChromeIcons.SkipForward else ChromeIcons.SkipBack, main = true, tag = "tool_split") { state.moveClipEdges(past, false) })
            add(Quick("Estirar aquí", if (past) PanelIcons.TrimRight else PanelIcons.TrimLeft) { state.moveClipEdges(past, true) })
        }
        if (layer.speedable) add(Quick("Velocidad", PanelIcons.Speed) { state.panel = EditorPanel.Speed })
        if (music || video) add(Quick("Volumen", AudioIcons.Speaker, tag = "tool_volume") { state.volumeOpen = true })
        if (video) add(Quick("Ritmo", glyph = "♫") { state.playing = false; state.beatLinkOpen = true })
        add(Quick("Duplicar", glyph = "⧉") { state.duplicateSelected() })
        add(Quick("Eliminar", glyph = "✕") { state.deleteSelected() })
    }
    Row(Modifier.fillMaxWidth().height(137.px).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(10.px)) {
        for (action in actions) {
            val tint = if (action.main) Am.Accent else Am.OnDark
            val target = action.tag?.let { Modifier.tutorialTarget(it) } ?: Modifier
            Column(
                target.width(178.px).fillMaxHeight().clip(ToolShape).background(Am.Field).clickable { action.run() },
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                if (action.icon != null) Icon(action.icon, null, Modifier.size(20.dp), tint) else Text(action.glyph, color = tint, fontSize = 17.sp)
                Text(action.label, color = tint, fontSize = 10.sp, maxLines = 1)
            }
        }
    }
}
