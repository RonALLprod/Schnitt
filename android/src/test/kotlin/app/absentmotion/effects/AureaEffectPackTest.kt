package app.absentmotion.effects

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The Aurea port is a separate pack, so it does not go through
 *  [EffectCatalog.parse]: every file it lists must still be a valid effect. */
class AureaEffectPackTest {
    private val pack = File("../shared/assets/aurea-effects")

    @Test fun everyPortedEffectParsesAndIsCredited() {
        val keys = JSONArray(pack.resolve("index.json").readText())
        assertTrue("expected the ported pack, found ${keys.length()}", keys.length() > 200)
        val files = pack.listFiles()!!.filter { it.extension == "json" && it.name != "index.json" }.map { it.nameWithoutExtension }
        assertEquals(files.sorted(), List(keys.length()) { keys.getString(it) }.sorted())
        for (i in 0 until keys.length()) {
            val effect = EffectDefinition.parse(JSONObject(pack.resolve("${keys.getString(i)}.json").readText()))
            assertTrue(effect.id, effect.id.startsWith("absent.aurea-"))
            assertTrue(effect.id, effect.sksl!!.startsWith("#version 300"))
        }
    }
}
