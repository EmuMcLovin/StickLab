package com.sticklab.app

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log

// Licht-Antrieb (LICHT_PLAN.md, LD3): rechnet im Takt die LED-Farben (LightRenderer) und schickt sie an einen Ausgang
// (LedOutput). Läuft in einem eigenen Thread, solange LightEngineService läuft (der hält die App im Hintergrund am Leben).
// Ein Objekt, damit Reiter, Profile und Kachel dieselbe laufende Instanz ändern können.
// Eingaben (Tasten, Sticks, Trigger) kommen nur über den Licht-Motor; ohne ihn gibt es keine Reaktionen
object LightEngine {

    private const val TAG = "LightEngine"

    // Takt: ca. 60 Bilder pro Sekunde (vorher 30; Wunsch Besitzer 13.12.2026). Der Motor schickt nur Änderungen, je Bild
    // 13 Register je Chip; über die Einstellung bremst SettingsOutput ohnehin auf höchstens 20 je Sekunde
    private const val FRAME_MS = 16L

    // Fast schwarze Farbe, die den LED-Chip eingeschaltet lässt (wakeLedChips), und wie lange AYNs Treiber dafür braucht
    // (ein Befehl dauert 15–18 ms, mit Reserve)
    private const val WAKE_COLORS = "#ff010101,#ff010101"
    private const val WAKE_SETTLE_MS = 150L

    // Ohne Motor so oft einen neuen Start versuchen (nur bei eingeschaltetem Bildschirm)
    private const val MOTOR_RETRY_MS = 15_000L

    // Akkustand für den Effekt BATTERY so oft neu lesen
    private const val BATTERY_REFRESH_MS = 10_000L

    // Linux-Achsen (linux/input-event-codes.h), wie der Odin sie meldet (sticklab_mirror.c, R145, Messung 15.10.2026)
    private const val ABS_X = 0
    private const val ABS_Y = 1
    private const val ABS_Z = 2
    private const val ABS_RZ = 5
    private const val ABS_GAS = 9    // R2
    private const val ABS_BRAKE = 10 // L2

    @Volatile
    var isRunning = false
        private set

    // true, solange einzelne LEDs über den Motor gehen (für die Anzeige im Reiter)
    @Volatile
    var isPerLed = false
        private set

    // true, solange der Antrieb die Ambilight-Farben zeigt (Grundart Ambilight, Wunsch Besitzer 13.12.2026: Ambilight über den
    // Licht-Motor, damit es wie die Effekte ohne den Schalter "Joystick light" geht). Dann schreibt AmbilightService nicht selbst
    @Volatile
    var drivesAmbilight = false
        private set

    private val handler: Handler by lazy { Handler(HandlerThread("lightengine").apply { start() }.looper) }

    // ---------- Ab hier nur im Licht-Thread benutzt ----------
    private var appContext: Context? = null
    private var config = LightConfig()
    private var output: LedOutput? = null
    private var startedAt = 0L
    private var input = LightInput()
    private val flashes = mutableListOf<ActiveFlash>()
    private var battery = LightBattery()
    private var batteryReadAt = 0L
    private var forceNext = true
    private var flashWasRunning = false
    private var motorRetryAt = 0L   // wann der Motor wieder versucht wird (0 = nicht nötig)
    private val tick = Runnable { nextFrame() }

    // Startet den Antrieb mit einer Einstellung (oder übernimmt nur die neue, wenn er schon läuft)
    fun start(context: Context, newConfig: LightConfig) {
        handler.post {
            appContext = context.applicationContext
            config = newConfig
            drivesAmbilight = newConfig.base == LightBase.AMBILIGHT
            forceNext = true
            if (isRunning) {
                if (output !is MotorOutput) motorRetryAt = 1L
                return@post
            }
            isRunning = true
            startedAt = SystemClock.uptimeMillis()
            output = openOutput(context.applicationContext)
            nextFrame()
        }
    }

    // Neue Einstellung für den laufenden Antrieb (z. B. Regler bewegt, Profil gewechselt)
    fun update(newConfig: LightConfig) {
        handler.post {
            config = newConfig
            drivesAmbilight = isRunning && newConfig.base == LightBase.AMBILIGHT
            forceNext = true
        }
    }

    // Hält an und schließt den Ausgang. Der Motor endet dann von selbst, sein Skript lässt AYNs Treiber die aktuelle
    // Farbe der Einstellung neu schreiben (LightMotor)
    fun stop() {
        handler.post {
            handler.removeCallbacks(tick)
            output?.close()
            output = null
            isRunning = false
            isPerLed = false
            drivesAmbilight = false
            motorRetryAt = 0L
            flashes.clear()
        }
    }

    // AYNs Treiber schaltet den LED-Chip ganz aus, solange die Odin-Farbe schwarz ist (Vermutung aus allen Läufen vom
    // 12.12.2026: Start bei Schwarz → Motor bekam "Transport endpoint is not connected" = Chip antwortet nicht; Start bei einer
    // Farbe → lief). Darum vor dem Motor eine fast schwarze Farbe (Stufe 1 von 255) über die Einstellung, die den Chip einschaltet.
    // Die Farbe von vor StickLab ist schon gemerkt (LightApplier) und kommt beim Ausschalten zurück
    private fun wakeLedChips(context: Context) {
        val colors = LedColors.parse(SystemSettings.readText(context.contentResolver, OdinService.LED_COLOR_KEY))
        val bothLit = colors != null && LightColor.fromArgb(colors.left) != LightColor.BLACK &&
            LightColor.fromArgb(colors.right) != LightColor.BLACK
        if (bothLit) return
        OdinService.putLedColors(WAKE_COLORS)
        SystemClock.sleep(WAKE_SETTLE_MS)
    }

    // Motor wenn möglich (einzelne LEDs, Eingaben), sonst die Systemeinstellung (ganzer Stick, keine Eingaben)
    private fun openOutput(context: Context): LedOutput {
        openMotor(context)?.let { motor ->
            isPerLed = true
            return motor
        }
        Log.i(TAG, "Ohne Licht-Motor: eine Farbe je Stick über die Einstellung")
        isPerLed = false
        motorRetryAt = SystemClock.uptimeMillis() + MOTOR_RETRY_MS
        return SettingsOutput()
    }

    // Licht-Motor starten und verbinden. null = geht nicht (Gerät nicht freigegeben, Start abgelehnt, keine Verbindung)
    private fun openMotor(context: Context): MotorOutput? {
        val socket = LightMotor.socketName(context) ?: return null
        if (!LightMotor.isSupported()) return null
        wakeLedChips(context)
        if (!LightMotor.start(context)) return null
        val link = LightMotorLink.connect(socket, motorListener)
        if (link == null) {
            LightMotor.stop()
            return null
        }
        return MotorOutput(link)
    }

    // Läuft der Antrieb ohne Motor (Motor beendet, z. B. weil der Chip im Standby abgeschaltet war – 12.12.2026, 22:14),
    // den Motor wieder versuchen: wenn fällig und der Bildschirm an ist (im Standby kostet das nur Akku). Ohne das blieb der
    // Antrieb für immer bei "eine Farbe je Stick", auch nach dem Aufwachen
    private fun retryMotorIfDue(now: Long) {
        if (output is MotorOutput || motorRetryAt == 0L || now < motorRetryAt) return
        val context = appContext ?: return
        motorRetryAt = now + MOTOR_RETRY_MS
        if (!isScreenOn(context)) return
        val motor = openMotor(context) ?: return
        Log.i(TAG, "Licht-Motor wieder verbunden")
        output?.close()
        output = motor
        isPerLed = true
        forceNext = true
    }

    private fun isScreenOn(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isInteractive ?: true

    // Bildschirm wieder an (LightEngineService) oder Einstellung geändert: fehlenden Motor gleich wieder versuchen
    fun retryMotorSoon() {
        handler.post { if (isRunning && output !is MotorOutput) motorRetryAt = 1L }
    }

    // Ein Takt: Bild rechnen und zeigen, nächsten Takt planen. Während eines Lichtblitzes nichts schicken
    private fun nextFrame() {
        if (!isRunning) return
        val now = SystemClock.uptimeMillis()
        val flashRunning = LightFlash.isRunning
        if (flashWasRunning && !flashRunning) forceNext = true
        flashWasRunning = flashRunning
        retryMotorIfDue(now)
        if (!flashRunning) showFrame(now)
        handler.postDelayed(tick, FRAME_MS)
    }

    // Zeit im Effekt = seit dem Start des Antriebs (so rechnen auch die Tasten-Blitze ihren Anfang)
    private fun showFrame(now: Long) {
        val ambilight = config.base == LightBase.AMBILIGHT
        if (ambilight && !AmbilightService.running) {
            endAmbilight()
            return
        }
        refreshBattery(now)
        val effectTime = now - startedAt
        flashes.removeAll { effectTime - it.startMs >= LightRenderer.FLASH_TOTAL_MS }
        val frame = if (ambilight) ambilightFrame() ?: return else LightRenderer.render(config, effectTime, input, flashes, battery)
        val shown = output?.show(frame, forceNext, balanced = !ambilight) ?: false
        forceNext = false
        if (!shown) fallBackToSettings()
    }

    // Ambilight-Farben (je Stick eine, vom Bildschirm) auf alle LEDs des Sticks. null = noch keine Farbe da
    private fun ambilightFrame(): IntArray? {
        val colors = AmbilightService.shownColors ?: return null
        return IntArray(LedLayout.LED_COUNT) { led -> if (LedLayout.isLeft(led)) colors.left else colors.right }
    }

    // Ambilight ist zu Ende, die App hat es aber nicht mitbekommen (z. B. beendet über die Benachrichtigung, App geschlossen):
    // Antrieb beenden, sonst bliebe die letzte Bildschirmfarbe auf den Sticks statt der Farbe von vorher
    private fun endAmbilight() {
        if (!drivesAmbilight) return
        drivesAmbilight = false
        Log.i(TAG, "Ambilight zu Ende, Antrieb hält an")
        appContext?.let { LightEngineService.stop(it) }
    }

    // Motor weg (abgestürzt oder Not-Aus): mit der Einstellung weitermachen, damit das Licht nicht einfach stehen bleibt
    private fun fallBackToSettings() {
        Log.w(TAG, "Ausgang verloren, weiter über die Einstellung")
        output?.close()
        output = SettingsOutput()
        isPerLed = false
        forceNext = true
        motorRetryAt = SystemClock.uptimeMillis() + MOTOR_RETRY_MS
    }

    private fun refreshBattery(now: Long) {
        val showsBattery = config.base == LightBase.EFFECT && config.effect == LightEffect.BATTERY
        val readRecently = batteryReadAt != 0L && now - batteryReadAt < BATTERY_REFRESH_MS
        if (!showsBattery || readRecently) return
        batteryReadAt = now
        val status = appContext?.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        if (level >= 0 && scale > 0) battery = LightBattery(level * 100 / scale, plugged)
    }

    // Meldungen des Motors (kommen im Lese-Thread an, werden im Licht-Thread verarbeitet)
    private val motorListener = object : LightMotorLink.Listener {
        override fun onKey(code: Int, pressed: Boolean) {
            if (!pressed) return
            handler.post { onKeyPressed(code) }
        }

        override fun onAxis(code: Int, value: Float) {
            handler.post { input = withAxis(input, code, value) }
        }

        override fun onClosed() {
            handler.post { if (isRunning && output is MotorOutput) fallBackToSettings() }
        }
    }

    // Taste gedrückt (vom Motor gemeldet): Blitz, wenn ihr einer zugeordnet ist
    private fun onKeyPressed(code: Int) {
        // Trigger mit Farbe blitzen nicht, sie färben je nach Druck (LightRenderer.applyTriggerColors)
        if (LightConfig.isTriggerKey(code)) return
        val binding = config.buttonFlashes.firstOrNull { it.code == code } ?: return
        if (config.reactiveActive) flashes += ActiveFlash(binding.color, SystemClock.uptimeMillis() - startedAt)
    }

    // Eine gemeldete Achse in die Eingaben übernehmen (unbekannte Achsen, z. B. Steuerkreuz, ändern nichts)
    fun withAxis(current: LightInput, code: Int, value: Float): LightInput = when (code) {
        ABS_X -> current.copy(left = current.left.copy(x = value))
        ABS_Y -> current.copy(left = current.left.copy(y = value))
        ABS_Z -> current.copy(right = current.right.copy(x = value))
        ABS_RZ -> current.copy(right = current.right.copy(y = value))
        ABS_BRAKE -> current.copy(l2 = value)
        ABS_GAS -> current.copy(r2 = value)
        else -> current
    }
}
