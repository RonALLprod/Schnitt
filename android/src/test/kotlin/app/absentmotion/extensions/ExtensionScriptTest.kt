package app.absentmotion.extensions

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A script result is untrusted config: only the documented keys may survive. */
class ExtensionScriptTest {
    @Test fun keepsOnlyTheDocumentedKeys() {
        val parsed = parseExtensionScript(
            JSONObject()
                .put("theme", JSONObject().put("Accent", "#AABBCC").put("bad name", "#123456").put("TimelineBg", "red"))
                .put("timeline", JSONObject().put("accent", "#102030").put("rows", 4))
                .put("tools", JSONObject().put("columns", 2))
                .put("automation", JSONObject().put("loopPlayback", true))
                .put("settings", JSONObject().put("theme", "dark"))
                .toString(),
        )
        assertEquals(mapOf("Accent" to "#aabbcc"), parsed.script.theme)
        assertEquals("#102030", parsed.script.timelineAccent)
        assertEquals(2, parsed.script.columns)
        assertTrue(parsed.script.loopPlayback)
        assertTrue(parsed.dropped)
    }

    @Test fun cleanOutputDropsNothing() {
        val parsed = parseExtensionScript("""{"timeline":{"accent":"#102030"},"tools":{"columns":3}}""")
        assertFalse(parsed.dropped)
        assertEquals("#102030", parsed.script.timelineAccent)
        assertEquals(3, parsed.script.columns)
    }

    @Test fun rejectsOutOfRangeValues() {
        val parsed = parseExtensionScript(
            JSONObject()
                .put("tools", JSONObject().put("columns", 9))
                .put("automation", JSONObject().put("loopPlayback", "yes"))
                .put("timeline", JSONObject().put("accent", "blue"))
                .toString(),
        )
        assertEquals(0, parsed.script.columns)
        assertFalse(parsed.script.loopPlayback)
        assertNull(parsed.script.timelineAccent)
        assertTrue(parsed.dropped)
    }

    @Test fun limitsThemeEntries() {
        val theme = JSONObject()
        for (i in 0 until 40) theme.put("Colour$i", "#000000")
        val parsed = parseExtensionScript(JSONObject().put("theme", theme).toString())
        assertEquals(32, parsed.script.theme.size)
        assertTrue(parsed.dropped)
    }

    @Test fun plainTextIsDropped() {
        val parsed = parseExtensionScript("not json")
        assertTrue(parsed.dropped)
        assertTrue(parsed.script.theme.isEmpty())
    }
}
