package app.absentmotion.effects

import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.io.path.createTempDirectory

/**
 * Translates every bundled Alight Motion effect and, when the host SkSL
 * checker is available, compiles the result with it. The checker is the same
 * one tools/effectcheck.sh uses for the JSON effects; it is skipped where it
 * has not been built, so the suite stays portable.
 */
class BundledAmEffectShadersTest {
    private val pack = File("../shared/assets/am-effects")

    @Test fun nativeRuntimeRecognisesTheFullAlightEffectNamespace() {
        val source = File("../shared/cpp/effects.cpp").readText()
        assertTrue(source.contains("id.rfind(\\\"com.alightcreative.\\\", 0) == 0"))
        assertFalse(source.contains("id.compare(0, 20, \\\"com.alightcreative.\\\")"))
    }

    @Test fun bccFilmGlowOuterPassUsesTheCompletedInnerBlur() {
        val file = File(pack, "bcc film glow.xml")
        val definition = AmEffectImporter.parse(file.readText())!!
        assertTrue(definition.native)
        assertTrue("multi-pass imports need a final output shader", definition.sksl != null)
        assertEquals(listOf("glowA", "glowB", "glowC", "glowD"), definition.passes.map { it.target })
        assertEquals(listOf(2, 2, 2, 2), definition.passes.map { it.downsample })
        val outerHorizontal = definition.passes[3].sksl!!
        assertTrue("outer glow must blur the vertically filtered glowC buffer", outerHorizontal.contains("glowC.eval"))
        assertFalse("outer glow must not restart from unblurred glowA", outerHorizontal.contains("glowA.eval"))
        val finalComposite = definition.sksl!!
        assertTrue(finalComposite.contains("glowC.eval") && finalComposite.contains("glowD.eval"))
    }

    @Test fun largeShaderTextureRewriteUsesOneMatcherForAllSamples() {
        val samples = (0 until 1200).joinToString("\n") { "color += texture2D(inputImg.texture, uv).rgb;" }
        val xml = """<effect id="com.test.large-texture-shader" name="Large Texture Shader" category="other">
            <params><texture id="inputImg" srcType="content"/></params>
            <shader type="fragment"><![CDATA[
                void main() {
                    vec2 uv = acScreenNorm;
                    vec3 color = vec3(0.0);
                    $samples
                    gl_FragColor = vec4(color / 1200.0, 1.0);
                }
            ]]></shader>
        </effect>"""
        val definition = AmEffectImporter.parse(xml)!!
        val shader = definition.sksl!!
        assertTrue(shader.contains("image.eval"))
        assertFalse(shader.contains("texture2D("))
    }
    @Test fun everyBundledAmEffectTranslatesToCompilableSksl() {
        val files = pack.listFiles { f -> f.extension == "xml" }.orEmpty()
        assertTrue("no bundled AM effects found in $pack", files.size > 100)
        val shaders = ArrayList<Triple<String, Int, String>>()
        val leftovers = listOf("acEntradaDePe", "texelFetch", "textureSize(inputImg")
        val broken = ArrayList<String>()
        for (file in files) {
            val def = AmEffectImporter.parse(file.readText()) ?: continue
            val all = listOfNotNull(def.sksl) + def.passes.mapNotNull { it.sksl }
            for ((i, sksl) in all.withIndex()) {
                shaders += Triple(file.nameWithoutExtension, i, sksl)
                for (token in leftovers) if (sksl.contains(token)) broken += "${file.name}: $token"
            }
        }
        assertTrue("no shaders parsed", shaders.size > 100)
        assertTrue("untranslated Alight tokens still in the shaders: ${broken.take(10)}", broken.isEmpty())
        val checker = System.getenv("SKSL_CHECK")?.let(::File)
            ?: listOf(File("../../build/sksl_check_win/sksl_check.exe"), File("../../build/sksl_check/sksl_check")).firstOrNull { it.isFile }
        if (checker == null) return
        val dir = createTempDirectory("am-sksl").toFile()
        try {
            for ((name, i, sksl) in shaders) File(dir, "$name-$i.sksl").writeText(sksl)
            val inputs = dir.listFiles().orEmpty().sorted().map { it.absolutePath }
            val errors = ArrayList<String>()
            for (batch in inputs.chunked(80)) {
                val process = ProcessBuilder(listOf(checker.absolutePath) + batch).directory(checker.parentFile).redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().readLines()
                process.waitFor()
                output.filter { it.startsWith("ERR ") }.forEach { errors += it }
            }
            assertTrue("${errors.size} bundled effect shader(s) do not compile: ${errors.take(12)}", errors.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
