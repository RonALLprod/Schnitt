package app.absentmotion.ai

import android.content.Context
import app.absentmotion.audio.OfflineMix
import app.absentmotion.audio.Resampler
import app.absentmotion.model.Scene
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Captions from Google's Gemini API with the person's own key. The chosen audio leaves the device. */
internal object GeminiKey {
    private fun prefs(context: Context) = context.getSharedPreferences("gemini", Context.MODE_PRIVATE)
    fun get(context: Context): String = prefs(context).getString("key", "").orEmpty()
    fun set(context: Context, value: String) { prefs(context).edit().putString("key", value.trim()).apply() }
}

internal object GeminiConfig {
    private fun prefs(context: Context) = context.getSharedPreferences("gemini", Context.MODE_PRIVATE)
    fun model(context: Context): String = prefs(context).getString("model", DEFAULT_MODEL).orEmpty().trim().ifBlank { DEFAULT_MODEL }
    fun setModel(context: Context, value: String) { prefs(context).edit().putString("model", value.trim()).apply() }
    fun prompt(context: Context): String = prefs(context).getString("prompt", DEFAULT_TRANSCRIBE_PROMPT).orEmpty().ifBlank { DEFAULT_TRANSCRIBE_PROMPT }
    fun setPrompt(context: Context, value: String) { prefs(context).edit().putString("prompt", value).apply() }
    fun alignTemplate(context: Context): String = prefs(context).getString("align_prompt", DEFAULT_ALIGN_PROMPT).orEmpty().ifBlank { DEFAULT_ALIGN_PROMPT }
    fun alignPrompt(context: Context, lyrics: String): String {
        val count = lyrics.trim().split(Regex("\\s+")).size
        return alignTemplate(context).replace("{{word_count}}", count.toString()).replace("{{lyrics}}", lyrics)
    }
    fun setAlignPrompt(context: Context, value: String) { prefs(context).edit().putString("align_prompt", value).apply() }

    private const val DEFAULT_MODEL = "gemini-3.8-flash"
    private const val DEFAULT_TRANSCRIBE_PROMPT = "Transcribe el audio completo palabra por palabra, en su idioma original, sin traducir ni inventar. Puede ser música con rap, melodías y ad-libs. Devuelve cada palabra con text, start y end en segundos con tres decimales desde el inicio del archivo."
    private const val DEFAULT_ALIGN_PROMPT = "Haz alineación forzada de esta letra con el audio. No transcribas ni cambies el texto. Divide la letra solo por espacios: hay {{word_count}} palabras. Devuelve un objeto por palabra con i (desde 0), start y end en segundos con tres decimales, según lo que se oye y sin repartir por igual. Si una palabra no se oye, usa start -1 y end -1.\n\nLETRA:\n{{lyrics}}"
}

private const val GEMINI_HOST = "https://generativelanguage.googleapis.com"

/** Without [lyrics] Gemini transcribes; with them it only finds when each given word is heard. */
internal suspend fun geminiWords(context: Context, scene: Scene, layerIds: Collection<Long>, lyrics: String, progress: (Float) -> Unit): List<Word> {
    val key = GeminiKey.get(context).ifEmpty { error("Falta la API key de Gemini") }
    val model = GeminiConfig.model(context)
    val input = scene.captionInput(layerIds)
    val windows = captionWindows(input.startMs, input.endMs)
    check(lyrics.isBlank() || windows.size == 1) { "Para sincronizar una letra, elige un audio de 10 minutos o menos" }
    val mix = withContext(Dispatchers.IO) { OfflineMix.of(context, input.scene, Resampler.ULTRA) } ?: error("El audio elegido no tiene sonido")
    return try {
        withContext(Dispatchers.IO) {
            windows.flatMapIndexed { k, (from, to) ->
                val pcm = speechPcm(mix, from, to) { progress((k + 0.3f * it) / windows.size) }
                ensureActive()
                val file = upload(key, wav(pcm))
                ensureActive()
                progress((k + 0.5f) / windows.size)
                val prompt = if (lyrics.isBlank()) GeminiConfig.prompt(context) else GeminiConfig.alignPrompt(context, lyrics)
                val answer = ask(key, model, file, prompt, lyrics.isNotBlank())
                ensureActive()
                parseWords(answer, lyrics, to - from).map { it.copy(startMs = it.startMs + from, endMs = it.endMs + from) }
            }
        }
    } finally {
        (mix as? Closeable)?.close()
    }.ifEmpty { error("Gemini no encontró palabras en este audio") }
}

internal fun parseWords(answer: String, lyrics: String, lengthMs: Int): List<Word> {
    val from = answer.indexOf('{')
    val to = answer.lastIndexOf('}')
    check(from >= 0 && to > from) { "Gemini devolvió una respuesta que no se entiende" }
    val items = JSONObject(answer.substring(from, to + 1)).optJSONArray("words") ?: JSONArray()
    val list = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
    fun ms(o: JSONObject, name: String) = o.optDouble(name, -1.0).let { if (it.isNaN() || it < 0) -1 else (it * 1000).roundToInt() }
    if (lyrics.isNotBlank()) {
        val times = list.associate { it.optInt("i", -1) to (ms(it, "start") to ms(it, "end")) }.filter { it.key >= 0 && it.value.first >= 0 }
        check(times.isNotEmpty()) { "Gemini no pudo ubicar la letra en este audio" }
        return alignedWords(lyrics, times, lengthMs)
    }
    return list.mapNotNull {
        val text = it.optString("text").trim()
        val start = ms(it, "start")
        val end = ms(it, "end")
        if (text.isEmpty() || start < 0 || end <= start || start >= lengthMs) null else Word(text, start, minOf(end, lengthMs))
    }.sortedBy { it.startMs }
}

private fun wav(pcm: FloatArray): ByteArray {
    val data = pcm.size * 2
    val out = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
    out.put("RIFF".toByteArray()).putInt(36 + data).put("WAVEfmt ".toByteArray()).putInt(16)
    out.putShort(1).putShort(1).putInt(SPEECH_RATE).putInt(SPEECH_RATE * 2).putShort(2).putShort(16)
    out.put("data".toByteArray()).putInt(data)
    for (s in pcm) out.putShort((s.coerceIn(-1f, 1f) * 32767).toInt().toShort())
    return out.array()
}

private fun open(url: String, key: String, headers: Map<String, String>) = (URL(url).openConnection() as HttpURLConnection).apply {
    requestMethod = "POST"
    doOutput = true
    connectTimeout = 30_000
    readTimeout = 300_000
    setRequestProperty("x-goog-api-key", key)
    for ((name, value) in headers) setRequestProperty(name, value)
}

private fun HttpURLConnection.send(body: ByteArray): String {
    setFixedLengthStreamingMode(body.size)
    outputStream.use { it.write(body) }
    val code = responseCode
    val bytes = ByteArrayOutputStream()
    (if (code in 200..299) inputStream else errorStream)?.use { it.copyTo(bytes) }
    val text = bytes.toString("UTF-8")
    if (code !in 200..299) {
        val reason = runCatching { JSONObject(text).getJSONObject("error").getString("message") }.getOrDefault(text)
        error("Gemini respondió $code: ${reason.take(300)}")
    }
    return text
}

/** Resumable upload in one piece. Returns the file's uri. */
private fun upload(key: String, audio: ByteArray): String {
    val start = open(
        "$GEMINI_HOST/upload/v1beta/files", key,
        mapOf(
            "X-Goog-Upload-Protocol" to "resumable", "X-Goog-Upload-Command" to "start",
            "X-Goog-Upload-Header-Content-Length" to audio.size.toString(),
            "X-Goog-Upload-Header-Content-Type" to "audio/wav", "Content-Type" to "application/json",
        ),
    )
    start.send("""{"file":{"display_name":"captions.wav"}}""".toByteArray())
    val target = start.getHeaderField("x-goog-upload-url") ?: error("Gemini no aceptó el audio")
    val done = open(target, key, mapOf("X-Goog-Upload-Offset" to "0", "X-Goog-Upload-Command" to "upload, finalize")).send(audio)
    return JSONObject(done).getJSONObject("file").getString("uri")
}

private fun ask(key: String, model: String, file: String, prompt: String, align: Boolean): String {
    fun type(name: String) = JSONObject().put("type", name)
    val fields = JSONObject().put("start", type("number")).put("end", type("number"))
    if (align) fields.put("i", type("integer")) else fields.put("text", type("string"))
    val item = type("object").put("properties", fields)
        .put("required", JSONArray(listOf(if (align) "i" else "text", "start", "end")))
    val schema = type("object").put("properties", JSONObject().put("words", type("array").put("items", item)))
        .put("required", JSONArray(listOf("words")))
    val input = JSONArray().put(type("text").put("text", prompt)).put(type("audio").put("uri", file).put("mime_type", "audio/wav"))
    return interact(key, model, input, schema)
}

private fun interact(key: String, model: String, input: JSONArray, schema: JSONObject): String {
    fun type(name: String) = JSONObject().put("type", name)
    val body = JSONObject()
        .put("model", model)
        .put("input", input)
        .put("response_format", type("text").put("mime_type", "application/json").put("schema", schema))
        .put("store", false)
    val answer = JSONObject(open("$GEMINI_HOST/v1beta/interactions", key, mapOf("Content-Type" to "application/json")).send(body.toString().toByteArray()))
    answer.optString("output_text").takeIf { it.isNotBlank() }?.let { return it }
    val texts = StringBuilder()
    fun walk(node: Any?) {
        when (node) {
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i))
            is JSONObject -> {
                if (node.optString("type") == "text") texts.append(node.optString("text"))
                for (name in node.keys()) if (name != "text") walk(node.opt(name))
            }
        }
    }
    walk(answer.opt("steps") ?: answer.opt("outputs") ?: answer.opt("output"))
    return texts.toString()
}

/** Translates the kept captions into [language]. Times and skipped captions stay as they are. */
internal suspend fun translateCaptions(context: Context, chunks: List<Chunk>, excluded: Set<Int>, language: String): List<Chunk> {
    val key = GeminiKey.get(context).ifEmpty { error("Falta la API key de Gemini") }
    val wanted = chunks.indices.filter { it !in excluded }
    if (wanted.isEmpty()) return chunks
    val lines = JSONArray()
    for (i in wanted) lines.put(JSONObject().put("i", i).put("text", chunks[i].text))
    fun type(name: String) = JSONObject().put("type", name)
    val item = type("object").put("properties", JSONObject().put("i", type("integer")).put("text", type("string")))
        .put("required", JSONArray(listOf("i", "text")))
    val schema = type("object").put("properties", JSONObject().put("lines", type("array").put("items", item)))
        .put("required", JSONArray(listOf("lines")))
    val prompt = "Traduce estos subtítulos a $language. Son frases seguidas de un mismo audio. " +
        "Devuelve cada línea con el mismo i, sin unir, dividir ni omitir ninguna.\n$lines"
    val model = GeminiConfig.model(context)
    val answer = withContext(Dispatchers.IO) { interact(key, model, JSONArray().put(type("text").put("text", prompt)), schema) }
    return applyTranslation(chunks, wanted, answer)
}

/** All or nothing: a partial answer would leave two languages mixed. */
internal fun applyTranslation(chunks: List<Chunk>, wanted: List<Int>, answer: String): List<Chunk> {
    val from = answer.indexOf('{')
    val to = answer.lastIndexOf('}')
    check(from >= 0 && to > from) { "Gemini devolvió una respuesta que no se entiende" }
    val items = JSONObject(answer.substring(from, to + 1)).optJSONArray("lines") ?: JSONArray()
    val texts = (0 until items.length()).mapNotNull { items.optJSONObject(it) }
        .associate { it.optInt("i", -1) to it.optString("text").trim() }
    check(wanted.all { !texts[it].isNullOrEmpty() }) { "La traducción llegó incompleta; inténtalo otra vez" }
    return chunks.mapIndexed { i, c -> if (i in wanted) c.copy(text = texts.getValue(i)) else c }
}
