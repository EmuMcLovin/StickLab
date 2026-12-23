package com.sticklab.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateScheduleTest {

    private val now = 1_800_000_000_000L

    @Test
    fun searchesAtMostOnceADay() {
        assertFalse(UpdateSchedule.isDue(now, now - 1))
        assertFalse(UpdateSchedule.isDue(now, now - UpdateSchedule.INTERVAL_MS + 1))
        assertTrue(UpdateSchedule.isDue(now, now - UpdateSchedule.INTERVAL_MS))
    }

    @Test
    fun searchesAfterFirstStartAndAfterAClockChange() {
        assertTrue(UpdateSchedule.isDue(now, 0))
        assertTrue(UpdateSchedule.isDue(now, now + 1))
    }
}
