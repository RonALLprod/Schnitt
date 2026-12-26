package app.absentmotion.effects

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlin.math.roundToInt
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads an Alight Motion <effect> definition XML and compiles its fragment
 * shader into SKSL. Multi-pass effect packs are supported: each <pass> keeps
 * its target buffer, and acPass branches become separate shader stages.
 * Effects that are pure JavaScript with no fragment stage still need a native
 * implementation; they are never silently replaced with an unrelated shader.
 */
internal fun isAlightEffectSource(displayName: String?, mimeType: String?): Boolean {
    val name = displayName.orEmpty().substringAfterLast('/').lowercase()
    if (name.endsWith(".json") || name.endsWith(".abmfx") || name.endsWith(".aureaplugin")) return false
    val mime = mimeType.orEmpty().substringBefore(';').trim().lowercase()
    return name.endsWith(".xml") || name.endsWith(".zip") ||
        mime == "application/xml" || mime == "text/xml" ||
        mime == "application/zip" || mime == "application/x-zip-compressed"
}

object AmEffectImporter {
    private const val FOLDER = "am-effects"
    private const val MaxImportBytes = 64 * 1024 * 1024
    private const val MaxPackEntryBytes = 16 * 1024 * 1024
    private const val MaxPackExpandedBytes = 128L * 1024 * 1024
    private val NonAlphanumeric = Regex("[^a-z0-9]+")
    private val AutoEffects = setOf("oscillate", "oscillate2", "oscillate3", "spin", "pulsate", "pulsate2",
        "swing", "swing2", "jitter", "randomdisplace", "shake", "shake2", "scaleassist")
    private val OpacityEffects = setOf("fade", "blink", "blink2", "flicker", "flicker2", "pulse-opacity", "pulse_opacity2")
    /** Script-only effects now implemented by the native scene engine. */
    private val NativeScriptEffects = setOf(
        "growparts", "morphpath", "shakeparts", "poseshake", "skexnxxposeshake", "vshake", "vshakenew",
        "transform2", "skexnxx15", "facemotion", "perlindisplace",
        "strokecolor", "textspacing", "freepalette",
        "gm_text_cascade", "gm_text_casewave", "gm_text_glitch", "gm_text_marquee",
    )

    suspend fun import(context: Context, uri: Uri): EffectDefinition? = withContext(Dispatchers.IO) {
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBounded(MaxImportBytes) }
        }.getOrNull() ?: return@withContext null
        if (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            return@withContext importPack(context, bytes)
        }
        val text = bytes.toString(Charsets.UTF_8)
        val def = parse(text, globals(context))?.takeIf { it.builds() } ?: return@withContext null
        val folder = File(context.filesDir, FOLDER).apply { mkdirs() }
        File(folder, digest(def.id).take(16) + ".xml").writeText(text)
        def.withImages(context)
    }

    /** Imports a whole community pack: every XML plus the textures it references. */
    private fun importPack(context: Context, bytes: ByteArray): EffectDefinition? {
        if (bytes.size > 64 shl 20) return null
        val folder = File(context.filesDir, FOLDER).apply { mkdirs() }
        val temp = File.createTempFile("effect-pack", ".zip", context.cacheDir)
        var first: EffectDefinition? = null
        try {
            temp.writeBytes(bytes)
            ZipFile(temp).use { zip ->
                var entries = 0
                var expandedBytes = 0L
                for (entry in zip.entries()) {
                    if (entry.isDirectory) continue
                    if (++entries > 2_000) return null
                    if (entry.size > MaxPackEntryBytes) continue
                    val original = entry.name.replace('\\', '/')
                    if (original.startsWith("/") || original.split('/').any { it == ".." }) continue
                    val relative = when {
                        "assets/effects/" in original -> original.substringAfter("assets/effects/")
                        "/effects/" in original -> original.substringAfter("/effects/")
                        original.startsWith("effects/") -> original.removePrefix("effects/")
                        else -> original
                    }
                    val isXml = relative.endsWith(".xml", true)
                    val isTexture = relative.startsWith("resource/") || relative.startsWith("textures/") ||
                        relative.endsWith(".png", true) || relative.endsWith(".webp", true) ||
                        relative.endsWith(".jpg", true) || relative.endsWith(".jpeg", true)
                    if (!isXml && !isTexture) continue
                    val entryBytes = zip.getInputStream(entry).use { it.readBounded(MaxPackEntryBytes) }
                    expandedBytes += entryBytes.size
                    require(expandedBytes <= MaxPackExpandedBytes) { "Effect pack expands beyond the import limit" }
                    if (isXml) {
                        val text = entryBytes.toString(Charsets.UTF_8)
                        val parsed = runCatching { parse(text, globals(context)) }.getOrNull()?.takeIf { it.builds() } ?: continue
                        val name = relative.substringAfterLast('/')
                        val target = File(folder, name)
                        if (target.isFile && target.readText() != text) {
                            File(folder, name.removeSuffix(".xml") + "-" + digest(text).take(6) + ".xml").writeText(text)
                        } else {
                            target.writeText(text)
                        }
                        if (first == null) first = parsed
                    } else {
                        // Packs nest textures under their own folder (mypack/textures/...);
                        // keep them where the effect XML looks for them.
                        val texRelative = when {
                            "/textures/" in relative -> "textures/" + relative.substringAfter("/textures/")
                            "/resource/" in relative -> "resource/" + relative.substringAfter("/resource/")
                            else -> relative
                        }
                        File(folder, texRelative).apply { parentFile?.mkdirs() }.writeBytes(entryBytes)
                        val bare = texRelative.substringAfterLast('/')
                        if ('/' in texRelative) File(folder, bare).writeBytes(entryBytes)
                    }
                }
            }
        } catch (_: Exception) {
            return null
        } finally {
            temp.delete()
        }
        return first?.withImages(context)
    }

    @Volatile private var bundled: List<EffectDefinition>? = null
    @Volatile private var sharedStrings: Map<String, String>? = null
    @Volatile private var customCache: Pair<Long, List<EffectDefinition>>? = null

    fun append(context: Context, catalog: EffectCatalog): EffectCatalog {
        val folder = File(context.filesDir, FOLDER)
        val words = globals(context)
        val files = if (folder.isDirectory) folder.listFiles { f -> f.extension == "xml" }.orEmpty() else emptyArray()
        val stamp = files.sumOf { it.lastModified() xor it.length() }
        val custom = if (files.isEmpty()) emptyList() else customCache?.takeIf { it.first == stamp }?.second ?: files.mapNotNull { f ->
            runCatching { parse(f.readText(), words)?.withImages(context)?.takeIf { it.builds() } }.getOrNull()
        }.also { customCache = stamp to it }
        val builtIn = bundled ?: run {
            // The bundled XMLs ship in the APK and cannot change within a version,
            // so the parsed list is cached on disk between cold starts.
            val cacheFile = File(context.cacheDir, "effect-cache/am-checked-${app.absentmotion.BuildConfig.VERSION_CODE}.bin")
            val cached = (EffectCache.read(cacheFile) as? ArrayList<*>)?.filterIsInstance<EffectDefinition>()
            (cached?.takeIf { it.isNotEmpty() } ?: runCatching {
                parallelEffectMap(context.assets.list("am-effects").orEmpty().filter { it.endsWith(".xml") }) { name ->
                    runCatching { context.assets.open("am-effects/$name").bufferedReader().use { parse(it.readText(), words) } }.getOrNull()?.takeIf { it.builds() }
                }.filterNotNull().map { it.withImages(context) }
            }.getOrDefault(emptyList()).also { parsed ->
                if (parsed.isNotEmpty()) EffectCache.writeAsync(cacheFile, ArrayList(parsed))
            }).also { bundled = it }
        }
        // The bundled Alight XMLs include copies of effects that now have a
        // native implementation (Directional Blur, Motion Blur, Rays, Cube,
        // Grid, Page Curl...). Keep the built-in one: the imported copy can be
        // an old shader or a partial translation, and showing both is the
        // duplicate that looks broken in the library.
        val known = catalog.definitions.flatMap { listOf(it.key, it.id) }.toMutableSet()
        // Normalized native names once, not per comparison: this filter runs over
        // every bundled def against the whole catalog on each catalog read.
        val nativeNames = catalog.definitions
            .filter { !it.key.startsWith("am-") && !it.external }
            .mapTo(HashSet()) { effectName(it.name) }
        val extra = (builtIn + custom).filter { def ->
            effectName(def.name) !in nativeNames && known.add(def.key) && known.add(def.id)
        }.distinctBy { it.key }.map { it.withImages(context) }
        return if (extra.isEmpty()) catalog else catalog.copy(definitions = catalog.definitions + extra)
    }

    /** Every shader of the effect builds on this phone; the rest would sit in the list and do nothing. */
    private fun EffectDefinition.builds() = (listOfNotNull(sksl) + passes.mapNotNull { it.sksl }).all(app.absentmotion.engine.NativeEngine::shaderCompiles)

    internal fun effectName(value: String) = value.lowercase().replace(NonAlphanumeric, "")

    private fun EffectDefinition.withImages(context: Context): EffectDefinition {
        if (resourcePaths.isEmpty() || images.isNotEmpty()) return this
        val loaded = resourcePaths.mapNotNull { (name, path) ->
            // Community packs refer to textures as resource/foo, textures/foo
            // and assets/effects/textures/foo. Resolve all three against the
            // shared am-effects asset folder.
            val bare = path.substringAfterLast('/')
            // Packs also spell the same texture with another extension (.png vs
            // the bundled .webp), so try the sibling extensions of every path.
            val stems = listOf(
                path,
                path.removePrefix("assets/effects/"),
                "textures/$bare",
                "resource/$bare",
            ).distinct().map { candidate ->
                val dot = candidate.lastIndexOf('.')
                if (dot > candidate.lastIndexOf('/')) candidate.substring(0, dot) else candidate
            }.distinct()
            val candidates = (stems.flatMap { stem -> listOf(stem, "$stem.png", "$stem.webp", "$stem.jpg", "$stem.jpeg") } + path).distinct()
            val bytes = candidates.firstNotNullOfOrNull { candidate ->
                runCatching { context.assets.open("am-effects/$candidate").use { it.readBytes() } }.getOrNull()
                    ?: runCatching { File(context.filesDir, "$FOLDER/$candidate").readBytes() }.getOrNull()
            }
            bytes?.let { name to android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP) }
        }.toMap()
        return if (loaded.isEmpty()) this else copy(images = loaded)
    }

    private fun globals(context: Context): Map<String, String> {
        sharedStrings?.let { return it }
        val read = runCatching {
            val json = JSONObject(context.assets.open("am-effects/strings.json").bufferedReader().use { it.readText() })
            buildMap { json.keys().forEach { key -> put(key, json.optString(key)) } }
        }.getOrDefault(emptyMap())
        sharedStrings = read
        return read
    }

    private val Untranslated = Regex("""\btexelFetch\b|\btextureSize\s*\(\s*inputImg|acEntradaDePe""")
    private val Comments = Regex("""//[^\n]*|/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL)

    /** Alight shaders are written for GLES 3 (uint, array constructors); plain SkSL stops at GLES 2. */
    private fun es3(sksl: String) = repairShader(if (sksl.startsWith("#version")) sksl else "#version 300\n$sksl")

    internal fun parse(xml: String, shared: Map<String, String> = emptyMap()): EffectDefinition? {
        val effectTag = Regex("""<effect\s([^>]*)>""").find(xml)?.groupValues?.get(1) ?: return null
        fun tagAttr(name: String): String? = Regex("""(?:^|\s)$name="([^"]*)"""").find(effectTag)?.groupValues?.get(1)
        val rawId = tagAttr("id") ?: return null
        val id = decodeEffectId(rawId)
        val strings = shared + strings(xml)
        val params = parseParams(xml, strings).map { if (it.id in Intrinsics) it.copy(id = it.id + "_p") else it }
        val shaderStages = Regex("""<shader([^>]*)>\s*<!\[CDATA\[(.*?)\]\]>\s*</shader>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).map { it.groupValues[1] to it.groupValues[2] }.toList()
        val fragmentRaw = shaderStages.firstOrNull { it.first.contains("fragment", true) }?.second
        val vertexRaw = shaderStages.firstOrNull { it.first.contains("vertex", true) }?.second
        // A few 3D Alight effects compute matrices in the vertex stage and pass
        // them through varyings; a runtime shader has no raster vertex stage.
        val shaderRaw = fragmentRaw?.let { fragment ->
            if (vertexRaw == null) fragment else linkVertexVaryings(vertexRaw, fragment) ?: return null
        } ?: shaderStages.firstOrNull { !it.first.contains("vertex", true) }?.second
            ?: shaderStages.firstOrNull()?.second
        val shader = shaderRaw?.let { raw ->
            parseParams(xml, strings).map { it.id }.filter { it in Intrinsics }
                .fold(raw) { code, id -> code.replace(Regex("""\b$id\b(?!\s*\()"""), id + "_p") }
        }
        val passes = parsePasses(xml)
        // A pack readme can carry an <effect> tag with no shader, pass, script or
        // controls. It is metadata, not something that can be applied to a layer.
        if (shader == null && passes.isEmpty() && params.isEmpty() && !xml.contains("<script")) return null
        val name = label("name", tagAttr("name-en") ?: tagAttr("name"), strings).ifBlank {
            id.substringAfterLast('.').replace('-', ' ').replaceFirstChar { it.uppercase() }
        }
        val description = label("desc", tagAttr("desc-en") ?: tagAttr("desc"), strings).takeIf { it.isNotBlank() } ?: "Alight Motion effect"
        val category = Regex("""<effect\s+[^>]*category="([^"]+)""" + "\"").find(xml)?.groupValues?.get(1) ?: "other"
        val textures = textureIds(xml)
        // A <cycle> is Alight's colour-wheel palette texture; it has no
        // picture, so the shader gets a generated rainbow instead.
        val cycles = Regex("""<cycle\s+[^>]*\bid="([^"]+)"""").findAll(xml)
            .map { it.groupValues[1] }.filter { it.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) }.toSet()
        // Shutter twins (idFim) are only declared when the effect actually has
        // a <shutter> and the shader reads the twin.
        val twins = if (xml.contains("<shutter")) params.filter { p ->
            Regex("""\b${Regex.escape(p.id)}Fim\b""").containsMatchIn(shader.orEmpty())
        }.mapTo(LinkedHashSet()) { it.id } else emptySet()
        val chained = shader?.let { if (passes.size > 1) translatePasses(it, params, passes, textures, twins) else null }
        val stages = shader?.let { if (passes.size > 1) nativePasses(id, it, params, passes, textures, twins) else null }
        val engine = stages?.let { engineStages(it, downsampleOf(xml)) }
        val native = engine?.second
        val stem = id.substringAfterLast('.')
        val auto = shader == null && (stem in AutoEffects || stem in NativeScriptEffects)
        val alpha = shader == null && stem in OpacityEffects
        val part = stem == "growparts" || stem == "shakeparts"
        val sksl = if (engine != null) engine.first else chained ?: shader?.let { translate(it, params, textures, twins, cycles) } ?: when {
            auto -> null
            alpha -> null
            else -> fallback(name, category, params)
        }
        val key = "am-" + id.substringAfterLast('.').lowercase().replace(Regex("[^a-z0-9]+"), "") + "-" + digest(id).take(4)
        val resourcePaths = Regex("""<texture\s+([^>]*?)/?>""").findAll(xml).mapNotNull { match ->
            val attrs = match.groupValues[1]
            val textureId = Regex("""\bid="([^"]+)"""").find(attrs)?.groupValues?.get(1) ?: return@mapNotNull null
            val src = Regex("""\bsrc="([^"]+)"""").find(attrs)?.groupValues?.get(1) ?: return@mapNotNull null
            textureId to src
        }.toMap()
        val note = when {
            chained != null -> "$description · ${passes.size}-stage Alight shader"
            auto -> "$description · Alight transform controls"
            alpha -> "$description · Alight opacity controls"
            else -> description
        }
        val finalSksl = sksl?.let { polish(it, params, shader.orEmpty()) }
        val finalPasses = native.orEmpty().map { it.copy(sksl = it.sksl?.let { code -> polish(code, params, shader.orEmpty()) }) }
        // Data textures (texelFetch and friends) have no equivalent here: such an effect cannot run.
        if ((listOfNotNull(finalSksl) + finalPasses.mapNotNull { it.sksl }).any { Untranslated.containsMatchIn(it.replace(Comments, "")) }) return null
        return EffectDefinition(id, key, name, mapCategory(category), note, params, finalSksl?.let(::es3), native = auto || alpha, status = "ok",
            alsoIn = listOf("external"), page = key, passes = finalPasses.map { it.copy(sksl = it.sksl?.let(::es3)) }, resourcePaths = resourcePaths,
            applyToChildren = part)
    }

    /**
     * Moves uniform-only vertex varyings into fragment helper functions.
     * 3D effects such as Torus calculate a matrix in the vertex main and read
     * it from a fragment varying. Preserve that calculation in the runtime
     * fragment shader instead of silently dropping the vertex stage.
     */
    private fun linkVertexVaryings(vertexRaw: String, fragmentRaw: String): String? {
        val vertex = common(expandMacros(vertexRaw))
        val main = Regex("""void\s+main\s*\(\s*\)\s*\{""").find(vertex) ?: return null
        val open = main.range.last
        val close = matchingBrace(vertex, open) ?: return null
        val body = vertex.substring(open + 1, close)
        val declarations = Regex(
            """(?m)^[ \t]*(?:varying|out)\s+((?:float|half|int|bool)(?:[234](?:x[234])?)?)\s+(\w+)\s*;"""
        ).findAll(vertex).toList()
        if (declarations.isEmpty()) return fragmentRaw
        val linked = declarations.filter { declaration ->
            val name = declaration.groupValues[2]
            Regex("""\b""" + Regex.escape(name) + """\b""").containsMatchIn(fragmentRaw)
        }
        if (linked.isEmpty()) return fragmentRaw

        val preamble = vertex.substring(0, main.range.first).replace(
            Regex("""(?m)^[ \t]*(?:precision|varying|attribute|uniform|#version|#extension)\b[^\n]*\r?\n?"""), ""
        ).trim()
        val helpers = StringBuilder()
        if (preamble.isNotEmpty()) helpers.appendLine(preamble)
        for (declaration in linked) {
            val type = declaration.groupValues[1]
            val name = declaration.groupValues[2]
            val assignment = Regex("""\b""" + Regex.escape(name) + """\s*=\s*([^;]+);""").find(body) ?: return null
            val prefix = body.substring(0, assignment.range.first)
                .replace(Regex("""\bvertShaderInit\s*\(\s*\)\s*;?"""), "")
                .trim()
            // Raster built-ins/attributes are not available to a Skia runtime
            // shader. Refuse that varying rather than generate a broken effect.
            if (Regex("""\b(?:gl_Position|gl_PointSize|gl_VertexID|gl_InstanceID)\b""").containsMatchIn(prefix)) return null
            val helper = "__amVertex_" + name
            helpers.appendLine(type + " " + helper + "() {")
            for (local in declarations) {
                helpers.appendLine("    " + local.groupValues[1] + " " + local.groupValues[2] + ";")
            }
            if (prefix.isNotEmpty()) helpers.appendLine(prefix)
            helpers.appendLine("    " + name + " = " + assignment.groupValues[1] + ";")
            helpers.appendLine("    return " + name + ";")
            helpers.appendLine("}")
        }

        var fragment = fragmentRaw
        for (declaration in linked) {
            val type = declaration.groupValues[1]
            val name = declaration.groupValues[2]
            fragment = fragment.replace(
                Regex("""(?m)^[ \t]*(?:varying|in|out)\s+[^;\n]*\b""" + Regex.escape(name) + """\s*;\s*\r?\n?"""), ""
            )
            fragment = Regex("""\b""" + Regex.escape(name) + """\b""").replace(fragment, "__amVertex_" + name + "()")
        }
        return helpers.toString() + "\n" + fragment
    }
    /** Some community packs store the effect id as ASCII hex instead of text. */
    private fun decodeEffectId(raw: String): String {
        if (raw.length < 16 || raw.length % 2 != 0) return raw
        if (!raw.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return raw
        val text = runCatching {
            ByteArray(raw.length / 2) { raw.substring(it * 2, it * 2 + 2).toInt(16).toByte() }.toString(Charsets.UTF_8)
        }.getOrNull() ?: return raw
        return text.takeIf { it.startsWith("com.") || it.startsWith("absent.") } ?: raw
    }

    private fun strings(xml: String): Map<String, String> = Regex("""<string\s+name="([^"]+)">([^<]*)</string>""")
        .findAll(xml).associate { it.groupValues[1] to it.groupValues[2].trim() }

    private fun label(id: String, raw: String?, strings: Map<String, String>): String {
        val value = raw?.trim().orEmpty()
        val key = when {
            value.startsWith("@string/") -> value.substringAfterLast('/')
            value.startsWith("@am:string/") -> value.substringAfter("@am:string/")
            value.startsWith("@") -> value.substringAfterLast('/')
            else -> return value.ifBlank { id.replace('_', ' ') }
        }
        return strings[key] ?: key.replace('_', ' ')
    }

    private fun parseParams(xml: String, strings: Map<String, String>): List<EffectParam> {
        val out = ArrayList<EffectParam>()
        val tag = Regex("""<(spinner|slider|switch|point|xyz|color|selector|int|texture|orient|hue-disc|float)\s+([^>]*?)/?>""", RegexOption.DOT_MATCHES_ALL)
        for (m in tag.findAll(xml)) {
            val kind = m.groupValues[1]
            val attrs = m.groupValues[2]
            fun attr(n: String): String? = Regex("""(?:^|\s)$n="([^"]*)"""").find(attrs)?.groupValues?.get(1)
            val id = attr("id") ?: continue
            // Alight's <orient> is an engine-provided matrix, not an editable scalar parameter.
            if (kind == "orient") continue
            if (kind == "texture" && id in setOf("inputImg", "comp", "image", "input", "output", "src", "hblur", "vblur", "xDistBuf", "yDistBuf",
                    "blurBuf", "downImg", "ds1", "ds2", "surfBuf", "hdist", "hstreak", "vstreak", "blurImg", "content", "edge", "rgbanoise")) continue
            val rawDefault = attr("default") ?: attr("value") ?: ""
            val shown = label(id, attr("label-en") ?: attr("label"), strings)
            val type = attr("type").orEmpty()
            val numeric = rawDefault.trim().toFloatOrNull() ?: 0f
            val low = attr("min")?.toFloatOrNull() ?: if (numeric < 0f) -1f else 0f
            val high = attr("max")?.toFloatOrNull()?.takeIf { it > low } ?: maxOf(numeric + 1f, low + 1f)
            val step = attr("step")?.toFloatOrNull() ?: if (type == "integer") 1f else 0.01f
            when (kind) {
                "spinner" ->
                    out += EffectParam(id, shown, if (type == "angle") "angle" else "float",
                        format(numeric.coerceIn(low, high)), low, high, step, percent = type == "percent",
                        unit = when (type) { "percent" -> "%"; "hz" -> "Hz"; else -> "" })
                "slider", "int", "orient", "float" ->
                    out += EffectParam(id, shown, if (type == "angle") "angle" else "float",
                        format(numeric.coerceIn(low, high)), low, high, step, percent = type == "percent",
                        unit = if (type == "percent") "%" else "")
                "hue-disc" -> {
                    val parts = rawDefault.split(',').mapNotNull { it.trim().toFloatOrNull() }
                    val values = List(3) { format(parts.getOrElse(it) { if (it == 1) 1f else 0f }) }
                    out += EffectParam(id, shown, "hue", values.joinToString(","), -360f, 360f, 0.1f)
                }
                "switch" -> out += EffectParam(id, shown, "switch", if (rawDefault == "true" || rawDefault == "1") "true" else "false")
                "point", "xyz" -> {
                    // Twin-format packs spell the default as defaultX/defaultY(/defaultZ)
                    // attributes instead of one comma-separated value.
                    val p = rawDefault.split(',').mapNotNull { it.trim().toFloatOrNull() }
                        .ifEmpty { listOfNotNull(attr("defaultX"), attr("defaultY"), attr("defaultZ")).mapNotNull { it.toFloatOrNull() } }
                    val count = if (kind == "xyz") 3 else 2
                    val values = List(count) { format(p.getOrElse(it) { 0f }) }
                    out += EffectParam(id, shown, if (count == 3) "point3" else "point", values.joinToString(","),
                        attr("min")?.toFloatOrNull() ?: -100000f, attr("max")?.toFloatOrNull() ?: 100000f, 1f)
                }
                "color" -> {
                    val colour = rawDefault.trim().lowercase().takeIf { Regex("#[0-9a-f]{6}([0-9a-f]{2})?").matches(it) } ?: "#ffffffff"
                    out += EffectParam(id, shown, "color", if (colour.length == 7) "#ff" + colour.drop(1) else colour)
                }
                "selector" -> {
                    val block = xml.substring(m.range.last + 1).substringBefore("</selector>")
                    // Twin-format packs carry the options in one attribute:
                    // options="Add|Screen|Multiply" with the default as an index.
                    val attrOptions = attr("options")?.split('|')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
                    val options = choices(block, strings).ifEmpty { attrOptions }
                    if (options.isNotEmpty()) {
                        val values = choiceValues(block).takeIf { it.size == options.size } ?: options.indices.map { it.toFloat() }
                        val actual = values.firstOrNull { kotlin.math.abs(it - numeric) < 0.0001f } ?: values.first()
                        out += EffectParam(id, shown, "choice", format(actual), values.min(), values.max(), 1f,
                            options = options, choiceValues = values)
                    }
                }
            }
        }
        return out.distinctBy { it.id }
    }

    private fun choices(block: String, strings: Map<String, String>): List<String> =
        Regex("""<(?:choice|option)\b[^>]*label="([^"]*)""" + "\"").findAll(block)
            .map { label(it.groupValues[1].substringAfterLast('/'), it.groupValues[1], strings) }
            .filter { it.isNotBlank() }.toList()

    private fun choiceValues(block: String): List<Float> =
        Regex("""<(?:choice|option)\b[^>]*value="([^"]*)""" + "\"").findAll(block)
            .mapNotNull { it.groupValues[1].trim().toFloatOrNull() }.toList()

    private fun fallback(name: String, category: String, params: List<EffectParam>): String {
        val ids = params.map { it.id }.filter { it.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) }.toSet()
        fun has(id: String) = id in ids
        fun ref(id: String, fallback: String) = if (has(id)) id else fallback
        val strength = ref("strength", ref("radius", ref("amount", "0.25")))
        val amount = ref("amount", ref("alpha", "1.0"))
        val angle = ref("angle", "0.0")
        val tint = ref("color", ref("tint", "float4(1.0)"))
        val lower = (name + " " + category).lowercase()
        val body = when {
            "blur" in lower -> """
                float r = max(abs($strength), 0.02) * 0.04;
                float ca = cos($angle * 0.0174532925);
                float sa = sin($angle * 0.0174532925);
                float3 sum = float3(0.0);
                sum += float3(image.eval(coord).rgb);
                sum += float3(image.eval(coord + float2(ca, sa) * r * amSize).rgb);
                sum += float3(image.eval(coord - float2(ca, sa) * r * amSize).rgb);
                sum += float3(image.eval(coord + float2(-sa, ca) * r * amSize).rgb);
                sum += float3(image.eval(coord - float2(-sa, ca) * r * amSize).rgb);
                return half4(sum / 5.0, image.eval(coord).a);
            """.trimIndent()
            "glow" in lower -> """
                float r = max(abs($strength), 0.02) * 0.06;
                float3 sum = float3(0.0);
                half4 src = image.eval(coord);
                sum += float3(image.eval(coord + float2(r, 0.0) * amSize).rgb);
                sum += float3(image.eval(coord - float2(r, 0.0) * amSize).rgb);
                sum += float3(image.eval(coord + float2(0.0, r) * amSize).rgb);
                sum += float3(image.eval(coord - float2(0.0, r) * amSize).rgb);
                float3 glow = sum * 0.25 * $amount;
                return half4(1.0 - (1.0 - float3(src.rgb)) * (1.0 - glow * $tint.rgb), src.a);
            """.trimIndent()
            "distort" in lower || "warp" in lower || "ripple" in lower || "wave" in lower -> """
                float2 uv = coord / amSize;
                float2 d = uv - 0.5;
                float k = max(abs($strength), 0.02) * 0.12;
                uv += d * sin(length(d) * 24.0 + amTime * 2.0) * k;
                return image.eval(clamp(uv, float2(0.0), float2(1.0)) * amSize);
            """.trimIndent()
            "key" in lower || "matte" in lower -> """
                half4 c = image.eval(coord);
                float l = dot(float3(c.rgb), float3(0.2126, 0.7152, 0.0722));
                float a = smoothstep(max($amount, 0.001), 1.0, l);
                return half4(float3(c.rgb) * a, c.a * a);
            """.trimIndent()
            else -> """
                half4 c = image.eval(coord);
                float3 graded = float3(c.rgb) * $tint.rgb;
                return half4(mix(float3(c.rgb), graded, clamp($amount, 0.0, 1.0)), c.a);
            """.trimIndent()
        }
        val header = buildString {
            appendLine("uniform shader image;")
            appendLine("uniform float2 amSize;")
            appendLine("uniform float amTime;")
        appendLine("uniform float amDuration;")
            val reserved = ReservedUniforms
            for (p in params) {
                if (p.id in reserved || !p.id.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) continue
                val type = when (p.kind) { "point" -> "float2"; "point3", "hue" -> "float3"; "color" -> "float4"; "text" -> null; else -> "float" }
                if (type != null) appendLine("uniform $type ${p.id};")
            }
        }
        return header + "half4 main(float2 coord) {\n" + body + "\n}\n"
    }

    private data class Pass(val target: String?, val effect: String?)

    private fun parsePasses(xml: String): List<Pass> = Regex("""<pass\b([^>]*)>""").findAll(xml).map { match ->
        val attrs = match.groupValues[1]
        // A pass is either self-closing (<pass target="x"/>) or an explicit
        // open/close pair (<pass target="x"></pass>).  Alight's own XML uses
        // both forms; recognising only the first one collapsed every second
        // and later pass into a single full-screen shader.
        val target = Regex("""\btarget="([^"]*)""").find(attrs)?.groupValues?.get(1)
        val effect = Regex("""\beffect="([^"]*)""").find(attrs)?.groupValues?.get(1)
        Pass(target, effect)
    }.toList()

    /**
     * Rebuilds an acPass shader as ordered shader functions.  A buffer texture
     * read becomes a call to the function that produced that target, so the
     * original horizontal/vertical, distance-field and similar chains keep
     * their real intermediate data instead of being collapsed into a random
     * generic filter.
     */
    private data class Stage(val sksl: String, val target: String?)

    private val BufferName = Regex("[A-Za-z][A-Za-z0-9_]{0,31}")

    private fun bufferName(t: String?): String? = t?.takeIf { it.isNotBlank() && it != "image" && it != "comp" && it != "backdrop" && BufferName.matches(it) }

    /** Buffers a pass may read: only those written by earlier passes (the engine rejects anything else). */
    private fun earlierBuffers(passes: List<Pass>, index: Int): List<String> = passes.take(index).mapNotNull { bufferName(it.target) }.distinct()

    private fun downsampleOf(xml: String): Map<String, Int> = Regex("""<texture\s+([^>]*?)/?>""").findAll(xml).mapNotNull { m ->
        val attrs = m.groupValues[1]
        val id = Regex("""\bid="([^"]+)"""").find(attrs)?.groupValues?.get(1) ?: return@mapNotNull null
        val n = Regex("""\bdownsample="(\d+)"""").find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: return@mapNotNull null
        id to n.coerceIn(1, 8)
    }.toMap()

    /**
     * The engine runs every pass but the last into a named buffer and the last one as the effect itself,
     * so the final pass becomes the main shader. Null when the passes cannot be expressed that way.
     */
    private fun engineStages(stages: List<Stage>, downsample: Map<String, Int>): Pair<String, List<EffectPass>>? {
        if (stages.size < 2) return null
        val buffers = stages.dropLast(1)
        val names = buffers.map { bufferName(it.target) ?: return null }
        if (names.distinct().size != names.size || names.size > 7) return null
        return stages.last().sksl to buffers.mapIndexed { i, st -> EffectPass(names[i], st.sksl, null, downsample[names[i]] ?: 1) }
    }

    private fun nativePasses(id: String, source: String, params: List<EffectParam>, passes: List<Pass>, textures: Set<String>, twins: Set<String> = emptySet()): List<Stage>? {
        // Helpers that take a sampler2D are specialised once, so every pass sees the same renamed copies.
        val clean = specializeSampler(common(expandMacros(source)))
        val orientType = orientationUniformType(clean)
        val allTargets = passes.mapNotNull { it.target?.takeIf { t -> t.isNotBlank() && t != "image" && t != "comp" } }.distinct()
        if (!clean.contains("acPass")) {
            val images = textures - allTargets.toSet()
            val out = ArrayList<Stage>(passes.size)
            for ((index, pass) in passes.withIndex()) {
                val seen = earlierBuffers(passes, index)
                val targetHeader = buildString { for (t in seen) appendLine("uniform shader $t;") }
                val helper = pass.effect?.let(::decodeEffectId)?.takeIf { it != id }
                if (helper != null) {
                    val shader = when {
                        helper.contains("blur", true) -> blurShader()
                        helper.contains("findedges", true) -> edgeShader()
                        else -> null
                    }
                    if (shader != null) {
                        out += Stage(shader, pass.target?.takeIf { it.isNotBlank() })
                        continue
                    }
                }
                val (helpers, body) = splitMain(specializeSampler(clean))
                var stage = convertBody(body, "coord", emptyMap(), images)
                stage = sampleTargets(stage, seen, allTargets - seen.toSet())
                stage = stage.replace(Regex("""\bgl_FragColor\s*=\s*([^;]+);"""), "return $1;")
                stage = Regex("""\bfragColor\s*=\s*([^;]+);""").replace(stage, "return $1;")
                stage = stage.replace(Regex("""\breturn\s*;"""), "return half4(0.0);")
                val shader = header(params, images, twins, orientation = orientType) + targetHeader + helperCode(helpers, images, seen, allTargets - seen.toSet()) +
                    "half4 main(float2 coord) {\namCoord = coord;\n" + stage + "\n}\n"
                out += Stage(skslSafe(shader, params), pass.target?.takeIf { it.isNotBlank() })
            }
            return out
        }
        val main = Regex("""void\s+main\s*\(\s*\)\s*\{""").find(clean) ?: return null
        val open = main.range.last
        val close = matchingBrace(clean, open) ?: return null
        val body = clean.substring(open + 1, close)
        val branches = branches(body)
        val first = Regex("""if\s*\(\s*acPass\s*==\s*\d+\s*\)\s*\{""").find(body)?.range?.first ?: 0
        val preamble = body.substring(0, first)
        val suffix = body.substring(branchEnd(body) + 1)
        val targets = passes.mapNotNull { it.target?.takeIf { t -> t.isNotBlank() && t != "image" && t != "comp" } }.distinct()
        val images = textures - targets.toSet()
        val out = ArrayList<Stage>(passes.size)
        for (i in passes.indices) {
            val seen = earlierBuffers(passes, i)
            val targetHeader = buildString { for (t in seen) appendLine("uniform shader $t;") }
            val helper = passes[i].effect?.let(::decodeEffectId)?.takeIf { it != id }
            if (helper != null && helper.contains("blur", true)) {
                out += Stage(blurShader(), passes[i].target?.takeIf { it.isNotBlank() })
                continue
            }
            val branch = branches[i] ?: if (i == passes.lastIndex) branches[-1] else null
            var stage = common(passCode(branches[i], branch, preamble, suffix))
            stage = Regex("""\bacPass\b""").replace(stage, i.toString())
            stage = specializeSampler(stage)
            stage = convertBody(stage, "coord", emptyMap(), images)
            stage = sampleTargets(stage, seen, targets - seen.toSet())
            stage = stage.replace(Regex("""\bgl_FragColor\s*=\s*([^;]+);"""), "return $1;")
            stage = Regex("""\bfragColor\s*=\s*([^;]+);""").replace(stage, "return $1;")
            stage = stage.replace(Regex("""\breturn\s*;"""), "return half4(0.0);")
            val shader = header(params, images, twins, orientation = orientType) + targetHeader + Regex("""\\bacPass\\b""").replace(helperCode(splitMain(specializeSampler(clean)).first, images, seen, targets - seen.toSet()), i.toString()) +
                "half4 main(float2 coord) {\namCoord = coord;\n" + stage + "\n}\n"
            out += Stage(skslSafe(shader, params), passes[i].target?.takeIf { it.isNotBlank() })
        }
        return out
    }

    private fun blurShader(): String = buildString {
        appendLine("uniform shader image;")
        appendLine("uniform float2 amSize;")
        appendLine("uniform float4 screen;")
        appendLine("uniform float2 layer;")
        appendLine("uniform float3x3 toLayer;")
        appendLine("uniform float3x3 fromLayer;")
        appendLine("uniform float2 acScreenSize;")
        appendLine("uniform float2 acLayerSize;")
        appendLine("uniform float2 acLayerCenter;")
        appendLine("uniform float2 acLayerCenterNorm;")
        appendLine("uniform float2 acLayerPivot;")
        appendLine("uniform float2 acVelocity;")
        appendLine("uniform float acScaleVelocity;")
        appendLine("uniform float acAngularVelocity;")
        appendLine("uniform float2 acProjectSize;")
        appendLine("uniform float acShowGuides;")
        appendLine("uniform float2 acPreviewSize;")
        appendLine("uniform float3x3 acLayerToScreen;")
        appendLine("uniform float3x3 acScreenToLayer;")
        appendLine("uniform float acLayerSizeNorm;")
        appendLine("uniform float amTime;")
        appendLine("uniform float amDuration;")
        appendLine("uniform float amDivisor;")
        appendLine("uniform float featureSize;")
        appendLine("half4 main(float2 coord) {")
        appendLine("float2 uv = (coord - screen.xy) / max(screen.zw, float2(1.0));")
        appendLine("float2 px = vec2(0.0015) * max(featureSize, 1.0) / 50.0;")
        appendLine("float4 sum = float4(0.0);")
        appendLine("for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) sum += image.eval((uv + float2(float(x) * px.x, float(y) * px.y)) * screen.zw + screen.xy);")
        appendLine("return sum / 25.0;")
        appendLine("}")
    }

    private fun edgeShader(): String = buildString {
        appendLine("uniform shader image;")
        appendLine("uniform float2 amSize;")
        appendLine("uniform float4 screen;")
        appendLine("half4 main(float2 coord) {")
        appendLine("float2 px = max(screen.zw, float2(1.0)) / max(amSize, float2(1.0));")
        appendLine("float l = dot(float3(image.eval(coord).rgb), float3(0.2126, 0.7152, 0.0722));")
        appendLine("float lx = dot(float3(image.eval(coord + float2(px.x, 0.0)).rgb), float3(0.2126, 0.7152, 0.0722));")
        appendLine("float ly = dot(float3(image.eval(coord + float2(0.0, px.y)).rgb), float3(0.2126, 0.7152, 0.0722));")
        appendLine("float edge = clamp(length(float2(lx - l, ly - l)) * 2.0, 0.0, 1.0);")
        appendLine("return half4(half3(edge), 1.0);")
        appendLine("}")
    }

    private fun translatePasses(source: String, params: List<EffectParam>, passes: List<Pass>, textures: Set<String>, twins: Set<String> = emptySet()): String? {
        val clean = common(expandMacros(source))
        val orientType = orientationUniformType(clean)
        if (clean.contains("acPass")) return null
        val main = Regex("""void\s+main\s*\(\s*\)\s*\{""").find(clean) ?: return null
        val open = main.range.last
        val close = matchingBrace(clean, open) ?: return null
        val body = clean.substring(open + 1, close)
        val branches = branches(body)
        val first = Regex("""if\s*\(\s*acPass\s*==\s*\d+\s*\)\s*\{""").find(body)?.range?.first ?: 0
        val preamble = body.substring(0, first)
        val suffix = body.substring(branchEnd(body) + 1)
        val targets = HashMap<String, Int>()
        for (i in passes.indices) passes[i].target?.takeIf { it.isNotBlank() }?.let { targets[it] = i }
        val images = textures - targets.keys
        val stages = ArrayList<String>(passes.size)
        for (i in passes.indices) {
            val branch = branches[i] ?: if (i == passes.lastIndex) branches[-1] else null
            var stage = common(passCode(branches[i], branch, preamble, suffix))
            stage = Regex("""\bacPass\b""").replace(stage, i.toString())
            stage = convertBody(stage, "uv", targets, images, normalized = true)
            stage = stage.replace(Regex("""\bgl_FragColor\s*=\s*([^;]+);"""), "return $1;")
            stage = Regex("""\bfragColor\s*=\s*([^;]+);""").replace(stage, "return $1;")
            stage = stage.replace(Regex("""\breturn\s*;"""), "return half4(0.0);")
            stages += stage
        }
        val out = StringBuilder(header(params, images, twins, orientation = orientType))
        for (i in stages.indices) out.append("half4 pass").append(i).append("(float2 uv);\n")
        for (i in stages.indices) {
            out.append("half4 pass").append(i).append("(float2 uv) {\n")
            out.append(stages[i]).append('\n').append("}\n")
        }
        out.append("half4 main(float2 coord) {\nreturn pass").append(passes.lastIndex).append("(AcScreenNorm(coord));\n}\n")
        return out.toString()
    }

    /**
     * A pass that has its own branch ends in a return, so the shared code that follows the branches
     * (the final composite) belongs only to passes without one.
     */
    private fun passCode(own: String?, branch: String?, preamble: String, suffix: String): String =
        if (own != null && Regex("""\breturn\b""").containsMatchIn(own)) preamble + own else preamble + branch.orEmpty() + suffix

    private fun matchingBrace(text: String, open: Int): Int? {
        var depth = 0
        for (i in open until text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> if (--depth == 0) return i
            }
        }
        return null
    }

    private fun branches(body: String): Map<Int, String> {
        val out = HashMap<Int, String>()
        val pattern = Regex("""if\s*\(\s*acPass\s*==\s*(\d+)(?:\s*\|\|\s*acPass\s*==\s*(\d+))?\s*\)\s*\{""")
        val found = pattern.findAll(body).toList()
        for (match in found) {
            val open = match.range.last
            val close = matchingBrace(body, open) ?: continue
            val chunk = body.substring(open + 1, close)
            out[match.groupValues[1].toInt()] = chunk
            match.groupValues[2].takeIf { it.isNotBlank() }?.toInt()?.let { out[it] = chunk }
        }
        // A final plain else is the fallback for any pass index not named above.
        val last = found.lastOrNull()
        val close = last?.let { matchingBrace(body, it.range.last) }
        if (close != null) {
            val tail = body.substring(close + 1)
            val otherwise = Regex("""^\s*else\s*\{""").find(tail)
            if (otherwise != null) {
                val brace = close + 1 + otherwise.range.last
                val end = matchingBrace(body, brace)
                if (end != null) out[-1] = body.substring(brace + 1, end)
            }
        }
        return out
    }

    private fun branchEnd(body: String): Int {
        val pattern = Regex("""if\s*\(\s*acPass\s*==\s*\d+(?:\s*\|\|\s*acPass\s*==\s*\d+)?\s*\)\s*\{""")
        var end = 0
        val found = pattern.findAll(body).toList()
        for (match in found) {
            val close = matchingBrace(body, match.range.last) ?: continue
            if (close > end) end = close
        }
        val last = found.lastOrNull() ?: return end
        val close = matchingBrace(body, last.range.last) ?: return end
        val tail = body.substring(close + 1)
        val otherwise = Regex("""^\s*else\s*\{""").find(tail)
        if (otherwise != null) {
            val brace = close + 1 + otherwise.range.last
            val finish = matchingBrace(body, brace)
            if (finish != null && finish > end) end = finish
        }
        return end
    }

    /** Splits a GLSL stage into what surrounds main() and main's own body. */
    private fun splitMain(source: String): Pair<String, String> {
        val main = Regex("""void\s+main\s*\(\s*(?:void)?\s*\)\s*\{""").find(source) ?: return "" to source
        val close = matchingBrace(source, main.range.last) ?: return "" to source
        return source.removeRange(main.range.first, close + 1) to source.substring(main.range.last + 1, close)
    }

    /** Helper functions and constants of a multi-pass shader; amCoord stands in for the pixel position. */
    private fun helperCode(source: String, textures: Set<String>, targets: List<String>, blocked: List<String> = emptyList()): String {
        val own = source.replace(Regex("""(?m)^[ \t]*(?:#version|#ifdef|#endif|precision|uniform|varying|out)\b[^\n]*$"""), "")
        return "float2 amCoord;\n" + sampleTargets(convertBody(own, "amCoord", emptyMap(), textures), targets, blocked) + "\n"
    }

    /** Rewrites GLSL habits that SkSL rejects. */
    private val Intrinsics = setOf("abs", "acos", "all", "any", "asin", "atan", "ceil", "clamp", "cos", "cross", "degrees", "distance", "dot", "exp",
        "exp2", "floor", "fract", "inversesqrt", "length", "log", "log2", "max", "min", "mix", "mod", "normalize", "pow", "radians", "reflect",
        "refract", "saturate", "sign", "sin", "smoothstep", "sqrt", "step", "tan", "half", "float", "int", "bool", "sample", "shader",
        // names the engine reads as shader inputs, so a float param may not use them
        "bright", "blurred", "thresholds", "palette", "glyphs", "extent", "below")

    private val IntrinsicNames = setOf("distance", "mix", "refract", "length", "saturate", "reflect", "normalize", "dot", "cross", "clamp", "step", "smoothstep", "inverse", "transpose", "determinant")

    /** Last cleanups on a finished SkSL shader: GLSL leftovers, unit-less aliases and boolean uses of float switches. */
    private fun polish(shader: String, params: List<EffectParam>, source: String = ""): String {
        var s = shader
        // Params the GLSL declared as bool or int are floats here; every use is converted back to the declared type.
        val typed = HashSet<String>()
        for (p in params) {
            if (!p.id.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) continue
            val base = p.id.removeSuffix("_p")
            val kind = Regex("""\buniform\s+(?:(?:lowp|mediump|highp)\s+)?(bool|int)\s+$base\s*;""").find(source)?.groupValues?.get(1) ?: continue
            val keep = "uniform float ${p.id};"
            s = s.replace(keep, "\u0001")
            s = s.replace(Regex("""(?<![\w.])${p.id}\b(?!\s*=(?!=))"""), if (kind == "bool") "(${p.id} > 0.5)" else "int(${p.id})")
            s = s.replace("\u0001", keep)
            typed += p.id
        }
        s = s.replace(Regex("""\bprecision\s+(?:(?:lowp|mediump|highp)\s+)?\w+\s*;"""), "")
        s = s.replace(Regex("""\b(?:float4|half4)\s+return\b"""), "return")
        s = s.replace(Regex("""\b(varying|attribute)\s+(?=\w)"""), "")
        // GLSL multiplies a row vector by a matrix; the engine hands over 3x3 matrices.
        s = rowTimesMatrix(s)
        s = coerceArguments(s, params.filter { it.kind != "point" && it.kind != "point3" && it.kind != "color" && it.kind != "hue" && it.kind != "text" && it.id !in typed }.map { it.id })
        for (p in params) {
            if (p.kind != "switch" || p.id in typed || !p.id.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) continue
            val id = Regex.escape(p.id)
            s = s.replace(Regex("""(?<![\w.])$id\s*\?"""), "(${p.id} > 0.5) ?")
            s = s.replace(Regex("""!\s*$id\b(?!\s*[.(\[])"""), "(${p.id} <= 0.5)")
            s = s.replace(Regex("""(?<![\w.])$id(\s*)(&&|\|\|)"""), "(${p.id} > 0.5)$1$2")
            s = s.replace(Regex("""(&&|\|\|)(\s*)$id\b(?!\s*[.(\[=<>])"""), "$1$2(${p.id} > 0.5)")
        }
        // The composite below the layer is the engine's backdrop input.
        if (s.contains("uniform shader comp;")) {
            s = s.replace("uniform shader comp;", "uniform shader backdrop;").replace("uniform float2 compSize;\n", "")
                .replace(Regex("""\bcompSize\b"""), "screen.zw").replace(Regex("""\bcomp\b(?=\.eval)"""), "backdrop")
        }
        s = s.replace(Regex("""\btextureSize\s*\(\s*\w+\s*,\s*0\s*\)"""), "int2(max(acLayerSize, float2(1.0)))")
        for ((from, to) in Aliases) s = s.replace(Regex("""\b$from\b"""), to)
        s = s.replace(Regex("""\bacPass\b"""), "0")
        // A helper that reads the pixel being shaded gets it from the global the main function fills in.
        s = fixHelperCoord(s)
        if (Regex("""\bamCoord\b""").containsMatchIn(s)) {
            if (!Regex("""(?m)^\s*float2\s+amCoord\s*;""").containsMatchIn(s)) s = "float2 amCoord;\n$s"
            if (!s.contains("amCoord = coord;")) s = s.replace(Regex("""half4 main\(float2 coord\)\s*\{"""), "half4 main(float2 coord) {\namCoord = coord;")
        }
        // A user function that redefines an intrinsic is renamed together with its calls.
        for (name in IntrinsicNames) {
            if (Regex("""(?m)^\s*(?:float\d?(?:x\d)?|half\d?(?:x\d)?|int)\s+$name\s*\(""").containsMatchIn(s)) s = s.replace(Regex("""\b$name\s*\("""), "am_$name(")
        }
        s = intMath(s)
        if (Regex("""\bis(inf|nan)\s*\(""").containsMatchIn(s)) {
            s = s.replace(Regex("""\bisinf\s*\("""), "amIsInf(").replace(Regex("""\bisnan\s*\("""), "amIsNan(")
            val defs = buildString {
                for (t in listOf("float", "float2", "float3", "float4")) {
                    val b = if (t == "float") "bool" else "bool" + t.last()
                    if (t == "float") { appendLine("bool amIsInf(float x) { return abs(x) > 3.0e38; }"); appendLine("bool amIsNan(float x) { return !(x == x); }") }
                    else {
                        appendLine("$b amIsInf($t x) { return greaterThan(abs(x), $t(3.0e38)); }")
                        appendLine("$b amIsNan($t x) { return notEqual(x, x); }")
                    }
                }
            }
            val firstUse = Regex("""\bamIs(?:Inf|Nan)\(""").find(s)!!.range.first
            s = defs + s
        }
        s = s.replace(Regex("""\bdiscard\s*;"""), "return half4(0.0);")
        // A shader input has no .size in SkSL; the layer is the nearest honest answer.
        for (name in Regex("""uniform\s+shader\s+(\w+)\s*;""").findAll(s).map { it.groupValues[1] }.toList())
            s = s.replace(Regex("""\b$name\.size\b"""), "screen.zw")
        if (s.contains("gl_FragColor") || Regex("""\bfragColor\b""").containsMatchIn(s)) {
            val main = Regex("""half4 main\(float2 coord\)\s*\{""").find(s)
            if (main != null) {
                val open = main.range.last
                val close = matchingBrace(s, open)
                if (close != null) {
                    var body = s.substring(open + 1, close)
                    body = body.replace(Regex("""\b(gl_FragColor|fragColor)\b"""), "amColor").replace(Regex("""\breturn\s+half4\(0\.0\)\s*;"""), "return amColor;")
                    s = s.substring(0, open + 1) + "\nfloat4 amColor = float4(0.0);" + body + "\nreturn amColor;\n" + s.substring(close)
                }
            }
        }
        return s
    }

    /**
     * SkSL has min/max/clamp/abs only for floats. Calls whose arguments are all integers are routed
     * to small helper functions that are added to the shader when needed.
     */
    private fun intMath(shader: String): String {
        val ints = Regex("""\b(?:int|ivec2|int2)\s+(\w+)""").findAll(shader).map { it.groupValues[1] }.toSet()
        val pairs = Regex("""\b(?:ivec2|int2)\s+(\w+)""").findAll(shader).map { it.groupValues[1] }.toSet()
        if (ints.isEmpty() && !shader.contains("ivec2(") && !shader.contains("int2(") && !shader.contains("int(")) return shader
        fun floaty(a: String) = Regex("""\d\.\d*|\.\d|\bfloat|\bhalf|\bvec|\bfloat2|\bfloat3|\bfloat4|\bacLayerSize\b|\bscreen\b""").containsMatchIn(a.replace(Regex("""\b(?:ivec2|int2|int)\s*\("""), "("))
        fun intish(a: String): Boolean {
            if (a.contains('[')) return false
            if (Regex("""^\s*-?\d+\s*$""").matches(a)) return true
            if (Regex("""^\s*(?:ivec2|int2|int)\s*\((?:[^()]|\((?:[^()]|\([^()]*\))*\))*\)\s*$""").matches(a)) return true
            if (Regex("""\b(?:ivec2|int2|int)\s*\(""").containsMatchIn(a)) return !Regex("""\bfloat\s*\(|\d\.\d""").containsMatchIn(a.replace(Regex("""\b(?:ivec2|int2|int)\s*\((?:[^()]|\([^()]*\))*\)"""), "0")) 
            return Regex("""\b\w+\b""").findAll(a).any { it.value in ints } && !floaty(a)
        }
        fun pair(a: String) = Regex("""\b(?:ivec2|int2)\s*\(""").containsMatchIn(a) || Regex("""\b\w+\b(?!\s*\.)""").findAll(a).any { it.value in pairs && !Regex("""\b${it.value}\s*\.""").containsMatchIn(a) }
        val used = HashSet<String>()
        val out = StringBuilder()
        var at = 0
        val call = Regex("""(?<![\w.])(min|max|clamp)\s*\(""")
        while (true) {
            val m = call.find(shader, at) ?: break
            val open = m.range.last
            var depth = 1
            var p = open + 1
            val cuts = ArrayList<Int>()
            while (p < shader.length && depth > 0) {
                when (shader[p]) { '(' -> depth++; ')' -> depth--; ',' -> if (depth == 1) cuts += p }
                p++
            }
            if (depth != 0) break
            val argEnd = p - 1
            val bounds = listOf(open + 1) + cuts.map { it + 1 }
            val args = bounds.mapIndexed { i, b -> shader.substring(b, if (i < cuts.size) cuts[i] else argEnd) }
            val name = m.groupValues[1]
            val want = if (name == "clamp") 3 else 2
            if (args.size == want && args.all { intish(it) || (it.isNotBlank() && !floaty(it) && ints.isEmpty().not() && Regex("""^\s*\(?\s*-?\d+""").containsMatchIn(it)) } && args.any { Regex("""[A-Za-z_]""").containsMatchIn(it) }) {
                val vec = args.any { pair(it) }
                val helper = "am" + name.replaceFirstChar { it.uppercase() } + (if (vec) "I2" else "I")
                used += helper
                out.append(shader, at, m.range.first).append(helper).append('(')
                out.append(args.joinToString(",")).append(')')
                at = p
            } else {
                out.append(shader, at, p)
                at = p
            }
        }
        out.append(shader, at, shader.length)
        if (used.isEmpty()) return shader
        val defs = buildString {
            if ("amMinI" in used) appendLine("int amMinI(int a, int b) { return a < b ? a : b; }")
            if ("amMaxI" in used) appendLine("int amMaxI(int a, int b) { return a > b ? a : b; }")
            if ("amClampI" in used) appendLine("int amClampI(int x, int lo, int hi) { return x < lo ? lo : (x > hi ? hi : x); }")
            if ("amMinI2" in used) appendLine("int2 amMinI2(int2 a, int2 b) { return int2(a.x < b.x ? a.x : b.x, a.y < b.y ? a.y : b.y); }")
            if ("amMaxI2" in used) appendLine("int2 amMaxI2(int2 a, int2 b) { return int2(a.x > b.x ? a.x : b.x, a.y > b.y ? a.y : b.y); }")
            if ("amClampI2" in used) appendLine("int2 amClampI2(int2 x, int2 lo, int2 hi) { return int2(x.x < lo.x ? lo.x : (x.x > hi.x ? hi.x : x.x), x.y < lo.y ? lo.y : (x.y > hi.y ? hi.y : x.y)); }")
        }
        return defs + out.toString()
    }

    /** Splits call arguments at top-level commas. */
    private fun splitArgs(text: String): List<String> {
        val out = ArrayList<String>()
        var depth = 0
        var from = 0
        for (i in text.indices) when (text[i]) {
            '(', '[' -> depth++
            ')', ']' -> depth--
            ',' -> if (depth == 0) { out += text.substring(from, i); from = i + 1 }
        }
        out += text.substring(from)
        return out
    }

    private fun rowTimesMatrix(shader: String): String {
        val start = Regex("""\(?\s*\bfloat4\s*\(""")
        val tail = Regex("""\s*\)?\s*\*\s*(acLayerToScreen|acScreenToLayer)\b""")
        var s = shader
        var at = 0
        while (true) {
            val m = start.find(s, at) ?: break
            val open = m.range.last
            var depth = 1
            var p = open + 1
            while (p < s.length && depth > 0) { if (s[p] == '(') depth++ else if (s[p] == ')') depth--; p++ }
            if (depth != 0) break
            val after = Regex("""^\s*\*\s*(acLayerToScreen|acScreenToLayer)\b""").find(s.substring(p))
            if (after == null) { at = m.range.last + 1; continue }
            val args = splitArgs(s.substring(open + 1, p - 1)).map { it.trim() }
            val vector = when {
                args.size == 4 -> "float3(${args[0]}, ${args[1]}, ${args[3]})"
                args.size == 3 && args[1].matches(Regex("0\\.?0*")) && args[2].matches(Regex("1\\.?0*")) -> "float3(${args[0]}, 1.0)"
                args.size == 3 && args[1].matches(Regex("0\\.?0*")) && args[2].matches(Regex("0\\.?0*")) -> "float3(${args[0]}, 0.0)"
                else -> null
            }
            if (vector == null) { at = p; continue }
            val replaced = "(" + vector + " * " + after.groupValues[1] + ")"
            val keepParen = m.value.trimStart().startsWith("(")
            val cut = p + after.range.last + 1
            val end = if (keepParen && s.getOrNull(cut)?.let { it == ')' || s.substring(cut).trimStart().startsWith(")") } == true) cut + s.substring(cut).indexOf(')') + 1 else cut
            s = s.substring(0, m.range.first) + replaced + s.substring(end)
            at = m.range.first + replaced.length
        }
        return s
    }

    /** Float params handed to a function or variable that the GLSL declared int or bool get converted at the call. */
    private fun coerceArguments(shader: String, floatIds: List<String>): String {
        if (floatIds.isEmpty()) return shader
        val ids = floatIds.toSet()
        var s = shader
        val sig = Regex("""(?m)^[ \t]*(?:float\d?(?:x\d)?|half\d?|int\d?|bool|void)\s+(\w+)\s*\(([^)]*)\)\s*\{""")
        val types = HashMap<String, List<String>>()
        for (m in sig.findAll(s)) {
            val list = splitArgs(m.groupValues[2]).map { it.trim().removePrefix("const ").removePrefix("in ").trim().substringBefore(' ') }
            if (list.any { it == "int" || it == "bool" }) types[m.groupValues[1]] = list
        }
        for ((name, list) in types) {
            var at = 0
            while (true) {
                val m = Regex("""(?<![\w.])$name\s*\(""").find(s, at) ?: break
                val open = m.range.last
                var depth = 1
                var p = open + 1
                while (p < s.length && depth > 0) { if (s[p] == '(') depth++ else if (s[p] == ')') depth--; p++ }
                if (depth != 0) break
                val head = s.substring(maxOf(0, m.range.first - 12), m.range.first)
                if (Regex("""\b(?:float\d?|half\d?|int|bool|void)\s+$""").containsMatchIn(head)) { at = p; continue }
                val args = splitArgs(s.substring(open + 1, p - 1))
                if (args.size != list.size) { at = p; continue }
                val fixed = args.mapIndexed { i, a ->
                    val bare = a.trim()
                    if (bare in ids) when (list[i]) { "int" -> a.replace(bare, "int($bare)"); "bool" -> a.replace(bare, "($bare > 0.5)"); else -> a } else a
                }
                val text = fixed.joinToString(",")
                s = s.substring(0, open + 1) + text + s.substring(p - 1)
                at = open + 1 + text.length + 1
            }
        }
        for (id in ids) {
            s = s.replace(Regex("""\b(int)\s+(\w+)\s*=\s*$id\s*;"""), "int $2 = int($id);")
            s = s.replace(Regex("""\b(bool)\s+(\w+)\s*=\s*$id\s*;"""), "bool $2 = ($id > 0.5);")
        }
        return s
    }

    private fun inMain(shader: String, change: (String) -> String): String {
        val main = Regex("""half4 main\(float2 coord\)\s*\{""").find(shader) ?: return shader
        val open = main.range.last
        val close = matchingBrace(shader, open) ?: return shader
        return shader.substring(0, open + 1) + change(shader.substring(open + 1, close)) + shader.substring(close)
    }

    private val Aliases = listOf(
        "acTamanhoDaTela" to "acScreenSize", "acTamanhoDaCamada" to "acLayerSize", "acCamadaParaTela" to "acLayerToScreen",
        "acTelaParaCamada" to "acScreenToLayer", "acParaTela" to "acLayerToScreen", "acCentroDaCamadaPx" to "acLayerCenter", "acCentroDaCamada" to "acLayerCenterNorm", "acTexelSize" to "(float2(1.0) / max(acLayerSize, float2(1.0)))",
        "acFrameDuration" to "(1.0 / 30.0)", "acCamada" to "float2(1.0)",
    )

    /** Inside helper functions that have no `coord` parameter, `coord` means the global amCoord. */
    private fun fixHelperCoord(shader: String): String {
        val head = Regex("""(?m)^[ \t]*(?:float\d?(?:x\d)?|half\d?|int\d?|bool|void)\s+(\w+)\s*\(([^)]*)\)\s*\{""")
        var out = shader
        var from = 0
        while (true) {
            val match = head.find(out, from) ?: break
            val open = match.range.last
            val close = matchingBrace(out, open) ?: break
            var next = close + 1
            if (match.groupValues[1] != "main" && !Regex("""\bcoord\b""").containsMatchIn(match.groupValues[2])) {
                val body = out.substring(open + 1, close)
                val fixed = body.replace(Regex("""(?<![\w.])coord\b"""), "amCoord")
                if (fixed != body) {
                    out = out.substring(0, open + 1) + fixed + out.substring(close)
                    next = open + 1 + fixed.length + 1
                }
            }
            from = next
        }
        return out
    }

    private fun skslSafe(shader: String, params: List<EffectParam>): String {
        var s = shader
        for (p in params) {
            if (p.kind != "switch" || !p.id.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) continue
            s = s.replace(Regex("""\bif\s*\(\s*${p.id}\s*\)"""), "if (${p.id} > 0.5)")
            s = s.replace(Regex("""\bif\s*\(\s*!\s*${p.id}\s*\)"""), "if (${p.id} <= 0.5)")
        }
        // SkSL has no integer max().
        s = s.replace(Regex("""\bmax\(\s*1\s*,\s*int\("""), "amMaxInt(1, int(")
        s = s.replace("float2(x * px.x, y * px", "float2(float(x) * px.x, float(y) * px")
        return if ("amMaxInt(" in s) "int amMaxInt(int a, int b) { if (a > b) { return a; } return b; }\n$s" else s
    }

    private fun translate(source: String, params: List<EffectParam>, textures: Set<String>, twins: Set<String> = emptySet(), cycles: Set<String> = emptySet()): String? {
        val orientType = orientationUniformType(source)
        var s = expandMacros(source)
        s = common(s)
        s = specializeSampler(s)
        if (cycles.isNotEmpty()) s = rewriteCycles(s, cycles)
        s = convertBody(s, "coord", emptyMap(), textures)
        s = s.replace(Regex("""void\s+main\s*\(\s*\)"""), "half4 main(float2 coord)")
        if (!s.contains("half4 main")) return null
        // Only main's own assignments become returns; helpers keep their `out` parameters and void returns.
        s = inMain(s) { body ->
            var b = body.replace(Regex("""\bgl_FragColor\s*=\s*([^;]+);"""), "return $1;")
            b = Regex("""\bfragColor\s*=\s*([^;]+);""").replace(b, "return $1;")
            b.replace(Regex("""\breturn\s*;"""), "return half4(0.0);")
        }
        return skslSafe(header(params, textures, twins, cycles, orientType) + s, params)
    }

    private fun textureIds(source: String): Set<String> =
        Regex("""<texture\s+([^>]*)/?>""").findAll(source).mapNotNull { m ->
            val attrs = m.groupValues[1]
            val id = Regex("""\bid="([^"]+)"""").find(attrs)?.groupValues?.get(1) ?: return@mapNotNull null
            val src = Regex("""\bsrcType="([^"]+)"""").find(attrs)?.groupValues?.get(1)
                ?: Regex("""\bsrc="([^"]+)"""").find(attrs)?.groupValues?.get(1).orEmpty()
            id.takeIf { id != "inputImg" && src != "buffer" }
        }.toSet()

    /** Alight exposes orientation as an engine matrix, not a numeric effect parameter. */
    private fun orientationUniformType(source: String): String? {
        if (!Regex("""\borient\b""").containsMatchIn(source)) return null
        // Alight 3D effects use mat4 even when orientation is multiplied by
        // another transform (Cube/Torus); 2D affine effects use a 3x3 matrix.
        return if (Regex("""\b(?:mat4|float4x4)\b""").containsMatchIn(source) ||
            Regex("""\b(?:vec4|float4)\s*\([^)]*\)\s*\*\s*orient\b""").containsMatchIn(source)) "float4x4" else "float3x3"
    }

    private fun header(params: List<EffectParam>, textures: Set<String>, twins: Set<String> = emptySet(), cycles: Set<String> = emptySet(), orientation: String? = null): String = buildString {
        appendLine("uniform shader image;")
        appendLine("uniform float2 amSize;")
        appendLine("uniform float4 screen;")
        appendLine("uniform float2 layer;")
        appendLine("uniform float3x3 toLayer;")
        appendLine("uniform float3x3 fromLayer;")
        appendLine("uniform float2 acScreenSize;")
        appendLine("uniform float2 acLayerSize;")
        appendLine("uniform float2 acLayerCenter;")
        appendLine("uniform float2 acLayerCenterNorm;")
        appendLine("uniform float2 acLayerPivot;")
        appendLine("uniform float2 acVelocity;")
        appendLine("uniform float acScaleVelocity;")
        appendLine("uniform float acAngularVelocity;")
        appendLine("uniform float2 acProjectSize;")
        appendLine("uniform float acShowGuides;")
        appendLine("uniform float2 acPreviewSize;")
        appendLine("uniform float3x3 acLayerToScreen;")
        appendLine("uniform float3x3 acScreenToLayer;")
        appendLine("uniform float acLayerSizeNorm;")
        orientation?.let { appendLine("uniform $it orient;") }
        appendLine("uniform float amTime;")
        appendLine("uniform float amDuration;")
        appendLine("uniform float amDivisor;")
        for (id in textures) if (id.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
            appendLine("uniform shader $id;")
            appendLine("uniform float2 ${id}Size;")
        }
        appendLine("float2 AcScreenNorm(float2 p) { return (p - screen.xy) / max(screen.zw, float2(1.0)); }")
        appendLine("float2 AcLayerNorm(float2 p) {")
        appendLine("    float3 h = toLayer * float3(p, 1.0);")
        appendLine("    return h.xy / max(layer, float2(1.0));")
        appendLine("}")
        appendLine("float2 AcLayerNormFromScreen(float2 s) { return AcLayerNorm(s * screen.zw + screen.xy); }")
        // Twin-format shaders sample the backdrop through acTela(); the editor
        // already hands that texture over in screen-normalized space.
        appendLine("float2 acTela(float2 p) { return p; }")
        val reserved = ReservedUniforms
        for (p in params) {
            if (p.id in reserved || !p.id.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) continue
            val type = when (p.kind) { "point" -> "float2"; "point3", "hue" -> "float3"; "color" -> "float4"; "text" -> null; else -> "float" }
            if (type != null) appendLine("uniform $type ${p.id};")
        }
        // Shutter twins: the engine binds idFim at the close of the shutter
        // and id at its open, so a shader can blur along the curve it moved.
        for (id in twins) {
            val p = params.firstOrNull { it.id == id } ?: continue
            val type = when (p.kind) { "point" -> "float2"; "point3", "hue" -> "float3"; "color" -> "float4"; "text" -> null; else -> "float" }
            if (type != null) appendLine("uniform $type ${id}Fim;")
        }
        if (cycles.isNotEmpty()) {
            appendLine("float4 aurea_cycle(float t) {")
            appendLine("    float h = fract(t) * 6.0;")
            appendLine("    float3 c = h + float3(0.0, 4.0, 2.0);")
            appendLine("    c = c - 6.0 * floor(c / 6.0);")
            appendLine("    return float4(clamp(abs(c - 3.0) - 1.0, 0.0, 1.0), 1.0);")
            appendLine("}")
        }
    }

    private fun convertBody(body: String, uv: String, targets: Map<String, Int>, textures: Set<String>, normalized: Boolean = false): String {
        var s = body
        s = s.replace("acScreenNorm", if (normalized) uv else "AcScreenNorm($uv)")
        s = s.replace("acLayerNorm", if (normalized) "AcLayerNormFromScreen($uv)" else "AcLayerNorm($uv)")
        s = s.replace("acTime", "amTime").replace("acDuration", "amDuration").replace("acResolution", "acPreviewSize")
        // Twin-format built-ins with no direct engine uniform. Per-letter and
        // draft-preview variants degrade to whole-layer constants instead of
        // failing the whole shader, so imported effects still apply cleanly.
        s = Regex("""\bacProgress\b""").replace(s, "(amDuration > 0.0 ? amTime / max(amDuration, 0.0001) : 0.0)")
        s = Regex("""\bacAspect\b""").replace(s, "(acPreviewSize.x / max(acPreviewSize.y, 1.0))")
        s = Regex("""\bacEscalaDePixel\b""").replace(s, "(acLayerSize.x / max(screen.zw.x, 1.0))")
        // The engine's input is always top-down, so the "upright input" flip
        // the original buffer needed is a no-op here.
        s = Regex("""\bacEntradaDePe\b""").replace(s, "0")
        // Pixel-exact reads: the layer image lives in screen space, so a layer
        // pixel index becomes its centre in device coordinates. texelFetch and
        // friends are rewritten with balanced parentheses by sampleTextures.
        s = s.replace("textureSize(inputImg, 0)", "ivec2(acLayerSize)")
        s = Regex("""\bacRascunho\b""").replace(s, "0")
        s = Regex("""\bacStateFresh\b""").replace(s, "1")
        s = Regex("""\bacTotalDeLetters\b""").replace(s, "1")
        s = Regex("""\bacLetra\b""").replace(s, "0")
        s = Regex("""\bacCaixaDaLetra\b""").replace(s, "float4(AcScreenNorm($uv), 1.0, 1.0)")
        s = Regex("""\bacCaixaDoTexto\b""").replace(s, "float4(AcScreenNorm($uv), 1.0, 1.0)")
        s = s.replace("gl_FragCoord", "float4($uv, 0.0, 1.0)")
        s = sampleTextures(s, uv, targets, textures)
        // inputImg is the layer's own content, so its pixel size is the layer
        // size, not the whole composition. Using screen.zw here made every
        // Alight shader that converts pixels to UV (blurs, outlines, edge
        // detection, noise, ...) operate at the wrong radius whenever the
        // layer was smaller than the project.
        s = s.replace("getTexSize(inputImg.size)", "acLayerSize")
        s = s.replace("inputImg.size", "acLayerSize")
        s = s.replace("getTexSize(comp.size)", "screen.zw")
        s = s.replace("comp.size", "screen.zw")
        for (id in textures) {
            s = s.replace("getTexSize($id.size)", "${id}Size").replace("$id.size", "${id}Size")
        }
        return promoteColorHalf(s) // loop bounds must stay constant in SkSL
    }

    private val coordNameTokens = listOf(
        "uv", "coord", "screen", "rect", "bound", "size", "resol", "frag", "pixel",
        "texel", "offset", "pivot", "center", "centre", "tamanho", "caixa", "ponto",
    )
    private val coordExprTokens = listOf("fragcoord", "coord", "screen", "aclayer", "acscreen", "size", "resol", "uv")

    /**
     * Promotes color-shaped vec3/vec4 (or float3/float4) declarations to
     * half3/half4, halving register pressure for color math on mobile GPUs.
     * Deliberately narrow so it cannot degrade output: uniforms keep their
     * declared type (the C++ fill binds floats), vec2/float scalars and
     * screen coordinates stay full precision, and any declaration whose
     * name or initializer is coordinate-derived is left alone. Constructors
     * and return types are untouched; implicit half->float conversion on
     * assignment/return keeps the surrounding math valid.
     */
    internal fun promoteColorHalf(s: String): String {
        val decl = Regex("""\b(vec|float)([34])(\s+)(\w+)(\s*(?==|;|,|\)|\[))""")
        return decl.replace(s) { m ->
            val name = m.groupValues[4]
            val start = m.range.first
            val before = s.substring(maxOf(0, start - 9), start)
            val lower = name.lowercase()
            val initEnd = s.indexOf(';', m.range.last).let { if (it < 0) s.length else it }
            val init = s.substring(m.range.last, minOf(initEnd, m.range.last + 96)).lowercase()
            if (before.endsWith("uniform ") || coordNameTokens.any { lower.contains(it) } ||
                coordExprTokens.any { init.contains(it) }
            ) m.value else "half${m.groupValues[2]}${m.groupValues[3]}$name${m.groupValues[5]}"
        }
    }

    /** SkSL has no sampler parameters, so every helper that takes a sampler2D becomes one
     *  concrete copy per image it is called with, wherever the call is, including calls
     *  made from inside another such helper. */
    private fun specializeSampler(source: String): String {
        if (!source.contains("sampler2D")) return source
        class Helper(val type: String, val sampler: String, val extras: String, val body: String, val marker: String) {
            val copies = LinkedHashMap<String, String>()
        }
        val signature = Regex("""\b(void|float|int|bool|[iub]?vec[234]|float[234]|half[234]?|mat[234])\s+(\w+)\s*\(\s*(?:(?:const|in|highp|mediump|lowp)\s+)*sampler2D\s+(\w+)\s*(?:,\s*([^)]*))?\)\s*\{""")
        val helpers = LinkedHashMap<String, Helper>()
        var s = source
        var from = 0
        while (true) {
            val match = signature.find(s, from) ?: break
            val close = matchingBrace(s, match.range.last)
            if (close == null) { from = match.range.last; continue }
            val (type, name, sampler, extras) = match.destructured
            // A marker keeps the place, so the copies stay in the order GLSL declared them.
            val marker = "/*am-helper-${helpers.size}*/"
            helpers[name] = Helper(type, sampler, extras.trim(), s.substring(match.range.last + 1, close), marker)
            s = s.substring(0, match.range.first) + marker + s.substring(close + 1)
            from = match.range.first + marker.length
        }
        if (helpers.isEmpty()) return source
        val call = Regex("""\b(${helpers.keys.joinToString("|")})\s*\(\s*(\w+)(?:\.texture)?\s*([,)])""")
        fun resolve(text: String, depth: Int): String = call.replace(text) { m ->
            val (name, image, after) = m.destructured
            val helper = helpers.getValue(name)
            val copy = "${name}_$image"
            if (image !in helper.copies && depth < 8) {
                helper.copies[image] = ""
                val body = Regex("""\b${Regex.escape(helper.sampler)}\b""").replace(helper.body) { image }
                helper.copies[image] = "\n${helper.type} $copy(${helper.extras}) {${resolve(body, depth + 1)}}\n"
            }
            if (after == ",") "$copy(" else "$copy()"
        }
        s = resolve(s, 0)
        for (helper in helpers.values) s = s.replace(helper.marker, helper.copies.values.joinToString(""))
        return s
    }

    private fun sampleTextures(source: String, uv: String, targets: Map<String, Int>, textures: Set<String>): String =
        rewriteTextures(source) { call, texture, coord ->
            val fetch = call == "texelFetch"
            when {
                texture == "inputImg" -> if (fetch) "image.eval(screen.xy + (vec2($coord) + 0.5) * screen.zw / max(acLayerSize, float2(1.0)))"
                    else "image.eval(($coord) * screen.zw + screen.xy)"
                texture == "comp" -> if (fetch) "comp.eval(screen.xy + (vec2($coord) + 0.5) * screen.zw / max(acLayerSize, float2(1.0)))"
                    else "comp.eval(($coord) * screen.zw + screen.xy)"
                texture in targets -> if (fetch) "pass${targets[texture]}(vec2($coord) / max(acLayerSize, float2(1.0)))"
                    else "pass${targets[texture]}(($coord))"
                texture in textures -> if (fetch) "$texture.eval(vec2($coord) + 0.5)" else "$texture.eval(($coord) * ${texture}Size)"
                else -> null
            }
        }

    private fun sampleTargets(source: String, targets: List<String>, blocked: List<String> = emptyList()): String =
        rewriteTextures(source) { call, texture, coord ->
            if (texture in blocked) "half4(0.0)"
            else if (texture !in targets) null
            else if (call == "texelFetch") "$texture.eval(screen.xy + (vec2($coord) + 0.5) * screen.zw / max(acLayerSize, float2(1.0)))"
            else "$texture.eval(($coord) * screen.zw + screen.xy)"
        }

    /** Rewrites texture2D/texture2DCv (and texelFetch) calls with balanced
     *  parentheses, so nested expressions such as (vec4(uv,0,1) * acLayerToScreen).xy survive intact. */
    private fun rewriteTextures(source: String, map: (String, String, String) -> String?): String {
        val out = StringBuilder(source.length + 64)
        var at = 0
        while (true) {
            val match = Regex("""\b(texelFetch|texture2DCv|texture2DProj|texture2D|texture)\s*\(""").find(source, at) ?: break
            val open = source.indexOf('(', match.range.first)
            var p = open + 1
            var depth = 1
            var comma = -1
            val commas = ArrayList<Int>(4)
            while (p < source.length && depth > 0) {
                when (source[p]) {
                    '(' -> depth++
                    ')' -> depth--
                    ',' -> if (depth == 1) {
                        if (comma < 0) comma = p
                        commas += p
                    }
                }
                if (depth == 0) break
                p++
            }
            if (depth != 0 || comma < 0) { out.append(source, at, p + 1); at = p + 1; continue }
            val call = match.groupValues[1]
            val texture = source.substring(open + 1, comma).trim().removeSuffix(".texture").trim()
            val secondEnd = commas.getOrNull(1) ?: p
            var coord = source.substring(comma + 1, secondEnd).trim()
            // GLSL sampler calls may carry an optional bias or gradient pair.
            // A runtime shader has no derivatives/bias, so the first coordinate
            // argument is the complete sample position for this use.
            if (call == "texture2DProj") coord = "($coord).xy / max(($coord).w, 1e-6)"
            val replacement = map(call, texture, coord)
            out.append(source, at, match.range.first)
            out.append(replacement ?: source.substring(match.range.first, p + 1))
            at = p + 1
        }
        out.append(source, at, source.length)
        return out.toString()
    }

    private fun rewriteCycles(source: String, cycles: Set<String>): String {
        var s = source
        for (id in cycles) {
            s = Regex("""texelFetch\s*\(\s*${Regex.escape(id)}\s*,\s*ivec2\s*\(([^,]+),\s*0\s*\)\s*,\s*0\s*\)""").replace(s) { m ->
                "aurea_cycle(float(${m.groupValues[1]}) / 256.0)"
            }
            s = Regex("""textureSize\s*\(\s*${Regex.escape(id)}\s*,\s*0\s*\)""").replace(s, "ivec2(256)")
        }
        return s
    }

    private fun expandMacros(source: String): String {
        val functions = ArrayList<Triple<String, List<String>, String>>()
        val objects = LinkedHashMap<String, String>()
        val lines = ArrayList<String>()
        for (line in source.lineSequence()) {
            val define = Regex("""^\s*#\s*define\s+([A-Za-z_][A-Za-z0-9_]*)(\(([^)]*)\))?\s*(.*)$""").find(line)
            if (define != null) {
                val name = define.groupValues[1]
                val args = define.groupValues[3]
                val body = define.groupValues[4].trim()
                if (args.isNotBlank()) functions += Triple(name, args.split(',').map { it.trim() }, body)
                else objects[name] = body
                continue
            }
            if (line.trimStart().startsWith("#")) continue
            lines += line
        }
        var text = lines.joinToString("\n")
        fun expandOne(name: String, params: List<String>, body: String, input: String): String {
            val out = StringBuilder(input.length + 32)
            var at = 0
            while (true) {
                val match = Regex("""\b${Regex.escape(name)}\s*\(""").find(input, at) ?: break
                var p = match.range.last + 1
                var depth = 1
                val args = ArrayList<String>()
                val argStart = p
                var piece = argStart
                while (p < input.length && depth > 0) {
                    when (input[p]) {
                        '(' -> depth++
                        ')' -> depth--
                        ',' -> if (depth == 1) {
                            args += input.substring(piece, p).trim()
                            piece = p + 1
                        }
                    }
                    if (depth == 0) break
                    p++
                }
                if (depth != 0) break
                args += input.substring(piece, p).trim()
                out.append(input, at, match.range.first)
                var replaced = body
                params.forEachIndexed { i, param -> replaced = Regex("""\b${Regex.escape(param)}\b""").replace(replaced, args.getOrElse(i) { "" }) }
                out.append(replaced)
                at = p + 1
            }
            out.append(input, at, input.length)
            return out.toString()
        }
        repeat(3) {
            for ((name, params, body) in functions) text = expandOne(name, params, body, text)
            for ((name, body) in objects) {
                text = Regex("""\b${Regex.escape(name)}\b""").replace(text, Regex.escapeReplacement(body))
            }
        }
        return text
    }

    private fun common(source: String): String = source
        .replace(Regex("""\bvec2\b"""), "float2").replace(Regex("""\bvec3\b"""), "float3").replace(Regex("""\bvec4\b"""), "float4")
        .replace(Regex("""\bmat2\b"""), "float2x2").replace(Regex("""\bmat3\b"""), "float3x3").replace(Regex("""\bmat4\b"""), "float4x4")
        .replace(Regex("""\b(?:highp|mediump|lowp)\b"""), "")
        .replace(Regex("""\bin\s+"""), "")
        .replace("acTime", "amTime").replace("acResolution", "acPreviewSize")
        // Twin-format (GLSL ES 3.00) shaders may declare the output explicitly.
        .replace(Regex("""(?m)^[ \t]*(?:out\s+)?(?:vec4|half4|float4)\s+fragColor\s*;[ \t]*\n?"""), "")
        .let { boundedIntLoops(boundedLoops(it)) }

    /** Alight shaders often loop with a float index and a uniform bound. SkSL
     *  only unrolls constant loops, so turn each one into a bounded integer
     *  loop and break on the original condition. */
    private fun boundedLoops(source: String): String {
        val pattern = Regex("""for\s*\(\s*float\s+(\w+)\s*=\s*([^;]+);\s*\1\s*(<=|>=|<|>)\s*([^;]+);\s*\1\s*(\+\+|--|[+\-]=\s*[^)]+)\)\s*\{""")
        var out = source
        var serial = 0
        while (true) {
            val match = pattern.find(out) ?: break
            val name = match.groupValues[1]
            val start = match.groupValues[2].trim()
            val op = match.groupValues[3]
            val end = match.groupValues[4].trim()
            val update = match.groupValues[5].replace(" ", "")
            val sign = if (update.startsWith("-")) "-" else ""
            val step = when {
                update == "++" -> "1.0"
                update == "--" -> "1.0"
                update.startsWith("+=") -> update.removePrefix("+=")
                update.startsWith("-=") -> update.removePrefix("-=")
                else -> "1.0"
            }
            val open = match.range.last
            var depth = 0
            var close = -1
            for (i in open until out.length) {
                if (out[i] == '{') depth++
                else if (out[i] == '}') {
                    depth--
                    if (depth == 0) { close = i; break }
                }
            }
            if (close < 0) break
            val id = "__i${serial++}"
            val delta = if (sign == "-") "-($step)" else step
            val header = "for (int $id = 0; $id < 512; $id++) { float $name = ($start) + ($delta) * float($id); if (!($name $op $end)) break; "
            out = out.substring(0, match.range.first) + header + out.substring(open + 1, close + 1) + out.substring(close + 1)
        }
        return out
    }

    /** SkSL only unrolls loops with a constant bound. Alight also uses
     *  uniform-bounded integer loops for sample counts and octave counts, so
     *  give each one a safe constant bound and break at the real condition. */
    private fun boundedIntLoops(source: String): String {
        val pattern = Regex("""for\s*\(\s*int\s+(\w+)\s*=\s*([^;]+);\s*\1\s*(<=|>=|<|>)\s*([^;]+);\s*\1\s*(\+\+|--|\+=|-=)\s*([^)]*)\)\s*\{""")
        var out = source
        var searchAt = 0
        var serial = 0
        while (true) {
            val match = pattern.find(out, searchAt) ?: break
            val end = match.groupValues[4].trim()
            if (end.matches(Regex("""[0-9.]+"""))) {
                searchAt = match.range.last + 1
                continue
            }
            val name = match.groupValues[1]
            val start = match.groupValues[2].trim()
            val op = match.groupValues[3]
            val update = match.groupValues[5]
            val step = match.groupValues[6].trim()
            val open = match.range.last
            var depth = 0
            var close = -1
            for (i in open until out.length) {
                if (out[i] == '{') depth++
                else if (out[i] == '}') { depth--; if (depth == 0) { close = i; break } }
            }
            if (close < 0) break
            val id = "__n${serial++}"
            val delta = when (update) {
                "++" -> "1"
                "--" -> "-1"
                "+=" -> "($step)"
                else -> "-($step)"
            }
            val header = "for (int $id = 0; $id < 256; $id++) { int $name = ($start) + ($delta) * $id; if (!($name $op $end)) break; "
            out = out.substring(0, match.range.first) + header + out.substring(open + 1, close + 1) + out.substring(close + 1)
            searchAt = match.range.first + header.length
        }
        return out
    }

    private val ReservedUniforms = setOf(
        "image", "amSize", "amTime", "amDuration", "resolution", "coord", "layer", "fromLayer", "toLayer", "orient",
        "paletteSize", "paletteSpread", "swatches", "glyphCount", "glyphColumns", "glyphCell", "visible", "screen",
        "beat", "beatTime", "beatIndex", "extent", "backdrop", "below", "bright", "blurred", "thresholds", "palette", "glyphs",
        "acScreenSize", "acLayerSize", "acLayerCenter", "acLayerCenterNorm", "acLayerPivot", "acLayerToScreen", "acScreenToLayer",
        "acPreviewSize", "acLayerSizeNorm", "acVelocity", "acScaleVelocity", "acAngularVelocity", "acProjectSize", "acShowGuides", "amDivisor",
    )

    private fun mapCategory(category: String) = when (category) {
        "blur" -> "blur"; "color", "glow" -> "color"; "distort" -> "distort"; "procedural" -> "stylize"; "3d" -> "3d"
        "text" -> "text"; "repeat" -> "repeat"; "matte" -> "key"; "transform" -> "move"; "opacity" -> "color"
        else -> "other"
    }

    private fun format(v: Float) = String.format(java.util.Locale.US, "%.6f", v)
    private fun InputStream.readBounded(limit: Int): ByteArray {
        require(limit > 0)
        val output = java.io.ByteArrayOutputStream(minOf(limit, 64 * 1024))
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            if (count == 0) continue
            total += count
            require(total <= limit) { "Import exceeds the size limit" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun digest(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
