package com.sticklab.diag

import kotlin.math.abs

// Ablauf und Abbruchregeln des Aufruf-Tests (PORTAL_PLAN.md, Stufe B1; Besitzer 09.12.2026: "Ja vorbereiten").
// Frage: Bedeuten die sechs Aufrufnummern aus TunedValue am Portal dasselbe wie am Odin 3?
// Beweis je Wert: lesen, um einen kleinen Schritt ändern, nachlesen, zurückstellen, wieder nachlesen.
// Der Helfer muss dafür nichts im Odin-Menü einstellen.
// Bei der ersten Antwort, die nicht passt, ist Schluss; ein schon geänderter Wert wird vorher zurückgestellt.
// Ohne Android-Teile, darum auf dem Laptop prüfbar (ServiceCallCheckTest)
class ServiceCallCheck(
    // Liest eine Systemeinstellung, null = nicht vorhanden
    private val readSetting: (key: String) -> String?,
    private val service: MappingCalls,
    private val expectedLastCode: Int = LAST_CODE_ODIN3,
    private val minStickDeadzone: Float = 0.0f,
) {

    // Beendet den Ablauf an jeder Stelle mit einem Grund für den Bericht
    private class Stop(val reason: String) : Exception(reason)

    // Protokoll jedes einzelnen Aufrufs, damit man im Bericht sieht, wo es aufgehört hat
    private val steps = mutableListOf<Pair<String, String>>()
    private val proven = mutableListOf<TunedValue>()

    fun run(): ReportSection {
        val settings = readAllSettings()
        val settingLines = settings.map { (key, text) -> "setting.$key" to (text ?: ReportText.MISSING) }

        startProblem(settings)?.let { problem ->
            return ReportSection(TITLE, settingLines + ("result" to "NOT STARTED, nothing was changed: $problem"))
        }

        val stopReason = try {
            checkAllCallsExist()
            checkStickDeadzone(settings)
            checkSensitivity()
            checkTriggerDeadzone(settings)
            null
        } catch (stop: Stop) {
            stop.reason
        }

        val settingsUnchanged = readAllSettings() == settings
        val summary = TunedValue.entries.map { it.label to if (it in proven) "PROVEN" else "not proven" } +
            ("settings_after_test" to if (settingsUnchanged) "unchanged" else "CHANGED") +
            ("result" to when {
                stopReason != null -> "STOPPED: $stopReason"
                !settingsUnchanged -> "STOPPED: a setting changed during the test"
                else -> RESULT_ALL_PROVEN
            })
        return ReportSection(TITLE, settingLines + steps + summary)
    }

    // ---------- Die vier Teile, vom ungefährlichsten zum heikelsten ----------

    // Gibt es noch mindestens so viele Aufrufe wie am Odin 3? Dann wurde keiner entfernt, und hinter 13 kann nichts
    // nach vorne gerutscht sein (sonst könnte 15 die Kalibrierung treffen, die am Odin 3 auf 16 liegt).
    // Zuerst mit der schon bewiesenen 13, ob der Dienst eine falsche Kennung wirklich ablehnt
    private fun checkAllCallsExist() {
        for (code in listOf(TunedValue.STICK_DEADZONE.readCode, expectedLastCode)) {
            val reply = service.probe(code)
            log("probe $code", reply)
            if (reply != Reply.Rejected(WRONG_TOKEN_ERROR)) throw Stop("probe of call $code was not rejected as expected")
        }
        // Nur zur Information: Hat der Dienst neue Aufrufe am Ende dazubekommen?
        log("probe ${expectedLastCode + 1}", service.probe(expectedLastCode + 1))
    }

    private fun checkStickDeadzone(settings: Map<String, String?>) {
        val value = TunedValue.STICK_DEADZONE
        val expected = expectedFromSettings(value, settings)
        expectBoth(value, expected)
        proveWriting(value, expected)
    }

    // Sensitivity steht in keiner Systemeinstellung. Darum muss der erste Wert nur im Bereich des Menüs liegen,
    // der Beweis ist das Ändern und Zurückstellen. Sicherheitsnetz beim ersten Lesen: 1,00 = Standard
    private fun checkSensitivity() {
        val value = TunedValue.SENSITIVITY
        val current = Side.entries.associateWith { side -> readNumber(value, side, guard = DEFAULT_SENSITIVITY) }
        if (current.values.any { it !in value.plausible }) throw Stop("sensitivity answer is outside the menu range")
        proveWriting(value, current)
    }

    // Trigger zuletzt, weil 15 neben der Kalibrierung liegt. Erst 14 mit dem Wert, der schon gilt: Antwortet sie wie
    // ein Setz-Aufruf (leer) und bleibt die Stick-Deadzone gleich, folgt 15
    private fun checkTriggerDeadzone(settings: Map<String, String?>) {
        val value = TunedValue.TRIGGER_DEADZONE
        val expected = expectedFromSettings(value, settings)
        write(value, Side.LEFT, expected.getValue(Side.LEFT))
        expectBoth(TunedValue.STICK_DEADZONE, expectedFromSettings(TunedValue.STICK_DEADZONE, settings))
        expectBoth(value, expected)
        proveWriting(value, expected)
    }

    // ---------- Bausteine ----------

    // Beweist das Setzen auf beiden Seiten und stellt jede Seite sofort wieder zurück
    private fun proveWriting(value: TunedValue, original: Map<Side, Float>) {
        for (side in Side.entries) {
            val before = original.getValue(side)
            val changed = neighbour(before, value)
            val problem = try {
                write(value, side, changed)
                expect(value, side, changed)
                // Die andere Seite darf sich nicht mitbewegen
                expect(value, side.other, original.getValue(side.other))
                null
            } catch (stop: Stop) {
                stop
            }
            setBack(value, side, before)
            if (problem != null) throw problem
        }
        proven += value
    }

    // Stellt auch nach einem Problem zurück. Hier zählt nur, was beim Nachlesen herauskommt, nicht die Art der Antwort:
    // Ein Dienst, der beim Setzen anders antwortet, hat den geänderten Wert vielleicht trotzdem übernommen
    private fun setBack(value: TunedValue, side: Side, before: Float) {
        val reply = service.write(value, side, before)
        log("set back ${value.writeCode} ${value.label} ${side.label} ${ReportText.number(before)}", reply)
        try {
            expect(value, side, before)
        } catch (_: Stop) {
            throw Stop("${value.label} ${side.label} could NOT be set back to ${ReportText.number(before)}")
        }
    }

    private fun expectBoth(value: TunedValue, expected: Map<Side, Float>) =
        Side.entries.forEach { side -> expect(value, side, expected.getValue(side)) }

    private fun expect(value: TunedValue, side: Side, expected: Float) {
        val answer = readNumber(value, side, guard = expected)
        if (abs(answer - expected) > ANSWER_TOLERANCE) {
            throw Stop("${value.label} ${side.label} is ${ReportText.number(answer)}, expected ${ReportText.number(expected)}")
        }
    }

    private fun readNumber(value: TunedValue, side: Side, guard: Float): Float {
        val reply = service.read(value, side, guard)
        log("read ${value.readCode} ${value.label} ${side.label}", reply)
        return (reply as? Reply.Number)?.value?.takeIf { it.isFinite() }
            ?: throw Stop("call ${value.readCode} does not answer like a read call")
    }

    // Ein Setz-Aufruf antwortet leer. Kommt eine Zahl oder ein Fehler zurück, bedeutet die Nummer hier etwas anderes
    private fun write(value: TunedValue, side: Side, number: Float) {
        val reply = service.write(value, side, number)
        log("write ${value.writeCode} ${value.label} ${side.label} ${ReportText.number(number)}", reply)
        if (reply != Reply.Empty) throw Stop("call ${value.writeCode} does not answer like a write call")
    }

    private fun plausibleRange(value: TunedValue): ClosedFloatingPointRange<Float> =
        if (value == TunedValue.STICK_DEADZONE) minStickDeadzone..value.plausible.endInclusive else value.plausible

    // Ein kleiner Schritt weg vom jetzigen Wert, immer im Bereich des Menüs
    private fun neighbour(current: Float, value: TunedValue): Float =
        if (current - TEST_STEP >= plausibleRange(value).start) current - TEST_STEP else current + TEST_STEP

    // ---------- Einstellungen ----------

    private fun readAllSettings(): Map<String, String?> =
        TunedValue.entries.flatMap { value -> Side.entries.mapNotNull(value::settingKey) }.associateWith(readSetting)

    // Warum der Test nicht starten darf, null = alles in Ordnung. Ohne bekannten Ausgangswert gäbe es keinen Vergleich
    private fun startProblem(settings: Map<String, String?>): String? {
        for (value in TunedValue.entries) {
            for (side in Side.entries) {
                val key = value.settingKey(side) ?: continue
                val number = number(settings[key]) ?: return "${value.label} ${side.label} was never set in the Odin settings"
                if (number !in plausibleRange(value)) return "${value.label} ${side.label} is ${ReportText.number(number)}, outside the tested range"
            }
        }
        return null
    }

    // Nur nach startProblem benutzen: Dort ist geprüft, dass alle Werte da sind
    private fun expectedFromSettings(value: TunedValue, settings: Map<String, String?>): Map<Side, Float> =
        Side.entries.associateWith { side ->
            number(settings[value.settingKey(side)]) ?: throw Stop("${value.label} ${side.label} is missing")
        }

    private fun number(text: String?): Float? = text?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() }

    // ---------- Protokoll ----------

    private fun log(what: String, reply: Reply) {
        val number = (steps.size + 1).toString().padStart(2, '0')
        steps += "step$number $what" to when (reply) {
            is Reply.Number -> ReportText.number(reply.value)
            Reply.Empty -> "ok, empty"
            is Reply.Rejected -> "rejected (${reply.error})"
            Reply.Unknown -> "unknown call"
        }
    }

    companion object {
        const val TITLE = "Service test (read, change by 0.01, set back)"

        // Ergebnis, wenn alle sechs Nummern bewiesen sind und nichts verstellt blieb
        const val RESULT_ALL_PROVEN = "ALL PROVEN"

        // Abschnitt, wenn der Test nicht gestartet wurde
        val NOT_RUN = ReportSection(TITLE, listOf("result" to "not run, nothing was changed"))

        // Ergebniszeile eines Abschnitts, für die Anzeige auf dem Bildschirm
        fun resultOf(section: ReportSection): String =
            section.entries.lastOrNull { (key, _) -> key == "result" }?.second ?: ReportText.MISSING

        // Letzte Aufrufnummer am Odin 3 (44 Einträge ab 1, PROJEKT_DOKU "Code der Odin-Apps")
        // und am AYN Thor (42 Einträge ab 1, TouchMapping 3.0)
        const val LAST_CODE_ODIN3 = 44
        const val LAST_CODE_THOR = 42

        // AYN Thor klemmt Stick-Deadzone in librsinput.so auf mindestens 5 % (fmax(d0, 0.05))
        const val MIN_STICK_DEADZONE_THOR = 0.05f

        // So lehnt Android einen Aufruf mit falscher Kennung ab
        private const val WRONG_TOKEN_ERROR = "SecurityException"

        private const val DEFAULT_SENSITIVITY = 1.00f

        // Schritt beim Ändern: 1 % bzw. 0,01. Groß genug zum Nachlesen, zu klein, um zu stören
        private const val TEST_STEP = 0.01f

        // Antwort darf so weit abweichen (Rundung, wie DeadzoneControl.READBACK_TOLERANCE in StickLab)
        private const val ANSWER_TOLERANCE = 0.0005f
    }
}
