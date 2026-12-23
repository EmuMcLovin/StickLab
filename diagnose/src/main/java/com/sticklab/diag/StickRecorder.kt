package com.sticklab.diag

// Sammelt während des Mitschnitts, was Sticks, Trigger und Tasten melden (Entscheidung P4: nur lesen, wie die
// Live-Anzeige in StickLab). Nur Zahlen und Namen, keine Android-Teile, darum auf dem Laptop prüfbar (StickRecorderTest)
class StickRecorder {

    // Was eine Achse eines Geräts gemeldet hat. "last" ist der Ruhewert, weil der Helfer am Ende alles loslässt
    private class AxisRecord(var min: Float, var max: Float, var last: Float, var events: Int)

    // Schlüssel: Gerätename und Achsen- bzw. Tastenname
    private val axes = mutableMapOf<Pair<String, String>, AxisRecord>()
    private val keyPresses = mutableMapOf<Pair<String, String>, Int>()

    // Ein Achsenwert ist angekommen
    fun onAxis(device: String, axis: String, value: Float) {
        val record = axes.getOrPut(device to axis) { AxisRecord(value, value, value, 0) }
        record.min = minOf(record.min, value)
        record.max = maxOf(record.max, value)
        record.last = value
        record.events++
    }

    // Eine Taste wurde gedrückt (nur das erste Drücken, nicht das Wiederholen beim Festhalten)
    fun onKeyDown(device: String, key: String) {
        val id = device to key
        keyPresses[id] = (keyPresses[id] ?: 0) + 1
    }

    // Kurze Namen aller Tasten, die schon angekommen sind, für die Live-Liste auf dem Bildschirm
    // (Besitzer 23.11.2026: in 20 s nicht alle Tasten geschafft, man soll sehen, was noch fehlt).
    // Das Steuerkreuz meldet der Odin 3 als Achsen (HAT_X/HAT_Y, Bericht 23.11.2026), darum zählen sie hier mit
    fun seenButtons(): List<String> {
        val keys = keyPresses.keys.map { (_, key) -> key.substringBefore(" ").removePrefix("KEYCODE_").removePrefix("BUTTON_") }
        val dpad = DPAD_DIRECTIONS.filter { direction -> axes.any { (id, record) -> direction.matches(id.second, record) } }
            .map { it.name }
        return (keys + dpad).distinct().sorted()
    }

    // Ergebnis als Abschnitt des Berichts, sortiert, damit zwei Berichte gleich aufgebaut sind
    fun toSection(): ReportSection {
        val entries = mutableListOf<Pair<String, String>>()
        for ((key, record) in axes.toSortedMap(BY_DEVICE_THEN_NAME)) {
            entries += "axis.${key.first}.${key.second}" to
                "min ${ReportText.number(record.min)} max ${ReportText.number(record.max)} " +
                "rest ${ReportText.number(record.last)} events ${record.events}"
        }
        for ((key, presses) in keyPresses.toSortedMap(BY_DEVICE_THEN_NAME)) {
            entries += "key.${key.first}.${key.second}" to "pressed $presses"
        }
        if (entries.isEmpty()) entries += "result" to NOTHING_RECEIVED
        return ReportSection(TITLE, entries)
    }

    // Eine Richtung des Steuerkreuzes: welche Achse und in welche Richtung sie ausschlagen muss.
    // Android-Regel: HAT_X -1 = links, +1 = rechts; HAT_Y -1 = oben, +1 = unten
    private class DpadDirection(val name: String, private val axis: String, private val positive: Boolean) {
        fun matches(axisName: String, record: AxisRecord): Boolean =
            axisName == axis && if (positive) record.max >= HAT_PRESSED else record.min <= -HAT_PRESSED
    }

    companion object {
        const val TITLE = "Stick recording"

        // Ab diesem Ausschlag gilt eine Richtung des Steuerkreuzes als gedrückt (die Achse springt auf -1, 0 oder +1)
        private const val HAT_PRESSED = 0.5f

        private val DPAD_DIRECTIONS = listOf(
            DpadDirection("DPAD_LEFT", "AXIS_HAT_X", positive = false),
            DpadDirection("DPAD_RIGHT", "AXIS_HAT_X", positive = true),
            DpadDirection("DPAD_UP", "AXIS_HAT_Y", positive = false),
            DpadDirection("DPAD_DOWN", "AXIS_HAT_Y", positive = true),
        )

        // Abschnitt, wenn der Helfer den Mitschnitt nicht gestartet hat
        val NOT_RECORDED = ReportSection(TITLE, listOf("result" to "not recorded"))

        private const val NOTHING_RECEIVED = "nothing received"

        private val BY_DEVICE_THEN_NAME = compareBy<Pair<String, String>>({ it.first }, { it.second })
    }
}
