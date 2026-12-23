package com.sticklab.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Die zwei Seiten des Reiters Lights (neuer Reiter 13.12.2026, Entwurf LICHT_ENTWURF.html): Background = eine Grundart
// (Off, Color, Effect, Ambilight), Reactions = Reaktionen darüber
enum class LightPage { BACKGROUND, REACTIONS }

// Welche Farbe das Farbfenster gerade ändert
sealed interface ColorTarget {
    data class Stick(val left: Boolean) : ColorTarget
    data class Palette(val index: Int) : ColorTarget
    data object Direction : ColorTarget
    data class Button(val index: Int) : ColorTarget
}

// Zustand des Reiters Lights (ohne Ambilight-Regler, die bleiben in MainUiState wie seit v1.0)
class LightsUi {
    var page by mutableStateOf(LightPage.BACKGROUND)
    var config by mutableStateOf(LightConfig())
    var motorSupported by mutableStateOf(false)   // Odin 3 mit bekannter Firmware: einzelne LEDs und Reaktionen
    var perLed by mutableStateOf(false)           // läuft gerade über den Licht-Motor
    var learning by mutableStateOf(false)         // wartet auf einen Tastendruck für "Add button"
    var colorTarget by mutableStateOf<ColorTarget?>(null)
}

// Was man im Reiter Lights antippen kann (außer Ambilight, das bleibt in MainActions)
interface LightActions {
    fun onLightPage(page: LightPage)
    fun onLightBase(base: LightBase, on: Boolean)
    fun onEffect(effect: LightEffect)
    fun onSpeed(value: Int)
    fun onBrightness(value: Int)
    fun onReactiveBrightness(value: Int)
    fun onReactionsOn(on: Boolean)
    fun onLinkedColors(on: Boolean)
    fun onClockwise(on: Boolean)
    fun onDirectionLight(on: Boolean)
    fun onTriggerGlow(on: Boolean)
    fun onPaletteAdd()
    fun onAddButton()
    fun onEditColor(target: ColorTarget)
    fun onColorChosen(color: Int)
    fun onRemoveTarget()
    fun onColorDialogClosed()
}

// Setzt die Aktionen des Reiters Lights um. Jede Änderung gilt sofort (wie die Ambilight-Regler seit v1.0), angewendet
// wird kurz verzögert über LightApplier, damit ein gezogener Regler nicht hunderte Befehle auslöst. Läuft der
// Licht-Antrieb, bekommt er die neue Einstellung sofort (flüssig beim Ziehen)
class LightsController(
    private val context: Context,
    private val ui: MainUiState,
) : LightActions {

    private val lights get() = ui.lights
    private val handler = Handler(Looper.getMainLooper())
    private val applyLater = Runnable { applyNow() }
    private val stopLearning = Runnable { learningTimedOut() }

    // Beim Öffnen der App und beim Zurückkehren: gespeicherte Einstellung laden. Braucht sie den Licht-Antrieb und läuft der
    // nicht (App wurde neu gestartet, z. B. nach einem Update), wieder anwerfen – sonst bliebe ein Effekt einfach weg
    fun load() {
        lights.config = LightStore(context).load()
        lights.motorSupported = DeviceCheck.current.usesLightMotor
        if (lights.config.needsEngine && !LightEngine.isRunning) LightApplier.apply(context, lights.config)
        refresh()
    }

    // Anzeige "einzelne LEDs" auf den Stand des Antriebs bringen (beim Zurückkehren in die App)
    fun refresh() {
        lights.perLed = LightEngine.isRunning && LightEngine.isPerLed
    }

    // Ambilight wurde in der App ein- oder ausgeschaltet: Grundart mitziehen (der Ambilight-Dienst setzt seine Farben selbst)
    fun onAmbilightChanged(running: Boolean) {
        val base = if (running) LightBase.AMBILIGHT else LightBase.OFF
        if (lights.config.base == base) return
        if (running || lights.config.base == LightBase.AMBILIGHT) change(lights.config.copy(base = base))
    }

    // Profil angewendet (ProfileSwitcher hat schon gespeichert und angewendet): nur die Anzeige nachziehen
    fun onProfileApplied() {
        lights.config = LightStore(context).load()
        handler.postDelayed({ refresh() }, REFRESH_DELAY_MS)
    }

    override fun onLightPage(page: LightPage) {
        lights.page = page
    }

    // Grundart gewählt. Ist die Kachel "Joystick light" aus, schaltet LightApplier sie beim Anwenden ein (byUser, seit
    // 14.12.2026; vorher nur ein Hinweis – der Licht-Motor braucht die Kachel doch, sie schaltet die Chips per Pin ab)
    override fun onLightBase(base: LightBase, on: Boolean) {
        change(lights.config.copy(base = if (on) base else LightBase.OFF))
    }

    override fun onEffect(effect: LightEffect) = change(lights.config.copy(effect = effect))

    override fun onSpeed(value: Int) =
        change(lights.config.copy(speed = value.coerceIn(LightConfig.MIN_SPEED, LightConfig.MAX_SPEED)))

    override fun onBrightness(value: Int) =
        change(lights.config.copy(brightness = value.coerceIn(LightConfig.MIN_BRIGHTNESS, LightConfig.MAX_BRIGHTNESS)))

    override fun onReactiveBrightness(value: Int) =
        change(lights.config.copy(reactiveBrightness = value.coerceIn(LightConfig.MIN_BRIGHTNESS, LightConfig.MAX_BRIGHTNESS)))

    override fun onClockwise(on: Boolean) = change(lights.config.copy(clockwise = on))

    override fun onReactionsOn(on: Boolean) = change(lights.config.copy(reactionsOn = on))

    // "Same color on both sticks": beim Einschalten übernimmt der rechte Stick gleich die linke Farbe
    override fun onLinkedColors(on: Boolean) {
        val config = lights.config
        val colors = if (on) LeftRight(config.staticColors.left, config.staticColors.left) else config.staticColors
        change(config.copy(linkedColors = on, staticColors = colors))
    }

    override fun onDirectionLight(on: Boolean) = change(lights.config.copy(directionLight = on))

    override fun onTriggerGlow(on: Boolean) = change(lights.config.copy(triggerGlow = on))

    // Neue eigene Farbe: der nächste Farbton nach der letzten, damit man den Unterschied gleich sieht
    override fun onPaletteAdd() {
        val palette = lights.config.palette
        if (palette.size >= LightConfig.MAX_PALETTE) return
        change(lights.config.copy(palette = palette + PRESETS[palette.size % PRESETS.size]))
    }

    // "Add button": die nächste gedrückte Taste am Odin bekommt einen Blitz (handleLearningKey). Der Blitz selbst braucht den
    // Licht-Motor (nur er liest Tasten mit, während ein Spiel läuft) und geht nicht, solange Ambilight läuft
    override fun onAddButton() {
        val config = lights.config
        val message = when {
            !lights.motorSupported -> R.string.status_lights_needs_odin3
            config.base == LightBase.AMBILIGHT -> R.string.status_lights_needs_base
            config.buttonFlashes.size >= LightConfig.MAX_BUTTON_FLASHES -> R.string.status_lights_buttons_full
            else -> null
        }
        if (message != null) {
            ui.statusText = message
            return
        }
        lights.learning = true
        ui.statusText = R.string.status_lights_press_button
        handler.postDelayed(stopLearning, LEARN_LIMIT_MS)
    }

    // Während "Add button" wartet: Die nächste Controller-Taste gehört dem Tasten-Blitz und bedient die App nicht
    // (Besitzer 12.12.2026: sonst fingen die Tasten an, die App zu bedienen). Android liefert die Linux-Tastennummer als
    // scanCode mit, dieselbe Nummer, die der Licht-Motor im Spiel meldet. true = Taste verbraucht
    fun handleLearningKey(event: KeyEvent): Boolean {
        if (!lights.learning) return false
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return true
        if (event.scanCode <= 0) return true
        onButtonLearned(event.scanCode)
        return true
    }

    private fun onButtonLearned(code: Int) {
        handler.removeCallbacks(stopLearning)
        lights.learning = false
        val flashes = lights.config.buttonFlashes.filter { it.code != code } + ButtonFlash(code, DEFAULT_FLASH_COLOR)
        ui.statusText = R.string.status_lights_button_added
        change(lights.config.copy(buttonFlashes = flashes.take(LightConfig.MAX_BUTTON_FLASHES)))
    }

    // Keine Taste gedrückt (oder kein Motor): aufhören zu warten und die Einstellung wieder genau anwenden
    private fun learningTimedOut() {
        lights.learning = false
        ui.statusText = R.string.status_lights_no_button
        scheduleApply()
    }

    override fun onEditColor(target: ColorTarget) {
        lights.colorTarget = target
    }

    override fun onColorChosen(color: Int) {
        val config = lights.config
        val updated = when (val target = lights.colorTarget ?: return) {
            is ColorTarget.Stick -> config.copy(staticColors = stickColors(config, target.left, color))
            is ColorTarget.Palette -> config.copy(palette = config.palette.replaced(target.index, color))
            ColorTarget.Direction -> config.copy(directionColor = color)
            is ColorTarget.Button -> config.copy(
                buttonFlashes = config.buttonFlashes.replaced(target.index) { it.copy(color = color) },
            )
        }
        change(updated)
    }

    // Farbe eines Sticks; bei "Same color on both sticks" bekommen beide dieselbe
    private fun stickColors(config: LightConfig, left: Boolean, color: Int): LeftRight<Int> = when {
        config.linkedColors -> LeftRight(color, color)
        left -> config.staticColors.copy(left = color)
        else -> config.staticColors.copy(right = color)
    }

    // "Remove" im Farbfenster: eigene Farbe (mindestens 2 bleiben) bzw. Tasten-Blitz entfernen
    override fun onRemoveTarget() {
        val config = lights.config
        val updated = when (val target = lights.colorTarget) {
            is ColorTarget.Palette ->
                if (config.palette.size > LightConfig.MIN_PALETTE) config.copy(palette = config.palette.removedAt(target.index)) else null
            is ColorTarget.Button -> config.copy(buttonFlashes = config.buttonFlashes.removedAt(target.index))
            else -> null
        }
        lights.colorTarget = null
        if (updated != null) change(updated)
    }

    override fun onColorDialogClosed() {
        lights.colorTarget = null
    }

    // Neue Einstellung zeigen, dem laufenden Antrieb sofort geben und kurz danach anwenden (speichern, Dienst an/aus)
    private fun change(config: LightConfig) {
        lights.config = config
        if (LightEngine.isRunning && config.needsEngine) LightEngine.update(config)
        scheduleApply()
    }

    private fun scheduleApply() {
        handler.removeCallbacks(applyLater)
        handler.postDelayed(applyLater, APPLY_DELAY_MS)
    }

    private fun applyNow() {
        // Während des Anlernens nicht anwenden: das könnte den Antrieb anhalten, der gerade auf die Taste wartet
        if (lights.learning) return
        LightApplier.apply(context, lights.config, byUser = true) { result ->
            statusFor(result)?.let { ui.statusText = it }
            handler.postDelayed({ refresh() }, REFRESH_DELAY_MS)
        }
    }

    @StringRes
    private fun statusFor(result: LightApplier.Result): Int? = when (result) {
        LightApplier.Result.DONE -> null
        LightApplier.Result.AMBILIGHT_NEEDED -> R.string.status_lights_ambilight_needed
        LightApplier.Result.SERVICE_REFUSED -> R.string.status_lights_service_refused
        LightApplier.Result.COLOR_NOT_SET -> R.string.status_lights_color_not_set
        LightApplier.Result.TILE_NOT_ON -> R.string.status_lights_light_off
    }

    private fun <T> List<T>.replaced(index: Int, value: T): List<T> = replaced(index) { value }

    private fun <T> List<T>.replaced(index: Int, change: (T) -> T): List<T> =
        mapIndexed { i, item -> if (i == index) change(item) else item }

    private fun <T> List<T>.removedAt(index: Int): List<T> = filterIndexed { i, _ -> i != index }

    companion object {
        // So lange nach der letzten Änderung warten, bevor angewendet wird (ein Regler schickt beim Ziehen viele Werte)
        const val APPLY_DELAY_MS = 150L

        // Nach dem Anwenden kurz warten, bis der Antrieb weiß, ob er einzelne LEDs hat (Motor-Start dauert ca. 1 s)
        const val REFRESH_DELAY_MS = 1_500L

        // So lange auf einen Tastendruck für "Add button" warten
        const val LEARN_LIMIT_MS = 10_000L

        // Neuer Tasten-Blitz: Rot (Beispiel des Besitzers: Parieren = kurz Rot)
        const val DEFAULT_FLASH_COLOR = 0xFF0000

        // Die 8 fertigen Farben im Farbfenster (0xRRGGBB), auch Vorschläge für neue eigene Farben
        val PRESETS = listOf(0xFF0000, 0xFF8000, 0xFFFF00, 0x00FF00, 0x00FFFF, 0x0040FF, 0xFF00C0, 0xFFFFFF)
    }
}
