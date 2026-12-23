package com.sticklab.app

import android.os.SystemClock
import kotlin.math.pow
import kotlin.math.roundToInt

// Wohin die berechneten LED-Farben gehen (LICHT_PLAN.md). Zwei Wege:
// - MotorOutput: jede der 8 LEDs einzeln über den Licht-Motor (root, I2C), flüssig. Nur Odin 3 mit bekannter Firmware
// - SettingsOutput: eine Farbe je Stick über die Systemeinstellung (bewiesen am Odin 3 und am Portal, wie Ambilight)
interface LedOutput {
    // true = einzelne LEDs möglich (sonst wird je Stick gemittelt)
    val perLed: Boolean

    // Zeigt ein Bild (8 Farben, LedLayout). force = auch schicken, wenn es sich nicht geändert hat
    // (z. B. nach einem Lichtblitz, der die LEDs überschrieben hat). balanced = Farbabgleich der LEDs anwenden (LightBalance);
    // false für Ambilight-Farben, die seine eigenen Regler schon abgestimmt haben. false = Ausgang kaputt
    fun show(frame: IntArray, force: Boolean, balanced: Boolean = true): Boolean

    fun close()
}

// Über den Licht-Motor. Schickt nur Änderungen, aber mindestens einmal je KEEPALIVE_MS (Lebenszeichen gegen den
// Not-Aus des Motors, der nach 10 s ohne Nachricht endet; und AYNs Treiber könnte die LEDs zwischendurch überschreiben)
class MotorOutput(private val link: LightMotorLink) : LedOutput {

    override val perLed = true

    private var last: IntArray? = null
    private var lastBalanced = true
    private var lastSentMs = 0L

    override fun show(frame: IntArray, force: Boolean, balanced: Boolean): Boolean {
        val now = SystemClock.elapsedRealtime()
        val unchanged = last?.contentEquals(frame) == true && lastBalanced == balanced
        if (unchanged && !force && now - lastSentMs < KEEPALIVE_MS) return link.isOpen
        if (!link.sendFrame(frame, balanced)) return false
        last = frame.copyOf()
        lastBalanced = balanced
        lastSentMs = now
        return true
    }

    override fun close() = link.close()

    private companion object {
        // Halb so lang wie die Zeit, nach der der Motor aufgibt (IDLE_LIMIT_MS 10 s), mit viel Reserve
        const val KEEPALIVE_MS = 1_000L
    }
}

// Über die Systemeinstellung (OdinService.putLedColors, fester Befehl über PServerBinder): eine Farbe je Stick,
// der Mittelwert seiner 4 LEDs. Höchstens alle MIN_GAP_MS, nur bei Änderung (wie Lichtblitz und Ambilight)
class SettingsOutput : LedOutput {

    override val perLed = false

    private var lastSent: LedColors? = null
    private var lastSentMs = 0L

    override fun show(frame: IntArray, force: Boolean, balanced: Boolean): Boolean {
        val colors = wholeSticks(frame, balanced)
        val now = SystemClock.elapsedRealtime()
        if (!force && (colors == lastSent || now - lastSentMs < MIN_GAP_MS)) return true
        lastSentMs = now
        if (!OdinService.putLedColors(colors.toSetting())) return true // nächster Versuch beim nächsten Bild
        lastSent = colors
        return true
    }

    override fun close() = Unit

    companion object {
        // Höchstens ca. 20 Änderungen pro Sekunde wie der Lichtblitz (LightFlashCurve.STEP_MS); ein Befehl dauert 15–18 ms
        const val MIN_GAP_MS = 50L

        // Je Stick der Mittelwert seiner 4 LEDs, als Android-Farbe für die Einstellung (balanced: mit Farbabgleich)
        fun wholeSticks(frame: IntArray, balanced: Boolean = true): LedColors {
            val left = LightColor.average(frame.take(LedLayout.LEDS_PER_STICK))
            val right = LightColor.average(frame.drop(LedLayout.LEDS_PER_STICK).take(LedLayout.LEDS_PER_STICK))
            fun forSetting(color: Int) = LightColor.toArgb(if (balanced) LightBalance.forSetting(color) else color)
            return LedColors(forSetting(left), forSetting(right))
        }
    }
}

// Farbabgleich der Stick-LEDs (LICHT_PLAN.md): Grün und Blau leuchten bei gleichem Wert viel stärker als Rot. Test 12.12.2026:
// Mit dem Ambilight-Abgleich (Grün 75 %, Blau 85 % vor der Gamma-Korrektur) waren Gelb und Türkis noch zu grün, Orange zu gelb.
// Darum eigene Stärken, gerechnet auf die echte Lichtmenge (nach der Gamma-Korrektur). Das Ambilight behält seine Regler.
// Motor: Wert → Gamma → mal Stärke → Chip. Einstellung: AYNs Treiber rechnet selbst (Vermutung: ähnliches Gamma), darum
// dort die Stärke vorher umgerechnet (Stärke hoch 1/Gamma), damit beide Wege gleich aussehen
object LightBalance {

    // Lichtstärke von Grün und Blau im Verhältnis zu Rot (1 = gleich) für KRÄFTIGE Farben: vom Besitzer am Odin 3 bestätigt
    // (12.12.2026: "die Farben scheinen jetzt perfekt")
    const val GREEN_GAIN = 0.35
    const val BLUE_GAIN = 0.60

    // Für WEISS (und blasse Farben anteilig): Mit den Werten oben wirkte Weiß hellviolett (Helfer am Portal, 13.12.2026), weil
    // Rot und Blau übrig bleiben. VERMUTUNG für neutrales Weiß, am Odin gegen das AYN-Weiß nachprüfen
    const val WHITE_GREEN_GAIN = 0.70
    const val WHITE_BLUE_GAIN = 0.60

    // Helligkeit fürs Auge: Die LEDs wirken bei halbem Wert fast voll hell. 2,2 ist der übliche Wert für Bildschirme
    const val GAMMA = 2.2

    private const val MAX = LightColor.CHANNEL_MAX.toDouble()

    // Stärke von Grün und Blau für diese Farbe: je kräftiger (gesättigter), desto mehr die Werte für kräftige Farben,
    // je blasser, desto mehr die für Weiß. So bleiben Gelb und Orange wie bestätigt, und Weiß wird nicht violett
    fun gains(color: Int): Pair<Double, Double> {
        val saturation = LightColor.saturationOf(color).toDouble()
        val green = WHITE_GREEN_GAIN + (GREEN_GAIN - WHITE_GREEN_GAIN) * saturation
        val blue = WHITE_BLUE_GAIN + (BLUE_GAIN - WHITE_BLUE_GAIN) * saturation
        return green to blue
    }

    // Chip-Werte (Rot, Grün, Blau) einer Farbe für den Licht-Motor
    fun chipValues(color: Int): IntArray {
        val (green, blue) = gains(color)
        return intArrayOf(
            toChip(LightColor.red(color), 1.0),
            toChip(LightColor.green(color), green),
            toChip(LightColor.blue(color), blue),
        )
    }

    // Chip-Werte nur mit der Helligkeitskurve, ohne Abgleich: für Ambilight-Farben über den Motor. Das Ambilight stimmt Grün und
    // Blau mit eigenen Reglern ab (für AYNs Treiber gedacht, der das Gamma selbst rechnet – Vermutung). So sieht es über den
    // Motor ungefähr gleich aus wie über die Einstellung (am Odin vergleichen)
    fun gammaOnly(color: Int): IntArray = intArrayOf(
        ambilightChip(LightColor.red(color)),
        ambilightChip(LightColor.green(color)),
        ambilightChip(LightColor.blue(color)),
    )

    // Ein Farbkanal des Ambilights: Kurve und Untergrenze aus AmbilightTuning (nach Auge abgestimmt). 0 bleibt 0 (aus)
    private fun ambilightChip(value: Int): Int {
        if (value <= 0) return 0
        val curved = (MAX * (value / MAX).pow(AmbilightTuning.gamma)).roundToInt()
        return curved.coerceAtLeast(AmbilightTuning.floor).coerceAtMost(LightColor.CHANNEL_MAX)
    }

    // Farbe für die Einstellung (AYNs Treiber macht das Gamma selbst)
    fun forSetting(color: Int): Int {
        val (green, blue) = gains(color)
        return LightColor.rgb(
            LightColor.red(color),
            (LightColor.green(color) * green.pow(1 / GAMMA)).roundToInt(),
            (LightColor.blue(color) * blue.pow(1 / GAMMA)).roundToInt(),
        )
    }

    private fun toChip(value: Int, gain: Double): Int = (MAX * (value / MAX).pow(GAMMA) * gain).roundToInt()
}
