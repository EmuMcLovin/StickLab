package com.sticklab.diag

// Liest aus der Linux-Liste /proc/bus/input/devices, unter welcher Eingangsnummer (eventN) jedes Gerät hängt.
// Grund: Das Hilfsprogramm für Curve mode liest den Controller fest von /dev/input/event8 (Odin 3).
// Am Portal kann die Nummer anders sein; so erfahren wir sie ohne ADB und ohne Root (Besitzer 23.11.2026)
object KernelInputDevices {

    // Pfad der Liste im Linux-Kernel
    const val SOURCE_PATH = "/proc/bus/input/devices"

    // Nur diese Zeilen kommen in den Bericht: N = Name, I = Bus/Hersteller/Produkt/Version, H = Eingangsnummer.
    // Bewusst nicht: U (eindeutige Kennung, z. B. Seriennummer), P (Anschluss, bei Bluetooth die Adresse),
    // S (Pfad im System). Sie machen ein Gerät erkennbar und helfen uns nicht
    private val KEPT_PREFIXES = listOf("N: ", "I: ", "H: ")

    // Macht aus dem Inhalt der Datei Berichtszeilen "device<Nummer> = Name | I-Zeile | Handlers".
    // Geräte stehen in der Datei durch Leerzeilen getrennt. Ohne Android-Teile, darum auf dem Laptop prüfbar
    fun parse(text: String): List<Pair<String, String>> =
        text.split(Regex("\\r?\\n\\s*\\r?\\n"))
            .map { block -> block.lines().filter { line -> KEPT_PREFIXES.any(line::startsWith) } }
            .filter { it.isNotEmpty() }
            .mapIndexed { index, lines -> "device$index" to lines.joinToString(" | ") { it.trim() } }
}
