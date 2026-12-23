package com.sticklab.diag

import kotlin.math.floor
import kotlin.math.roundToInt

// Bilder für den Licht-Check (Diagnose 1.4): erst jede LED in eigener Farbe (zeigt im Video die Lage der LEDs am Gerät),
// dann ein Regenbogen, der im Kreis läuft (zeigt, dass die LEDs einzeln und flüssig gehen). Ohne Android-Teile,
// darum auf dem Laptop prüfbar (LightCheckFramesTest). Ein Bild = 24 Werte: linker Stick 12, rechter 12, je LED Rot, Grün, Blau
object LightCheckFrames {

    // Teil 1: so lange LED 1 rot, LED 2 grün, LED 3 blau, LED 4 weiß (an beiden Sticks gleich)
    const val IDENTIFY_MS = 4_000L

    // Teil 2: so lange der Regenbogen, eine Runde alle RAINBOW_ROUND_MS
    const val RAINBOW_MS = 5_000L
    const val RAINBOW_ROUND_MS = 2_000L

    const val TOTAL_MS = IDENTIFY_MS + RAINBOW_MS

    // Helligkeit: nicht ganz voll, sonst ist das Handy-Video überbelichtet (Test L0g, 12.12.2026)
    const val LEVEL = 160

    const val LEDS_PER_STICK = 4
    const val CHANNELS_PER_LED = 3
    const val FRAME_BYTES = 2 * LEDS_PER_STICK * CHANNELS_PER_LED

    // Farben der LEDs 1–4 im ersten Teil (Rot, Grün, Blau, Weiß als Anteile 0/1 von LEVEL)
    private val IDENTIFY_COLORS = listOf(
        intArrayOf(1, 0, 0),
        intArrayOf(0, 1, 0),
        intArrayOf(0, 0, 1),
        intArrayOf(1, 1, 1),
    )

    // Das Bild zum Zeitpunkt ms seit dem Start des Checks
    fun frameAt(ms: Long): ByteArray {
        val frame = ByteArray(FRAME_BYTES)
        for (stick in 0 until 2) {
            for (led in 0 until LEDS_PER_STICK) {
                val rgb = if (ms < IDENTIFY_MS) identify(led) else rainbow(led, ms - IDENTIFY_MS)
                val offset = (stick * LEDS_PER_STICK + led) * CHANNELS_PER_LED
                for (channel in 0 until CHANNELS_PER_LED) frame[offset + channel] = rgb[channel].toByte()
            }
        }
        return frame
    }

    private fun identify(led: Int): IntArray = IntArray(CHANNELS_PER_LED) { IDENTIFY_COLORS[led][it] * LEVEL }

    // Farbton je LED um eine Viertelrunde versetzt, alle drehen sich mit der Zeit weiter
    private fun rainbow(led: Int, ms: Long): IntArray = hue(led / LEDS_PER_STICK.toFloat() + ms / RAINBOW_ROUND_MS.toFloat())

    // Farbton (0–1 = einmal um den Farbkreis) als Rot, Grün, Blau mit Helligkeit LEVEL
    fun hue(position: Float): IntArray {
        val h = (position - floor(position)) * HUE_SECTORS
        val sector = h.toInt() % HUE_SECTORS
        val up = ((h - h.toInt()) * LEVEL).roundToInt()
        val down = LEVEL - up
        return when (sector) {
            0 -> intArrayOf(LEVEL, up, 0)
            1 -> intArrayOf(down, LEVEL, 0)
            2 -> intArrayOf(0, LEVEL, up)
            3 -> intArrayOf(0, down, LEVEL)
            4 -> intArrayOf(up, 0, LEVEL)
            else -> intArrayOf(LEVEL, 0, down)
        }
    }

    private const val HUE_SECTORS = 6
}
