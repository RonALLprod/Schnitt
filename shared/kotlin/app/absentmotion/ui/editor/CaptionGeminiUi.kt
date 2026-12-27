package app.absentmotion.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.absentmotion.R
import app.absentmotion.ai.GeminiKey
import app.absentmotion.ai.GeminiConfig
import app.absentmotion.ui.theme.Am

/** Gemini-only transcription setup. Model and prompts are stored on this device. */
@Composable
internal fun GeminiOptions(lyrics: String, onLyrics: (String) -> Unit) {
    val context = LocalContext.current
    var key by remember { mutableStateOf(GeminiKey.get(context)) }
    var model by remember { mutableStateOf(GeminiConfig.model(context)) }
    var prompt by remember { mutableStateOf(GeminiConfig.prompt(context)) }
    var alignPrompt by remember { mutableStateOf(GeminiConfig.alignTemplate(context)) }
    val cardShape = RoundedCornerShape(14.dp)
    val insetShape = RoundedCornerShape(10.dp)

    Column(
        Modifier.fillMaxWidth().padding(top = 16.dp)
            .clip(cardShape).background(Am.PanelInset)
            .border(1.dp, Am.Line, cardShape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Gemini", color = Am.OnDark, fontSize = 16.sp, fontWeight = FontWeight.Bold)

        Column(
            Modifier.fillMaxWidth().clip(insetShape).background(Am.Panel)
                .border(1.dp, Am.Line, insetShape).padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(R.string.caption_gemini_privacy),
                color = Am.OnDarkDim,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            )
        }

        GeminiField(key, stringResource(R.string.caption_gemini_key), secret = true) {
            key = it
            GeminiKey.set(context, it)
        }
        GeminiField(model, stringResource(R.string.caption_gemini_model), secret = false, singleLine = true) {
            model = it
            GeminiConfig.setModel(context, it)
        }
        GeminiField(prompt, stringResource(R.string.caption_gemini_prompt), secret = false) {
            prompt = it
            GeminiConfig.setPrompt(context, it)
        }
        GeminiField(alignPrompt, stringResource(R.string.caption_gemini_align_prompt), secret = false) {
            alignPrompt = it
            GeminiConfig.setAlignPrompt(context, it)
        }
        GeminiField(lyrics, stringResource(R.string.caption_gemini_lyrics), secret = false, onChange = onLyrics)

        Column(
            Modifier.fillMaxWidth().clip(insetShape).background(Am.Panel)
                .border(1.dp, Am.Line, insetShape).padding(11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                stringResource(R.string.caption_gemini_prompt_help),
                color = Am.OnDarkDim,
                fontSize = 11.sp,
                lineHeight = 16.sp,
            )
        }
    }
}

@Composable
private fun GeminiField(value: String, hint: String, secret: Boolean, singleLine: Boolean = secret, onChange: (String) -> Unit) {
    val shape = RoundedCornerShape(9.dp)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(hint, color = Am.OnDark, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        BasicTextField(
            value, onChange,
            Modifier.fillMaxWidth().clip(shape).background(Am.Field).border(1.dp, Am.Line, shape)
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .heightIn(min = if (singleLine) 20.dp else 80.dp, max = if (singleLine) 44.dp else 180.dp),
            textStyle = TextStyle(color = Am.OnDark, fontSize = 13.sp, lineHeight = 19.sp),
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else 6,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            cursorBrush = SolidColor(Am.Accent),
        )
    }
}

/** Fine timing for one caption, and its words: tap a word to start a new caption there. */
@Composable
internal fun CaptionTools(text: String, onNudge: (start: Boolean, byMs: Int) -> Unit, onSplitAt: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            text.trim().split(Regex("\\s+")).forEachIndexed { i, word -> CaptionChip(word) { if (i > 0) onSplitAt(i) } }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            val starts = stringResource(R.string.caption_start)
            val ends = stringResource(R.string.caption_end)
            CaptionChip("$starts −0,1") { onNudge(true, -100) }
            CaptionChip("$starts +0,1") { onNudge(true, 100) }
            CaptionChip("$ends −0,1") { onNudge(false, -100) }
            CaptionChip("$ends +0,1") { onNudge(false, 100) }
        }
    }
}

/** Shown once there is a Gemini key. */
@Composable
internal fun TranslateRow(busy: Boolean, error: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    if (GeminiKey.get(context).isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(stringResource(if (busy) R.string.caption_translating else R.string.caption_translate), color = Am.OnDarkDim, fontSize = 12.sp)
            // Each language is named in itself; the value is what Gemini is asked for.
            for ((name, language) in listOf("Español" to "español", "English" to "inglés", "Português" to "portugués", "Français" to "francés")) {
                CaptionChip(name) { if (!busy) onPick(language) }
            }
        }
        if (error.isNotEmpty()) Text(error, color = Am.Warning, fontSize = 11.sp)
    }
}

@Composable
private fun CaptionChip(label: String, onClick: () -> Unit) {
    Text(
        label,
        Modifier.clip(RoundedCornerShape(6.dp)).background(Am.PanelInset).clickable(onClick = onClick).padding(horizontal = 9.dp, vertical = 6.dp),
        color = Am.OnDark, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
    )
}
