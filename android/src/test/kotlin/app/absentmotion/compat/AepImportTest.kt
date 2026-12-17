package app.absentmotion.compat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AepImportTest {
    private val aepx = """
        <?xml version="1.0" encoding="utf-8"?>
        <AfterEffectsProject>
          <Compositions>
            <Composition name="Comp 1">
              <CompositionSettings width="1920" height="1080" frameRate="30" duration="5" />
              <Layers>
                <Layer name="Layer 1" enabled="true" />
              </Layers>
            </Composition>
            <Composition name="Comp 2">
              <CompositionSettings width="720" height="1280" frameRate="60" duration="2" />
            </Composition>
          </Compositions>
        </AfterEffectsProject>
    """.trimIndent()

    @Test fun everyAepxCompositionBecomesAnEditableScene() {
        val scenes = AepImport.readX(aepx)
        assertEquals(2, scenes.size)
        assertEquals("1920", scenes[0]["width"])
        assertEquals("1080", scenes[0]["height"])
        assertEquals("30", scenes[0]["fps"])
        assertEquals("5000", scenes[0]["totalTime"])
        assertEquals("720", scenes[1]["width"])
        assertEquals("60", scenes[1]["fps"])
    }

    @Test fun somethingThatIsNotAnAfterEffectsProjectIsIgnored() {
        assertTrue(AepImport.readX("<scene width=\"10\" height=\"10\" fps=\"30\" />").isEmpty())
        assertTrue(AepImport.read(ByteArray(0)).isEmpty())
        assertTrue(AepImport.read(ByteArray(16)).isEmpty())
    }
}
