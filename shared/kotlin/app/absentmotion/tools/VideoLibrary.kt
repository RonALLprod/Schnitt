package app.absentmotion.tools

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Searches the video sites shown in the video library and resolves pasted
 * links. Each source is independent: one failing site never hides the others.
 */
object VideoLibrary {
    enum class Kind { Video, Title, Pack }

    data class Hit(
        val site: String, val id: String, val title: String, val author: String = "",
        val durationMs: Long = 0L, val thumbnail: String? = null, val page: String,
        val stream: String? = null, val bytes: Long = 0L, val mega: Mega.Entry? = null,
        val kind: Kind = Kind.Video, val quality: String = "", val uploaded: String = "", val meta: String = "",
        val preview: Boolean = false,
    )

    data class Site(val label: String, val host: String, val open: String)

    enum class Order { Relevance, Date }

    /** Upload window for YouTube: its search page takes these as the sp filter. */
    enum class Window(val code: Int) { Any(0), Today(2), Week(3), Year(5) }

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
    private const val EditPacks = "https://editpacks.org"
    private const val ScenePacks = "https://scenepacks.com"
    private const val Veels = "https://veelscp.com"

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
    private fun encoded(text: String): String = URLEncoder.encode(text, "UTF-8")
    private fun absolute(host: String, path: String): String = when {
        path.isBlank() -> host
        path.startsWith("http://") || path.startsWith("https://") -> path
        path.startsWith("//") -> "https:$path"
        path.startsWith("/") -> host + path
        else -> "$host/$path"
    }

    private fun unescape(text: String): String = text
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&#x2F;", "/")

    private fun text(html: String): String = unescape(html.replace(Regex("<[^>]*>"), " ")).replace(Regex("\\s+"), " ").trim()

    private fun duration(text: String): Long {
        val parts = text.split(':').mapNotNull { it.trim().toLongOrNull() }
        if (parts.isEmpty()) return 0
        var ms = 0L
        for (part in parts) ms = ms * 60 + part
        return ms * 1000
    }

    // ------------------------------------------------------------------ YouTube

    /** YouTube's sp filter: field 1 is the sort, field 2 the upload window. */
    private fun searchUrl(query: String, order: Order, window: Window): String {
        val bytes = java.io.ByteArrayOutputStream()
        if (order == Order.Date) bytes.write(byteArrayOf(0x08, 0x02))
        if (window != Window.Any) bytes.write(byteArrayOf(0x12, 0x02, 0x08, window.code.toByte()))
        val sp = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.toByteArray())
        return "https://www.youtube.com/results?search_query=${encoded(query)}&sp=${encoded(sp)}"
    }

    suspend fun youtube(context: Context, query: String, order: Order, window: Window, page: Int): List<Hit> {
        val limit = 20
        val text = query.trim()
        val link = text.startsWith("http://") || text.startsWith("https://")
        val target = if (link || (order == Order.Relevance && window == Window.Any)) text else searchUrl(text, order, window)
        return VideoDownloader.searchVideos(context, target, byDate = false, offset = page * limit, limit = limit).map {
            Hit("YouTube", it.id, it.title, it.author, (it.durationSeconds * 1000).toLong(), it.thumbnail, it.page)
        }
    }

    // --------------------------------------------------------------- Sakugabooru

    /** Sakugabooru's JSON API: animated posts, videos only, one page at a time. */
    suspend fun sakugabooru(query: String, order: Order, page: Int): List<Hit> {
        val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() && it.length < 64 }
        val tags = (words + "animated" + if (order == Order.Relevance) "order:score" else "order:date").joinToString(" ").trim()
        val body = read("https://www.sakugabooru.com/post.json?tags=${encoded(tags)}&limit=40&page=${page + 1}")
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

    // ---------------------------------------------------------------- All sites

    /** Every scene pack site at once: one failing site never hides the others. */
    suspend fun allSites(query: String, order: Order, page: Int): List<Hit> = coroutineScope {
        val sources = listOf(
            async { runCatching { sakugabooru(query, order, page) }.getOrDefault(emptyList()) },
            async { runCatching { scenepacks(query, order, page) }.getOrDefault(emptyList()) },
            async { runCatching { editpacks(query, order, page) }.getOrDefault(emptyList()) },
            async { runCatching { veels(query, page) }.getOrDefault(emptyList()) },
        )
        sources.awaitAll().flatten().distinctBy { it.site + it.id }
    }

    // ----------------------------------------------------------------- EditPacks

    private fun editpacksItems(html: String): List<Hit> {
        val pattern = Regex("<a class=\"item-row-cover\"[^>]*href=\"([^\"]+)\"[^>]*data-item=\"([^\"]*)\"", RegexOption.DOT_MATCHES_ALL)
        val hits = ArrayList<Hit>()
        for (match in pattern.findAll(html)) {
            val item = runCatching { JSONObject(unescape(match.groupValues[2])) }.getOrNull() ?: continue
            val page = absolute(EditPacks, item.optString("page").ifBlank { match.groupValues[1] })
            val play = absolute(EditPacks, item.optString("play"))
            val meta = listOf(
                item.optString("typeLabel"), item.optString("dur"), item.optString("size"),
                item.optInt("downloads").takeIf { it > 0 }?.let { "$it downloads" }.orEmpty(),
            ).filter { it.isNotBlank() }.joinToString(" · ")
            hits += Hit(
                "EditPacks", item.optString("id"), item.optString("label").ifBlank { item.optString("title") },
                item.optString("credit"), duration(item.optString("dur")),
                absolute(EditPacks, item.optString("thumb")).takeIf { item.optString("thumb").isNotBlank() },
                page, stream = play.takeIf { item.optBoolean("pv") && it != page }, kind = Kind.Pack,
                quality = item.optString("quality"), uploaded = item.optString("uploaded"), meta = meta,
                preview = item.optBoolean("pv"),
            )
        }
        return hits
    }

    /** EditPacks search: title posters plus the pack rows of the first page. */
    suspend fun editpacks(query: String, order: Order, page: Int): List<Hit> {
        val html = read("$EditPacks/search?q=${encoded(query)}&type=scenepack" + if (page > 0) "&page=${page + 1}" else "")
        val hits = ArrayList<Hit>()
        val poster = Regex("<a class=\"poster\"[^>]*href=\"([^\"]+)\"[^>]*>.*?<img src=\"([^\"]+)\".*?<div class=\"poster-name\">([^<]*)</div><div class=\"poster-sub\">([^<]*)</div>", RegexOption.DOT_MATCHES_ALL)
        for (match in poster.findAll(html)) {
            hits += Hit("EditPacks", match.groupValues[1], unescape(match.groupValues[3]).trim(), "",
                0L, absolute(EditPacks, match.groupValues[2]), absolute(EditPacks, match.groupValues[1]),
                kind = Kind.Title, meta = text(match.groupValues[4]))
        }
        hits += editpacksItems(html)
        return hits
    }

    /** The packs inside one EditPacks title page. */
    suspend fun editpacksTitle(path: String): List<Hit> = editpacksItems(read(absolute(EditPacks, path)))

    // ---------------------------------------------------------------- ScenePacks

    /** ScenePacks search returns series cards; the packs live on their title page. */
    suspend fun scenepacks(query: String, order: Order, page: Int): List<Hit> {
        val html = read("$ScenePacks/search?q=${encoded(query)}" + if (page > 0) "&page=${page + 1}" else "")
        val pattern = Regex("<a class=\"media-card\" href=\"([^\"]+)\"[^>]*aria-label=\"([^\"]*)\"[^>]*>.*?<img src=\"([^\"]+)\"", RegexOption.DOT_MATCHES_ALL)
        return pattern.findAll(html).map { match ->
            val label = unescape(match.groupValues[2])
            Hit("ScenePacks", match.groupValues[1], label.substringBefore(':').trim().ifBlank { label }, "",
                0L, match.groupValues[3], absolute(ScenePacks, match.groupValues[1]), kind = Kind.Title,
                meta = label.substringAfter(':', "").trim())
        }.toList()
    }

    /** One pack row: title, quality chips, voice actor and character. */
    suspend fun scenepacksTitle(path: String): List<Hit> {
        val html = read(absolute(ScenePacks, path))
        // The attributes are on their own lines in the page, so allow any gap.
        val pattern = Regex("<a\\s+href=\"(/download/\\d+)\"\\s+class=\"combined-scenepack-title[^\"]*\"[^>]*>\\s*([^<]+?)\\s*</a>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL)
        return pattern.findAll(html).map { match ->
            val meta = Regex("<a class=\"combined-meta-item[^\"]*\"[^>]*>.*?</svg>\\s*([^<]+?)\\s*</a>", RegexOption.DOT_MATCHES_ALL)
                .findAll(match.groupValues[3]).map { unescape(it.groupValues[1]).trim() }.filter { it.isNotBlank() }.toList()
            Hit(
                "ScenePacks", match.groupValues[1], unescape(match.groupValues[2]).trim(),
                meta.firstOrNull { it.any { c -> c.isLowerCase() } && it.none { c -> c.isDigit() } }.orEmpty(),
                0L, null, absolute(ScenePacks, match.groupValues[1]), kind = Kind.Pack,
                quality = meta.take(3).joinToString(" · "), meta = meta.drop(3).joinToString(" · "),
            )
        }.toList()
    }

    // -------------------------------------------------------------------- Veels

    private data class VeelsPack(val id: String, val title: String, val category: String, val thumbnail: String?, val quality: String, val tags: String, val created: String)

    @Volatile private var veelsCatalogue: List<VeelsPack>? = null

    private fun veels(): List<VeelsPack> {
        veelsCatalogue?.let { return it }
        val packs = ArrayList<VeelsPack>()
        val body = JSONObject(read("$Veels/api/scenepacks?action=get-all"))
        val list = body.optJSONArray("scenepacks") ?: JSONArray()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val tags = item.optJSONArray("tags")?.let { array -> (0 until array.length()).joinToString(" ") { array.optString(it) } }.orEmpty()
            packs += VeelsPack(item.optString("id"), item.optString("title"), item.optString("category"),
                item.optString("thumbnail").ifBlank { item.optString("overrideCover") }.ifBlank { null },
                item.optString("quality"), "$tags ${item.optString("genre")}".trim(), item.optString("createdAt"))
        }
        val sorted = packs.sortedByDescending { it.created }
        veelsCatalogue = sorted
        return sorted
    }

    /** Veels has the whole catalogue as one JSON list, so the search is local. */
    suspend fun veels(query: String, page: Int): List<Hit> {
        val words = query.lowercase().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val matching = veels().filter { pack ->
            val hay = "${pack.title} ${pack.category} ${pack.tags}".lowercase()
            words.all { hay.contains(it) }
        }
        return matching.drop(page * 30).take(30).map {
            Hit("Veels", it.id, it.title, it.category, 0L, it.thumbnail, Veels, kind = Kind.Pack,
                quality = it.quality, uploaded = it.created.take(10))
        }
    }

    // ------------------------------------------------------------------- Mixkit

    /** Mixkit has no API; its page carries JSON-LD VideoObjects. */
    suspend fun mixkit(query: String): List<Hit> {
        val html = read("https://mixkit.co/free-stock-video/overlay/")
        val filter = query.trim().lowercase()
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
                if (stream.isNotEmpty() && (filter.isEmpty() || name.lowercase().contains(filter))) {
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
        val hits = LinkedHashMap<String, Hit>()
        for (page in listOf("https://www.pinterest.com/search/videos/?q=", "https://www.pinterest.com/search/pins/?q=")) {
            val html = runCatching { read(page + encoded(query)) }.getOrDefault("")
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
