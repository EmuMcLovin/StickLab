package com.sticklab.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Prüft die Farb-Rechnung der Lichteffekte (LightColor)
class LightColorTest {

    @Test
    fun hueGivesPrimaryColorsAtThirds() {
        assertEquals(0xFF0000, LightColor.hue(0f))
        assertEquals(0x00FF00, LightColor.hue(1f / 3f))
        assertEquals(0x0000FF, LightColor.hue(2f / 3f))
    }

    @Test
    fun hueWrapsAroundTheCircle() {
        assertEquals(LightColor.hue(0.25f), LightColor.hue(1.25f))
        assertEquals(LightColor.hue(0.75f), LightColor.hue(-0.25f))
    }

    @Test
    fun mixGoesFromFirstToSecondColor() {
        assertEquals(0xFF0000, LightColor.mix(0xFF0000, 0x0000FF, 0f))
        assertEquals(0x0000FF, LightColor.mix(0xFF0000, 0x0000FF, 1f))
        assertEquals(0x800080, LightColor.mix(0xFF0000, 0x0000FF, 0.5f))
    }

    @Test
    fun scaleDimsAndNeverGoesAbove255() {
        assertEquals(0x000000, LightColor.scale(0xFFFFFF, 0f))
        assertEquals(0x808080, LightColor.scale(0xFFFFFF, 0.5f))
        assertEquals(0xFFFFFF, LightColor.scale(0xFFFFFF, 3f))
    }

    @Test
    fun averageOfLedsIsTheMiddleColor() {
        assertEquals(0x7F7F00, LightColor.average(listOf(0xFF0000, 0x00FF00)))
        assertEquals(LightColor.BLACK, LightColor.average(emptyList()))
    }

    @Test
    fun paletteLoopsBackToFirstColor() {
        val palette = listOf(0xFF0000, 0x0000FF)
        assertEquals(0xFF0000, LightColor.alongPalette(palette, 0f))
        assertEquals(0x0000FF, LightColor.alongPalette(palette, 0.5f))
        // Kurz vor dem Ende fast wieder die erste Farbe
        assertTrue(LightColor.distance(0xFF0000, LightColor.alongPalette(palette, 0.99f)) < 10)
    }

    // Farbkreis: Farbton und Sättigung kommen aus der Farbe wieder heraus, Sättigung 0 = Weiß
    @Test
    fun hueAndSaturationRoundTrip() {
        val color = LightColor.hsv(0.6f, 0.5f)
        assertEquals(0.6f, LightColor.hueOf(color), 0.01f)
        assertEquals(0.5f, LightColor.saturationOf(color), 0.01f)
        assertEquals(0xFFFFFF, LightColor.hsv(0.3f, 0f))
        assertEquals(0xFF0000, LightColor.hsv(0f, 1f))
        assertEquals(0f, LightColor.saturationOf(0x808080), 0f)
    }

    @Test
    fun argbConversionDropsAndAddsOpacity() {
        assertEquals(0x0A84FF, LightColor.fromArgb(0xFF0A84FF.toInt()))
        assertEquals(0xFF0A84FF.toInt(), LightColor.toArgb(0x0A84FF))
    }
}
