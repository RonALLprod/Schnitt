package app.absentmotion.pc

import app.absentmotion.effects.AmEffectImporter
import app.absentmotion.pc.engine.DesktopNative
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression coverage for the actual multi-pass BCC Film Glow shipped with the Alight pack. */
class FilmGlowEffectTest {
    private val side = 400
    private val fixture = File("../shared/assets/am-effects/bcc film glow.xml")

    private fun scene(uri: String, effect: String = ""): String = """
        <scene title="Film Glow QA" width="$side" height="$side" fps="30" totalTime="999" bgcolor="#ff000000">
            <media uri="$uri" filename="film-glow-fixture.png" title="film-glow-fixture.png" type="image/png" width="$side" height="$side"/>
            <shape id="1" startTime="0" endTime="999" fillType="media" fillImage="$uri" mediaFillMode="fill" s=".rect">
                <transform><location value="${side / 2},${side / 2},0"/></transform>
                <property name="size" type="vec2" value="$side,$side"/>
                $effect
            </shape>
        </scene>
    """.trimIndent()

    private fun pixel(rgba: ByteArray, x: Int, y: Int): IntArray =
        IntArray(4) { rgba[(y * side + x) * 4 + it].toInt() and 255 }

    @Test fun bundledFilmGlowCompilesAllFourIntermediatePassesAndRendersARealHalo() {
        assertTrue("Missing bundled BCC Film Glow source: ${fixture.absolutePath}", fixture.isFile)
        val definition = AmEffectImporter.parse(fixture.readText())
        assertNotNull("Film Glow must be parsed into an executable definition", definition)
        definition!!
        assertEquals("com.alightcreative.effects.bccfilmglow", definition.id)
        assertEquals(listOf("glowA", "glowB", "glowC", "glowD"), definition.passes.map { it.target })
        assertTrue("The final composite shader is missing", !definition.sksl.isNullOrBlank())
        assertTrue("All intermediate stages must have translated shaders", definition.passes.all { !it.sksl.isNullOrBlank() })

        val work = java.nio.file.Files.createTempDirectory("4ll-film-glow-").toFile()
        val picture = File(work, "film-glow-fixture.png")
        val source = BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB)
        val graphics = source.createGraphics()
        graphics.color = Color.BLACK
        graphics.fillRect(0, 0, side, side)
        graphics.color = Color.WHITE
        graphics.fillRect(170, 170, 60, 60)
        graphics.dispose()
        ImageIO.write(source, "png", picture)

        val uri = picture.toURI().toString()
        val handle = DesktopNative.create()
        try {
            val load = DesktopNative.loadEffect(handle, definition.runtimeXml())
            assertEquals("Film Glow must compile and register on the desktop native renderer: $load", "ok", load.substringBefore('\n'))

            assertEquals(null, DesktopNative.setScene(handle, scene(uri)))
            assertTrue("The source image must load into the desktop renderer", DesktopNative.setPicture(handle, uri, picture.absolutePath, false))
            val plain = DesktopNative.still(handle, 0.0, side, side, true)
            assertNotNull("The unprocessed source must render", plain)
            assertEquals(null, DesktopNative.setScene(handle, scene(uri, definition.instance().toXml())))
            assertTrue("The source image must stay available after the effect scene is installed", DesktopNative.setPicture(handle, uri, picture.absolutePath, false))
            val glowed = DesktopNative.still(handle, 0.0, side, side, true)
            assertNotNull("Film Glow output must render", glowed)

            val before = pixel(plain!!, 240, 200)
            val after = pixel(glowed!!, 240, 200)
            assertTrue("Film Glow must diffuse highlight energy outside the white source square; before=${before.toList()}, after=${after.toList()}",
                after.take(3).sum() > before.take(3).sum() + 18)
            assertTrue("The original highlight must remain bright", pixel(glowed, 200, 200).take(3).sum() > 600)
        } finally {
            DesktopNative.destroy(handle)
            work.deleteRecursively()
        }
    }
}
