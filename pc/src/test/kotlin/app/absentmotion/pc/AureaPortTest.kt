package app.absentmotion.pc

import app.absentmotion.effects.EffectDefinition
import app.absentmotion.pc.engine.DesktopNative
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The automatically ported Aurea effects: every definition parses, and a
 *  sample actually compiles in the native engine. */
class AureaPortTest {
    private val files = File("../shared/assets/aurea-effects").listFiles { f -> f.extension == "json" && f.name != "index.json" }!!.sorted()

    @Test fun everyEffectParses() {
        assertTrue("expected the ported pack, found ${files.size}", files.size > 200)
        for (file in files) EffectDefinition.parse(JSONObject(file.readText()))
    }

    @Test fun sampledEffectsCompileInTheEngine() {
        val handle = DesktopNative.create()
        try {
            for (file in files.filterIndexed { i, _ -> i % 20 == 0 }) {
                val effect = EffectDefinition.parse(JSONObject(file.readText()))
                assertEquals(file.name, "ok", DesktopNative.loadEffect(handle, effect.runtimeXml()))
            }
        } finally {
            DesktopNative.destroy(handle)
        }
    }
}
