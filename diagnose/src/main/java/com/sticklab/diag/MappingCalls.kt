package com.sticklab.diag

// Seite mit der Nummer, die der AYN-Dienst erwartet (am Odin 3 erprobt: 0 = links/L2, 1 = rechts/R2)
enum class Side(val index: Int, val label: String) {
    LEFT(0, "left"),
    RIGHT(1, "right");

    val other: Side get() = if (this == LEFT) RIGHT else LEFT
}

// Ein Wert, den der AYN-Dienst com.odin.mapping lesen und setzen kann, mit seinen Aufrufnummern am Odin 3
// (app: OdinMapping). Genau diese sechs Nummern darf die Diagnose-App wirklich benutzen.
// Nie ergänzen, ohne den Besitzer zu fragen: 16–18 und 25/26 betreffen die Stick-Kalibrierung (TABU)
enum class TunedValue(
    val label: String,
    val readCode: Int,
    val writeCode: Int,
    // Bereich, in dem der Wert liegen muss, damit der Test startet bzw. weitermacht
    val plausible: ClosedFloatingPointRange<Float>,
    // Systemeinstellung je Seite, null = der Wert steht in keiner Systemeinstellung
    private val leftKey: String?,
    private val rightKey: String?,
) {
    // Am Portal nimmt das Odin-Menü mehr als 20 % an (Bericht 17:11), darum großzügig bis 50 %
    STICK_DEADZONE("stick_deadzone", 13, 12, 0.0f..0.50f, "left_joystick_dead_zone_radius", "right_joystick_dead_zone_radius"),

    // Bereich des Odin-Menüs (app: SettingLimits.SENSITIVITY)
    SENSITIVITY("sensitivity", 10, 9, 0.50f..2.00f, null, null),

    // Bereich des Odin-Menüs (app: SettingLimits.TRIGGER_DEADZONE)
    TRIGGER_DEADZONE("trigger_deadzone", 15, 14, 0.05f..0.50f, "l2_dead_zone_radius", "r2_dead_zone_radius");

    fun settingKey(side: Side): String? = if (side == Side.LEFT) leftKey else rightKey
}

// Was der Dienst auf einen Aufruf geantwortet hat
sealed interface Reply {
    // Eine Zahl: so antwortet ein Lese-Aufruf
    data class Number(val value: Float) : Reply

    // Angenommen, aber ohne Inhalt: so antwortet ein Setz-Aufruf
    data object Empty : Reply

    // Abgelehnt mit einem Fehler, z. B. SecurityException bei falscher Kennung
    data class Rejected(val error: String) : Reply

    // Diese Nummer gibt es nicht
    data object Unknown : Reply
}

// Die drei Dinge, die der Test beim Dienst tun kann. Auf dem Gerät: MappingServiceClient, in den Prüfungen ein Nachbau
interface MappingCalls {

    // Liest einen Wert. guard = der Wert, der gerade gelten müsste: Er hängt als Sicherheitsnetz am Aufruf.
    // Ein Lese-Aufruf beachtet ihn nicht; würde die Nummer hier etwas setzen, bekäme sie diesen Wert statt einer 0
    fun read(value: TunedValue, side: Side, guard: Float): Reply

    // Setzt einen Wert (wirkt sofort, ändert keine Systemeinstellung)
    fun write(value: TunedValue, side: Side, number: Float): Reply

    // Fragt mit absichtlich falscher Kennung, ob es eine Nummer gibt. Der Dienst prüft die Kennung zuerst
    // und lehnt ab, ohne etwas auszuführen
    fun probe(code: Int): Reply
}
