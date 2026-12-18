package app.absentmotion.tools

import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.ensureActive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Mega link resolver for video files and folders.
 *
 * A Mega link carries the decryption key in its fragment: the first 16 bytes
 * decrypt the name and the file, the next 8 are the AES-CTR nonce and the last
 * 8 authenticate the name. Folder links encrypt each node's key with the
 * folder's key, so the listing walks the tree from the shared folder down.
 */
object Mega {
    class MegaError(message: String) : Exception(message)

    class Entry(val name: String, val size: Long, val key: ByteArray, val handle: String)

    private val Link = Regex("""mega(?:\.co)?\.nz/(file|folder)/([A-Za-z0-9_-]+)#([A-Za-z0-9_-]+)""")

    fun isLink(text: String): Boolean = Link.containsMatchIn(text.trim())

    private fun bytes(text: String): ByteArray {
        val padded = text + "=".repeat((4 - text.length % 4) % 4)
        return Base64.getUrlDecoder().decode(padded.replace('+', '-').replace('/', '_'))
    }

    private fun decrypt(data: ByteArray, key: ByteArray, mode: String): ByteArray {
        val cipher = Cipher.getInstance(mode)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, 0, 16, "AES"), IvParameterSpec(ByteArray(16)))
        return cipher.doFinal(data)
    }

    /** The AES-CTR stream of a Mega file key: nonce in the high half, counter low. */
    private fun ctr(key: ByteArray): Cipher {
        val iv = ByteArray(16)
        key.copyInto(iv, 0, 16, 24)
        return Cipher.getInstance("AES/CTR/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, 0, 16, "AES"), IvParameterSpec(iv))
        }
    }

    private fun name(attributes: String, key: ByteArray): String = runCatching {
        val plain = decrypt(bytes(attributes), key, "AES/CBC/NoPadding")
        val end = plain.indexOfLast { it.toInt() != 0 }
        JSONObject(String(plain, 0, end + 1, Charsets.UTF_8)).optString("n")
    }.getOrDefault("Mega video")

    private fun api(request: JSONArray, id: String? = null): JSONObject {
        val url = URL("https://g.api.mega.co.nz/cs?id=" + (id ?: (System.currentTimeMillis() / 1000).toString()))
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(request.toString().toByteArray()) }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            val answer = JSONArray(text).optJSONObject(0) ?: throw MegaError("Mega did not answer")
            val error = answer.optInt("e", 0)
            if (error < 0) throw MegaError(
                when (error) {
                    -9 -> "The Mega file or folder does not exist"
                    -11 -> "Mega refused the request (too many tries)"
                    -16 -> "Mega blocked this download"
                    -18 -> "The Mega link needs an account"
                    else -> "Mega error $error"
                }
            )
            return answer
        } finally {
            connection.disconnect()
        }
    }

    /** Lists the video files behind a Mega link, one level of folders included. */
    suspend fun list(link: String): List<Entry> {
        val match = Link.find(link.trim()) ?: throw MegaError("This is not a Mega link")
        val (kind, id, raw) = match.destructured
        val key = bytes(raw)
        if (key.size < 32) throw MegaError("The Mega link key is incomplete")
        if (kind == "file") {
            val info = api(JSONArray().put(JSONObject().put("a", "g").put("g", 1).put("p", id)))
            val size = info.optLong("s", 0)
            return listOf(Entry(name(info.optString("at"), key), size, key, id))
        }
        val listing = api(JSONArray().put(JSONObject().put("a", "f").put("c", 1).put("r", 1).put("ca", 1).put("p", id)))
        val nodes = listing.optJSONArray("f") ?: return emptyList()
        val keys = HashMap<String, ByteArray>()
        keys[id] = key
        val out = ArrayList<Entry>()
        val byParent = HashMap<String, MutableList<JSONObject>>()
        for (i in 0 until nodes.length()) {
            val node = nodes.optJSONObject(i) ?: continue
            byParent.getOrPut(node.optString("p")) { ArrayList() } += node
        }
        // Breadth-first: a folder's key decrypts its children's keys.
        val queue = ArrayDeque<String>().apply { add(id) }
        while (queue.isNotEmpty()) {
            val parent = queue.removeFirst()
            val parentKey = keys[parent] ?: continue
            for (node in byParent[parent].orEmpty()) {
                val handle = node.optString("h")
                val encrypted = node.optString("k").substringAfter(':').takeIf { it.isNotEmpty() }
                val nodeKey = encrypted?.let { bytes(it) }?.let { runCatching { decrypt(it, parentKey, "AES/CBC/NoPadding") }.getOrNull() } ?: continue
                if (node.optInt("t") == 1) {
                    keys[handle] = nodeKey
                    queue += handle
                    continue
                }
                val file = node.optString("a").takeIf { it.isNotEmpty() } ?: continue
                val entry = Entry(name(file, nodeKey), node.optLong("s", 0), nodeKey, handle)
                if (entry.name.substringAfterLast('.', "").lowercase() in VideoTypes) out += entry
            }
        }
        return out
    }

    val VideoTypes = setOf("mp4", "m4v", "mov", "webm", "mkv", "avi", "mpg", "mpeg", "ogv", "3gp")

    /** Fetches and decrypts one entry into [out]. */
    suspend fun download(entry: Entry, out: File, progress: (Float) -> Unit = {}) {
        val info = api(JSONArray().put(JSONObject().put("a", "g").put("g", 1).put("p", entry.handle)))
        val where = info.optString("g")
        if (where.isEmpty()) throw MegaError("Mega gave no download address")
        val connection = URL(where).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            val total = info.optLong("s", entry.size).coerceAtLeast(1)
            val cipher = ctr(entry.key)
            var done = 0L
            out.parentFile?.mkdirs()
            connection.inputStream.use { input -> out.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    output.write(cipher.update(buffer, 0, read))
                    done += read
                    progress((done.toFloat() / total).coerceIn(0f, 1f))
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                }
                cipher.doFinal()?.let { output.write(it) }
            } }
            progress(1f)
        } finally {
            connection.disconnect()
        }
    }
}
