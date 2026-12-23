package com.sticklab.diag

import java.util.Locale

// Ein Abschnitt des Berichts: Überschrift und Zeilen "Schlüssel = Wert"
data class ReportSection(val title: String, val entries: List<Pair<String, String>>)

// Macht aus den Abschnitten den Text des Berichts. Ein Schlüssel je Zeile, immer gleich geschrieben,
// damit Claude Code den Bericht vom Portal Zeile für Zeile mit dem vom Odin 3 vergleichen kann
object ReportText {

    // Version des Formats. Erhöhen, wenn sich Namen oder Reihenfolge ändern, damit Berichte nicht verwechselt werden
    const val FORMAT_VERSION = 4   // 4 seit 1.4: Abschnitte "light check"

    // Wert für "gibt es nicht", überall gleich geschrieben, damit der Vergleich einfach bleibt
    const val MISSING = "(missing)"

    // Nachkommastellen für Achsenwerte: 4 reichen für 0,01 % (kleinste Deadzone-Stufe in StickLab ist 0,1 %)
    private const val NUMBER_FORMAT = "%.4f"

    fun format(header: List<String>, sections: List<ReportSection>): String = buildString {
        header.forEach { appendLine(it) }
        for (section in sections) {
            appendLine()
            appendLine("[${section.title}]")
            for ((key, value) in section.entries) appendLine("$key = ${oneLine(value)}")
        }
    }

    // Zahl immer mit Punkt und gleich vielen Stellen, egal welche Sprache das Gerät hat
    fun number(value: Float): String = String.format(Locale.ROOT, NUMBER_FORMAT, value)

    // Zeilenumbrüche im Wert würden "eine Zeile je Schlüssel" zerstören, darum sichtbar als \n
    private fun oneLine(value: String) = value.replace("\r", "\\r").replace("\n", "\\n")
}
