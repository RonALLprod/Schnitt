package app.absentmotion.effects

import org.junit.Assert.assertFalse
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
        assertTrue(source.contains("id.rfind(\"com.alightcreative.\", 0) == 0"))
        assertFalse(source.contains("id.compare(0, 20, \"com.alightcreative.\")"))
    }

    @Test fun bccFilmGlowOuterPassUsesTheCompletedInnerBlur() {
        val file = File(pack, "bcc film glow.xml")
        val definition = AmEffectImporter.parse(file.readText())!!
        assertTrue("the runtime must get the passes", definition.passes.isNotEmpty())
        assertTrue("multi-pass imports need a final output shader", definition.sksl != null)
        assertEquals(listOf("glowA", "glowB", "glowC", "glowD"), definition.passes.map { it.target })
        assertEquals(listOf(2, 2, 2, 2), definition.passes.map { it.downsample })
        val outerHorizontal = definition.passes[3].sksl!!
        // Helpers for every buffer may be declared; what matters is which one this stage runs.
        val outerMain = outerHorizontal.substringAfter("half4 main")
        assertTrue("outer glow must blur the vertically filtered glowC buffer", outerMain.contains("glowC"))
        assertFalse("outer glow must not restart from unblurred glowA", outerMain.contains("glowA"))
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

    @Test fun glowFisheyeAndOpticsCompensationStayParseable() {
        val expected = listOf(
            "glow.xml" to "com.alightcreative.glow",
            "fisheye.xml" to "nova.effect.fisheye",
            "ae-optics-compensation.xml" to "nova.effect.aeoptics",
        )
        val definitions = expected.map { (fileName, id) ->
            val file = File(pack, fileName)
            assertTrue("missing bundled effect asset: $fileName", file.isFile)
            val definition = AmEffectImporter.parse(file.readText())
            org.junit.Assert.assertNotNull("effect is not parseable: $fileName", definition)
            assertTrue("wrong effect id in $fileName", definition!!.id == id)
            val shaders = listOfNotNull(definition.sksl) + definition.passes.mapNotNull { it.sksl }
            assertTrue("effect has no executable shader: $fileName", shaders.isNotEmpty())
            assertTrue("effect contains an empty shader: $fileName", shaders.all { it.isNotBlank() })
            definition
        }
        val glow = definitions.first()
        assertTrue("Glow must expose its X distance field as one intermediate pass", glow.passes.singleOrNull()?.target == "xDistBuf")
        assertTrue("Glow must keep the final composite as the main shader", !glow.sksl.isNullOrBlank())
        val glowRuntime = glow.runtimeXml()
        assertTrue("Glow runtime XML must retain its Alight ID", glowRuntime.contains("com.alightcreative.glow"))
        assertTrue("Glow runtime XML must keep the intermediate pass target", glowRuntime.contains("xDistBuf"))
        assertTrue("Glow must use layer dimensions for pixel sampling", glow.sksl.orEmpty().contains("acLayerSize"))

        assertTrue("Fisheye must use preview dimensions", definitions[1].sksl.orEmpty().contains("acPreviewSize"))
        assertTrue("Optics compensation must use layer dimensions", definitions[2].sksl.orEmpty().contains("acLayerSize"))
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
                for (token in leftovers) if (sksl.replace(Regex("""//[^\n]*|/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "").contains(token)) broken += "${file.name}: $token"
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
                for (index in output.indices) {
                    val line = output[index]
                    if (!line.startsWith("ERR ")) continue
                    val detail = output.drop(index + 1)
                        .takeWhile { !it.startsWith("ERR ") && !it.startsWith("OK ") }
                        .take(5)
                        .joinToString(" ") { it.trim() }
                    errors += if (detail.isBlank()) line else "$line: ${detail.take(320)}"
                }
            }
            val groups = errors.groupBy { error ->
                val detail = error.substringAfter(": ")
                Regex("""(?i)unknown identifier ['"]?([A-Za-z_][A-Za-z0-9_]*)""").find(detail)?.groupValues?.get(1)
                    ?: Regex("""(?i)error: [^:]+: ([^:]+)""").find(detail)?.groupValues?.get(1)?.trim()
                    ?: "other"
            }
            val report = buildString {
                appendLine("Bundled Alight shader diagnostics")
                appendLine("Shaders checked: ${shaders.size}")
                appendLine("Shaders rejected: ${errors.size}")
                appendLine()
                appendLine("Grouped causes:")
                groups.toSortedMap().forEach { (cause, examples) ->
                    appendLine("- $cause: ${examples.size}")
                    examples.take(8).forEach { appendLine("  $it") }
                }
                appendLine()
                appendLine("All diagnostics:")
                errors.forEach(::appendLine)
            }
            System.getenv("AM_EFFECT_DIAGNOSTICS")?.takeIf { it.isNotBlank() }?.let { destination ->
                File(destination).apply { parentFile?.mkdirs() }.writeText(report)
            }
            if (errors.isNotEmpty()) System.err.println(report)
            assertTrue("${errors.size} bundled effect shader(s) do not compile; groups: " +
                groups.entries.sortedByDescending { it.value.size }.joinToString { "${it.key}=${it.value.size}" }, errors.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
    @Test fun priorityEffectsKeepTheirNativeStagesAndAutomaticMatrices() {
        val cases = listOf(
            "glow.xml" to "com.alightcreative.glow",
            "2Dreambloom.xml" to "com.alightcreative.effects.dream_bloom",
            "fisheye.xml" to "nova.effect.fisheye",
            "bcc halation.xml" to "com.alightcreative.effects.bcchalation",
            "cube.xml" to "com.alightcreative.effects.cube",
            "s3d-torus.xml" to "com.alightcreative.effects.torus",
            "maskblur.xml" to "com.alightcreative.effects.maskblur",
        )
        val definitions = cases.map { (fileName, id) ->
            val file = File(pack, fileName)
            assertTrue("missing priority Alight effect: $fileName", file.isFile)
            val definition = AmEffectImporter.parse(file.readText())
            org.junit.Assert.assertNotNull("effect failed to translate: $fileName", definition)
            definition!!.also {
                assertTrue("wrong id in $fileName", it.id == id)
                assertTrue("effect has no shader stages: $fileName",
                    !it.sksl.isNullOrBlank() || it.passes.any { pass -> !pass.sksl.isNullOrBlank() })
            }
        }
        val cube = definitions[4].sksl.orEmpty()
        val torus = definitions[5].sksl.orEmpty()
        assertTrue("Cube must use the native 4x4 orientation matrix", cube.contains("uniform float4x4 orient;"))
        assertTrue("Torus must preserve its vertex-stage orientation calculation", torus.contains("__amVertex_invOrient()"))
        assertTrue("Torus must bind the native 4x4 orientation matrix", torus.contains("uniform float4x4 orient;"))
        assertFalse("Torus must not keep an uninitialized varying", Regex("""\bvarying\b""").containsMatchIn(torus))
    }


}
