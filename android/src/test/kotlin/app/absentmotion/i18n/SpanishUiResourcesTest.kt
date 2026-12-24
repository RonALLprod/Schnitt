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

    private fun formatTokens(value: String): List<String> {
        val dollar = Regex.escape("$")
        val pattern = Regex("%(?:[0-9]+" + dollar + ")?[-#+ 0,(]*[0-9]*(?:\\\\.[0-9]+)?[a-zA-Z]")
        return pattern.findAll(value).map { it.value }.sorted().toList()
    }

    @Test fun formatTokenParserRecognizesPositionedAndOrdinaryTokens() {
        assertEquals(listOf("%1" + '

    @Test fun beatLinkCountsKeepTheirDeclaredFormatPlaceholders() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        assertEquals(formatTokens(english.getValue("beat_found")), formatTokens(spanish.getValue("beat_found")))
        assertEquals(formatTokens(english.getValue("beat_bpm_count")), formatTokens(spanish.getValue("beat_bpm_count")))
        assertTrue(spanish.getValue("beat_found").contains("pulsos"))
        assertTrue(!spanish.getValue("beat_found").contains("beats"))
    }

    @Test fun beatLinkLabelsAreTranslated() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val translated = listOf(
            "beat_link", "beat_target", "beat_property", "beat_strength", "beat_bass",
            "beat_sensitivity", "beat_title", "beat_source", "beat_vocal", "beat_full",
            "beat_detect", "beat_detecting", "beat_bake", "beat_no_audio", "beat_failed",
            "beat_baked", "beat_prop_opacity", "beat_prop_scale", "beat_prop_move",
            "beat_min_bpm", "beat_max_bpm"
        )
        for (id in translated) {
            assertTrue("$id is still English", spanish.getValue(id) != english.getValue(id))
        }
    }

    @Test fun everySharedStringHasASpanishValueAndMatchingFormats() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val missing = english.keys - spanish.keys
        assertTrue("Missing Spanish strings: ${missing.sorted().take(40)}", missing.isEmpty())
        for (id in english.keys) {
            assertEquals("Format placeholders differ for $id", formatTokens(english.getValue(id)), formatTokens(spanish.getValue(id)))
        }
    }

    @Test fun commonToolsAndEditorLabelsAreSpanish() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val translated = listOf(
            "tools_title", "tools_dfr", "tools_upscale_start", "plugins_import", "plugins_apply",
            "audio_library_title", "audio_library_sfx", "clipboard", "prerender_hold_title",
            "engine_retry", "effects_import", "depth_map", "depth_generate", "puppet",
            "presets_title", "tools_imagetoxml", "tools_tiktok_about", "image_library_title",
            "effect_remap_title", "settings_telegram", "update_notify_download", "opening_reading",
            "ai_dfr", "ai_enhance_gm_anime_help", "ai_enhance_gm_soul_help",
            "settings_preview_copies", "settings_ffamp_note", "feature_needs_android8",
            "stereo_mixer"
        )
        for (id in translated) assertTrue("$id is still English", spanish.getValue(id) != english.getValue(id))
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
 + "d"), formatTokens("%1" + '

    @Test fun beatLinkCountsKeepTheirDeclaredFormatPlaceholders() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        assertEquals(formatTokens(english.getValue("beat_found")), formatTokens(spanish.getValue("beat_found")))
        assertEquals(formatTokens(english.getValue("beat_bpm_count")), formatTokens(spanish.getValue("beat_bpm_count")))
        assertTrue(spanish.getValue("beat_found").contains("pulsos"))
        assertTrue(!spanish.getValue("beat_found").contains("beats"))
    }

    @Test fun beatLinkLabelsAreTranslated() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val translated = listOf(
            "beat_link", "beat_target", "beat_property", "beat_strength", "beat_bass",
            "beat_sensitivity", "beat_title", "beat_source", "beat_vocal", "beat_full",
            "beat_detect", "beat_detecting", "beat_bake", "beat_no_audio", "beat_failed",
            "beat_baked", "beat_prop_opacity", "beat_prop_scale", "beat_prop_move",
            "beat_min_bpm", "beat_max_bpm"
        )
        for (id in translated) {
            assertTrue("$id is still English", spanish.getValue(id) != english.getValue(id))
        }
    }

    @Test fun everySharedStringHasASpanishValueAndMatchingFormats() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val missing = english.keys - spanish.keys
        assertTrue("Missing Spanish strings: ${missing.sorted().take(40)}", missing.isEmpty())
        for (id in english.keys) {
            assertEquals("Format placeholders differ for $id", formatTokens(english.getValue(id)), formatTokens(spanish.getValue(id)))
        }
    }

    @Test fun commonToolsAndEditorLabelsAreSpanish() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val translated = listOf(
            "tools_title", "tools_dfr", "tools_upscale_start", "plugins_import", "plugins_apply",
            "audio_library_title", "audio_library_sfx", "clipboard", "prerender_hold_title",
            "engine_retry", "effects_import", "depth_map", "depth_generate", "puppet",
            "presets_title", "tools_imagetoxml", "tools_tiktok_about", "image_library_title",
            "effect_remap_title", "settings_telegram", "update_notify_download", "opening_reading",
            "ai_dfr", "ai_enhance_gm_anime_help", "ai_enhance_gm_soul_help",
            "settings_preview_copies", "settings_ffamp_note", "feature_needs_android8",
            "stereo_mixer"
        )
        for (id in translated) assertTrue("$id is still English", spanish.getValue(id) != english.getValue(id))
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
 + "d"))
        assertEquals(listOf("%2" + '

    @Test fun beatLinkCountsKeepTheirDeclaredFormatPlaceholders() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        assertEquals(formatTokens(english.getValue("beat_found")), formatTokens(spanish.getValue("beat_found")))
        assertEquals(formatTokens(english.getValue("beat_bpm_count")), formatTokens(spanish.getValue("beat_bpm_count")))
        assertTrue(spanish.getValue("beat_found").contains("pulsos"))
        assertTrue(!spanish.getValue("beat_found").contains("beats"))
    }

    @Test fun beatLinkLabelsAreTranslated() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val translated = listOf(
            "beat_link", "beat_target", "beat_property", "beat_strength", "beat_bass",
            "beat_sensitivity", "beat_title", "beat_source", "beat_vocal", "beat_full",
            "beat_detect", "beat_detecting", "beat_bake", "beat_no_audio", "beat_failed",
            "beat_baked", "beat_prop_opacity", "beat_prop_scale", "beat_prop_move",
            "beat_min_bpm", "beat_max_bpm"
        )
        for (id in translated) {
            assertTrue("$id is still English", spanish.getValue(id) != english.getValue(id))
        }
    }

    @Test fun everySharedStringHasASpanishValueAndMatchingFormats() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val missing = english.keys - spanish.keys
        assertTrue("Missing Spanish strings: ${missing.sorted().take(40)}", missing.isEmpty())
        for (id in english.keys) {
            assertEquals("Format placeholders differ for $id", formatTokens(english.getValue(id)), formatTokens(spanish.getValue(id)))
        }
    }

    @Test fun commonToolsAndEditorLabelsAreSpanish() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val translated = listOf(
            "tools_title", "tools_dfr", "tools_upscale_start", "plugins_import", "plugins_apply",
            "audio_library_title", "audio_library_sfx", "clipboard", "prerender_hold_title",
            "engine_retry", "effects_import", "depth_map", "depth_generate", "puppet",
            "presets_title", "tools_imagetoxml", "tools_tiktok_about", "image_library_title",
            "effect_remap_title", "settings_telegram", "update_notify_download", "opening_reading",
            "ai_dfr", "ai_enhance_gm_anime_help", "ai_enhance_gm_soul_help",
            "settings_preview_copies", "settings_ffamp_note", "feature_needs_android8",
            "stereo_mixer"
        )
        for (id in translated) assertTrue("$id is still English", spanish.getValue(id) != english.getValue(id))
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
 + "s"), formatTokens("%2" + '

    @Test fun beatLinkCountsKeepTheirDeclaredFormatPlaceholders() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        assertEquals(formatTokens(english.getValue("beat_found")), formatTokens(spanish.getValue("beat_found")))
        assertEquals(formatTokens(english.getValue("beat_bpm_count")), formatTokens(spanish.getValue("beat_bpm_count")))
        assertTrue(spanish.getValue("beat_found").contains("pulsos"))
        assertTrue(!spanish.getValue("beat_found").contains("beats"))
    }

    @Test fun beatLinkLabelsAreTranslated() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val translated = listOf(
            "beat_link", "beat_target", "beat_property", "beat_strength", "beat_bass",
            "beat_sensitivity", "beat_title", "beat_source", "beat_vocal", "beat_full",
            "beat_detect", "beat_detecting", "beat_bake", "beat_no_audio", "beat_failed",
            "beat_baked", "beat_prop_opacity", "beat_prop_scale", "beat_prop_move",
            "beat_min_bpm", "beat_max_bpm"
        )
        for (id in translated) {
            assertTrue("$id is still English", spanish.getValue(id) != english.getValue(id))
        }
    }

    @Test fun everySharedStringHasASpanishValueAndMatchingFormats() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val missing = english.keys - spanish.keys
        assertTrue("Missing Spanish strings: ${missing.sorted().take(40)}", missing.isEmpty())
        for (id in english.keys) {
            assertEquals("Format placeholders differ for $id", formatTokens(english.getValue(id)), formatTokens(spanish.getValue(id)))
        }
    }

    @Test fun commonToolsAndEditorLabelsAreSpanish() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val translated = listOf(
            "tools_title", "tools_dfr", "tools_upscale_start", "plugins_import", "plugins_apply",
            "audio_library_title", "audio_library_sfx", "clipboard", "prerender_hold_title",
            "engine_retry", "effects_import", "depth_map", "depth_generate", "puppet",
            "presets_title", "tools_imagetoxml", "tools_tiktok_about", "image_library_title",
            "effect_remap_title", "settings_telegram", "update_notify_download", "opening_reading",
            "ai_dfr", "ai_enhance_gm_anime_help", "ai_enhance_gm_soul_help",
            "settings_preview_copies", "settings_ffamp_note", "feature_needs_android8",
            "stereo_mixer"
        )
        for (id in translated) assertTrue("$id is still English", spanish.getValue(id) != english.getValue(id))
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
 + "s"))
        assertEquals(listOf("%d", "%s"), formatTokens("%d %s %%"))
    }

    @Test fun beatLinkCountsKeepTheirDeclaredFormatPlaceholders() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        assertEquals(formatTokens(english.getValue("beat_found")), formatTokens(spanish.getValue("beat_found")))
        assertEquals(formatTokens(english.getValue("beat_bpm_count")), formatTokens(spanish.getValue("beat_bpm_count")))
        assertTrue(spanish.getValue("beat_found").contains("pulsos"))
        assertTrue(!spanish.getValue("beat_found").contains("beats"))
    }

    @Test fun beatLinkLabelsAreTranslated() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val translated = listOf(
            "beat_link", "beat_target", "beat_property", "beat_strength", "beat_bass",
            "beat_sensitivity", "beat_title", "beat_source", "beat_vocal", "beat_full",
            "beat_detect", "beat_detecting", "beat_bake", "beat_no_audio", "beat_failed",
            "beat_baked", "beat_prop_opacity", "beat_prop_scale", "beat_prop_move",
            "beat_min_bpm", "beat_max_bpm"
        )
        for (id in translated) {
            assertTrue("$id is still English", spanish.getValue(id) != english.getValue(id))
        }
    }

    @Test fun everySharedStringHasASpanishValueAndMatchingFormats() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val missing = english.keys - spanish.keys
        assertTrue("Missing Spanish strings: ${missing.sorted().take(40)}", missing.isEmpty())
        for (id in english.keys) {
            assertEquals("Format placeholders differ for $id", formatTokens(english.getValue(id)), formatTokens(spanish.getValue(id)))
        }
    }

    @Test fun commonToolsAndEditorLabelsAreSpanish() {
        val english = strings("../shared/res/values/strings.xml")
        val spanish = strings("../shared/res/values-es/strings.xml")
        val translated = listOf(
            "tools_title", "tools_dfr", "tools_upscale_start", "plugins_import", "plugins_apply",
            "audio_library_title", "audio_library_sfx", "clipboard", "prerender_hold_title",
            "engine_retry", "effects_import", "depth_map", "depth_generate", "puppet",
            "presets_title", "tools_imagetoxml", "tools_tiktok_about", "image_library_title",
            "effect_remap_title", "settings_telegram", "update_notify_download", "opening_reading",
            "ai_dfr", "ai_enhance_gm_anime_help", "ai_enhance_gm_soul_help",
            "settings_preview_copies", "settings_ffamp_note", "feature_needs_android8",
            "stereo_mixer"
        )
        for (id in translated) assertTrue("$id is still English", spanish.getValue(id) != english.getValue(id))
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
