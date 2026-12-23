package com.sticklab.app

// Was die Stick-LEDs zeigen sollen (LICHT_PLAN.md, Wünsche W1–W6 und LD1–LD7 vom 12.12.2026).
// Nur Daten, ohne Android-Teile. Gespeichert als Text (LightConfigCodec) in der Datei "lights" und in jedem Profil (LD4).

// Grundart des Lichts. Immer nur eine gilt (LD3: es steuert immer nur einer das Licht)
enum class LightBase {
    OFF,        // StickLab steuert das Licht nicht, die Farbe aus dem Odin-Menü gilt
    STATIC,     // feste Farbe je Stick (W2)
    EFFECT,     // ein laufender Effekt (W1, W3, W5, LD5)
    AMBILIGHT,  // Sticks folgen dem Bildschirm (vorhanden seit v1.0, eigener Dienst)
}

// Die Effekte. usesPalette: nimmt die eigenen Farben (W3), sonst eigene Farben des Effekts.
// usesDirection: es gibt eine Richtung (im oder gegen den Uhrzeigersinn bzw. links → rechts)
enum class LightEffect(val usesPalette: Boolean, val usesDirection: Boolean) {
    RAINBOW(usesPalette = false, usesDirection = true),   // W1: Regenbogen läuft im Kreis um jeden Stick
    PALETTE(usesPalette = true, usesDirection = false),   // W3: alle LEDs wechseln weich durch die eigenen Farben
    WAVE(usesPalette = true, usesDirection = true),       // W5: Farbwelle läuft über beide Sticks
    BREATHING(usesPalette = true, usesDirection = false), // LD5: an- und abschwellen, je Atemzug die nächste Farbe
    CHROMA(usesPalette = false, usesDirection = false),   // LD5: alle LEDs gemeinsam durch den Farbkreis
    FIRE_ICE(usesPalette = false, usesDirection = true),  // LD5: Glutrot und Eisblau drehen sich gegenläufig (Idee MSI Claw)
    BATTERY(usesPalette = false, usesDirection = false),  // LD5: Farbe zeigt den Akkustand, beim Laden pulsierend
}

// Tasten-Blitz (W6): Taste (Linux-Tastennummer, wie der Licht-Motor sie meldet) und Farbe 0xRRGGBB
data class ButtonFlash(val code: Int, val color: Int)

// Eine ganze Licht-Einstellung. Farben sind 0xRRGGBB (LightColor)
data class LightConfig(
    val base: LightBase = LightBase.OFF,
    val staticColors: LeftRight<Int> = LeftRight(DEFAULT_LEFT_COLOR, DEFAULT_RIGHT_COLOR),
    val effect: LightEffect = LightEffect.RAINBOW,
    val palette: List<Int> = DEFAULT_PALETTE,
    val speed: Int = DEFAULT_SPEED,
    val brightness: Int = MAX_BRIGHTNESS,
    val reactiveBrightness: Int = MAX_BRIGHTNESS, // eigene Helligkeit der Reaktionen (Wunsch Helfer 13.12.2026)
    val clockwise: Boolean = true,
    val directionLight: Boolean = false,   // W4: Licht zeigt, wohin der Stick gedrückt ist
    val directionColor: Int = DEFAULT_DIRECTION_COLOR,
    val triggerGlow: Boolean = false,      // LD5: L2/R2-Druck macht den Stick derselben Seite heller
    val buttonFlashes: List<ButtonFlash> = emptyList(),
    val reactionsOn: Boolean = true,       // Hauptschalter "Reactions" (neuer Licht-Reiter 13.12.2026): aus = Reaktionen ruhen, Einstellungen bleiben
    val linkedColors: Boolean = false,     // "Same color on both sticks": die linke Farbe gilt für beide (LightsController setzt beide)
) {
    // Ist eine Reaktion auf Tasten oder Sticks an? Die braucht den Licht-Motor (LD2)
    val reactive: Boolean get() = reactionsOn && (directionLight || triggerGlow || buttonFlashes.isNotEmpty())

    // Reaktionen wirken auf eine feste Farbe, einen Effekt oder – seit dem Wunsch des Besitzers vom 12.12.2026 – auch
    // ohne beides (dann über der Farbe aus dem Odin-Menü). Nur beim Ambilight nicht, da steuert der Ambilight-Dienst
    val reactiveActive: Boolean get() = reactive && base != LightBase.AMBILIGHT

    // Braucht es den laufenden Licht-Dienst? Eine feste Farbe ohne Reaktionen wird nur einmal gesetzt
    val needsEngine: Boolean get() = base == LightBase.EFFECT || reactiveActive

    companion object {
        // Geschwindigkeit 1 (langsam) bis 10 (schnell), Regler wie beim Ambilight-Tempo
        const val MIN_SPEED = 1
        const val MAX_SPEED = 10
        const val DEFAULT_SPEED = 5

        // Helligkeit in Prozent. Unter 10 % sieht man auf den Sticks kaum noch etwas (Vermutung, am Odin prüfen)
        const val MIN_BRIGHTNESS = 10
        const val MAX_BRIGHTNESS = 100

        // Eigene Farben: mindestens 2 (sonst gibt es keinen Wechsel), höchstens 6 (passt in eine Zeile im Reiter)
        const val MIN_PALETTE = 2
        const val MAX_PALETTE = 6

        // Höchstens 12 Tasten mit Blitz: jede Taste des Odin (A, B, X, Y, L1, R1, L2, R2, L3, R3, Start, Select).
        // Vorher 6 nur wegen des Platzes im alten Reiter; Entscheidung Besitzer 13.12.2026: jede Taste
        const val MAX_BUTTON_FLASHES = 12

        // Vorschläge: links Blau, rechts Pink (Profilfarben), Palette wie ein Sonnenuntergang, Richtungslicht Weiß
        const val DEFAULT_LEFT_COLOR = 0x0A84FF
        const val DEFAULT_RIGHT_COLOR = 0xFF2D95
        val DEFAULT_PALETTE = listOf(0xFF2D95, 0xFF9F0A, 0x0A84FF)
        const val DEFAULT_DIRECTION_COLOR = 0xFFFFFF

        // Linux-Tastennummern der Trigger (BTN_TL2, BTN_TR2): Mit Farbe belegt, färben sie den Stick ihrer Seite je nach Druck
        // (statt zu blitzen). Der Odin meldet beim Trigger Taste und Achse (sticklab_mirror.c)
        const val KEY_L2 = 312
        const val KEY_R2 = 313

        fun isTriggerKey(code: Int): Boolean = code == KEY_L2 || code == KEY_R2

        // Fire & Ice: Glutrot und Eisblau
        const val FIRE_COLOR = 0xFF3A00
        const val ICE_COLOR = 0x00B4FF
    }
}
