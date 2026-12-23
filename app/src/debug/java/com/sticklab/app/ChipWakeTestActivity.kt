package com.sticklab.app

import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

// Wegwerf-Testbildschirm für Test L0i (LICHT_PLAN.md, 14.12.2026). Nur Debug-Version, Start nur per ADB.
// Frage: Bleiben die Sticks dunkel, wenn die Kachel "Joystick light" aus ist, weil die LED-Chips im
// Ruhezustand ("software shutdown") stehen? Und reicht es, sie selbst aufzuwecken?
//
// Was geschickt wird (über PServerLink an PServerBinder, also als root), nur diese festen Befehle,
// ausgewählt mit dem Extra "step" (nur die Namen unten, sonst wird nichts geschickt):
// - "wake":   Register 0x00 (SHUTDOWN) = 0x01 (normal arbeiten) an beiden LED-Chips
// - "enable": Register 0x32–0x3d (LED_CONTROL, je Kanal) = 0x03 an beiden LED-Chips
// - "quarter": Register 0x32–0x3d = 0x07 an beiden LED-Chips. VERMUTUNG (Chips gleicher Bauart, IS31FL3236): Bit 0 = an,
//   Bits 1–2 = Stromteiler, 11 = 1/4 des Stroms. Kleinste Stromstufe, also nie mehr Strom als vorher
// - "blink": Wechseltest, 6 Runden abwechselnd "quarter" und "enable" (je 1,5 s), endet bei 0x03
// - "fullcheck": AYN-Stufe prüfen (14.12.2026): zuerst 0x01 (Vermutung: voller Strom = AYNs Wert), 3 s stehen lassen,
//   dann 6 Runden abwechselnd 0x03 und 0x01 (je 1,5 s), endet bei 0x01. Nur nach frischem Ausschalten benutzen
// - "ratiosame", "ratio4", "ratio3": Wechseltest "gleich hell?" (Verhältnis der Stromstufen, LICHT_PLAN.md 17b Punkt 3).
//   Alle LEDs weiß. Stufe A = LED_CONTROL 0x01 mit Helligkeit 60, Stufe B = 0x07 mit 60 × Faktor (4 → 240, 3 → 180).
//   "ratiosame" wechselt A gegen A (zeigt, wie der Umschaltvorgang allein aussieht). Startet mit "wake", endet bei A.
//   Beim Wechsel wird zuerst immer das geschrieben, was dunkler macht, damit nie ein heller Blitz entsteht.
// Werte aus dem Linux-Treiber für den Odin 3 (Armbian/ROCKNIX, leds-htr3212, init_regs).
// Jeder Befehl prüft vorher, dass am Bus wirklich der erwartete LED-Chip sitzt, sonst schreibt er nichts,
// und schreibt danach das Ergebnis von i2cset ins Protokoll (Tag ChipWakeRoot).
// Nicht berührt: Controller-Chip, Kalibrierung, Firmware, andere Leitungen und Register. Nie gelesen
// (i2cget hat am 13.12.2026 den Bus aufgehängt).
// Rückweg: Kachel einmal an, dann stellt AYNs Treiber seinen eigenen Stand her.
class ChipWakeTestActivity : AppCompatActivity() {

    private lateinit var text: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        text = TextView(this).apply {
            textSize = 22f
            setPadding(48, 48, 48, 48)
            text = "LED-Chip aufwecken (L0i)"
        }
        setContentView(text)

        // Nach einem Neuaufbau des Fensters (z. B. Drehen) nichts erneut schicken
        if (savedInstanceState != null) return
        val step = intent.getStringExtra(EXTRA_STEP)
        val commands = when (step) {
            STEP_BLINK -> blinkCommands()
            STEP_FULL_CHECK -> fullCheckCommands()
            STEP_RED_CHECK -> redCheckCommands()
            else -> RATIO_STEPS[step]?.let(::ratioCommands)
                ?: SIDE_STEPS[step]?.let(::sideCommands)
                ?: COMMANDS[step]
        }
        if (commands == null) {
            report("Unbekannter Schritt, es wird nichts geschickt")
            return
        }
        if (!PServerLink.isAvailable()) {
            report("PServerBinder nicht gefunden, es wird nichts geschickt")
            return
        }
        Thread { commands.forEach(::send); report("fertig") }.start()
    }

    // Wechseltest: abwechselnd 0x07 und 0x03, je BLINK_HOLD_MS stehen lassen, am Ende 0x03. Ein direkter Wechsel ist
    // fürs Auge viel deutlicher als "vorher/nachher". Die Pause steht als eigener Eintrag PAUSE in der Liste
    private fun blinkCommands(): List<String> {
        val quarter = COMMANDS.getValue("quarter")
        val half = COMMANDS.getValue("enable")
        return List(BLINK_ROUNDS) { quarter + PAUSE + half + PAUSE }.flatten()
    }

    // AYN-Stufe prüfen: erst 0x01 und 3 s stehen lassen (Besitzer: gleich oder heller?), dann Wechsel 0x03/0x01,
    // damit man sieht, wie ein echter Unterschied aussieht. Endet bei 0x01
    private fun fullCheckCommands(): List<String> {
        val full = COMMANDS.getValue("full")
        val half = COMMANDS.getValue("enable")
        return full + PAUSE + PAUSE + List(BLINK_ROUNDS) { half + PAUSE + full + PAUSE }.flatten()
    }

    // Wechseltest "gleich hell?": aufwecken, Stufe A zeigen und stehen lassen, dann RATIO_ROUNDS mal B und A im Wechsel.
    // Sind beide gleich hell, sieht man nur das kurze Zucken beim Umschalten (wie bei "ratiosame"), sonst hell/dunkel
    private fun ratioCommands(dimmed: Level): List<String> {
        val reference = Level(CHANNEL_FULL, RATIO_BASE_LEVEL)
        val start = COMMANDS.getValue("wake") + switchCommands(reference) + PAUSE + PAUSE
        return start + List(RATIO_ROUNDS) { switchCommands(dimmed) + PAUSE + switchCommands(reference) + PAUSE }.flatten()
    }

    // Seitenvergleich: beide Sticks auf den Vergleichswert, stehen lassen, dann wechselt nur rechts zwischen 0x07/240 und
    // dem Vergleichswert. Links ist die ganze Zeit der feste Bezug. Endet mit beiden Sticks auf dem Vergleichswert
    private fun sideCommands(referencePwm: Int): List<String> {
        val reference = Level(CHANNEL_FULL, referencePwm)
        val test = Level(CHANNEL_QUARTER, SIDE_TEST_LEVEL)
        val start = COMMANDS.getValue("wake") + switchCommands(reference) + PAUSE + PAUSE
        val round = switchCommands(test, RIGHT_ONLY) + PAUSE + switchCommands(reference, RIGHT_ONLY) + PAUSE
        return start + List(RATIO_ROUNDS) { round }.flatten()
    }

    // Rot-Prüfung (Wunsch Besitzer 14.12.2026, ca. 14:00): Welche Stromstufe ist am hellsten, und ist "jetzt" schon die
    // hellste? Rot voll, Grün/Blau aus. Phase 1 = Stromstufe unverändert, dann 0x01, 0x03, 0x07, zurück auf 0x01, je
    // RED_HOLD_MS. Die Phasennummer steht groß auf dem Bildschirm
    private fun redCheckCommands(): List<String> {
        val red = (0 until CHANNELS).filter { it % 3 == 0 }.map { PWM_FIRST + it }
        val greenBlue = (0 until CHANNELS).filter { it % 3 != 0 }.map { PWM_FIRST + it }
        // Grün/Blau ohne Übernahme, Rot mit: so springt die Farbe in einem Schritt auf Rot
        val showRed = CHIPS.map { listCommand(it, "gb", greenBlue, 0, latch = false) } +
            CHIPS.map { listCommand(it, "r", red, RED_LEVEL, latch = true) }
        val phases = RED_PHASES.mapIndexed { index, control ->
            listOf(MARK + "Phase ${index + 2}: 0x0$control") + controlCommands(control) + HOLD
        }.flatten()
        return listOf(MARK + "Phase 1: jetzt") + COMMANDS.getValue("wake") + showRed + HOLD + phases
    }

    // Schickt einen festen Befehl über PServerLink und meldet das Ergebnis (PAUSE/HOLD = nur warten, MARK = nur anzeigen)
    private fun send(command: String) {
        when {
            command == PAUSE -> { Thread.sleep(BLINK_HOLD_MS); return }
            command == HOLD -> { Thread.sleep(RED_HOLD_MS); return }
            command.startsWith(MARK) -> { report(command.removePrefix(MARK)); return }
        }
        val outcome = when (val result = PServerLink.send(command)) {
            is PServerLink.SendResult.Sent -> "angenommen = ${result.accepted}, ${result.durationMs} ms"
            is PServerLink.SendResult.TooLong -> "zu lang (${result.length} Zeichen), nicht geschickt"
            is PServerLink.SendResult.NotFound -> "PServerBinder nicht gefunden"
            is PServerLink.SendResult.Failed -> "Fehler ${result.error.javaClass.simpleName}"
        }
        report(outcome)
    }

    // Ergebnis ins Protokoll (Tag ChipWakeTest) und auf den Bildschirm
    private fun report(message: String) {
        Log.i(TAG, message)
        runOnUiThread { text.append("\n$message") }
    }

    // Ein LED-Chip: Leitung, Name laut System (gelesen 12.12. und 14.12.2026), Kürzel fürs Protokoll
    private data class Chip(val bus: Int, val name: String, val short: String)

    private companion object {
        const val TAG = "ChipWakeTest"
        const val EXTRA_STEP = "step"

        // Wechseltest (14.12.2026): 6 Runden à 2 × 1,5 s = ca. 20 s (Besitzer will kurze Tests)
        const val STEP_BLINK = "blink"
        const val STEP_FULL_CHECK = "fullcheck"
        const val BLINK_ROUNDS = 6
        const val BLINK_HOLD_MS = 1500L
        const val PAUSE = "pause"

        // Beide LED-Chips sitzen auf Adresse 0x3c, rechter Stick Leitung 10, linker Leitung 11
        const val ADDRESS = "0x3c"
        val CHIPS = listOf(Chip(10, "htr3212r", "R"), Chip(11, "htr3212l", "L"))

        // Register aus dem Linux-Treiber leds-htr3212
        const val SHUTDOWN = 0x00          // 0x01 = normal arbeiten, 0x00 = Ruhezustand
        const val NORMAL = 0x01
        const val LED_CONTROL_FIRST = 0x32 // Kanal 1 … Kanal 12 = 0x3d
        const val CHANNELS = 12
        const val CHANNEL_ON = 0x03        // Wert, den init_regs für jeden Kanal schreibt
        const val CHANNEL_QUARTER = 0x07   // Vermutung: an, Strom geteilt durch 4 (Test Stromteiler, 14.12.2026)
        const val CHANNEL_FULL = 0x01      // Vermutung: an, voller Strom; AYN wohl so (heller als 0x03, Test 14.12.2026)

        // So viele Kanal-Register passen in einen Befehl unter der Längengrenze von PServerLink
        const val REGISTERS_PER_COMMAND = 2

        fun write(chip: Chip, register: Int, value: Int): String =
            "i2cset -f -y ${chip.bus} $ADDRESS ${"0x%02x".format(register)} ${"0x%02x".format(value)} b"

        // Ganzer Befehl: Name prüfen, dann schreiben, dann Ergebnis ins Protokoll
        fun guarded(chip: Chip, label: String, writes: List<String>): String {
            val guard = "[ \"$(cat /sys/bus/i2c/devices/${chip.bus}-003c/name)\" = ${chip.name} ]"
            val command = "$guard && ${writes.joinToString(" && ")}; log -t ChipWakeRoot \"$label rc=$?\""
            check(command.length <= PServerLink.MAX_COMMAND) { "Befehl zu lang: $label" }
            return command
        }

        fun wakeCommands(): List<String> = CHIPS.map { chip ->
            guarded(chip, "wake${chip.short}", listOf(write(chip, SHUTDOWN, NORMAL)))
        }

        fun channelCommands(value: Int, label: String): List<String> = CHIPS.flatMap { chip ->
            (0 until CHANNELS).chunked(REGISTERS_PER_COMMAND).map { group ->
                val writes = group.map { write(chip, LED_CONTROL_FIRST + it, value) }
                guarded(chip, "$label${chip.short}${group.first() + 1}", writes)
            }
        }

        // Wechseltest "gleich hell?" (14.12.2026): Grundhelligkeit 60 von 255 (dunkler Bereich, in dem der Motor später
        // herunterschalten soll). Faktor 4 = Vermutung für 0x07 (Viertel-Strom), Faktor 3 als Gegenprobe
        const val RATIO_BASE_LEVEL = 60
        const val RATIO_ROUNDS = 6
        const val PWM_FIRST = 0x0D         // Helligkeit Kanal 1 … Kanal 12 = 0x18
        const val PWM_UPDATE = 0x25        // Übernahme (Vermutung: übernimmt auch LED_CONTROL)

        // Nie mehr Strom als 0x01 (Wunsch Besitzer, LICHT_PLAN.md 17b Punkt 5). Muss vor RATIO_STEPS stehen (Prüfung in Level)
        val ALLOWED_CONTROL = setOf(0x01, 0x03, 0x05, 0x07)

        val RATIO_STEPS = mapOf(
            "ratiosame" to Level(CHANNEL_FULL, RATIO_BASE_LEVEL),
            "ratio4" to Level(CHANNEL_QUARTER, RATIO_BASE_LEVEL * 4),
            "ratio3" to Level(CHANNEL_QUARTER, RATIO_BASE_LEVEL * 3),
        )

        // Seitenvergleich (14.12.2026, nach ratio4 "gewechselt"): links bleibt fest auf 0x01 mit dem Vergleichswert,
        // nur rechts wechselt zwischen genau diesem Wert und 0x07 mit 240. So sieht der Besitzer, ob 0x07 heller oder
        // dunkler ist. Name = Teiler, den der Schritt prüft (240 / Vergleichswert)
        const val SIDE_TEST_LEVEL = 240
        val SIDE_STEPS = mapOf(
            "side2" to 120,
            "side3" to 80,
            "side4" to 60,
            "side5" to 48,
            "side6" to 40,
            "side8" to 30,
        )
        val RIGHT_ONLY = CHIPS.filter { it.short == "R" }

        // Eine Stromstufe mit Helligkeit, für alle 12 Kanäle gleich (weiß)
        data class Level(val control: Int, val pwm: Int) {
            init {
                require(control in ALLOWED_CONTROL) { "LED_CONTROL nur 0x01/0x03/0x05/0x07" }
                require(pwm in 0..255)
            }
        }

        // Alle 12 Register ab first auf value, danach Übernahme. Eine Schleife je Chip, damit der Wechsel schnell geht
        // (12 Befehle je Chip dauerten sichtbar). Registernummern dezimal wegen der Längengrenze von 180 Zeichen
        fun loopCommand(chip: Chip, label: String, first: Int, value: Int): String {
            val guard = "grep -qx ${chip.name} /sys/bus/i2c/devices/${chip.bus}-003c/name"
            val set = "i2cset -f -y ${chip.bus} $ADDRESS"
            val command = "$guard && for r in $(seq $first ${first + CHANNELS - 1});do $set \$r $value b;done" +
                " && $set $PWM_UPDATE 0 b; log -t ChipWakeRoot \"$label${chip.short} rc=$?\""
            check(command.length <= PServerLink.MAX_COMMAND) { "Befehl zu lang: $label" }
            return command
        }

        // Rot-Prüfung: 5 s je Phase (Wunsch Besitzer), Rot voll; danach 0x01, 0x03, 0x07 und zurück auf 0x01
        const val STEP_RED_CHECK = "redcheck"
        const val RED_HOLD_MS = 5000L
        const val RED_LEVEL = 255
        val RED_PHASES = listOf(CHANNEL_FULL, CHANNEL_ON, CHANNEL_QUARTER, CHANNEL_FULL)
        const val HOLD = "hold"
        const val MARK = "#"

        // Einzelne Register (Liste) auf value, Übernahme nur mit latch. Für die Rot-Prüfung
        fun listCommand(chip: Chip, label: String, registers: List<Int>, value: Int, latch: Boolean): String {
            val guard = "grep -qx ${chip.name} /sys/bus/i2c/devices/${chip.bus}-003c/name"
            val set = "i2cset -f -y ${chip.bus} $ADDRESS"
            val update = if (latch) " && $set $PWM_UPDATE 0 b" else ""
            val command = "$guard && for r in ${registers.joinToString(" ")};do $set \$r $value b;done$update" +
                "; log -t ChipWakeRoot \"$label${chip.short} rc=$?\""
            check(command.length <= PServerLink.MAX_COMMAND) { "Befehl zu lang: $label" }
            return command
        }

        // Stromstufe an beiden Chips setzen (mit Übernahme), nur Werte aus ALLOWED_CONTROL
        fun controlCommands(control: Int): List<String> {
            require(control in ALLOWED_CONTROL)
            return CHIPS.map { loopCommand(it, "c$control", LED_CONTROL_FIRST, control) }
        }

        // Auf eine Stufe umschalten. Wird es dunkler (weniger Strom), zuerst die Stromstufe, sonst zuerst die Helligkeit:
        // so ist der Zwischenzustand immer der dunklere, nie ein heller Blitz
        fun switchCommands(level: Level, chips: List<Chip> = CHIPS): List<String> {
            val control = chips.map { loopCommand(it, "c${level.control}", LED_CONTROL_FIRST, level.control) }
            val pwm = chips.map { loopCommand(it, "p${level.pwm}", PWM_FIRST, level.pwm) }
            return if (level.control == CHANNEL_FULL) pwm + control else control + pwm
        }

        val COMMANDS = mapOf(
            "wake" to wakeCommands(),
            "enable" to channelCommands(CHANNEL_ON, "en"),
            "quarter" to channelCommands(CHANNEL_QUARTER, "q"),
            "full" to channelCommands(CHANNEL_FULL, "f"),
        )
    }
}
