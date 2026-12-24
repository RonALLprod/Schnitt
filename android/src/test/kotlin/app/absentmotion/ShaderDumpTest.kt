package app.absentmotion

import app.absentmotion.effects.AmEffectImporter
import org.junit.Test
import java.io.File

/** Writes every translated shader next to the screenshots, so they can be compiled off-device. */
class ShaderDumpTest {
    @Test fun dump() {
        val out = File(System.getenv("SCHNITT_SCREENSHOT_DIR") ?: "build/capturas", "sksl").apply { mkdirs() }
        File("../shared/assets/am-effects").listFiles { f -> f.extension == "xml" }.orEmpty().forEach { file ->
            val def = runCatching { AmEffectImporter.parse(file.readText()) }.getOrNull() ?: return@forEach
            (listOfNotNull(def.sksl) + def.passes.mapNotNull { it.sksl }).forEachIndexed { i, sksl -> File(out, "${file.nameWithoutExtension}.$i.sksl").writeText(sksl) }
        }
    }
}
