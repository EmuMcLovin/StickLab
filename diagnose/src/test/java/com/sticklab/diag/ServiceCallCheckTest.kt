package com.sticklab.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Prüft den Aufruf-Test gegen einen nachgebauten AYN-Dienst: im Normalfall und mit verschobenen Nummern.
// Wichtigste Regel: Alles steht danach wieder auf dem alten Wert, und die Kalibrierung (16) wird nie getroffen
class ServiceCallCheckTest {

    // Beispielwerte, wie sie an einem Odin 3 Portal vorkommen
    private val portalSettings = mapOf(
        "left_joystick_dead_zone_radius" to "0.15",
        "right_joystick_dead_zone_radius" to "0.09",
        "l2_dead_zone_radius" to "0.19",
        "r2_dead_zone_radius" to "0.1",
    )

    // Nachbau des Dienstes. meaning = was eine Nummer wirklich tut; so lassen sich verschobene Nummern nachstellen
    private class FakeService(
        private val meaning: (Int) -> Int = { it },
        private val callCount: Int = 44,
        private val rejectsWrongToken: Boolean = true,
        private val writeReply: Reply = Reply.Empty,
        private val ignoresWrites: Boolean = false,
    ) : MappingCalls {
        val start = mapOf(
            13 to mutableMapOf(Side.LEFT to 0.15f, Side.RIGHT to 0.09f),
            10 to mutableMapOf(Side.LEFT to 1.0f, Side.RIGHT to 0.9f),
            15 to mutableMapOf(Side.LEFT to 0.19f, Side.RIGHT to 0.1f),
        )
        val values = start.mapValues { (_, sides) -> sides.toMutableMap() }
        val executed = mutableListOf<Int>()

        override fun read(value: TunedValue, side: Side, guard: Float) = execute(value.readCode, side, guard)
        override fun write(value: TunedValue, side: Side, number: Float) = execute(value.writeCode, side, number)

        override fun probe(code: Int): Reply = when {
            !rejectsWrongToken -> execute(code, Side.LEFT, 0f)
            code > callCount -> Reply.Unknown
            else -> Reply.Rejected("SecurityException")
        }

        private fun execute(code: Int, side: Side, number: Float): Reply {
            val real = meaning(code)
            executed += real
            return when (real) {
                10, 13, 15 -> Reply.Number(values.getValue(real).getValue(side))
                9, 12, 14 -> {
                    if (!ignoresWrites) values.getValue(real + 1)[side] = number
                    writeReply
                }
                else -> Reply.Empty
            }
        }

        // Alles wie vorher, bis auf Rundung von Kommazahlen
        fun isBackToStart() = values.all { (code, sides) ->
            sides.all { (side, value) -> kotlin.math.abs(value - start.getValue(code).getValue(side)) < 0.0001f }
        }
    }

    private fun run(service: FakeService, settings: Map<String, String> = portalSettings): Map<String, String> =
        ServiceCallCheck(settings::get, service).run().entries.toMap()

    @Test
    fun sameNumbersAreProvenAndEverythingIsSetBack() {
        val service = FakeService()
        val report = run(service)
        assertEquals("ALL PROVEN", report["result"])
        TunedValue.entries.forEach { assertEquals("PROVEN", report[it.label]) }
        assertTrue(service.isBackToStart())
        assertEquals(setOf(9, 10, 12, 13, 14, 15), service.executed.toSet())
    }

    @Test
    fun equalValuesOnBothSidesAreFine() {
        val service = FakeService()
        service.values.getValue(13)[Side.LEFT] = 0.09f
        val report = run(service, portalSettings + ("left_joystick_dead_zone_radius" to "0.09"))
        assertEquals("ALL PROVEN", report["result"])
    }

    @Test
    fun acceptedWrongTokenStopsAfterTheKnownReadCall() {
        val service = FakeService(rejectsWrongToken = false)
        assertTrue(run(service).getValue("result").startsWith("STOPPED"))
        assertEquals(listOf(13), service.executed)
    }

    @Test
    fun removedCallIsNoticedBeforeAnythingIsCalled() {
        // Ein Aufruf hinter 13 fehlt: 15 wäre jetzt die Kalibrierung
        val service = FakeService(meaning = { if (it >= 14) it + 1 else it }, callCount = 43)
        assertTrue(run(service).getValue("result").startsWith("STOPPED"))
        assertEquals(emptyList<Int>(), service.executed)
    }

    @Test
    fun shiftedTriggerCallsStopWithoutCalibration() {
        // Selbst wenn die Anzahl gleich bleibt: 14 wäre der Lese-Aufruf und 15 die Kalibrierung
        val service = FakeService(meaning = { if (it >= 14) it + 1 else it })
        val report = run(service)
        assertTrue(report.getValue("result").startsWith("STOPPED"))
        assertEquals("PROVEN", report["stick_deadzone"])
        assertEquals("not proven", report["trigger_deadzone"])
        assertFalse(16 in service.executed)
        assertTrue(service.isBackToStart())
    }

    @Test
    fun insertedCallBeforeTheTriggerStops() {
        // Neuer Aufruf auf 14: Setzen wäre jetzt 15, Lesen 16
        val service = FakeService(meaning = { if (it == 14) 99 else if (it > 14) it - 1 else it }, callCount = 45)
        assertTrue(run(service).getValue("result").startsWith("STOPPED"))
        assertTrue(service.isBackToStart())
    }

    @Test
    fun writeThatAnswersDifferentlyIsStillSetBack() {
        val service = FakeService(writeReply = Reply.Number(1f))
        assertTrue(run(service).getValue("result").startsWith("STOPPED: call 12"))
        assertTrue(service.isBackToStart())
    }

    @Test
    fun ignoredWriteIsNotProven() {
        val service = FakeService(ignoresWrites = true)
        val report = run(service)
        assertTrue(report.getValue("result").startsWith("STOPPED: stick_deadzone left"))
        assertEquals("not proven", report["stick_deadzone"])
    }

    @Test
    fun missingOrUnusualSettingsNeverReachTheService() {
        val unclear = listOf(
            emptyMap(),
            portalSettings - "r2_dead_zone_radius",
            portalSettings + ("left_joystick_dead_zone_radius" to "NaN"),
            portalSettings + ("left_joystick_dead_zone_radius" to "0.8"),
        )
        for (settings in unclear) {
            val service = FakeService()
            assertTrue("$settings", run(service, settings).getValue("result").startsWith("NOT STARTED"))
            assertEquals(emptyList<Int>(), service.executed)
        }
    }

    @Test
    fun thorExpectedCallCountAndFloorAreProven() {
        val written = mutableListOf<Float>()
        val service = FakeService(callCount = ServiceCallCheck.LAST_CODE_THOR)
        service.values.getValue(13)[Side.LEFT] = 0.05f
        service.values.getValue(13)[Side.RIGHT] = 0.05f
        val recording = object : MappingCalls by service {
            override fun write(value: TunedValue, side: Side, number: Float): Reply {
                if (value == TunedValue.STICK_DEADZONE) written += number
                return service.write(value, side, number)
            }
        }
        val thorSettings = portalSettings + mapOf(
            "left_joystick_dead_zone_radius" to "0.05",
            "right_joystick_dead_zone_radius" to "0.05",
        )
        val report = ServiceCallCheck(
            thorSettings::get,
            recording,
            ServiceCallCheck.LAST_CODE_THOR,
            ServiceCallCheck.MIN_STICK_DEADZONE_THOR,
        ).run().entries.toMap()
        assertEquals("ALL PROVEN", report["result"])
        assertTrue(written.all { it >= ServiceCallCheck.MIN_STICK_DEADZONE_THOR })
        assertTrue(written.any { it > ServiceCallCheck.MIN_STICK_DEADZONE_THOR })
        TunedValue.entries.forEach { assertEquals("PROVEN", report[it.label]) }
    }

    // Die einzigen Nummern, die die App mit echter Kennung schickt. Schlägt an, falls jemand eine ergänzt
    @Test
    fun onlyTheSixKnownNumbersAreInUse() {
        assertEquals(
            setOf(9, 10, 12, 13, 14, 15),
            TunedValue.entries.flatMap { listOf(it.readCode, it.writeCode) }.toSet(),
        )
    }
}
