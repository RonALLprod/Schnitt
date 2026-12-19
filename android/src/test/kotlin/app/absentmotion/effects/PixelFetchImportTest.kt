package app.absentmotion.effects

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pixel-exact reads and engine flags from GLSL effects: texelFetch and
 * textureSize on the layer, the upright-input flag, the shutter twins and the
 * colour-cycle palette.
 */
class PixelFetchImportTest {
    private fun parse(body: String, params: String = "", extra: String = "") = AmEffectImporter.parse(
        """<effect id="com.example.pix" name="Pix" category="blur">
  <params><texture id="inputImg" src="content" />$params</params>
  $extra
  <shader><![CDATA[$body]]></shader>
</effect>""")

    @Test fun texelFetchAndTextureSizeReadTheLayerPixels() {
        val def = parse("""
void main() {
    ivec2 T = textureSize(inputImg, 0);
    ivec2 i = ivec2(min(floor(acScreenNorm * vec2(T)), vec2(T) - 1.0));
    vec4 c = texelFetch(inputImg, i, 0);
    fragColor = c;
}
""")
        assertNotNull(def)
        val sksl = def!!.sksl.orEmpty()
        assertFalse("texelFetch must not leak", sksl.contains("texelFetch"))
        assertFalse("textureSize must not leak", sksl.contains("textureSize"))
        assertTrue(sksl.contains("ivec2(acLayerSize)"))
        assertTrue(sksl.contains("image.eval(screen.xy"))
    }

    @Test fun uprightInputFlagIsAZeroFlip() {
        val def = parse("""
void main() {
    vec2 p = acScreenNorm;
    if (acEntradaDePe == 1) p.y = 1.0 - p.y;
    fragColor = texture(inputImg, p);
}
""")
        assertNotNull(def)
        assertFalse(def!!.sksl.orEmpty().contains("acEntradaDePe"))
    }

    @Test fun shutterTwinsAreDeclaredWhenTheEffectHasAShutter() {
        val def = parse("""
void main() {
    vec2 a = mix(center, centerFim, 0.5);
    fragColor = texture(inputImg, a);
}
""", params = """<point id="center" label="Center" defaultX="0.5" defaultY="0.5" />""",
            extra = """<shutter angle="shutterDuration" frames="true" shift="shutterShift" />""")
        assertNotNull(def)
        assertTrue(def!!.sksl.orEmpty().contains("uniform float2 centerFim;"))
    }

    @Test fun cyclePaletteBecomesARainbow() {
        val def = parse("""
void main() {
    ivec2 T = textureSize(ciclo, 0);
    int i = int(acScreenNorm.x * float(T.x));
    fragColor = texelFetch(ciclo, ivec2(i, 0), 0);
}
""", params = """<cycle id="ciclo" label="Cycle" default="rainbow" />""")
        assertNotNull(def)
        val sksl = def!!.sksl.orEmpty()
        assertFalse(sksl.contains("texelFetch"))
        assertFalse(sksl.contains("textureSize"))
        assertTrue(sksl.contains("aurea_cycle("))
    }
}
