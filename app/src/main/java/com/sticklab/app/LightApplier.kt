package com.sticklab.app

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.Executors

// Wendet eine Licht-Einstellung an (LICHT_PLAN.md). Einzige Stelle dafür, benutzt vom Reiter Lights, von "Use" und der
// Kachel (ProfileSwitcher, LD4) und vom Stopp in der Benachrichtigung. Es steuert immer nur einer das Licht (LD3):
//   OFF       → Licht-Antrieb aus, Farbe von vor StickLab zurück
//   STATIC    → ohne Reaktionen: einmal über die Einstellung setzen (kein Dienst nötig); mit Reaktionen wie EFFECT
//   EFFECT    → Ambilight aus, Licht-Dienst an (der Antrieb nimmt den Licht-Motor, wenn er darf)
//   AMBILIGHT → mit Licht-Motor: Antrieb zeigt die Bildschirmfarben (seit 13.12.2026, kein Schalter "Joystick light" nötig),
//               sonst Antrieb aus. Einschalten kann nur die App (Android fragt nach der Bildschirmaufnahme)
// Läuft in einem eigenen Thread, weil Befehle an PServerBinder je 15–18 ms dauern
object LightApplier {

    private const val TAG = "LightApplier"

    // Ergebnis für die Statuszeile
    enum class Result {
        DONE,                 // angewendet
        AMBILIGHT_NEEDED,     // Grundart Ambilight, das aber nicht läuft: die App muss es starten
        SERVICE_REFUSED,      // Android hat den Licht-Dienst nicht starten lassen (z. B. aus der Kachel im Hintergrund)
        COLOR_NOT_SET,        // PServerBinder hat die feste Farbe nicht angenommen
        TILE_NOT_ON,          // Kachel "Joystick light" ist aus und ließ sich nicht einschalten: Sticks bleiben dunkel
    }

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "lightapplier") }
    private val mainHandler = Handler(Looper.getMainLooper())

    // Speichert die Einstellung sofort (danach liest jeder den neuen Stand) und wendet sie im eigenen Thread an.
    // byUser = der Nutzer hat gerade selbst ein Licht gewählt (Reiter Lights, Profil "Use" oder Profil-Kachel): Dann wird
    // die Kachel "Joystick light" eingeschaltet, falls sie aus ist. Nicht beim Wieder-Anwerfen im Hintergrund (Öffnen der
    // App, Neustart des Antriebs): Wer die Kachel ausgeschaltet hat, will dunkle Sticks (Wunsch Besitzer 14.12.2026).
    // onDone kommt im Haupt-Thread
    fun apply(context: Context, config: LightConfig, byUser: Boolean = false, onDone: (Result) -> Unit = {}) {
        val app = context.applicationContext
        LightStore(app).save(config)
        worker.execute {
            val tileOn = !byUser || !showsLight(config) || ensureLightTileOn(app)
            val result = applyNow(app, config)
            Log.i(TAG, "${config.base}/${config.effect} → $result, Kachel an: $tileOn")
            mainHandler.post { onDone(if (result == Result.DONE && !tileOn) Result.TILE_NOT_ON else result) }
        }
    }

    // Leuchtet mit dieser Einstellung überhaupt etwas? "Aus" ohne Reaktionen nicht, dann bleibt die Kachel, wie sie ist
    private fun showsLight(config: LightConfig): Boolean = config.base != LightBase.OFF || config.needsEngine

    // Kachel "Joystick light" an, falls sie aus ist: Sonst hält AYN die LED-Chips über ihre Einschalt-Pins aus und kein
    // Licht ist zu sehen (14.12.2026). Nicht lesbar = nichts tun (dann weiß die App es nicht). Ergebnis: Kachel ist an
    private fun ensureLightTileOn(context: Context): Boolean {
        val tile = SystemSettings.readText(context.contentResolver, OdinService.LIGHT_TILE_KEY) ?: return true
        if (tile == OdinService.LIGHT_TILE_ON) return true
        val accepted = OdinService.turnLightTileOn()
        Log.i(TAG, "Kachel Joystick light war '$tile', eingeschaltet: $accepted")
        return accepted
    }

    private fun applyNow(context: Context, config: LightConfig): Result {
        val store = LightStore(context)
        // Reihenfolge wichtig: "aus" mit Reaktionen braucht den Antrieb (seit 12.12.2026), darum needsEngine vor OFF
        return when {
            config.base == LightBase.AMBILIGHT -> when {
                !AmbilightService.running -> {
                    stopEngine(context)
                    Result.AMBILIGHT_NEEDED
                }
                DeviceCheck.current.usesLightMotor -> driveAmbilight(context, config)
                else -> {
                    stopEngine(context)
                    Result.DONE
                }
            }
            config.needsEngine -> startEngine(context, store, config)
            config.base == LightBase.OFF -> turnOff(context, store)
            else -> showStatic(context, store, config)
        }
    }

    // Aus: Antrieb und Ambilight anhalten, die Farbe von vor StickLab zurück und den Merker löschen
    private fun turnOff(context: Context, store: LightStore): Result {
        stopEngine(context)
        stopAmbilight(context)
        val original = store.original() ?: return Result.DONE
        if (!OdinService.putLedColors(original)) return Result.COLOR_NOT_SET
        store.forgetOriginal()
        return Result.DONE
    }

    // Feste Farbe ohne Reaktionen: einmal setzen, ganzer Stick (genügt, alle 4 LEDs haben dieselbe Farbe)
    private fun showStatic(context: Context, store: LightStore, config: LightConfig): Result {
        stopEngine(context)
        stopAmbilight(context)
        rememberOriginal(context, store)
        val frame = LightRenderer.render(config, timeMs = 0)
        return if (OdinService.putLedColors(SettingsOutput.wholeSticks(frame).toSetting())) Result.DONE else Result.COLOR_NOT_SET
    }

    private fun startEngine(context: Context, store: LightStore, config: LightConfig): Result {
        stopAmbilight(context)
        rememberOriginal(context, store)
        if (LightEngine.isRunning) {
            LightEngine.update(config)
            return Result.DONE
        }
        return if (LightEngineService.start(context)) Result.DONE else Result.SERVICE_REFUSED
    }

    // Ambilight über den Licht-Motor (Wunsch Besitzer 13.12.2026): Der Antrieb holt sich die Bildschirmfarben vom
    // AmbilightService und schreibt sie wie die Effekte direkt auf die Chips. So braucht auch das Ambilight den Schalter
    // "Joystick light" nicht mehr. Das Ambilight läuft weiter, darum hier nicht stopAmbilight wie in startEngine
    private fun driveAmbilight(context: Context, config: LightConfig): Result {
        if (LightEngine.isRunning) {
            LightEngine.update(config)
            return Result.DONE
        }
        return if (LightEngineService.start(context)) Result.DONE else Result.SERVICE_REFUSED
    }

    // Die Farbe, die vor StickLab galt, einmal merken (nur wenn noch keine gemerkt ist)
    private fun rememberOriginal(context: Context, store: LightStore) {
        store.rememberOriginalIfMissing(SystemSettings.readText(context.contentResolver, OdinService.LED_COLOR_KEY))
    }

    // Immer stoppen, nicht erst nachsehen: isRunning wird im Licht-Thread gesetzt und könnte kurz nach dem Start noch
    // false sein. Einen Dienst zu stoppen, der nicht läuft, schadet nicht
    private fun stopEngine(context: Context) {
        LightEngineService.stop(context)
    }

    // Ambilight stellt beim Beenden seine eigene Farbe von vorher zurück (AmbilightService)
    private fun stopAmbilight(context: Context) {
        if (AmbilightService.running) context.stopService(Intent(context, AmbilightService::class.java))
    }
}
