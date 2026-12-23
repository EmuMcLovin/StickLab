package com.sticklab.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

// Prüft die vorgeführte Bewegung der Live-Vorschau (LightDemo)
class LightDemoTest {

    @Test
    fun leftStickStartsCenteredAndThenCircles() {
        val start = LightDemo.frame(0, null)
        assertEquals(DemoPhase.LEFT_STICK, start.phase)
        assertEquals(0f, hypot(start.input.left.x, start.input.left.y), 0.001f)
        val middle = LightDemo.frame(1_650, null).input.left
        assertEquals(1f, hypot(middle.x, middle.y), 0.01f)
    }

    @Test
    fun rightStickGoesUpThenRight() {
        val up = LightDemo.frame(3_800, null).input.right
        assertTrue(up.y < -0.9f)
        val right = LightDemo.frame(4_600, null).input.right
        assertTrue(right.x > 0.9f)
    }

    @Test
    fun buttonFlashStartsAtThePress() {
        assertTrue(LightDemo.frame(5_200, 0xFF0000).flashes.isEmpty())
        val frame = LightDemo.frame(5_300, 0xFF0000)
        assertTrue(frame.buttonDown)
        assertEquals(listOf(ActiveFlash(0xFF0000, LightDemo.PRESS_AT_MS)), frame.flashes)
        assertTrue(LightDemo.frame(5_300, null).flashes.isEmpty())
    }

    @Test
    fun triggersArePressedOneAfterTheOther() {
        assertEquals(1f, LightDemo.frame(6_650, null).input.l2, 0.01f)
        assertEquals(0f, LightDemo.frame(6_650, null).input.r2, 0.001f)
        assertEquals(1f, LightDemo.frame(8_150, null).input.r2, 0.01f)
    }

    @Test
    fun theLoopRepeats() {
        val first = LightDemo.frame(5_300, 0x00FF00)
        val second = LightDemo.frame(LightDemo.LOOP_MS + 5_300, 0x00FF00)
        assertEquals(first.input, second.input)
        assertEquals(LightDemo.LOOP_MS + LightDemo.PRESS_AT_MS, second.flashes.single().startMs)
    }
}
