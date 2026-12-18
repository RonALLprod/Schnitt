package app.absentmotion.tools

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Searches the video sites shown in the video library and resolves pasted
 * links. Each source is independent: one failing site never hides the others.
 */
object VideoLibrary {
    data class Hit(
        val site: String, val id: String, val title: String, val author: String = "",
        val durationMs: Long = 0L, val thumbnail: String? = null, val page: String,
        val stream: String? = null, val bytes: Long = 0L, val mega: Mega.Entry? = null,
    )

    data class Site(val label: String, val host: String, val open: String)

    enum class Order { Relevance, Date }

    val SceneSites = listOf(
        Site("Sakugabooru", "sakugabooru.com", "https://www.sakugabooru.com/post?tags=animated"),
        Site("ScenePacks", "scenepacks.com", "https://scenepacks.com"),
        Site("EditPacks", "editpacks.org", "https://editpacks.org"),
        Site("Veels", "veelscp.com", "https://veelscp.com"),
        Site("Pinterest", "pinterest.com", "https://www.pinterest.com"),
        Site("Mega", "mega.nz", "https://mega.nz"),
    )
    val OverlaySites = listOf(Site("Mixkit", "mixkit.co", "https://mixkit.co/free-stock-video/overlay/"))

    private const val UserAgent = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"

    private fun read(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("User-Agent", UserAgent)
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IllegalStateException("$url answered ${connection.responseCode}")
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun url(text: String): String = text.replace(" ", "%20")

    // ------------------------------------------------------------------ YouTube

    suspend fun youtube(context: Context, query: String, order: Order, page: Int): List<Hit> {
        val limit = 20
        return VideoDownloader.searchVideos(context, query, order == Order.Date, page * limit, limit).map {
            Hit("YouTube", it.id, it.title, it.author, (it.durationSeconds * 1000).toLong(), it.thumbnail, it.page)
        }
    }

    // --------------------------------------------------------------- Sakugabooru

    /** Sakugabooru's JSON API: animated posts, videos only, one page at a time. */
    suspend fun sakugabooru(query: String, order: Order, page: Int): List<Hit> {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() && it.length < 64 }
        val tags = (words + "animated" + if (order == Order.Relevance) "order:score" else "").joinToString(" ").trim()
        val body = read("https://www.sakugabooru.com/post.json?tags=${URLEncoder.encode(tags, "UTF-8")}&limit=40&page=${page + 1}")
        val posts = JSONArray(body)
        val hits = ArrayList<Hit>()
        for (i in 0 until posts.length()) {
            val post = posts.optJSONObject(i) ?: continue
            val ext = post.optString("file_ext").lowercase()
            if (ext !in setOf("mp4", "webm")) continue
            val file = post.optString("file_url")
            if (file.isEmpty()) continue
            val source = post.optString("source")
            val tagsText = post.optString("tags").split(' ').take(3).joinToString(" ")
            hits += Hit(
                "Sakugabooru", post.optString("id"), source.ifBlank { tagsText.ifBlank { "Sakugabooru ${post.optInt("id")}" } },
                post.optString("author"), 0L, post.optString("preview_url").ifEmpty { null }, file, file, post.optLong("file_size"),
            )
        }
        return hits
    }

    // -------------------------------------------------------------------- Mixkit

    /** Mixkit has no API; its page carries JSON-LD VideoObjects. */
    suspend fun mixkit(query: String): List<Hit> {
        val html = read("https://mixkit.co/free-stock-video/overlay/")
        val text = query.trim().lowercase()
        val hits = ArrayList<Hit>()
        var at = html.indexOf("\"@type\":\"VideoObject\"")
        while (at >= 0) {
            val start = html.lastIndexOf('{', at)
            var depth = 0
            var end = start
            for (i in start until html.length) {
                if (html[i] == '{') depth++ else if (html[i] == '}') { depth--; if (depth == 0) { end = i; break } }
            }
            val object_ = runCatching { JSONObject(html.substring(start, end + 1)) }.getOrNull()
            if (object_ != null) {
                val name = object_.optString("name").ifEmpty { "Mixkit overlay" }
                val stream = object_.optString("contentUrl").ifEmpty { object_.optString("embedUrl") }
                if (stream.isNotEmpty() && (text.isEmpty() || name.lowercase().contains(text))) {
                    hits += Hit("Mixkit", object_.optString("@id"), name, "Mixkit", 0L, object_.optString("thumbnailUrl").ifEmpty { null },
                        object_.optString("@id").ifEmpty { stream }, stream)
                }
            }
            at = html.indexOf("\"@type\":\"VideoObject\"", at + 1)
        }
        return hits
    }

    // ------------------------------------------------------------------ Pinterest

    /** Pinterest's video search pages embed each pin's video variants as JSON;
     *  its scroll API refuses anonymous requests, so these are the first pages
     *  of both the video and the pin search, videos only. */
    suspend fun pinterest(query: String): List<Hit> {
        if (query.isBlank()) return emptyList()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val hits = LinkedHashMap<String, Hit>()
        for (page in listOf("https://www.pinterest.com/search/videos/?q=", "https://www.pinterest.com/search/pins/?q=")) {
            val html = runCatching { read(page + encoded) }.getOrDefault("")
            var at = html.indexOf("\"videos\":")
            while (at >= 0) {
                val open = html.indexOf('{', at + 9)
                val block = if (open >= 0) jsonObject(html, open) else null
                if (block != null) {
                    val variant = Regex("\"url\"\\s*:\\s*\"(https://[^\"]+\\.mp4[^\"]*)\"[^}]*?\"thumbnail\"\\s*:\\s*\"([^\"]+)\"", RegexOption.DOT_MATCHES_ALL).find(block)
                    val stream = variant?.groupValues?.get(1)
                    if (stream != null && stream !in hits) {
                        hits[stream] = Hit("Pinterest", stream.hashCode().toString(), "Pinterest video", "Pinterest", 0L,
                            variant.groupValues[2].ifEmpty { null }, stream, stream)
                    }
                }
                at = html.indexOf("\"videos\":", at + 9)
            }
        }
        return hits.values.toList()
    }

    /** The balanced JSON object starting at [from], string-aware. */
    private fun jsonObject(text: String, from: Int): String? {
        var depth = 0
        var quoted = false
        var escaped = false
        for (i in from until text.length) {
            val c = text[i]
            if (quoted) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return text.substring(from, i + 1) }
            }
        }
        return null
    }

    // ---------------------------------------------------------------- Paste link

    /** Resolves a pasted link: Mega links list their videos, others go to yt-dlp. */
    suspend fun resolve(context: Context, link: String): List<Hit> {
        if (Mega.isLink(link)) return Mega.list(link).map {
            Hit("Mega", it.handle, it.name, "Mega", 0L, null, link, bytes = it.size, mega = it)
        }
        val info = VideoDownloader.check(context, link)
        val thumbs = info.thumbnails
        return info.items.mapIndexed { index, item ->
            val thumb = item.thumbnails.firstOrNull() ?: thumbs.firstOrNull()
            Hit(info.site.ifBlank { "Link" }, "$index", item.title.ifBlank { info.title }, "", (item.durationSeconds * 1000).toLong(), thumb, link)
        }
    }

    // ------------------------------------------------------------------- Import

    private val saved = ConcurrentHashMap<String, File>()

    /** Saves the hit's video to the cache (once) and returns the file. */
    suspend fun file(context: Context, hit: Hit, progress: (Float) -> Unit): File {
        saved[hit.page + hit.id]?.takeIf { it.isFile }?.let { return it }
        val extension = hit.mega?.name?.substringAfterLast('.', "")?.lowercase()?.takeIf { it in Mega.VideoTypes } ?: "mp4"
        val target = File(context.cacheDir, "video-library/${hit.id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(40)}.$extension")
        target.parentFile?.mkdirs()
        when {
            hit.mega != null -> Mega.download(hit.mega, target, progress)
            hit.stream != null -> download(hit.stream, hit.page, target, progress)
            else -> error("This item has no direct video")
        }
        saved[hit.page + hit.id] = target
        return target
    }

    private fun download(from: String, referer: String, target: File, progress: (Float) -> Unit) {
        val connection = URL(from).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", UserAgent)
            runCatching { connection.setRequestProperty("Referer", "https://" + URL(referer).host) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IllegalStateException("The video answered ${connection.responseCode}")
            val total = connection.contentLengthLong.coerceAtLeast(1L)
            var done = 0L
            connection.inputStream.use { input -> target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count <= 0) break
                    output.write(buffer, 0, count)
                    done += count
                    progress((done.toFloat() / total).coerceIn(0f, 1f))
                }
            } }
            progress(1f)
        } finally {
            connection.disconnect()
        }
    }
}
