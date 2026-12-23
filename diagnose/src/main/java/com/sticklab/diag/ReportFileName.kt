package com.sticklab.diag

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

// Dateiname des Berichts, z. B. "StickLab_Diagnose_Odin3_20261123_2105.txt": Modell und Zeit darin,
// damit die Berichte von Odin 3 und Portal nicht verwechselt werden. Ohne Android-Teile (ReportFileNameTest)
object ReportFileName {

    private const val PREFIX = "StickLab_Diagnose"
    private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")

    // Alles außer Buchstaben und Ziffern wird zu "_", damit der Name auf jedem Gerät gültig ist
    private val UNSAFE_CHARACTERS = Regex("[^A-Za-z0-9]+")

    fun create(model: String, time: LocalDateTime): String {
        val safeModel = model.replace(UNSAFE_CHARACTERS, "_").trim('_').ifEmpty { "device" }
        return "${PREFIX}_${safeModel}_${time.format(TIME_FORMAT)}.txt"
    }
}
