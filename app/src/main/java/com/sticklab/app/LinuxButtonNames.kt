package com.sticklab.app

// Name einer Taste zur Linux-Tastennummer, die der Licht-Motor meldet (Tasten-Blitz, LICHT_PLAN.md W6).
// Nummern aus linux/input-event-codes.h, Namen wie beim Xbox-Controller unter Linux (der Odin meldet sich als
// "Xbox Wireless Controller"). VERMUTUNG, dass das zum Aufdruck am Odin passt (A unten, B rechts usw.); am Odin prüfen.
// Unbekannte Nummern zeigen die Nummer selbst, damit nie ein falscher Name dasteht
object LinuxButtonNames {

    private val NAMES = mapOf(
        304 to "A",       // BTN_SOUTH
        305 to "B",       // BTN_EAST
        307 to "X",       // BTN_NORTH (beim Xbox-Controller X)
        308 to "Y",       // BTN_WEST (beim Xbox-Controller Y)
        310 to "L1",      // BTN_TL
        311 to "R1",      // BTN_TR
        312 to "L2",      // BTN_TL2
        313 to "R2",      // BTN_TR2
        314 to "Select",  // BTN_SELECT
        315 to "Start",   // BTN_START
        316 to "Home",    // BTN_MODE
        317 to "L3",      // BTN_THUMBL
        318 to "R3",      // BTN_THUMBR
        158 to "Back",    // KEY_BACK
    )

    fun nameOf(code: Int): String = NAMES[code] ?: "#$code"
}
