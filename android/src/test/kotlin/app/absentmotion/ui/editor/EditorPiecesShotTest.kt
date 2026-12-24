package app.absentmotion.ui.editor

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.absentmotion.editor.EditorState
import app.absentmotion.engine.EngineThread
import app.absentmotion.library.AppSettings
import app.absentmotion.library.ProjectSaver
import app.absentmotion.library.ProjectStore
import app.absentmotion.library.Recovery
import app.absentmotion.sceneOf
import app.absentmotion.shapeLayer
import app.absentmotion.ui.theme.Am
import app.absentmotion.ui.theme.Palette
import app.absentmotion.ui.theme.UiFontTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** Renders the phone editor's top bar, timeline, clip bar and dock, and checks their entries. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h891dp-xhdpi")
class EditorPiecesShotTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        Am.palette = Palette.Schnitt
    }

    private fun state(selected: Long?): EditorState {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = ProjectStore(context)
        fun clip(id: Long, label: String, start: Int, end: Int, main: Boolean = true, kind: String = "shape") =
            shapeLayer(kind = kind, attrs = buildMap { put("label", label); if (main) put("mainTrack", "true") }, id = id, start = start, end = end).node
        val scene = sceneOf(
            clip(1, "Toma 1", 0, 999), clip(2, "Toma 2", 1000, 1999), clip(3, "Toma 3", 2000, 2999),
            clip(4, "Título", 300, 1500, main = false), clip(5, "Canción", 0, 2999, main = false, kind = "audio"),
            width = 1080, height = 1920, fps = 30,
        )
        val saver = ProjectSaver("pieces", store, Recovery(File(context.cacheDir, "recovery-pieces").apply { mkdirs() }), failed = {})
        val state = EditorState(
            projectId = "pieces", initial = scene, store = store,
            engine = EngineThread(background = Am.PreviewBg.toArgb(), context = context.applicationContext),
            settings = AppSettings(context), saver = saver, lookOnly = true,
        )
        state.selectedId = selected
        return state
    }

    private fun show(name: String, selected: Long?) {
        val state = state(selected)
        composeRule.setContent {
            UiFontTheme(null) {
                Column(Modifier.fillMaxSize().background(Am.TimelineBg)) {
                    EditorTopBar(state, {}, Modifier.fillMaxWidth().height(42.dp))
                    Timeline(state, Modifier.fillMaxWidth().height(260.dp))
                    if (selected == null) EditorDock(state) else Column(Modifier.background(Am.Panel).padding(12.dp)) { ClipBar(state, state.selected) }
                }
            }
        }
        composeRule.waitForIdle()
        val dir = File(System.getenv("SCHNITT_SCREENSHOT_DIR") ?: "build/capturas").apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use {
            composeRule.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun nothingSelected() {
        show("editor-barra-inferior", null)
        for (label in listOf("Añadir", "Editar", "Audio", "Texto", "Superponer", "Efectos")) composeRule.onNodeWithText(label).assertExists()
    }

    @Test fun clipSelected() {
        show("editor-barra-clip", 1L)
        for (label in listOf("Dividir", "Borrar antes", "Borrar después", "Duplicar")) composeRule.onNodeWithText(label).assertExists()
    }
}
