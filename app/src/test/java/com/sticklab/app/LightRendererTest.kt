package com.sticklab.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Prüft den Effekt-Rechner (LightRenderer): Grundarten, Effekte, Reaktionen, Helligkeit
class LightRendererTest {

    private val staticConfig = LightConfig(base = LightBase.STATIC, staticColors = LeftRight(0xFF0000, 0x0000FF))

    @Test
    fun staticGivesEachStickItsOwnColor() {
        val frame = LightRenderer.render(staticConfig, timeMs = 0)
        for (led in 0 until LedLayout.LEDS_PER_STICK) assertEquals(0xFF0000, frame[led])
        for (led in LedLayout.LEDS_PER_STICK until LedLayout.LED_COUNT) assertEquals(0x0000FF, frame[led])
    }

    @Test
    fun offAndAmbilightGiveBlack() {
        for (base in listOf(LightBase.OFF, LightBase.AMBILIGHT)) {
            assertTrue(LightRenderer.render(LightConfig(base = base), 1234).all { it == LightColor.BLACK })
        }
    }

    @Test
    fun brightnessScalesEveryLed() {
        val frame = LightRenderer.render(staticConfig.copy(brightness = 50), 0)
        assertEquals(0x800000, frame[0])
    }

    @Test
    fun rainbowShowsDifferentColorsAroundOneStick() {
        val frame = LightRenderer.render(LightConfig(base = LightBase.EFFECT, effect = LightEffect.RAINBOW), 0)
        assertEquals(LedLayout.LEDS_PER_STICK, frame.take(LedLayout.LEDS_PER_STICK).distinct().size)
    }

    @Test
    fun rainbowTurnsInTheChosenDirection() {
        // Bei Drehung im Uhrzeigersinn hat LED 2 (nächste im Uhrzeigersinn) eine Viertelrunde später die Farbe von LED 1
        val config = LightConfig(base = LightBase.EFFECT, effect = LightEffect.RAINBOW, clockwise = true)
        val quarterRoundMs = (LightRenderer.PERIOD_AT_SPEED_1_MS / config.speed / 4).toLong()
        val before = LightRenderer.render(config, 0)
        val after = LightRenderer.render(config, quarterRoundMs)
        assertTrue(LightColor.distance(before[0], after[1]) <= 2)
        // Gegen den Uhrzeigersinn wandert sie andersherum
        val ccw = config.copy(clockwise = false)
        assertTrue(LightColor.distance(LightRenderer.render(ccw, 0)[1], LightRenderer.render(ccw, quarterRoundMs)[0]) <= 2)
    }

    @Test
    fun chromaAndPaletteKeepAllLedsTheSameColor() {
        for (effect in listOf(LightEffect.CHROMA, LightEffect.PALETTE)) {
            val frame = LightRenderer.render(LightConfig(base = LightBase.EFFECT, effect = effect), 777)
            assertEquals(1, frame.distinct().size)
        }
    }

    @Test
    fun paletteMovesOverTime() {
        val config = LightConfig(base = LightBase.EFFECT, effect = LightEffect.PALETTE)
        assertNotEquals(LightRenderer.render(config, 0)[0], LightRenderer.render(config, 1000)[0])
    }

    @Test
    fun breathingIsDimButNeverOffAtTheStartOfEachBreath() {
        val config = LightConfig(base = LightBase.EFFECT, effect = LightEffect.BREATHING)
        val darkest = LightRenderer.render(config, 0)[0]
        assertTrue(darkest != LightColor.BLACK)
        assertTrue(LightColor.red(darkest) <= (LightColor.red(config.palette[0]) * 0.15f).toInt())
        val halfBreathMs = (LightRenderer.PERIOD_AT_SPEED_1_MS / config.speed / 2).toLong()
        assertEquals(config.palette[0], LightRenderer.render(config, halfBreathMs)[0])
    }

    @Test
    fun batteryIsRedWhenLowAndGreenWhenFull() {
        val config = LightConfig(base = LightBase.EFFECT, effect = LightEffect.BATTERY)
        assertEquals(0xFF0000, LightRenderer.render(config, 0, battery = LightBattery(percent = 5))[0])
        assertEquals(0x00FF00, LightRenderer.render(config, 0, battery = LightBattery(percent = 95))[0])
    }

    @Test
    fun directionLightOnlyLightsLedsTowardsTheStick() {
        val config = staticConfig.copy(staticColors = LeftRight(0x000000, 0x000000), directionLight = true)
        // Linker Stick ganz nach rechts gedrückt (x = 1): LED 1 (oben rechts) und 2 (unten rechts) leuchten, 3 und 4 nicht
        val frame = LightRenderer.render(config, 0, LightInput(left = LightStick(x = 1f, y = 0f)))
        assertTrue(LightColor.red(frame[0]) > 100)
        assertTrue(LightColor.red(frame[1]) > 100)
        assertEquals(LightColor.BLACK, frame[2])
        assertEquals(LightColor.BLACK, frame[3])
        // Rechter Stick in Ruhe: dort bleibt alles dunkel
        for (led in LedLayout.LEDS_PER_STICK until LedLayout.LED_COUNT) assertEquals(LightColor.BLACK, frame[led])
    }

    @Test
    fun smallDriftDoesNotTriggerDirectionLight() {
        assertEquals(0f, LightRenderer.directionWeight(LightStick(x = 0.1f, y = 0.05f), 0))
    }

    @Test
    fun thorDirectionLightMatchesPhysicalAngles() {
        fun lit(stick: LightStick, range: IntRange) =
            range.filter { LightRenderer.directionWeight(stick, it, OdinModel.AYN_THOR) > 0f }.toSet()

        // Left stick: [315, 225, 135, 45]
        assertEquals(setOf(0, 3), lit(LightStick(x = 0f, y = -1f), 0..3))
        assertEquals(setOf(1, 2), lit(LightStick(x = 0f, y = 1f), 0..3))
        assertEquals(setOf(0, 1), lit(LightStick(x = -1f, y = 0f), 0..3))
        assertEquals(setOf(2, 3), lit(LightStick(x = 1f, y = 0f), 0..3))

        // Right stick: [225, 315, 45, 135]
        assertEquals(setOf(5, 6), lit(LightStick(x = 0f, y = -1f), 4..7))
        assertEquals(setOf(4, 7), lit(LightStick(x = 0f, y = 1f), 4..7))
        assertEquals(setOf(4, 5), lit(LightStick(x = -1f, y = 0f), 4..7))
        assertEquals(setOf(6, 7), lit(LightStick(x = 1f, y = 0f), 4..7))
    }

    @Test
    fun triggerGlowTurnsTheStickWhiteWhenPressed() {
        val config = staticConfig.copy(triggerGlow = true)
        val released = LightRenderer.render(config, 0, LightInput(l2 = 0f))
        val pressed = LightRenderer.render(config, 0, LightInput(l2 = 1f))
        // Ohne Druck genau die eigene Farbe, mit Druck fast weiß (Grün und Blau kommen dazu), nur auf der Seite von L2
        assertEquals(0xFF0000, released[0])
        assertTrue(LightColor.green(pressed[0]) > 150)
        assertEquals(0x0000FF, pressed[LedLayout.LEDS_PER_STICK])
    }

    @Test
    fun buttonFlashLightsBothSticksAndFadesOut() {
        val config = staticConfig.copy(buttonFlashes = listOf(ButtonFlash(304, 0x00FF00)))
        val flashes = listOf(ActiveFlash(0x00FF00, startMs = 1000))
        assertEquals(0x00FF00, LightRenderer.render(config, 1050, flashes = flashes)[0])
        assertEquals(0x00FF00, LightRenderer.render(config, 1050, flashes = flashes)[7])
        assertEquals(0xFF0000, LightRenderer.render(config, 1000 + LightRenderer.FLASH_TOTAL_MS, flashes = flashes)[0])
    }

    // Seit 12.12.2026: Reaktionen auch ohne Farbe oder Effekt (über der Odin-Farbe), aber nicht beim Ambilight
    @Test
    fun reactionsWorkWithoutBaseButNotWithAmbilight() {
        val flashes = listOf(ActiveFlash(0x00FF00, 1000))
        val off = LightConfig(base = LightBase.OFF, buttonFlashes = listOf(ButtonFlash(304, 0x00FF00)))
        assertEquals(0x00FF00, LightRenderer.render(off, 1050, flashes = flashes)[0])
        // Ohne Blitz ist "aus" schwarz: dann leuchten nur die Reaktionen (Helfer 13.12.2026)
        assertEquals(LightColor.BLACK, LightRenderer.render(off, 5000)[0])
        val ambilight = off.copy(base = LightBase.AMBILIGHT)
        assertTrue(LightRenderer.render(ambilight, 1050, flashes = flashes).all { it == LightColor.BLACK })
    }

    // Zwei Helligkeiten (Helfer 13.12.2026): Hintergrund auf 20 %, Blitz trotzdem in voller Farbe
    @Test
    fun reactionsKeepTheirOwnBrightness() {
        val config = staticConfig.copy(brightness = 20, reactiveBrightness = 100, buttonFlashes = listOf(ButtonFlash(304, 0x00FF00)))
        assertEquals(0x330000, LightRenderer.render(config, 0)[0])
        assertEquals(0x00FF00, LightRenderer.render(config, 1050, flashes = listOf(ActiveFlash(0x00FF00, 1000)))[0])
        val dimReaction = config.copy(reactiveBrightness = 50)
        assertEquals(0x008000, LightRenderer.render(dimReaction, 1050, flashes = listOf(ActiveFlash(0x00FF00, 1000)))[0])
    }

    // Rechter Chip: LED 1 oben links (Tests Besitzer 12.12.2026): nach oben gedrückt leuchten seine LEDs 1 und 2
    // (Index 4 und 5, 315° und 45°), die unteren (Index 6 und 7) nicht
    @Test
    fun rightStickDirectionLightsTheTopLeds() {
        val config = LightConfig(base = LightBase.STATIC, staticColors = LeftRight(0, 0), directionLight = true)
        val frame = LightRenderer.render(config, 0, LightInput(right = LightStick(x = 0f, y = -1f)))
        assertTrue(LightColor.red(frame[4]) > 100)
        assertTrue(LightColor.red(frame[5]) > 100)
        assertEquals(LightColor.BLACK, frame[6])
        assertEquals(LightColor.BLACK, frame[7])
    }

    // L2 mit Farbe: der linke Stick wird je nach Druck zu dieser Farbe, der rechte bleibt (Wunsch Besitzer 12.12.2026)
    @Test
    fun triggerWithColorTintsItsSideByPressure() {
        val config = staticConfig.copy(buttonFlashes = listOf(ButtonFlash(LightConfig.KEY_L2, 0x0000FF)))
        assertEquals(0xFF0000, LightRenderer.render(config, 0, LightInput(l2 = 0f))[0])
        assertEquals(0x0000FF, LightRenderer.render(config, 0, LightInput(l2 = 1f))[0])
        assertEquals(0x800080, LightRenderer.render(config, 0, LightInput(l2 = 0.5f))[0])
        assertEquals(0x0000FF, LightRenderer.render(config, 0, LightInput(l2 = 1f))[LedLayout.LEDS_PER_STICK])
    }
}
