package app.absentmotion

import app.absentmotion.effects.AmEffectImporter
import org.junit.Test
import java.io.File

class EffectDumpTest {
    @Test fun dumpGlowAndLensShaders() {
        val out = File("build/diag").apply { mkdirs() }
        val wanted = Regex("glow|bloom|fish|optic|cc-lens|lens-dist", RegexOption.IGNORE_CASE)
        File("../shared/assets/am-effects").listFiles().orEmpty()
            .filter { it.extension == "xml" && wanted.containsMatchIn(it.name) }
            .forEach { file ->
                val result = runCatching { AmEffectImporter.parse(file.readText()).toString() }
                File(out, file.nameWithoutExtension + ".txt").writeText(result.getOrElse { "PARSE ERROR: $it" })
            }
    }
}
