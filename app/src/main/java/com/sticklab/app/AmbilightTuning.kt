package com.sticklab.app

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.SystemClock
import android.util.Log
import java.io.File

// Stellschrauben für das Ambilight über den Licht-Motor (13.12.2026). Über AYNs Einstellung sah das Ambilight weicher aus,
// über den Motor wirkte es abrupter (Besitzer mit einem Ambilight-Video). AYNs Helligkeitskurve ließ sich nicht messen
// (LED-Chip nicht lesbar), darum stimmen wir nach Auge ab:
//   gamma – wie stark dunkle Farben abgesenkt werden (1 = gar nicht, 2,2 = übliche Bildschirmkurve)
//   floor – Untergrenze je Farbkanal auf dem Chip (0–255), damit dunkle Farben schwach leuchten statt auszugehen
//   speed – Faktor fürs Nachziehen der Farbe (1 = wie die Ambilight-Regler, kleiner = träger)
//   ember – Nachglühen bei schwarzem Bild: letzte Farbe so schwach weiter (hellster Kanal 0–255 vor der Kurve, 0 = aus)
// Nur die Debug-Version liest die Datei files/ambi_tune.txt ("gamma floor speed ember", per ADB mit run-as geschrieben), so lässt
// sich live probieren. Die echte App nimmt immer die Werte DEFAULT_*
object AmbilightTuning {

    // Vom Besitzer live am Odin 3 abgestimmt (13.12.2026, Ambilight-Video): Stufe B "sieht besser aus, mir gefällt wie schnell
    // es reagiert", Nachglühen 25 "passt so". Vorher Kurve 2,2 ohne Untergrenze und ohne Nachglühen (wirkte abrupt)
    const val DEFAULT_GAMMA = 1.6
    const val DEFAULT_FLOOR = 3
    const val DEFAULT_SPEED = 1.0
    const val DEFAULT_EMBER = 25

    // Erlaubte Bereiche, damit ein Tippfehler in der Datei nichts Verrücktes macht
    private val GAMMA_RANGE = 1.0..3.0
    private val FLOOR_RANGE = 0..40
    private val SPEED_RANGE = 0.1..2.0
    private val EMBER_RANGE = 0..80

    private const val FILE_NAME = "ambi_tune.txt"
    private const val READ_EVERY_MS = 500L
    private const val TAG = "AmbilightTuning"

    @Volatile
    var gamma = DEFAULT_GAMMA
        private set

    @Volatile
    var floor = DEFAULT_FLOOR
        private set

    @Volatile
    var speed = DEFAULT_SPEED
        private set

    @Volatile
    var ember = DEFAULT_EMBER
        private set

    private var lastReadMs = 0L
    private var lastText: String? = null

    // Liest die Datei höchstens alle READ_EVERY_MS neu, nur in der Debug-Version. Fehlt sie: Startwerte
    fun refresh(context: Context) {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val now = SystemClock.uptimeMillis()
        if (now - lastReadMs < READ_EVERY_MS) return
        lastReadMs = now
        val text = File(context.filesDir, FILE_NAME).takeIf { it.isFile }?.readText()?.trim()
        if (text == lastText) return
        lastText = text
        apply(text)
        Log.i(TAG, "gamma=$gamma floor=$floor speed=$speed ember=$ember (Datei: ${text ?: "keine"})")
    }

    private fun apply(text: String?) {
        val parts = text?.split(Regex("\\s+")).orEmpty()
        gamma = parts.getOrNull(0)?.toDoubleOrNull()?.coerceIn(GAMMA_RANGE) ?: DEFAULT_GAMMA
        floor = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(FLOOR_RANGE) ?: DEFAULT_FLOOR
        speed = parts.getOrNull(2)?.toDoubleOrNull()?.coerceIn(SPEED_RANGE) ?: DEFAULT_SPEED
        ember = parts.getOrNull(3)?.toIntOrNull()?.coerceIn(EMBER_RANGE) ?: DEFAULT_EMBER
    }
}
