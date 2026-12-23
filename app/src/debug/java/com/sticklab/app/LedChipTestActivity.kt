package com.sticklab.app

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

// Wegwerf-Testbildschirm für Test L0g (LICHT_PLAN.md, 12.12.2026). Nur Debug-Version, Start nur per ADB.
// Frage: Lassen sich die 4 RGB-LEDs eines Sticks einzeln ansteuern, wenn man am AYN-Treiber vorbei direkt
// in den LED-Chip schreibt? AYNs Treiber kann nur "ganzer Stick" (Tests L0e/L0f).
//
// Was geschickt wird (über PServerLink an PServerBinder, also als root), nur diese festen Befehle:
// - je Schritt "i2cset" an Leitung 11, Adresse 0x3c = LED-Chip des LINKEN Sticks (htr3212l)
// - nur in die Helligkeitsregister 0x0D–0x18 (12 Kanäle, je LED Rot/Grün/Blau) und das
//   Übernahme-Register 0x25. Registerplan aus dem Linux-Treiber für den Odin 3 (Armbian/ROCKNIX,
//   leds-htr3212: PWM_REGISTER_BASE 0x0D, PWM_UPDATE 0x25), Kanal-Reihenfolge aus dem Odin-3-Gerätebaum
// - jeder Befehl prüft vorher selbst, dass an 11-003c wirklich "htr3212l" sitzt, sonst schreibt er nichts
// - danach schreibt root eine Zeile ins Protokoll (Tag LedChipRoot) mit dem Ergebnis von i2cset
// Nicht berührt: Controller-Chip, Kalibrierung, Firmware, andere Leitungen und Register.
// Rückweg: Das ADB-Skript stellt danach die LED-Farbe über die normale Einstellung ein, dabei schreibt
// AYNs Treiber alle 12 Kanäle neu.
class LedChipTestActivity : AppCompatActivity() {

    private lateinit var text: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        text = TextView(this).apply {
            textSize = 22f
            setPadding(48, 48, 48, 48)
            text = "LED-Chip-Test L0g"
        }
        setContentView(text)

        // Nach einem Neuaufbau des Fensters (z. B. Drehen) nichts erneut schicken
        if (savedInstanceState != null) return
        if (!PServerLink.isAvailable()) {
            report("PServerBinder nicht gefunden, es wird nichts geschickt")
            return
        }
        Thread(::runSteps).start()
    }

    // Die Schritte nacheinander, mit Pause, damit man jede LED im Video sieht
    private fun runSteps() {
        val start = SystemClock.elapsedRealtime()
        for (step in STEPS) {
            send(step)
            SystemClock.sleep(step.holdMs)
        }
        report("fertig nach ${SystemClock.elapsedRealtime() - start} ms")
    }

    // Schickt einen festen Befehl über PServerLink und meldet das Ergebnis
    private fun send(step: Step) {
        val result = PServerLink.send(step.command)
        val outcome = when (result) {
            is PServerLink.SendResult.Sent -> "angenommen = ${result.accepted}, ${result.durationMs} ms"
            is PServerLink.SendResult.TooLong -> "zu lang (${result.length} Zeichen), nicht geschickt"
            is PServerLink.SendResult.NotFound -> "PServerBinder nicht gefunden"
            is PServerLink.SendResult.Failed -> "Fehler ${result.error.javaClass.simpleName}"
        }
        report("${step.name}: $outcome")
    }

    // Ergebnis ins Protokoll (Tag LedChipTest) und auf den Bildschirm
    private fun report(message: String) {
        Log.i(TAG, message)
        runOnUiThread { text.append("\n$message") }
    }

    // Ein Schritt: Name fürs Protokoll, fester Befehl, wie lange danach gewartet wird
    private data class Step(val name: String, val command: String, val holdMs: Long)

    private companion object {
        const val TAG = "LedChipTest"

        // Linker Stick: Leitung 11, Adresse 0x3c, Name laut System "htr3212l" (gelesen 12.12.2026)
        const val BUS = 11
        const val CHIP = "0x3c"
        const val NAME_FILE = "/sys/bus/i2c/devices/11-003c/name"
        const val CHIP_NAME = "htr3212l"

        // Register aus dem Linux-Treiber: Kanal 1 = 0x0D … Kanal 12 = 0x18; 0x25 übernimmt die Werte
        const val PWM_CHANNEL_1 = 0x0D
        const val PWM_UPDATE = 0x25

        // Volle Helligkeit eines Kanals (8 Bit)
        const val FULL = 255

        // So lange bleibt jeder Schritt stehen, damit er im Video klar zu sehen ist
        const val HOLD_MS = 3000L

        // Prüft den Chip-Namen, schreibt sonst nichts
        const val GUARD = "[ \"$(cat $NAME_FILE)\" = $CHIP_NAME ]"

        // "i2cset" für einen Kanal (1–12) mit Helligkeit 0–255, Byte-Modus "b"
        fun setChannel(channel: Int, value: Int): String {
            require(channel in 1..12 && value in 0..255)
            return "i2cset -f -y $BUS $CHIP ${"0x%02x".format(PWM_CHANNEL_1 + channel - 1)} $value b"
        }

        // Übernahme-Befehl: der Chip zeigt die neuen Werte erst danach
        val UPDATE = "i2cset -f -y $BUS $CHIP ${"0x%02x".format(PWM_UPDATE)} 0 b"

        // Ganzer Befehl: Name prüfen, dann schreiben, dann Ergebnis ins Protokoll
        fun guarded(name: String, vararg writes: String): String =
            "$GUARD && ${writes.joinToString(" && ")}; log -t LedChipRoot \"$name rc=$?\""

        // LED 1 = Kanäle 1–3, LED 2 = 4–6, LED 3 = 7–9, LED 4 = 10–12 (je Rot, Grün, Blau)
        val STEPS = listOf(
            Step("LED1 rot", guarded("led1", setChannel(1, FULL), UPDATE), HOLD_MS),
            Step("LED2 gruen", guarded("led2", setChannel(5, FULL), UPDATE), HOLD_MS),
            Step("LED3 blau", guarded("led3", setChannel(9, FULL), UPDATE), HOLD_MS),
            Step("LED4 weiss a", guarded("led4a", setChannel(10, FULL), setChannel(11, FULL)), 0L),
            Step("LED4 weiss b", guarded("led4b", setChannel(12, FULL), UPDATE), HOLD_MS),
        )
    }
}
