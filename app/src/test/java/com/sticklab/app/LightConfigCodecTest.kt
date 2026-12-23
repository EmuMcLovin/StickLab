package com.sticklab.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Prüft das Speichern der Licht-Einstellung als Textzeile (LightConfigCodec)
class LightConfigCodecTest {

    private val full = LightConfig(
        base = LightBase.EFFECT,
        staticColors = LeftRight(0x112233, 0xAABBCC),
        effect = LightEffect.WAVE,
        palette = listOf(0xFF0000, 0x00FF00, 0x0000FF, 0xFFFFFF),
        speed = 8,
        brightness = 40,
        reactiveBrightness = 70,
        reactionsOn = false,
        linkedColors = true,
        clockwise = false,
        directionLight = true,
        directionColor = 0x00FFAA,
        triggerGlow = true,
        buttonFlashes = listOf(ButtonFlash(304, 0xFF0000), ButtonFlash(311, 0x0000FF)),
    )

    @Test
    fun everyFieldSurvivesTheRoundTrip() {
        assertEquals(full, LightConfigCodec.decode(LightConfigCodec.encode(full)))
    }

    @Test
    fun defaultsSurviveTheRoundTrip() {
        assertEquals(LightConfig(), LightConfigCodec.decode(LightConfigCodec.encode(LightConfig())))
    }

    @Test
    fun missingOrBrokenTextGivesDefaults() {
        assertEquals(LightConfig(), LightConfigCodec.decode(null))
        assertEquals(LightConfig(), LightConfigCodec.decode(""))
        assertEquals(LightConfig(), LightConfigCodec.decode("unsinn"))
        assertEquals(LightConfig(), LightConfigCodec.decode("x".repeat(5000)))
    }

    @Test
    fun outOfRangeNumbersFallBackToDefaults() {
        val decoded = LightConfigCodec.decode("speed=99;bright=0;base=NOPE;effect=;left=zzzzzz")
        assertEquals(LightConfig.DEFAULT_SPEED, decoded.speed)
        assertEquals(LightConfig.MAX_BRIGHTNESS, decoded.brightness)
        assertEquals(LightBase.OFF, decoded.base)
        assertEquals(LightEffect.RAINBOW, decoded.effect)
        assertEquals(LightConfig.DEFAULT_LEFT_COLOR, decoded.staticColors.left)
    }

    @Test
    fun paletteNeedsTwoToSixGoodColors() {
        assertEquals(LightConfig.DEFAULT_PALETTE, LightConfigCodec.decode("palette=ff0000").palette)
        assertEquals(LightConfig.DEFAULT_PALETTE, LightConfigCodec.decode("palette=ff0000,nichts").palette)
        assertEquals(
            LightConfig.DEFAULT_PALETTE,
            LightConfigCodec.decode("palette=" + List(7) { "ff0000" }.joinToString(",")).palette,
        )
        assertEquals(listOf(0xFF0000, 0x0000FF), LightConfigCodec.decode("palette=ff0000,0000ff").palette)
    }

    @Test
    fun brokenAndDoubleButtonsAreDropped() {
        val decoded = LightConfigCodec.decode("buttons=304:ff0000,304:00ff00,abc:ff0000,99999:ff0000,305:zz,306:0000ff")
        assertEquals(listOf(ButtonFlash(304, 0xFF0000), ButtonFlash(306, 0x0000FF)), decoded.buttonFlashes)
    }

    @Test
    fun atMostTheButtonLimitIsKept() {
        val text = "buttons=" + (300..320).joinToString(",") { "$it:ff0000" }
        assertEquals(LightConfig.MAX_BUTTON_FLASHES, LightConfigCodec.decode(text).buttonFlashes.size)
    }

    @Test
    fun engineIsOnlyNeededForEffectsOrReactions() {
        assertTrue(LightConfig(base = LightBase.EFFECT).needsEngine)
        assertFalse(LightConfig(base = LightBase.STATIC).needsEngine)
        assertFalse(LightConfig(base = LightBase.OFF).needsEngine)
        assertTrue(LightConfig(base = LightBase.STATIC, triggerGlow = true).needsEngine)
        // Seit 12.12.2026: Reaktionen auch ohne Farbe oder Effekt
        assertTrue(LightConfig(base = LightBase.OFF, triggerGlow = true).needsEngine)
        assertFalse(LightConfig(base = LightBase.AMBILIGHT, directionLight = true).reactiveActive)
    }
}
