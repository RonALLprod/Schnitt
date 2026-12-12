package app.absentmotion.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.absentmotion.editor.EditorState

/**
 * Desktop placeholder: the image library sheet loads thumbnails through
 * Coil's Android request builder, which has no desktop equivalent yet.
 */
@Composable
internal fun ImageLibrarySheet(state: EditorState, onClose: () -> Unit) {
    Box(Modifier)
}
