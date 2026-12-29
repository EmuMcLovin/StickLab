package com.sticklab.app

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

// Effekt-Rechner der Lichteffekte (LICHT_PLAN.md, Schritt L2): Aus Einstellung, Zeit und Eingaben die Farbe jeder
// der 8 Stick-LEDs. Ohne Android-Teile, darum auf dem Laptop prüfbar (LightRendererTest).
// Rechnet immer mit einzelnen LEDs. Geht das am Gerät nicht (Portal, kein Licht-Motor), mittelt der Ausgang je Stick.

// Lage der LEDs (Test L0g, 12.12.2026: 4 RGB-LEDs je Stick, einzeln steuerbar)
object LedLayout {

    const val LEDS_PER_STICK = 4
    const val LED_COUNT = 2 * LEDS_PER_STICK

    // Winkel jeder LED im Uhrzeigersinn ab oben, in Grad, Index 0–3 = LED 1–4 des Chips (Kanäle 1–3, 4–6, 7–9, 10–12).
    // Links: je eine LED pro Viertel, LED 1 oben rechts, im Uhrzeigersinn – vom Besitzer am Odin bestätigt (12.12.2026,
    // Richtungslicht "ins Schwarze getroffen"). Rechts: LED 1 oben links, im Uhrzeigersinn. Abgeleitet aus den Tests des Besitzers
    // vom 12.12.2026 mit zwei falschen Tabellen: gespiegelt (45, 315, 225, 135) → links/rechts vertauscht ("leuchtet hinter dem
    // Stick"); Vierteldrehung (135, 225, 315, 45) → "genau um 180 Grad gedreht". Beides passt nur zu dieser Lage. Noch zu bestätigen
    val LEFT_ANGLES_DEG = floatArrayOf(45f, 135f, 225f, 315f)
    val RIGHT_ANGLES_DEG = floatArrayOf(315f, 45f, 135f, 225f)

    // AYN Thor (verified on device): left stick is horizontally mirrored from Odin 3 (CCW from top-left);
    // right stick is rotated 90° CCW from Odin 3 (CW from bottom-left)
    val THOR_LEFT_ANGLES_DEG = floatArrayOf(315f, 225f, 135f, 45f)
    val THOR_RIGHT_ANGLES_DEG = floatArrayOf(225f, 315f, 45f, 135f)

    // Odin 3 Portal: VERMUTUNG, dass die LEDs gleich sitzen (gleiche Chips, gleiche I2C-Leitungen, gleiche Platine CQ8725S;
    // Video des Licht-Checks vom 12.12.2026 zu schräg, um es abzulesen). Prüft der Helfer mit dem Richtungslicht

    // LED 0–3 = linker Stick, 4–7 = rechter Stick
    fun isLeft(led: Int): Boolean = led < LEDS_PER_STICK

    fun anglesDeg(left: Boolean, model: OdinModel? = DeviceCheck.currentModelInfo): FloatArray =
        if (model == OdinModel.AYN_THOR) {
            if (left) THOR_LEFT_ANGLES_DEG else THOR_RIGHT_ANGLES_DEG
        } else {
            if (left) LEFT_ANGLES_DEG else RIGHT_ANGLES_DEG
        }

    // Winkel der LED im Bogenmaß (0 = oben, im Uhrzeigersinn)
    fun angleRad(led: Int, model: OdinModel? = DeviceCheck.currentModelInfo): Float =
        anglesDeg(isLeft(led), model)[led % LEDS_PER_STICK] * DEG_TO_RAD

    private const val DEG_TO_RAD = (PI / 180.0).toFloat()
}

// Stellung eines Sticks wie Linux sie meldet, auf -1 bis 1 gebracht. y positiv = nach unten
data class LightStick(val x: Float = 0f, val y: Float = 0f)

// Was der Licht-Motor von Sticks und Triggern meldet (LD2, nur mitgelesen). Trigger 0 bis 1
data class LightInput(
    val left: LightStick = LightStick(),
    val right: LightStick = LightStick(),
    val l2: Float = 0f,
    val r2: Float = 0f,
)

// Ein laufender Tasten-Blitz: Farbe und Zeitpunkt des Drückens (ms, gleiche Uhr wie timeMs in render)
data class ActiveFlash(val color: Int, val startMs: Long)

// Akkustand für den Effekt BATTERY
data class LightBattery(val percent: Int = 100, val charging: Boolean = false)

object LightRenderer {

    // Dauer einer Runde bei Geschwindigkeit 1; bei Geschwindigkeit s dauert sie PERIOD_AT_SPEED_1_MS / s
    // (Geschwindigkeit 5 = 4 s, 10 = 2 s – Vorschlag, am Odin prüfen)
    const val PERIOD_AT_SPEED_1_MS = 20_000f

    // Welle: so viele Sticks breit ist eine ganze Runde durch die Farben (2 = einmal über beide Sticks)
    const val WAVE_SPAN_STICKS = 2f

    // Welle: wie weit die LEDs eines Sticks waagrecht auseinanderliegen (Bruchteil des Stick-Abstands)
    const val WAVE_LED_SPREAD = 0.25f

    // Akku: darunter ganz rot, darüber ganz grün (Prozent), dazwischen über Orange und Gelb
    const val BATTERY_RED_PERCENT = 15
    const val BATTERY_GREEN_PERCENT = 80

    // Akku beim Laden: so lange dauert ein Pulsieren, so dunkel wird es dabei höchstens
    const val BATTERY_PULSE_MS = 3_000f
    const val BATTERY_PULSE_FLOOR = 0.35f

    // Trigger glow: bei vollem Druck so weit Richtung Weiß (Bruchteil). Ohne Druck bleibt die Farbe unverändert
    // (Besitzer 12.12.2026: "dunkler ohne Druck" war unverständlich; bei voller Helligkeit sieht man Weiß, aber kein "heller")
    const val TRIGGER_GLOW_WHITE = 0.8f

    // Weiß, zu dem das Trigger-Leuchten hin mischt
    private const val WHITE = 0xFFFFFF

    // Richtungslicht: unter dieser Neigung (Bruchteil) bleibt es aus, damit kleiner Drift nichts anzeigt
    const val DIRECTION_DEADZONE = 0.15f

    // Richtungslicht: wie eng der Lichtkegel ist (höher = nur die LEDs genau in Richtung)
    const val DIRECTION_SHARPNESS = 2.0

    // Tasten-Blitz: so lange voll, danach so lange ausblenden (zusammen 0,5 s – kurzes Aufleuchten wie beim Parieren)
    const val FLASH_HOLD_MS = 120L
    const val FLASH_FADE_MS = 380L
    const val FLASH_TOTAL_MS = FLASH_HOLD_MS + FLASH_FADE_MS

    // Atmen: so hell bleibt es am dunkelsten Punkt (Bruchteil), damit es weich bleibt
    const val BREATHING_FLOOR = 0.12f

    // Eine ganze Umdrehung im Bogenmaß
    private const val FULL_TURN = (2 * PI).toFloat()

    // Farbton-Bereich der Akku-Anzeige: 0 = Rot bis 1/3 = Grün (LightColor.hue)
    private const val GREEN_HUE = 1f / 3f

    // Alle 8 LED-Farben zum Zeitpunkt timeMs (ms, beliebiger fester Anfang). Index wie LedLayout
    fun render(
        config: LightConfig,
        timeMs: Long,
        input: LightInput = LightInput(),
        flashes: List<ActiveFlash> = emptyList(),
        battery: LightBattery = LightBattery(),
    ): IntArray {
        // Zwei Helligkeiten (Wunsch Helfer 13.12.2026): die Grundhelligkeit nur für Farbe/Effekt, die Reaktionen mit ihrer eigenen.
        // So kann der Hintergrund gedimmt sein und die Reaktion trotzdem hell leuchten
        val baseFactor = config.brightness / LightConfig.MAX_BRIGHTNESS.toFloat()
        val frame = IntArray(LedLayout.LED_COUNT) { led -> LightColor.scale(baseColor(config, led, timeMs, battery), baseFactor) }
        if (config.reactiveActive) applyReactions(config, frame, timeMs, input, flashes)
        return frame
    }

    // Farbe aus der Grundart (ohne Reaktionen, ohne Helligkeit). "Aus" ist schwarz: Mit Reaktionen leuchten dann nur sie
    // (Helfer 13.12.2026; vorher lag die Farbe aus dem Odin-Menü darunter, bei Weiß ließ sich der Hintergrund nicht abschalten)
    private fun baseColor(config: LightConfig, led: Int, timeMs: Long, battery: LightBattery): Int =
        when (config.base) {
            LightBase.STATIC -> if (LedLayout.isLeft(led)) config.staticColors.left else config.staticColors.right
            LightBase.EFFECT -> effectColor(config, led, timeMs, battery)
            LightBase.OFF, LightBase.AMBILIGHT -> LightColor.BLACK
        }

    // Fortschritt in der laufenden Runde als Zahl (1 = eine ganze Runde), abhängig von der Geschwindigkeit
    fun rounds(config: LightConfig, timeMs: Long): Float = timeMs * config.speed / PERIOD_AT_SPEED_1_MS

    private fun effectColor(config: LightConfig, led: Int, timeMs: Long, battery: LightBattery): Int {
        val rounds = rounds(config, timeMs)
        val turn = if (config.clockwise) 1f else -1f
        val angleRounds = LedLayout.angleRad(led) / FULL_TURN
        return when (config.effect) {
            // Farbe an Winkel a zur Zeit t = Farbe, die eine Runde-Teil vorher bei a - Drehung war: dreht sich mit
            LightEffect.RAINBOW -> LightColor.hue(angleRounds - turn * rounds)
            LightEffect.PALETTE -> LightColor.alongPalette(config.palette, rounds)
            LightEffect.WAVE -> LightColor.alongPalette(config.palette, waveX(led) / WAVE_SPAN_STICKS - turn * rounds)
            LightEffect.BREATHING -> breathing(config.palette, rounds)
            LightEffect.CHROMA -> LightColor.hue(rounds)
            LightEffect.FIRE_ICE -> fireIce(led, rounds, turn)
            LightEffect.BATTERY -> batteryColor(battery, timeMs)
        }
    }

    // Waagrechte Lage einer LED für die Welle: linker Stick um 0, rechter um 1
    private fun waveX(led: Int): Float {
        val stick = if (LedLayout.isLeft(led)) 0f else 1f
        return stick + WAVE_LED_SPREAD * sin(LedLayout.angleRad(led))
    }

    // An- und abschwellen; beim dunkelsten Punkt wechselt die Farbe zur nächsten der eigenen Farben.
    // Nie ganz aus: Im dunklen Bereich hat der Chip nur wenige Stufen, das sah stockig aus (Besitzer 12.12.2026)
    private fun breathing(palette: List<Int>, rounds: Float): Int {
        val index = floor(rounds).toInt().mod(palette.size.coerceAtLeast(1))
        val wave = 0.5f - 0.5f * cos(FULL_TURN * LightColor.wrap(rounds))
        val intensity = BREATHING_FLOOR + (1f - BREATHING_FLOOR) * wave
        return LightColor.scale(palette.getOrElse(index) { LightColor.BLACK }, intensity)
    }

    // Glutrot und Eisblau drehen sich um den Stick – links in die eine, rechts in die andere Richtung.
    // Feste Farben (bis 12.12.2026 die eigenen Farben, das ergab Pink und Gelb statt Feuer und Eis)
    private fun fireIce(led: Int, rounds: Float, turn: Float): Int {
        val fire = LightConfig.FIRE_COLOR
        val ice = LightConfig.ICE_COLOR
        val side = if (LedLayout.isLeft(led)) -1f else 1f
        val rotation = side * turn * rounds * FULL_TURN
        val amount = 0.5f + 0.5f * cos(LedLayout.angleRad(led) - rotation)
        return LightColor.mix(ice, fire, amount)
    }

    // Rot bei wenig Akku, über Orange und Gelb zu Grün bei vollem; beim Laden langsam pulsierend
    private fun batteryColor(battery: LightBattery, timeMs: Long): Int {
        val range = (BATTERY_GREEN_PERCENT - BATTERY_RED_PERCENT).toFloat()
        val fill = ((battery.percent - BATTERY_RED_PERCENT) / range).coerceIn(0f, 1f)
        val color = LightColor.hue(fill * GREEN_HUE)
        if (!battery.charging) return color
        val wave = 0.5f - 0.5f * cos(FULL_TURN * timeMs / BATTERY_PULSE_MS)
        return LightColor.scale(color, BATTERY_PULSE_FLOOR + (1f - BATTERY_PULSE_FLOOR) * wave)
    }

    // Reaktionen auf Trigger, Sticks und Tasten über die Grundfarbe legen (in dieser Reihenfolge)
    private fun applyReactions(
        config: LightConfig,
        frame: IntArray,
        timeMs: Long,
        input: LightInput,
        flashes: List<ActiveFlash>,
    ) {
        // Alle Reaktionsfarben in der eigenen Helligkeit der Reaktionen
        val react = config.reactiveBrightness / LightConfig.MAX_BRIGHTNESS.toFloat()
        fun bright(color: Int) = LightColor.scale(color, react)
        if (config.triggerGlow) {
            val glow = bright(WHITE)
            for (led in frame.indices) {
                val pressure = if (LedLayout.isLeft(led)) input.l2 else input.r2
                frame[led] = LightColor.mix(frame[led], glow, TRIGGER_GLOW_WHITE * pressure.coerceIn(0f, 1f))
            }
        }
        applyTriggerColors(config, frame, input, react)
        if (config.directionLight) {
            val color = bright(config.directionColor)
            for (led in frame.indices) {
                val stick = if (LedLayout.isLeft(led)) input.left else input.right
                frame[led] = LightColor.mix(frame[led], color, directionWeight(stick, led))
            }
        }
        for (flash in flashes) {
            val amount = flashAmount(flash, timeMs)
            if (amount <= 0f) continue
            val color = bright(flash.color)
            for (led in frame.indices) frame[led] = LightColor.mix(frame[led], color, amount)
        }
    }

    // L2 oder R2 mit eigener Farbe (Tasten-Blitz auf einem Trigger): Der Stick derselben Seite wird je nach Druck immer mehr
    // zu dieser Farbe, wie beim Trigger-Leuchten (Wunsch Besitzer 12.12.2026). Andere Tasten blitzen (ActiveFlash)
    private fun applyTriggerColors(config: LightConfig, frame: IntArray, input: LightInput, react: Float) {
        for (binding in config.buttonFlashes) {
            val left = when (binding.code) {
                LightConfig.KEY_L2 -> true
                LightConfig.KEY_R2 -> false
                else -> continue
            }
            val pressure = (if (left) input.l2 else input.r2).coerceIn(0f, 1f)
            for (led in frame.indices) {
                if (LedLayout.isLeft(led) == left) frame[led] = LightColor.mix(frame[led], LightColor.scale(binding.color, react), pressure)
            }
        }
    }

    // Wie stark eine LED das Richtungslicht zeigt: nur die LEDs in Stick-Richtung, stärker je weiter gedrückt
    fun directionWeight(stick: LightStick, led: Int, model: OdinModel? = DeviceCheck.currentModelInfo): Float {
        val tilt = hypot(stick.x, stick.y).coerceAtMost(1f)
        if (tilt <= DIRECTION_DEADZONE) return 0f
        val stickAngle = atan2(stick.x, -stick.y)
        val facing = max(0f, cos(LedLayout.angleRad(led, model) - stickAngle)).toDouble().pow(DIRECTION_SHARPNESS).toFloat()
        val strength = (tilt - DIRECTION_DEADZONE) / (1f - DIRECTION_DEADZONE)
        return facing * strength
    }

    // Stärke eines Tasten-Blitzes: erst voll, dann gleichmäßig aus. 0 = vorbei (oder noch nicht begonnen)
    fun flashAmount(flash: ActiveFlash, timeMs: Long): Float {
        val elapsed = timeMs - flash.startMs
        return when {
            elapsed < 0 -> 0f
            elapsed <= FLASH_HOLD_MS -> 1f
            elapsed >= FLASH_TOTAL_MS -> 0f
            else -> 1f - (elapsed - FLASH_HOLD_MS).toFloat() / FLASH_FADE_MS
        }
    }
}
