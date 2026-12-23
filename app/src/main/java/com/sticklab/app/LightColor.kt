package com.sticklab.app

import kotlin.math.abs
import kotlin.math.roundToInt

// Farb-Rechnung für die Lichteffekte (LICHT_PLAN.md). Ohne Android-Teile, darum auf dem Laptop prüfbar (LightColorTest).
// Eine Farbe ist hier immer eine Zahl 0xRRGGBB (ohne Deckkraft): Rot, Grün und Blau je 0–255, genau wie die
// Helligkeitswerte, die der LED-Chip je Kanal annimmt (8 Bit, Test L0g)
object LightColor {

    // Größter Wert eines Farbteils (8 Bit je Kanal des LED-Chips HTR3212)
    const val CHANNEL_MAX = 255

    // Schwarz = alle LEDs aus
    const val BLACK = 0x000000

    // Farbe aus Rot, Grün, Blau (je 0–255, wird begrenzt)
    fun rgb(red: Int, green: Int, blue: Int): Int =
        (clampChannel(red) shl 16) or (clampChannel(green) shl 8) or clampChannel(blue)

    fun red(color: Int): Int = (color shr 16) and CHANNEL_MAX
    fun green(color: Int): Int = (color shr 8) and CHANNEL_MAX
    fun blue(color: Int): Int = color and CHANNEL_MAX

    // Aus einer Android-Farbe mit Deckkraft (0xAARRGGBB) nur Rot, Grün, Blau nehmen
    fun fromArgb(argb: Int): Int = argb and 0xFFFFFF

    // Für Android (Anzeige in der App): voll deckend
    fun toArgb(color: Int): Int = color or (0xFF shl 24)

    // Farbton (0 bis 1 = einmal rund um den Farbkreis) bei voller Sättigung und Helligkeit.
    // 0 = Rot, 1/3 = Grün, 2/3 = Blau. Werte außerhalb 0–1 werden um den Kreis herumgeführt
    fun hue(position: Float): Int {
        val h = wrap(position) * HUE_SECTORS
        val sector = h.toInt() % HUE_SECTORS
        val rising = h - h.toInt()
        val up = (rising * CHANNEL_MAX).roundToInt()
        val down = CHANNEL_MAX - up
        return when (sector) {
            0 -> rgb(CHANNEL_MAX, up, 0)
            1 -> rgb(down, CHANNEL_MAX, 0)
            2 -> rgb(0, CHANNEL_MAX, up)
            3 -> rgb(0, down, CHANNEL_MAX)
            4 -> rgb(up, 0, CHANNEL_MAX)
            else -> rgb(CHANNEL_MAX, 0, down)
        }
    }

    // Farbe aus Farbton (0–1, wie hue) und Sättigung (0 = Weiß, 1 = volle Farbe), immer volle Helligkeit.
    // So arbeitet der Farbkreis im Farbfenster; die Helligkeit regelt der eigene Regler im Reiter
    fun hsv(position: Float, saturation: Float): Int = mix(rgb(CHANNEL_MAX, CHANNEL_MAX, CHANNEL_MAX), hue(position), saturation)

    // Farbton einer Farbe (0 bis unter 1, Rot = 0). Grau und Weiß haben keinen Farbton → 0
    fun hueOf(color: Int): Float {
        val r = red(color).toFloat()
        val g = green(color).toFloat()
        val b = blue(color).toFloat()
        val max = maxOf(r, g, b)
        val delta = max - minOf(r, g, b)
        if (delta == 0f) return 0f
        val sector = when (max) {
            r -> ((g - b) / delta).mod(HUE_SECTORS.toFloat())
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
        return wrap(sector / HUE_SECTORS)
    }

    // Sättigung einer Farbe (0 = Grau/Weiß, 1 = volle Farbe)
    fun saturationOf(color: Int): Float {
        val max = maxOf(red(color), green(color), blue(color))
        if (max == 0) return 0f
        return (max - minOf(red(color), green(color), blue(color))) / max.toFloat()
    }

    // Weicher Übergang von a nach b: amount 0 = a, 1 = b
    fun mix(a: Int, b: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        return rgb(
            lerp(red(a), red(b), t),
            lerp(green(a), green(b), t),
            lerp(blue(a), blue(b), t),
        )
    }

    // Heller oder dunkler: factor 0 = schwarz, 1 = unverändert (größer als 1 wird bei 255 gekappt)
    fun scale(color: Int, factor: Float): Int {
        val f = factor.coerceAtLeast(0f)
        return rgb(
            (red(color) * f).roundToInt(),
            (green(color) * f).roundToInt(),
            (blue(color) * f).roundToInt(),
        )
    }

    // Mittlere Farbe mehrerer LEDs (für den Weg "ganzer Stick", wenn einzelne LEDs nicht gehen)
    fun average(colors: List<Int>): Int {
        if (colors.isEmpty()) return BLACK
        return rgb(
            colors.sumOf { red(it) } / colors.size,
            colors.sumOf { green(it) } / colors.size,
            colors.sumOf { blue(it) } / colors.size,
        )
    }

    // Stelle auf einer Farbreihe, die im Kreis läuft (nach der letzten Farbe kommt wieder die erste):
    // position 0–1 läuft einmal durch alle Farben, dazwischen weich gemischt
    fun alongPalette(palette: List<Int>, position: Float): Int {
        if (palette.isEmpty()) return BLACK
        if (palette.size == 1) return palette[0]
        val scaled = wrap(position) * palette.size
        val index = scaled.toInt() % palette.size
        val next = (index + 1) % palette.size
        return mix(palette[index], palette[next], scaled - scaled.toInt())
    }

    // Zahl auf 0 bis unter 1 bringen (auch negative Zahlen, z. B. bei Drehung gegen den Uhrzeigersinn)
    fun wrap(position: Float): Float {
        val rest = position - kotlin.math.floor(position)
        return if (rest >= 1f) 0f else rest
    }

    // Wie weit liegen zwei Farben auseinander? (größter Unterschied eines Farbteils, für Prüfungen)
    fun distance(a: Int, b: Int): Int = maxOf(
        abs(red(a) - red(b)),
        abs(green(a) - green(b)),
        abs(blue(a) - blue(b)),
    )

    private fun lerp(a: Int, b: Int, t: Float): Int = (a + (b - a) * t).roundToInt()

    private fun clampChannel(value: Int): Int = value.coerceIn(0, CHANNEL_MAX)

    // Der Farbkreis in 6 Abschnitten: Rot → Gelb → Grün → Türkis → Blau → Magenta → Rot
    private const val HUE_SECTORS = 6
}
