package app.absentmotion.effects

import java.io.InputStream
import java.util.zip.ZipInputStream
import org.json.JSONArray
import org.json.JSONObject

/**
 * Converts an Aurea .aureaplugin (a ZIP with plugin.json and GLSL 450 fragment
 * passes) into Schnitt's effect JSON.
 *
 * The common single-input shader plugins convert directly: parameters become
 * Schnitt params, `aurea_main(uv)` becomes `main`, the Aurea helpers are
 * redefined in SkSL and texture reads become shader evals. Anything the engine
 * cannot express (compute passes, storage images, SSBOs, layer/curve params)
 * is refused with a readable reason instead of producing a broken effect.
 */
internal object AureaImporter {
    private class Skip(reason: String) : Exception(reason)

    private const val MAX_ENTRY = 1 shl 20
    private const val MAX_ENTRIES = 64

    private val identifier = Regex("[A-Za-z_][A-Za-z0-9_]*")

    fun convert(input: InputStream): Result<JSONObject> = runCatching {
        val entries = read(input)
        val manifestBytes = entries["plugin.json"] ?: entries.entries.firstOrNull { it.key.endsWith("/plugin.json") }?.value
            ?: throw Skip("no plugin.json in the .aureaplugin")
        val manifest = runCatching { JSONObject(manifestBytes.toString(Charsets.UTF_8)) }
            .getOrElse { throw Skip("plugin.json is not valid JSON") }
        when (manifest.optString("kind", "shader")) {
            "shader" -> Unit
            "shader3d" -> throw Skip("3D shader plugins are not supported")
            "compute" -> throw Skip("compute plugins are not supported")
            "audio" -> throw Skip("audio plugins are not supported")
            else -> throw Skip("plugin kind ${manifest.optString("kind")} is not supported")
        }
        val params = params(manifest.optJSONArray("params") ?: JSONArray())
        val passes = manifest.optJSONArray("passes") ?: throw Skip("no passes in plugin.json")
        if (passes.length() == 0) throw Skip("no passes in plugin.json")
        if (passes.length() > 4) throw Skip("more than four passes are not supported")

        val out = JSONObject()
            .put("id", slug(manifest.optString("id")))
            .put("name", simplifiedName(manifest.optString("id")))
            .put("category", category(manifest.optString("category")))
            .put("author", manifest.optString("author").ifBlank { "Aurea" })
            .put("licence", "Aurea plugin, GLSL translated to SkSL at import")
            .put("version", 2)
            .put("params", JSONArray(params))
        text(manifest.opt("description"))?.let { out.put("description", it) }
        val targets = ArrayList<String>()
        val written = JSONArray()
        for (i in 0 until passes.length()) {
            val pass = passes.optJSONObject(i) ?: throw Skip("pass $i is not an object")
            val file = pass.optString("shader")
            val source = entries[file] ?: entries.entries.firstOrNull { it.key.endsWith("/$file") }?.value
                ?: throw Skip("pass $i needs $file, which is not in the .aureaplugin")
            val target = pass.optString("target").takeIf { it.isNotBlank() }
            val inputs = ArrayList<String>()
            pass.optJSONObject("inputs")?.let { map -> map.keys().forEach { inputs += map.optString(it) } }
            val sksl = translate(source.toString(Charsets.UTF_8), params, inputs)
            if (target == null) {
                out.put("sksl", sksl)
            } else {
                if (target !in targets) targets += target
                written.put(JSONObject().put("target", target).put("sksl", sksl).also { entry ->
                    when ((pass.optDouble("scale", 1.0) * 8).toInt().coerceIn(1, 8)) {
                        8 -> Unit
                        4 -> entry.put("downsample", 2)
                        2, 1 -> entry.put("downsample", 4)
                        else -> entry.put("downsample", 8)
                    }
                })
            }
        }
        if (!out.has("sksl")) out.put("sksl", "half4 main(float2 coord) { return image.eval(coord); }")
        if (written.length() > 0) out.put("passes", written)
        out
    }

    private fun read(input: InputStream): Map<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(input).use { zip ->
            var total = 0
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val name = entry.name.substringAfterLast('/')
                if (!name.endsWith(".json") && !name.endsWith(".frag") && !name.endsWith(".glsl")) continue
                val bytes = run {
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    while (true) {
                        val read = zip.read(chunk)
                        if (read <= 0) break
                        buffer.write(chunk, 0, read)
                        if (buffer.size() > MAX_ENTRY) throw Skip("an entry in the .aureaplugin is too large")
                    }
                    buffer.toByteArray()
                }
                total += bytes.size
                if (entries.size >= MAX_ENTRIES || total > 8 * MAX_ENTRY) throw Skip("the .aureaplugin is too large")
                entries.putIfAbsent(name, bytes)
            }
        }
        return entries
    }

    private fun params(list: JSONArray): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        for (i in 0 until list.length()) {
            if (out.size >= 64) throw Skip("too many parameters")
            val p = list.optJSONObject(i) ?: continue
            val id = p.optString("id")
            if (!identifier.matches(id)) throw Skip("bad parameter id '$id'")
            val type = when (p.optString("type").lowercase()) {
                "float", "angle" -> "float"
                "int" -> "int"
                "bool" -> "bool"
                "enum" -> "choice"
                "color" -> "color"
                else -> throw Skip("parameter '$id' has type ${p.optString("type")}, which Schnitt cannot express")
            }
            val q = JSONObject().put("id", id).put("label", text(p.opt("label")) ?: id).put("type", type)
            when (type) {
                "choice" -> {
                    val options = p.optJSONArray("options") ?: JSONArray()
                    if (options.length() == 0) throw Skip("parameter '$id' has no options")
                    q.put("default", p.optInt("default").coerceIn(0, options.length() - 1))
                    q.put("options", JSONArray((0 until options.length()).map { text(options.opt(it)) ?: "${it + 1}" }))
                }
                "color" -> q.put("default", colour(p.optString("default", "#ffffff")))
                "bool" -> q.put("default", if (p.optBoolean("default")) 1 else 0)
                "int" -> {
                    q.put("default", p.optInt("default"))
                    if (p.has("min")) q.put("min", p.optInt("min"))
                    if (p.has("max")) q.put("max", p.optInt("max"))
                }
                else -> {
                    q.put("default", p.optDouble("default", 0.0))
                    if (p.has("min")) q.put("min", p.optDouble("min"))
                    if (p.has("max")) q.put("max", p.optDouble("max"))
                }
            }
            out += q
        }
        return out
    }

    private fun colour(value: String): String {
        val hex = value.trim().removePrefix("#").lowercase()
        return when (hex.length) {
            6 -> "#${hex}ff"
            8 -> "#$hex"
            else -> "#ffffffff"
        }
    }

    private fun slug(id: String): String {
        val raw = id.substringAfterLast('.').ifBlank { id }
        return raw.lowercase().replace(Regex("[^a-z0-9\\-]+"), "-").trim('-').take(40).ifBlank { "aurea-effect" }
    }

    /** Derive a human-readable name from the plugin id: strip the `aurea-` prefix,
     *  replace hyphens with spaces, and capitalise each word (e.g. `aurea-audio-spectrum`
     *  becomes "Audio Spectrum"). */
    private fun simplifiedName(rawId: String): String {
        val raw = rawId.substringAfterLast('.').ifBlank { rawId }
        val withoutPrefix = raw.removePrefix("aurea-")
        return withoutPrefix.split('-').joinToString(" ") { it.replaceFirstChar { it.uppercase() } }.ifBlank { "Aurea effect" }
    }

    private fun category(raw: String): String = when (raw.lowercase()) {
        "blur", "desfoque" -> "blur"
        "distort", "distorcao", "warp" -> "distort"
        "light", "luz" -> "color"
        "color", "cor" -> "color"
        "stylize", "estilizar" -> "drawing"
        "key", "matte", "mask" -> "key"
        "generate", "gerar", "pattern" -> "procedural"
        "transition", "transicao" -> "other"
        "3d" -> "3d"
        "move", "motion" -> "move"
        "text", "texto" -> "text"
        else -> "other"
    }

    /** Prefers the English label, then the first language, then the raw text. */
    private fun text(value: Any?): String? = when (value) {
        is JSONObject -> value.optString("en").ifBlank { value.keys().asSequence().firstNotNullOfOrNull { value.optString(it) } }
        is String -> value
        null -> null
        else -> value.toString()
    }?.takeIf { it.isNotBlank() }?.take(80)

    private fun translate(source: String, params: List<JSONObject>, inputs: List<String>): String {
        val header = StringBuilder()
        header.append("uniform shader image;\nuniform float2 size;\nuniform float time;\n")
        for (p in params) {
            val type = when (p.optString("type")) {
                "color" -> "float4"
                "bool" -> "bool"
                "int" -> "int"
                else -> "float"
            }
            header.append("uniform $type ${p.optString("id")};\n")
        }
        for (name in inputs.distinct()) if (identifier.matches(name)) header.append("uniform shader $name;\n")
        header.append("float aurea_luma(float3 c) { return dot(c, float3(0.2126, 0.7152, 0.0722)); }\n")
        header.append("float4 aurea_unpremultiply(float4 c) { return c.a > 0.0 ? float4(c.rgb / c.a, c.a) : float4(0.0); }\n")
        header.append("float2 aurea_px_to_uv(float2 p) { return p / size; }\n")

        var body = source
            .replace(Regex("(?m)^\\s*#.*$"), "")
            .replace(Regex("(?m)^\\s*precision\\s+.*$"), "")
            .replace(Regex("layout\\s*\\([^)]*\\)\\s*"), "")
            .replace("vec4", "float4").replace("vec3", "float3").replace("vec2", "float2")
            .replace(Regex("\\bivec([234])\\b")) { "int" + it.groupValues[1] }
            .replace(Regex("\\bmat([234])\\b")) { "float" + it.groupValues[1] + "x" + it.groupValues[1] }
            .replace("aurea_source", "image")
        // texture(sampler, uv) -> sampler.eval(uv * size): SkSL evals take pixels.
        for (sampler in (listOf("image") + inputs).distinct()) {
            if (!identifier.matches(sampler)) continue
            body = body.replace(Regex("texture\\s*\\(\\s*${Regex.escape(sampler)}\\s*,\\s*([^()]*)\\)")) { m ->
                "$sampler.eval((${m.groupValues[1]}) * size)"
            }
        }
        body = body.replace("aurea_main", "aurea_body")
        if (!body.contains("aurea_body(")) throw Skip("the shader has no aurea_main(uv)")
        if (Regex("\\b(imageStore|imageLoad|barrier|shared)\\b").containsMatchIn(body)) throw Skip("compute shader features are not supported")
        if (body.contains("textureLod")) throw Skip("textureLod is not supported")
        return header.toString() + body + "\nhalf4 main(float2 coord) { return half4(aurea_body(coord)); }\n"
    }
}
