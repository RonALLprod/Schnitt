package app.absentmotion.extensions

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import app.absentmotion.effects.EffectDefinition
import app.absentmotion.platform.Context
import app.absentmotion.platform.Log
import app.absentmotion.tools.custom.JsLimits
import app.absentmotion.tools.custom.JsOutcome
import app.absentmotion.tools.custom.ToolJs
import app.absentmotion.tools.custom.ToolJsHost
import app.absentmotion.ui.theme.Palette
import org.json.JSONObject

data class AutoScrollConfig(
    val mode: String,
    val snap: Boolean,
    val speed: Float,
    val smoothness: Int,
    val start: String = "bottom",
    val skipTop: Int = 1,
    val includeHidden: Boolean = false,
)

/**
 * One process-wide, read-only view of installed extensions. Archives are parsed
 * once per revision, never per frame. Preview and export do not touch this
 * cache unless an extension actually contributes an effect or theme.
 */
object ExtensionRuntime {
    private var appContext: Context? = null
    private var store: ExtensionStore? = null

    var revision by mutableIntStateOf(0)
        private set

    private data class Snapshot(
        val installed: List<InstalledExtension>,
        val values: Map<Pair<String, String>, String>,
        val effects: List<EffectDefinition>,
        val icons: Map<String, ExtensionIconSpec>,
        val themeCss: String,
        val columns: Int,
        val scripts: Map<String, ExtensionScript>,
    )

    @Volatile private var snapshot: Snapshot? = null

    /** Called on the main thread once the startup scripts have finished. */
    var onLook: (() -> Unit)? = null

    /** Script results per extension id; written only by the attach thread. */
    @Volatile private var scriptResults: Map<String, ExtensionScript> = emptyMap()

    fun attach(context: Context) {
        val app = context.applicationContext ?: context
        if (appContext === app) return
        appContext = app
        scriptResults = emptyMap()
        val created = ExtensionStore(app)
        store = created
        // Installing/upgrading bundled extensions touches disk and scripts run
        // in QuickJS; keep both off the main thread (attach runs from
        // AppSettings during startup).
        Thread {
            runCatching { created.ensureBundled() }.onFailure { Log.w("Extensions", "bundled install failed", it) }
            runScripts(created)
            snapshot = null
            revision++
            // The look may now include an extension theme: reapply it on the UI thread.
            onLook?.let { callback -> android.os.Handler(android.os.Looper.getMainLooper()).post(callback) }
        }.start()
        snapshot = null
        revision++
    }

    fun refresh() {
        snapshot = null
        revision++
    }

    fun installed(): List<InstalledExtension> = loaded()?.installed.orEmpty()

    fun find(id: String): InstalledExtension? = loaded()?.installed?.firstOrNull { it.id == id }

    fun value(extension: InstalledExtension, property: ExtensionProperty): String =
        loaded()?.values?.get(extension.id to property.id) ?: property.default

    fun property(extension: InstalledExtension, id: String): String? {
        val prop = extension.property(id) ?: return null
        return value(extension, prop)
    }

    fun autoScroll(): AutoScrollConfig? {
        val state = loaded() ?: return null
        val extension = state.installed.firstOrNull {
            it.enabled && "timeline.follow" in it.manifest.capabilities
        } ?: return null
        val values = state.values
        val enabled = extension.property("enabled")?.let { prop -> prop.flag(values[extension.id to prop.id]) } ?: true
        if (!enabled) return null
        val mode = extension.property("mode")?.let { prop -> prop.choice(values[extension.id to prop.id]) } ?: "playing"
        val snap = extension.property("snap")?.let { prop -> prop.flag(values[extension.id to prop.id]) } ?: true
        val speed = extension.property("speed")?.let { prop -> prop.number(values[extension.id to prop.id]) } ?: 1f
        val smoothness = extension.property("smoothness")?.let { prop -> prop.number(values[extension.id to prop.id]).toInt() } ?: 260
        val start = extension.property("start")?.let { prop -> prop.choice(values[extension.id to prop.id]) } ?: "bottom"
        val skipTop = extension.property("skipTop")?.let { prop -> prop.number(values[extension.id to prop.id]) }?.toInt() ?: 1
        val includeHidden = extension.property("includeHidden")?.let { prop -> prop.flag(values[extension.id to prop.id]) } ?: false
        return AutoScrollConfig(mode, snap, speed.coerceIn(0.1f, 4f), smoothness.coerceIn(60, 2000), start, skipTop.coerceIn(0, 100), includeHidden)
    }

    /** Safe playback automation currently supported: loop at the scene end. */
    fun automationLoops(): Boolean {
        val state = loaded() ?: return false
        if (state.scripts.values.any { it.loopPlayback }) return true
        return state.installed.any { extension ->
            extension.enabled && "automation.safe" in extension.manifest.capabilities &&
                extension.property("loopPlayback")?.let { prop -> prop.flag(state.values[extension.id to prop.id]) } == true
        }
    }

    /**
     * A settings override declared by an extension. Extensions describe intent
     * through properties; the app validates every key against its own allow-list
     * before anything is applied, so a bundle can never reach a property the
     * manifest does not grant through one of the `settings.write` /
     * `project.settings` capabilities.
     */
    fun settingOverrides(): Map<String, String> {
        val state = loaded() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (extension in state.installed) {
            if (!extension.enabled) continue
            val caps = extension.manifest.capabilities
            if ("settings.write" !in caps && "project.settings" !in caps) continue
            for (prop in extension.manifest.properties) {
                if (!prop.id.startsWith("setting.")) continue
                val key = prop.id.removePrefix("setting.")
                if (!key.matches(Regex("[A-Za-z][A-Za-z0-9.]{0,63}"))) continue
                out[key] = state.values[extension.id to prop.id] ?: prop.default
            }
        }
        return out
    }

    /**
     * Timeline visual overrides. A bundle may restyle the timeline
     * (`timeline.tracks`) without touching playback logic. Only the accent is
     * exposed: the timeline has no honest consumer for a row count or density.
     */
    fun timelineStyle(): JSONObject? {
        val state = loaded() ?: return null
        state.scripts.values.firstNotNullOfOrNull { it.timelineAccent }?.let { return JSONObject().put("accent", it) }
        for (extension in state.installed) {
            if (!extension.enabled || "timeline.tracks" !in extension.manifest.capabilities) continue
            val prop = extension.property("accent") ?: continue
            val accent = prop.value(state.values[extension.id to prop.id]).takeIf { it.matches(HexColour) } ?: continue
            return JSONObject().put("accent", accent)
        }
        return null
    }

    fun theme(base: Palette): Palette {
        val css = loaded()?.themeCss.orEmpty()
        return if (css.isBlank()) base else ExtensionCss.apply(base, css)
    }

    fun effects(): List<EffectDefinition> = loaded()?.effects.orEmpty()

    fun iconSpec(name: String): ExtensionIconSpec? = loaded()?.icons?.get(name)

    fun layoutColumns(default: Int): Int = loaded()?.columns?.takeIf { it in 1..3 } ?: default

    private fun loaded(): Snapshot? {
        snapshot?.let { return it }
        val context = appContext ?: return null
        val extensionStore = store ?: ExtensionStore(context).also { store = it }
        val installed = runCatching { extensionStore.list() }.getOrDefault(emptyList())
        val enabled = installed.filter { it.enabled }
        val scripts = scriptResults.filterKeys { id -> enabled.any { it.id == id } }
        val values = HashMap<Pair<String, String>, String>()
        for (ext in installed) for (prop in ext.manifest.properties) values[ext.id to prop.id] = extensionStore.value(ext, prop)
        val effects = ArrayList<EffectDefinition>()
        val icons = HashMap<String, ExtensionIconSpec>()
        val theme = StringBuilder()
        var columns = 0
        for (ext in enabled) {
            if (ext.category == ExtensionCategory.Effects || "effects.custom" in ext.manifest.capabilities) {
                FileList.files(ext.directory, "effects", "json").forEach { file ->
                    runCatching {
                        val definition = EffectDefinition.parse(JSONObject(file.readText().removePrefix("\uFEFF")))
                        val key = "ext-${ext.id}-${definition.key}"
                        definition.copy(
                            id = "ext.${ext.id}.${definition.id}", key = key, page = key, category = "custom",
                            alsoIn = (definition.alsoIn + "external" + "extensions").distinct(),
                            since = definition.since ?: ext.manifest.version,
                        )
                    }.onSuccess { effects += it }.onFailure { Log.w("Extensions", "effect in ${ext.id} skipped", it) }
                }
            }
            if (ext.category == ExtensionCategory.Icons || "icons.home" in ext.manifest.capabilities) {
                val file = ext.directory.resolve("icons/icons.json")
                if (file.isFile) runCatching { parseIcons(file.readText()) }.onSuccess { icons.putAll(it) }
            }
            if (ext.category == ExtensionCategory.Theme || "theme.css" in ext.manifest.capabilities) {
                val file = ext.directory.resolve("theme.css")
                if (file.isFile) runCatching { theme.append(file.readText().take(64 * 1024)) }
            }
            if (ext.category == ExtensionCategory.Layout || "layout.tools" in ext.manifest.capabilities) {
                val fromFile = FileList.files(ext.directory, "layout", "json").firstNotNullOfOrNull { file ->
                    runCatching { JSONObject(file.readText().removePrefix("﻿")).optInt("toolsColumns", 0) }.getOrNull()?.takeIf { it in 1..3 }
                }
                if (fromFile != null) columns = fromFile
                else {
                    val prop = ext.manifest.properties.firstOrNull { it.id == "toolsColumns" || it.id == "columns" } ?: continue
                    columns = prop.number(values[ext.id to prop.id]).toInt()
                }
            }
        }
        // Script themes go through the same custom-property reader as theme.css.
        // A separator keeps the last theme.css declaration from swallowing the first.
        if (scripts.isNotEmpty() && theme.isNotEmpty()) theme.append(';')
        for (script in scripts.values) for ((name, hex) in script.theme) theme.append("--$name: $hex;")
        scripts.values.firstNotNullOfOrNull { it.columns.takeIf { c -> c in 1..3 } }?.let { columns = it }
        return Snapshot(
            installed, values, effects.distinctBy { it.id }, icons, theme.toString(), columns, scripts,
        ).also { snapshot = it }
    }

    /**
     * Runs every enabled `script.js` once at startup, sandboxed with no host
     * access. A failure is logged and skipped: the app still starts.
     */
    private fun runScripts(extensionStore: ExtensionStore) {
        val installed = runCatching { extensionStore.list() }.getOrDefault(emptyList())
        val results = LinkedHashMap<String, ExtensionScript>()
        for (extension in installed) {
            if (!extension.enabled || "script.js" !in extension.manifest.capabilities) continue
            val file = extension.directory.resolve("script.js")
            if (!file.isFile) continue
            val source = runCatching { file.readText().take(ScriptLimit) }.getOrNull() ?: continue
            val properties = JSONObject()
            for (property in extension.manifest.properties) properties.put(property.id, extensionStore.value(extension, property))
            val input = JSONObject()
                .put("event", "start").put("id", extension.id).put("version", extension.manifest.version)
                .put("properties", properties).toString()
            val outcome = runCatching {
                ToolJs.run(source, input, emptyList(), ToolJsHost(answer = { _, _ -> ByteArray(0) }), JsLimits.Event)
            }.getOrElse { JsOutcome.Failed(it.message ?: "script failed") }
            when (outcome) {
                is JsOutcome.Done -> {
                    val parsed = parseExtensionScript(outcome.json)
                    if (parsed.dropped) Log.w("Extensions", "script in ${extension.id} returned unsupported values; they were ignored")
                    results[extension.id] = parsed.script
                }
                is JsOutcome.Failed -> Log.w("Extensions", "script in ${extension.id} failed: ${outcome.message.take(160)}")
                is JsOutcome.Limit -> Log.w("Extensions", "script in ${extension.id} hit a limit: ${outcome.message.take(160)}")
                JsOutcome.Stopped -> Log.w("Extensions", "script in ${extension.id} was stopped")
            }
        }
        scriptResults = results
    }

    private fun parseIcons(text: String): Map<String, ExtensionIconSpec> {
        val json = JSONObject(text.removePrefix("\uFEFF"))
        val out = LinkedHashMap<String, ExtensionIconSpec>()
        for (name in json.keys().asSequence().take(32)) {
            if (!name.matches(Regex("(home|tools)\\.[a-z0-9.-]{1,40}"))) continue
            val value = json.opt(name)
            val path = ((value as? String) ?: (value as? JSONObject)?.optString("path") ?: "").trim()
            if (path.length !in 4..16_384 || path.contains('<') || path.contains("url(", true)) continue
            val obj = value as? JSONObject
            out[name] = ExtensionIconSpec(
                path,
                stroke = obj?.optBoolean("stroke", true) ?: true,
                width = (obj?.optDouble("width", 1.8)?.toFloat() ?: 1.8f).coerceIn(0.5f, 6f),
                mirror = obj?.optBoolean("mirror", false) ?: false,
            )
        }
        return out
    }

    private object FileList {
        fun files(dir: java.io.File, child: String, extension: String): List<java.io.File> =
            dir.resolve(child).listFiles { f -> f.isFile && f.extension == extension }.orEmpty().sortedBy { it.name }.take(24)
    }
}

/** What one `script.js` returned, after [parseExtensionScript] checked it. */
internal data class ExtensionScript(
    val theme: Map<String, String> = emptyMap(),
    val timelineAccent: String? = null,
    val columns: Int = 0,
    val loopPlayback: Boolean = false,
)

internal data class ScriptParse(val script: ExtensionScript, val dropped: Boolean)

private val ScriptTopKeys = setOf("theme", "timeline", "tools", "automation")
private val ScriptKey = Regex("[A-Za-z][A-Za-z0-9-]{0,47}")
private val HexColour = Regex("#[0-9a-fA-F]{6}")
private const val ScriptLimit = 64 * 1024

/**
 * Reads a script result as untrusted config: only the documented keys survive
 * and every value is checked here. Palette names are checked again by
 * [ExtensionCss] when the theme is applied, exactly like a theme.css file.
 */
internal fun parseExtensionScript(text: String): ScriptParse {
    val json = runCatching { JSONObject(text) }.getOrNull() ?: return ScriptParse(ExtensionScript(), true)
    var dropped = false
    val theme = LinkedHashMap<String, String>()
    when (val raw = json.opt("theme")) {
        null -> {}
        is JSONObject -> {
            if (raw.length() > 32) dropped = true
            for (key in raw.keys().asSequence().take(32)) {
                val hex = raw.optString(key)
                if (key.matches(ScriptKey) && hex.matches(HexColour)) theme[key] = hex.lowercase() else dropped = true
            }
        }
        else -> dropped = true
    }
    var accent: String? = null
    when (val raw = json.opt("timeline")) {
        null -> {}
        is JSONObject -> {
            val hex = raw.optString("accent")
            if (hex.matches(HexColour)) accent = hex.lowercase() else if (raw.has("accent")) dropped = true
            if (raw.keys().asSequence().any { it != "accent" }) dropped = true
        }
        else -> dropped = true
    }
    var columns = 0
    when (val raw = json.opt("tools")) {
        null -> {}
        is JSONObject -> {
            val value = raw.opt("columns")
            val number = value as? Number
            columns = number?.toInt()?.takeIf { it in 1..3 && number.toDouble() == it.toDouble() } ?: 0
            if (value != null && columns == 0) dropped = true
            if (raw.keys().asSequence().any { it != "columns" }) dropped = true
        }
        else -> dropped = true
    }
    var loop = false
    when (val raw = json.opt("automation")) {
        null -> {}
        is JSONObject -> {
            val flag = raw.opt("loopPlayback")
            loop = flag as? Boolean ?: false
            if (flag != null && flag !is Boolean) dropped = true
            if (raw.keys().asSequence().any { it != "loopPlayback" }) dropped = true
        }
        else -> dropped = true
    }
    if (json.keys().asSequence().any { it !in ScriptTopKeys }) dropped = true
    return ScriptParse(ExtensionScript(theme, accent, columns, loop), dropped)
}
