package app.absentmotion.pc

import app.absentmotion.effects.EffectDefinition
import app.absentmotion.pc.engine.DesktopNative
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Renders the ported Aurea effects into build/aurea-thumbs as PNGs, so
 * tools/aurea_thumbs.py can turn them into the library's webp thumbnails.
 * Opt-in because it renders every effect; a running Gradle daemon keeps its
 * old environment, so a marker file is the reliable switch:
 *
 *   New-Item build/render-aurea-thumbs
 *   cd pc && ../gradlew test --tests app.absentmotion.pc.AureaThumbsTest
 *   python tools/aurea_thumbs.py
 */
class AureaThumbsTest {
    @Test fun renderEveryPortedAureaEffect() {
        // The Gradle daemon keeps the environment it started with, so a marker
        // file is the reliable opt-in; the env var also works on a fresh daemon.
        val marker = File("../build/render-aurea-thumbs")
        assumeTrue("create build/render-aurea-thumbs to render the thumbnails", marker.exists() || System.getenv("AM_AUREA_THUMBS") == "1")
        val files = File("../shared/assets/aurea-effects").listFiles { f -> f.extension == "json" && f.name != "index.json" }!!.sorted()
        val out = File("../build/aurea-thumbs").apply { mkdirs() }
        val size = 256
        val handle = DesktopNative.create()
        try {
            DesktopNative.setPicture(handle, "pic", File("../testdata/media/test-image.jpg").absolutePath, false)
            for (file in files) {
                val effect = EffectDefinition.parse(JSONObject(file.readText()))
                if (!DesktopNative.loadEffect(handle, effect.runtimeXml()).startsWith("ok")) continue
                val instance = effect.instance().toXml().substringAfter("?>")
                val xml = """<scene width="$size" height="$size" totalTime="999" fps="30" bgcolor="#ff000000">
                    <media uri="pic" type="image/jpeg" width="1000" height="1000" />
                    <shape id="1" startTime="0" endTime="999" fillType="media" fillImage="pic" mediaFillMode="fill" s=".rect">
                    <transform><location value="${size / 2},${size / 2},0" /></transform>
                    <property name="size" type="vec2" value="${size / 2},${size / 2}" />$instance</shape></scene>"""
                if (DesktopNative.setScene(handle, xml) != null) continue
                val rgba = DesktopNative.still(handle, 0.0, size, size, true) ?: continue
                val image = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until size) for (x in 0 until size) {
                    val i = (y * size + x) * 4
                    fun c(k: Int) = rgba[i + k].toInt() and 255
                    // The engine returns premultiplied RGBA; composite over the
                    // library's dark tile colour.
                    val a = c(3) / 255f
                    val r = (c(0) + 34 * (1 - a)).toInt().coerceIn(0, 255)
                    val g = (c(1) + 36 * (1 - a)).toInt().coerceIn(0, 255)
                    val b = (c(2) + 46 * (1 - a)).toInt().coerceIn(0, 255)
                    image.setRGB(x, y, (r shl 16) or (g shl 8) or b)
                }
                ImageIO.write(image, "png", File(out, file.nameWithoutExtension + ".png"))
            }
        } finally {
            DesktopNative.destroy(handle)
        }
    }
}
