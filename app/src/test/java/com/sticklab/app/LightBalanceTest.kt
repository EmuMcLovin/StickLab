package com.sticklab.app

import org.junit.Assert.assertEquals
import org.junit.Test

// Prüft den Farbabgleich der Stick-LEDs (LightBalance): kräftige Farben wie vom Besitzer bestätigt, Weiß schwächer
class LightBalanceTest {

    @Test
    fun saturatedColorsUseTheConfirmedGains() {
        val (green, blue) = LightBalance.gains(0xFFFF00)
        assertEquals(LightBalance.GREEN_GAIN, green, 0.0001)
        assertEquals(LightBalance.BLUE_GAIN, blue, 0.0001)
    }

    @Test
    fun whiteUsesTheWhiteGains() {
        val (green, blue) = LightBalance.gains(0xFFFFFF)
        assertEquals(LightBalance.WHITE_GREEN_GAIN, green, 0.0001)
        assertEquals(LightBalance.WHITE_BLUE_GAIN, blue, 0.0001)
    }

    @Test
    fun paleColorsLieInBetween() {
        val (green, _) = LightBalance.gains(LightColor.hsv(0.5f, 0.5f))
        assertEquals((LightBalance.GREEN_GAIN + LightBalance.WHITE_GREEN_GAIN) / 2, green, 0.01)
    }

    @Test
    fun blackStaysBlackOnTheChip() {
        assertEquals(listOf(0, 0, 0), LightBalance.chipValues(LightColor.BLACK).toList())
    }
}
