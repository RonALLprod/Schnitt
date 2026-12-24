package app.absentmotion.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class SpanishUiResourcesTest {
    private fun strings(path: String): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path)).documentElement
        val nodes = root.getElementsByTagName("string")
        return buildMap {
            for (i in 0 until nodes.length) {
                val node = nodes.item(i) as Element
                put(node.getAttribute("name"), node.textContent)
            }
        }
    }

    @Test fun beatLinkCountsKeepTheirDeclaredFormatPlaceholders() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val dollar = '

    @Test fun everySharedStringHasASpanishValue() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val missing = english.keys - spanish.keys
        assertTrue("Missing Spanish strings: ${missing.sorted().take(40)}", missing.isEmpty())
    }

    @Test fun calibrationAndEditorLabelsAreTranslated() {
        val spanish = strings("../shared/res/values-es/strings.xml")
        val required = listOf(
            "caption_ai_note", "settings_magnetic_edit", "calibration_title", "calibration_check_ram", "calibration_check_storage",
            "calibration_check_cpu", "calibration_check_gpu", "calibration_check_display",
            "calibration_check_engine", "calibration_eta", "calibration_suggestions",
            "calibration_apply_suggestions", "calibration_samples", "calibration_quality",
            "calibration_blur", "calibration_keep_copies", "calibration_clear_proxies",
            "track_auto", "track_motion_camera_unstable", "puppet_rig_tab",
            "add_quick_adjustment", "add_adjustment_layer", "preexport",
            "preexport_hint", "settings_show_touches", "timeline_resize_hint",
            "samples_title", "master_component", "depth_tool_about"
        )
        for (id in required) {
            val value = spanish[id]
            assertNotNull("$id is not translated", value)
            assertTrue("$id is blank", !value.isNullOrBlank())
        }
        assertEquals("Calibración", spanish.getValue("calibration_title"))
    }
}

        assertTrue(english.getValue("beat_found").contains("%1${dollar}d"))
        assertTrue(spanish.getValue("beat_found").contains("%1${dollar}d"))
        assertTrue(english.getValue("beat_bpm_count").contains("%1${dollar}s"))
        assertTrue(english.getValue("beat_bpm_count").contains("%2${dollar}s"))
        assertTrue(spanish.getValue("beat_bpm_count").contains("%1${dollar}s"))
        assertTrue(spanish.getValue("beat_bpm_count").contains("%2${dollar}s"))
        assertTrue(spanish.getValue("beat_found").contains("pulsos"))
        assertTrue(!spanish.getValue("beat_found").contains("beats"))
    }

    @Test fun everySharedStringHasASpanishValue() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val missing = english.keys - spanish.keys
        assertTrue("Missing Spanish strings: ${missing.sorted().take(40)}", missing.isEmpty())
    }

    @Test fun calibrationAndEditorLabelsAreTranslated() {
        val spanish = strings("../shared/res/values-es/strings.xml")
        val required = listOf(
            "caption_ai_note", "settings_magnetic_edit", "calibration_title", "calibration_check_ram", "calibration_check_storage",
            "calibration_check_cpu", "calibration_check_gpu", "calibration_check_display",
            "calibration_check_engine", "calibration_eta", "calibration_suggestions",
            "calibration_apply_suggestions", "calibration_samples", "calibration_quality",
            "calibration_blur", "calibration_keep_copies", "calibration_clear_proxies",
            "track_auto", "track_motion_camera_unstable", "puppet_rig_tab",
            "add_quick_adjustment", "add_adjustment_layer", "preexport",
            "preexport_hint", "settings_show_touches", "timeline_resize_hint",
            "samples_title", "master_component", "depth_tool_about"
        )
        for (id in required) {
            val value = spanish[id]
            assertNotNull("$id is not translated", value)
            assertTrue("$id is blank", !value.isNullOrBlank())
        }
        assertEquals("Calibración", spanish.getValue("calibration_title"))
    }
}
