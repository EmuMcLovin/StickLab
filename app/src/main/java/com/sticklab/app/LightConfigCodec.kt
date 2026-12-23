package com.sticklab.app

// Wandelt eine Licht-Einstellung in eine Textzeile um und zurück, z. B.
// "v=1;base=EFFECT;effect=RAINBOW;left=0a84ff;right=ff2d95;palette=ff2d95,ff9f0a;speed=5;bright=100;cw=1;…".
// Eine Zeile, damit sie als ein Wert in die App-Einstellungen und ins Profil passt (wie CustomCurve.encode).
// Ohne Android-Teile, darum auf dem Laptop prüfbar (LightConfigCodecTest).
// Beim Zurücklesen wird jeder Wert geprüft: fehlt er oder ist er kaputt, gilt der Standardwert,
// Zahlen werden auf den erlaubten Bereich begrenzt (wie ProfileCodec)
object LightConfigCodec {

    // Version des Formats. Erhöhen, wenn sich die Bedeutung eines Schlüssels ändert
    private const val VERSION = 1

    // Schlüsselnamen. Nie umbenennen, sonst findet eine neue App-Version alte Einstellungen nicht mehr
    private const val KEY_VERSION = "v"
    private const val KEY_BASE = "base"
    private const val KEY_EFFECT = "effect"
    private const val KEY_LEFT = "left"
    private const val KEY_RIGHT = "right"
    private const val KEY_PALETTE = "palette"
    private const val KEY_SPEED = "speed"
    private const val KEY_BRIGHTNESS = "bright"
    private const val KEY_REACTIVE_BRIGHTNESS = "reactBright"
    private const val KEY_CLOCKWISE = "cw"
    private const val KEY_DIRECTION = "dir"
    private const val KEY_DIRECTION_COLOR = "dirColor"
    private const val KEY_TRIGGER_GLOW = "trigGlow"
    private const val KEY_BUTTONS = "buttons"
    private const val KEY_REACTIONS_ON = "react"
    private const val KEY_LINKED_COLORS = "linked"

    // Trennzeichen: zwischen Feldern, Schlüssel/Wert, Listeneinträgen, Taste/Farbe
    private const val FIELD = ";"
    private const val ASSIGN = "="
    private const val ITEM = ","
    private const val PAIR = ":"

    // Längster Text, der überhaupt gelesen wird (Schutz gegen kaputte Dateien; eine volle Einstellung hat ca. 250 Zeichen)
    private const val MAX_TEXT = 1000

    // Linux-Tastennummern liegen unter KEY_MAX = 0x2ff (linux/input-event-codes.h)
    private const val MAX_KEY_CODE = 0x2ff

    // Einstellung → Textzeile
    fun encode(config: LightConfig): String = listOf(
        KEY_VERSION to VERSION.toString(),
        KEY_BASE to config.base.name,
        KEY_EFFECT to config.effect.name,
        KEY_LEFT to hex(config.staticColors.left),
        KEY_RIGHT to hex(config.staticColors.right),
        KEY_PALETTE to config.palette.joinToString(ITEM) { hex(it) },
        KEY_SPEED to config.speed.toString(),
        KEY_BRIGHTNESS to config.brightness.toString(),
        KEY_REACTIVE_BRIGHTNESS to config.reactiveBrightness.toString(),
        KEY_CLOCKWISE to flag(config.clockwise),
        KEY_REACTIONS_ON to flag(config.reactionsOn),
        KEY_LINKED_COLORS to flag(config.linkedColors),
        KEY_DIRECTION to flag(config.directionLight),
        KEY_DIRECTION_COLOR to hex(config.directionColor),
        KEY_TRIGGER_GLOW to flag(config.triggerGlow),
        KEY_BUTTONS to config.buttonFlashes.joinToString(ITEM) { "${it.code}$PAIR${hex(it.color)}" },
    ).joinToString(FIELD) { (key, value) -> "$key$ASSIGN$value" }

    // Textzeile → Einstellung. null oder unlesbar = Standard (StickLab steuert das Licht nicht)
    fun decode(text: String?): LightConfig {
        if (text == null || text.length > MAX_TEXT) return LightConfig()
        val fields = parseFields(text)
        val defaults = LightConfig()
        return LightConfig(
            base = enumOf(fields[KEY_BASE], defaults.base),
            staticColors = LeftRight(
                color(fields[KEY_LEFT]) ?: defaults.staticColors.left,
                color(fields[KEY_RIGHT]) ?: defaults.staticColors.right,
            ),
            effect = enumOf(fields[KEY_EFFECT], defaults.effect),
            palette = palette(fields[KEY_PALETTE]) ?: defaults.palette,
            speed = number(fields[KEY_SPEED], LightConfig.MIN_SPEED, LightConfig.MAX_SPEED) ?: defaults.speed,
            brightness = number(fields[KEY_BRIGHTNESS], LightConfig.MIN_BRIGHTNESS, LightConfig.MAX_BRIGHTNESS)
                ?: defaults.brightness,
            reactiveBrightness = number(fields[KEY_REACTIVE_BRIGHTNESS], LightConfig.MIN_BRIGHTNESS, LightConfig.MAX_BRIGHTNESS)
                ?: defaults.reactiveBrightness,
            clockwise = flagOf(fields[KEY_CLOCKWISE]) ?: defaults.clockwise,
            reactionsOn = flagOf(fields[KEY_REACTIONS_ON]) ?: defaults.reactionsOn,
            linkedColors = flagOf(fields[KEY_LINKED_COLORS]) ?: defaults.linkedColors,
            directionLight = flagOf(fields[KEY_DIRECTION]) ?: defaults.directionLight,
            directionColor = color(fields[KEY_DIRECTION_COLOR]) ?: defaults.directionColor,
            triggerGlow = flagOf(fields[KEY_TRIGGER_GLOW]) ?: defaults.triggerGlow,
            buttonFlashes = buttons(fields[KEY_BUTTONS]),
        )
    }

    // "a=1;b=2" → {a: 1, b: 2}. Felder ohne "=" werden übersprungen
    private fun parseFields(text: String): Map<String, String> = text.split(FIELD)
        .mapNotNull { field ->
            val at = field.indexOf(ASSIGN)
            if (at <= 0) null else field.substring(0, at) to field.substring(at + 1)
        }
        .toMap()

    // Farbe als 6 Hex-Ziffern "rrggbb"
    private fun hex(color: Int): String = "%06x".format(color and 0xFFFFFF)

    private fun color(text: String?): Int? {
        if (text == null || !HEX_COLOR.matches(text)) return null
        return text.toInt(16)
    }

    // Eigene Farben: 2–6 gültige Farben, sonst Standard (null)
    private fun palette(text: String?): List<Int>? {
        val colors = text?.split(ITEM)?.map { color(it) ?: return null } ?: return null
        return colors.takeIf { it.size in LightConfig.MIN_PALETTE..LightConfig.MAX_PALETTE }
    }

    // Tasten-Blitze: kaputte Einträge und doppelte Tasten fallen weg, höchstens MAX_BUTTON_FLASHES
    private fun buttons(text: String?): List<ButtonFlash> {
        if (text.isNullOrEmpty()) return emptyList()
        return text.split(ITEM)
            .mapNotNull { item ->
                val parts = item.split(PAIR)
                val code = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it in 1..MAX_KEY_CODE }
                val color = color(parts.getOrNull(1))
                if (parts.size != 2 || code == null || color == null) null else ButtonFlash(code, color)
            }
            .distinctBy { it.code }
            .take(LightConfig.MAX_BUTTON_FLASHES)
    }

    // Ganze Zahl im Bereich, sonst null (wird zum Standardwert)
    private fun number(text: String?, min: Int, max: Int): Int? = text?.toIntOrNull()?.takeIf { it in min..max }

    private fun flag(value: Boolean): String = if (value) "1" else "0"

    private fun flagOf(text: String?): Boolean? = when (text) {
        "1" -> true
        "0" -> false
        else -> null
    }

    private inline fun <reified E : Enum<E>> enumOf(text: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == text } ?: default

    private val HEX_COLOR = Regex("[0-9a-fA-F]{6}")
}
