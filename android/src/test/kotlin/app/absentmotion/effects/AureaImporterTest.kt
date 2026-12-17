package app.absentmotion.effects

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AureaImporterTest {
    private fun plugin(manifest: String, files: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("plugin.json"))
            zip.write(manifest.toByteArray())
            zip.closeEntry()
            for ((name, content) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private val manifest = """
        {"aureaPlugin": 1, "id": "com.test.glow", "author": "Tester", "kind": "shader",
         "name": {"en": "Test Glow"}, "category": "Luz",
         "params": [{"id": "amount", "type": "float", "label": {"en": "Amount"}, "default": 1.0, "min": 0, "max": 4}],
         "passes": [{"shader": "main.frag"}]}
    """.trimIndent()

    private val frag = """
        vec4 aurea_main(vec2 uv) {
            vec4 c = texture(aurea_source, uv);
            return c * amount;
        }
    """.trimIndent()

    @Test fun aSimpleShaderPluginBecomesASchnittEffect() {
        val json: JSONObject = AureaImporter.convert(plugin(manifest, mapOf("main.frag" to frag)).inputStream()).getOrThrow()
        assertEquals("glow", json.getString("id"))
        assertEquals("Test Glow", json.getString("name"))
        assertEquals("color", json.getString("category"))
        assertEquals(1, json.getJSONArray("params").length())
        val sksl = json.getString("sksl")
        assertTrue(sksl, sksl.contains("uniform float amount;"))
        assertTrue(sksl, sksl.contains("image.eval((uv) * size)"))
        assertTrue(sksl, sksl.contains("half4 main(float2 coord)"))
    }

    @Test fun computePluginsAreRefusedWithAReason() {
        val result = AurelRefused("""{"kind": "compute", "name": "Sparks", "passes": [{"shader": "sparks.comp"}]}""", mapOf("sparks.comp" to ""))
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("compute"))
    }

    private fun AurelRefused(manifest: String, files: Map<String, String>): Result<JSONObject> =
        AureaImporter.convert(plugin(manifest, files).inputStream())
}
