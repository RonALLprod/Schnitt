package app.absentmotion.effects

import app.absentmotion.platform.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The effects ported from Aurea Editor. They are not part of the core bundled
 * pack, so the core pack keeps its strict schema, help pages and translations.
 * Every effect is alpha, carries generic controls and credits Aurea.
 */
internal object AureaEffectLibrary {
    fun append(context: Context, catalog: EffectCatalog): EffectCatalog = runCatching {
        val assets = context.assets
        val keys = JSONArray(assets.open("aurea-effects/index.json").bufferedReader().use { it.readText() })
        val extra = parallelEffectMap(List(keys.length()) { keys.getString(it) }) { key ->
            runCatching {
                EffectDefinition.parse(JSONObject(assets.open("aurea-effects/$key.json").bufferedReader().use { it.readText() }))
            }.getOrNull()
        }.filterNotNull()
        // Check what is already in the catalog before adding: the same effect
        // can arrive under a new id after a re-port, and a name match keeps the
        // library from listing it twice.
        val known = catalog.definitions.flatMapTo(HashSet()) { listOf(it.id, it.name.lowercase()) }
        val fresh = extra.filter { known.add(it.id) && known.add(it.name.lowercase()) }
        if (fresh.isEmpty()) catalog else catalog.copy(definitions = catalog.definitions + fresh)
    }.getOrDefault(catalog)
}
