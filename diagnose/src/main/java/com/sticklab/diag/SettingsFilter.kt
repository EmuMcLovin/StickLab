package com.sticklab.diag

// Welche Systemeinstellungen in den Bericht kommen. Nur Zeichenketten, darum auf dem Laptop prüfbar (SettingsFilterTest)
object SettingsFilter {

    // Schlüssel, die StickLab am Odin 3 liest oder schreibt (app: OdinService.FloatSetting, BackButton,
    // ControllerLayout, LightFlash, OdinService.LED_COLOR_KEY; Stand 23.11.2026).
    // Sie stehen immer im Bericht, auch wenn sie fehlen: "fehlt" ist auf dem Portal eine wichtige Antwort
    val STICKLAB_KEYS = listOf(
        "left_joystick_dead_zone_radius",
        "right_joystick_dead_zone_radius",
        "l2_dead_zone_radius",
        "r2_dead_zone_radius",
        "remap_custom_to_m1_value",
        "remap_custom_to_m2_value",
        "flip_button_layout",
        "joystick_light_enabled",
        "joystick_led_light_picker_color",
    )

    // Wortanfänge, an denen wir weitere Controller-Einstellungen erkennen (auch neue, die es nur am Portal gibt).
    // Nicht dabei, weil sie am Odin 3 nur Fremdes fanden (Bericht 23.11.2026): button, light, vibrat, controller
    private val CONTROLLER_WORD_STARTS = listOf(
        "joystick", "stick", "rocker", "trigger", "dead", "sensitiv", "remap", "mapping",
        "gamepad", "flip", "led", "m1", "m2",
    )

    // Wortanfänge, die eine Einstellung immer ausschließen. receiver/target/component/package: dort stehen
    // oft App-Namen (z. B. media_button_receiver), und der Bericht soll keine Apps verraten.
    // sound/job: Android-eigene Einstellungen mit "trigger" bzw. ähnlichen Wörtern, ohne Bezug zum Controller
    private val EXCLUDED_WORD_STARTS = listOf("receiver", "target", "component", "package", "sound", "job")

    // Trennzeichen in Namen von Einstellungen
    private val WORD_SEPARATORS = charArrayOf('_', '.', '-')

    // Verglichen wird je Wort des Namens, nicht im ganzen Text: sonst passt "led" auch auf jedes "enabled"
    fun isControllerSetting(key: String): Boolean {
        val words = key.lowercase().split(*WORD_SEPARATORS)
        val excluded = words.any { word -> EXCLUDED_WORD_STARTS.any(word::startsWith) }
        return !excluded && words.any { word -> CONTROLLER_WORD_STARTS.any(word::startsWith) }
    }
}
