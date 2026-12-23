package com.sticklab.app

// Wann StickLab von selbst nach einem Update sucht (Entscheidung U2: beim Öffnen, höchstens einmal am Tag).
// Nur Rechnung (geprüft auf dem Laptop: UpdateScheduleTest)
object UpdateSchedule {

    // Ein Tag in Millisekunden
    const val INTERVAL_MS = 24L * 60 * 60 * 1000

    // lastCheckMs = Uhrzeit der letzten Suche, 0 = noch nie. Liegt sie in der Zukunft, wurde die Uhr verstellt
    // (am Odin ging sie schon Monate falsch): dann wieder suchen, sonst bliebe die Suche lange aus
    fun isDue(nowMs: Long, lastCheckMs: Long): Boolean =
        lastCheckMs <= 0 || lastCheckMs > nowMs || nowMs - lastCheckMs >= INTERVAL_MS
}
