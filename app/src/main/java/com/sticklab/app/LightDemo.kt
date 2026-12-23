package com.sticklab.app

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Was die vorgeführte Bewegung gerade zeigt (für den Text unter der Live-Vorschau)
enum class DemoPhase { LEFT_STICK, RIGHT_STICK, BUTTON, L2, R2 }

// Ein Augenblick der vorgeführten Bewegung: Sticks und Trigger, die gedrückte Taste und laufende Blitze
data class DemoFrame(
    val input: LightInput,
    val phase: DemoPhase,
    val buttonDown: Boolean,
    val flashes: List<ActiveFlash>,
)

// Vorgeführte Bewegung für die Live-Vorschau im Reiter Lights, Seite Reactions (Entwurf LICHT_ENTWURF.html, vom Besitzer
// gewünscht 13.12.2026: "eine kleine Animation, die zeigt, wie der Rand aufleuchtet, wenn der Stick bewegt wird").
// Eine Schleife von 9 s: linker Stick kreist, rechter Stick drückt nach oben und dann nach rechts, eine Taste wird gedrückt,
// dann L2 und R2. Nur Rechnung ohne Android-Teile, damit die Prüfungen sie testen können (LightDemoTest)
object LightDemo {

    // Länge einer Schleife
    const val LOOP_MS = 9_000L

    // Zeitplan innerhalb der Schleife (ms), wie im Entwurf
    private const val LEFT_END_MS = 3_300L
    private const val RIGHT_START_MS = 3_400L
    private const val RIGHT_END_MS = 5_000L
    private const val RIGHT_STEP_MS = 800L      // 0,8 s nach oben, dann 0,8 s nach rechts
    const val PRESS_AT_MS = 5_250L
    private const val PRESS_LENGTH_MS = 200L
    private const val BUTTON_END_MS = 5_900L
    private const val L2_START_MS = 6_000L
    private const val L2_END_MS = 7_400L
    private const val R2_START_MS = 7_500L
    private const val TRIGGER_LENGTH_MS = 1_300L

    // Der linke Stick dreht eine und eine Viertel Runde; An- und Auslaufen dauern so lange (weich statt ruckartig)
    private const val LEFT_TURNS = 1.25f
    private const val LEFT_RAMP_MS = 450f
    private const val RIGHT_RAMP_MS = 200f

    // Der Augenblick zur Zeit timeMs. flashColor: Farbe des Tasten-Blitzes, der vorgeführt wird (null = keiner)
    fun frame(timeMs: Long, flashColor: Int?): DemoFrame {
        val t = timeMs % LOOP_MS
        val loopStart = timeMs - t
        val flashes = if (flashColor != null && t >= PRESS_AT_MS) listOf(ActiveFlash(flashColor, loopStart + PRESS_AT_MS)) else emptyList()
        val buttonDown = t in PRESS_AT_MS until PRESS_AT_MS + PRESS_LENGTH_MS
        return DemoFrame(inputAt(t), phaseAt(t), buttonDown, flashes)
    }

    // Nur der Abschnitt (ändert sich selten, darum eigene Funktion: der Text darunter wird nur dann neu gesetzt)
    fun phase(timeMs: Long): DemoPhase = phaseAt(timeMs % LOOP_MS)

    private fun phaseAt(t: Long): DemoPhase = when {
        t < LEFT_END_MS -> DemoPhase.LEFT_STICK
        t < RIGHT_END_MS -> DemoPhase.RIGHT_STICK
        t < BUTTON_END_MS -> DemoPhase.BUTTON
        t < L2_END_MS -> DemoPhase.L2
        else -> DemoPhase.R2
    }

    private fun inputAt(t: Long): LightInput = when (phaseAt(t)) {
        DemoPhase.LEFT_STICK -> LightInput(left = circling(t))
        DemoPhase.RIGHT_STICK -> LightInput(right = upThenRight(t - RIGHT_START_MS))
        DemoPhase.BUTTON -> LightInput()
        DemoPhase.L2 -> LightInput(l2 = pressure(t - L2_START_MS))
        DemoPhase.R2 -> LightInput(r2 = pressure(t - R2_START_MS))
    }

    // Linker Stick: im Uhrzeigersinn im Kreis, ganz ausgelenkt (y nach unten positiv, wie der Licht-Motor meldet)
    private fun circling(t: Long): LightStick {
        val reach = ease(ramp(t.toFloat(), LEFT_END_MS.toFloat(), LEFT_RAMP_MS))
        val angle = t.toFloat() / LEFT_END_MS * LEFT_TURNS * 2f * PI.toFloat()
        return LightStick(reach * sin(angle), -reach * cos(angle))
    }

    // Rechter Stick: erst nach oben, dann nach rechts
    private fun upThenRight(elapsed: Long): LightStick {
        if (elapsed < 0) return LightStick()
        val inStep = elapsed % RIGHT_STEP_MS
        val reach = ease(ramp(inStep.toFloat(), RIGHT_STEP_MS.toFloat(), RIGHT_RAMP_MS))
        return if (elapsed < RIGHT_STEP_MS) LightStick(0f, -reach) else LightStick(reach, 0f)
    }

    // Trigger: weich bis ganz gedrückt und wieder los
    private fun pressure(elapsed: Long): Float {
        if (elapsed < 0 || elapsed > TRIGGER_LENGTH_MS) return 0f
        return max(0f, sin(PI.toFloat() * elapsed / TRIGGER_LENGTH_MS))
    }

    // 0 am Anfang und Ende eines Abschnitts, 1 dazwischen, mit Rampen der Länge rampMs
    private fun ramp(t: Float, length: Float, rampMs: Float): Float = min(1f, min(t / rampMs, (length - t) / rampMs)).coerceAtLeast(0f)

    // Weiches An- und Auslaufen (ease-in-out)
    private fun ease(x: Float): Float = if (x < 0.5f) 2f * x * x else 1f - (-2f * x + 2f).let { it * it } / 2f
}
