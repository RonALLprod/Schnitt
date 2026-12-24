package app.absentmotion

import app.absentmotion.effects.EffectCatalog
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class RepeatedEffectsTest {
    @Test fun theListShowsEachNameOnce() {
        val catalog = EffectCatalog.parse { File("../shared/assets/effects", it).inputStream() }
        val names = catalog.listed().filter { it.shortcut == null }.map { it.name.lowercase() }
        assertEquals(names.distinct(), names)
    }
}
