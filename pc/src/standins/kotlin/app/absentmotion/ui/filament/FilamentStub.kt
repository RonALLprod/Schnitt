package app.absentmotion.ui.filament

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.absentmotion.model.Layer

/**
 * Desktop placeholder: the Filament 3D preview is Android-only, so the model
 * panel simply has no 3D preview on this platform (the model still renders
 * through the engine).
 */
@Composable
internal fun FilamentModelPreview(layer: Layer, modifier: Modifier = Modifier) {
    Box(modifier)
}
