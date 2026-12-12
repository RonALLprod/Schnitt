package app.absentmotion.ui.home

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.absentmotion.R
import app.absentmotion.library.AppSettings

/**
 * Desktop placeholders: TikTok sign-in/upload flows are built on Android
 * browser/custom-tab APIs and have no desktop equivalent yet.
 */
@Composable
internal fun TikTokScreen(onClose: () -> Unit, onImportXml: (Uri) -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.tools_tiktok)) },
        text = { Text(stringResource(R.string.tools_tiktok_about)) },
        confirmButton = {},
        dismissButton = {},
    )
}

@Composable
internal fun TikTokUploadScreen(settings: AppSettings, onClose: () -> Unit) {
    Box(androidx.compose.ui.Modifier)
}
