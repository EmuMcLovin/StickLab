package com.sticklab.diag

import org.junit.Assert.assertEquals
import org.junit.Test

// Prüft die Bilder des Licht-Checks (Diagnose 1.4): erst eine feste Farbe je LED, dann ein Regenbogen
class LightCheckFramesTest {

    private fun led(frame: ByteArray, stick: Int, led: Int): List<Int> {
        val offset = (stick * LightCheckFrames.LEDS_PER_STICK + led) * LightCheckFrames.CHANNELS_PER_LED
        return (0 until LightCheckFrames.CHANNELS_PER_LED).map { frame[offset + it].toInt() and 0xFF }
    }

    @Test
    fun firstPartGivesEachLedItsOwnColorOnBothSticks() {
        val frame = LightCheckFrames.frameAt(0)
        val level = LightCheckFrames.LEVEL
        for (stick in 0..1) {
            assertEquals(listOf(level, 0, 0), led(frame, stick, 0))
            assertEquals(listOf(0, level, 0), led(frame, stick, 1))
            assertEquals(listOf(0, 0, level), led(frame, stick, 2))
            assertEquals(listOf(level, level, level), led(frame, stick, 3))
        }
    }

    @Test
    fun rainbowGivesFourDifferentColorsPerStick() {
        val frame = LightCheckFrames.frameAt(LightCheckFrames.IDENTIFY_MS + 300)
        val colors = (0 until LightCheckFrames.LEDS_PER_STICK).map { led(frame, 0, it) }
        assertEquals(LightCheckFrames.LEDS_PER_STICK, colors.distinct().size)
    }

    @Test
    fun frameHasTwelveValuesPerStick() {
        assertEquals(24, LightCheckFrames.frameAt(0).size)
    }
}
