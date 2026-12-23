package com.sticklab.diag

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Prüft die Teile der Diagnose-App ohne Android: Berichtsformat, Filter, Mitschnitt, Dateiname
class DiagnoseLogicTest {

    @Test
    fun reportHasOneLinePerKeyAndKeepsLineBreaksVisible() {
        val text = ReportText.format(
            header = listOf("head"),
            sections = listOf(ReportSection("Device", listOf("model" to "Odin3", "note" to "a\nb"))),
        )
        assertEquals("head\n\n[Device]\nmodel = Odin3\nnote = a\\nb\n", text.replace("\r\n", "\n"))
    }

    @Test
    fun numbersAlwaysUseAPoint() {
        assertEquals("-0.0150", ReportText.number(-0.015f))
    }

    @Test
    fun filterFindsControllerSettingsButNotEveryEnabled() {
        assertTrue(SettingsFilter.isControllerSetting("joystick_light_enabled"))
        assertTrue(SettingsFilter.isControllerSetting("remap_custom_to_m1_value"))
        assertTrue(SettingsFilter.isControllerSetting("l2_dead_zone_radius"))
        assertFalse(SettingsFilter.isControllerSetting("haptic_feedback_enabled"))
        assertFalse(SettingsFilter.isControllerSetting("screen_brightness"))
    }

    // Beispiele aus dem ersten Bericht am Odin 3 (23.11.2026): was rein soll und was nicht
    @Test
    fun filterMatchesTheOdin3Report() {
        listOf("trigger_input_mode", "led_light_brightness_percent", "no_create_gamepad_button_layout", "flip_button_layout")
            .forEach { assertTrue(it, SettingsFilter.isControllerSetting(it)) }
        listOf(
            "media_button_receiver", "accessibility_button_targets", "end_button_behavior", "notification_light_pulse",
            "keyboard_vibration_enabled", "job_scheduler_quota_controller_constants", "sound_trigger_detection_service_op_timeout",
        ).forEach { assertFalse(it, SettingsFilter.isControllerSetting(it)) }
    }

    @Test
    fun everyStickLabKeyAlsoPassesTheFilter() {
        SettingsFilter.STICKLAB_KEYS.forEach { assertTrue(it, SettingsFilter.isControllerSetting(it)) }
    }

    @Test
    fun recorderKeepsRangeRestAndCount() {
        val recorder = StickRecorder()
        listOf(0.0f, -1.0f, 0.98f, 0.004f).forEach { recorder.onAxis("Pad", "AXIS_X", it) }
        recorder.onKeyDown("Pad", "KEYCODE_BUTTON_A scan 304")
        recorder.onKeyDown("Pad", "KEYCODE_BUTTON_A scan 304")
        val entries = recorder.toSection().entries.toMap()
        assertEquals("min -1.0000 max 0.9800 rest 0.0040 events 4", entries["axis.Pad.AXIS_X"])
        assertEquals("pressed 2", entries["key.Pad.KEYCODE_BUTTON_A scan 304"])
    }

    @Test
    fun seenButtonsListsKeysAndDpadDirectionsOnce() {
        val recorder = StickRecorder()
        recorder.onKeyDown("Pad", "KEYCODE_BUTTON_A scan 304")
        recorder.onKeyDown("Other", "KEYCODE_BUTTON_A scan 304")
        recorder.onKeyDown("Pad", "KEYCODE_BUTTON_SELECT scan 314")
        listOf(0f, -1f, 0f).forEach { recorder.onAxis("Pad", "AXIS_HAT_Y", it) }
        listOf(0f, 0.3f).forEach { recorder.onAxis("Pad", "AXIS_HAT_X", it) }
        assertEquals(listOf("A", "DPAD_UP", "SELECT"), recorder.seenButtons())
    }

    // Aufbau wie am Odin 3 (gelesen 23.11.2026); U- und P-Zeilen dürfen nie in den Bericht
    @Test
    fun kernelListKeepsNameIdsAndEventNumberOnly() {
        val text = """
            I: Bus=0003 Vendor=2020 Product=0112 Version=0110
            N: Name="Xbox Wireless Controller"
            P: Phys=aa:bb:cc:dd:ee:ff
            S: Sysfs=/devices/virtual/input/input8
            U: Uniq=SERIAL123
            H: Handlers=event8 cpufreq
            B: EV=1b

            I: Bus=0000 Vendor=0000 Product=0000 Version=0000
            N: Name="gpio-keys"
            H: Handlers=event0 cpufreq
        """.trimIndent()
        val entries = KernelInputDevices.parse(text)
        assertEquals(
            listOf(
                "device0" to "I: Bus=0003 Vendor=2020 Product=0112 Version=0110 | N: Name=\"Xbox Wireless Controller\" | H: Handlers=event8 cpufreq",
                "device1" to "I: Bus=0000 Vendor=0000 Product=0000 Version=0000 | N: Name=\"gpio-keys\" | H: Handlers=event0 cpufreq",
            ),
            entries,
        )
        assertFalse(entries.toString().contains("SERIAL123"))
        assertFalse(entries.toString().contains("aa:bb"))
    }

    @Test
    fun emptyRecordingSaysNothingReceived() {
        assertEquals(listOf("result" to "nothing received"), StickRecorder().toSection().entries)
    }

    @Test
    fun fileNameContainsSafeModelAndTime() {
        val time = LocalDateTime.of(2026, 11, 23, 21, 5)
        assertEquals("StickLab_Diagnose_Odin3_Portal_20261123_2105.txt", ReportFileName.create("Odin3 Portal!", time))
        assertEquals("StickLab_Diagnose_device_20261123_2105.txt", ReportFileName.create("  ", time))
    }
}
