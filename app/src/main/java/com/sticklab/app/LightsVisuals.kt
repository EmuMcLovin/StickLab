package com.sticklab.app

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// Bilder und Bausteine des Reiters Lights (Entwurf LICHT_ENTWURF.html, vom Besitzer angenommen 13.12.2026):
//   LightStage     – Live-Vorschau: zwei Sticks mit Lichtring, gerechnet vom selben LightRenderer wie die echten LEDs
//   LightModeTile  – Kachel der Grundart (Off, Color, Effect, Ambilight) mit kleinem leuchtendem Ring
//   LightChip      – kleiner Knopf (Effekt, Tasten-Blitz), wahlweise mit Ring
// Alle Bewegungen laufen über eine Uhr (rememberLightClock). Gelesen wird sie erst beim Zeichnen, so wird pro Bild nur neu
// gezeichnet und nicht die ganze Oberfläche neu aufgebaut

// Uhr der Vorschau: ms seit dem Öffnen des Reiters. Läuft nur, solange der Reiter sichtbar ist
@Composable
fun rememberLightClock(): State<Long> = produceState(0L) {
    val start = withFrameMillis { it }
    while (true) {
        value = withFrameMillis { it } - start
    }
}

// Farben der LEDs für die Vorschau
object LightPreviewColors {

    // Akku für den Effekt Battery in der Vorschau (ein üblicher Stand, nicht der echte)
    private val PREVIEW_BATTERY = LightBattery(percent = 76, charging = false)

    // Ruhiges Grau für "Off" auf der Kachel
    private const val OFF_RING = 0x2A2D35

    // Wie die echten LEDs (LightRenderer); beim Ambilight nur angedeutet, die echten Farben kommen vom Bildschirm
    fun leds(config: LightConfig, timeMs: Long, input: LightInput = LightInput(), flashes: List<ActiveFlash> = emptyList()): IntArray =
        if (config.base == LightBase.AMBILIGHT) ambilight(timeMs)
        else LightRenderer.render(config, timeMs, input, flashes, PREVIEW_BATTERY)

    // Angedeutetes Ambilight: links warme, rechts kühle Bildschirmfarben, die langsam schwanken
    fun ambilight(timeMs: Long): IntArray {
        val seconds = timeMs / 1000f
        return IntArray(LedLayout.LED_COUNT) { led ->
            if (LedLayout.isLeft(led)) LightColor.hue(0.06f + 0.035f * sin(seconds * 0.7f + led))
            else LightColor.hue(0.58f + 0.05f * sin(seconds * 0.5f + led * 0.7f))
        }
    }

    // Ring einer Kachel: die 4 LEDs eines Sticks (Reihenfolge wie LedLayout.LEFT_ANGLES_DEG: oben rechts, unten rechts,
    // unten links, oben links)
    fun tileRing(base: LightBase, config: LightConfig, timeMs: Long): IntArray = when (base) {
        LightBase.OFF -> IntArray(LedLayout.LEDS_PER_STICK) { OFF_RING }
        LightBase.STATIC -> config.staticColors.let { intArrayOf(it.right, it.right, it.left, it.left) }
        LightBase.EFFECT -> effectRing(config, config.effect, timeMs)
        LightBase.AMBILIGHT -> ambilight(timeMs).let { intArrayOf(it[4], it[5], it[2], it[3]) }
    }

    // Ring eines Effekt-Knopfs: der Effekt mit den eigenen Farben und dem Tempo des Nutzers, volle Helligkeit
    fun effectRing(config: LightConfig, effect: LightEffect, timeMs: Long): IntArray {
        val shown = config.copy(base = LightBase.EFFECT, effect = effect, brightness = LightConfig.MAX_BRIGHTNESS, reactionsOn = false)
        return LightRenderer.render(shown, timeMs, battery = PREVIEW_BATTERY).copyOfRange(0, LedLayout.LEDS_PER_STICK)
    }
}

// ---------- Live-Vorschau ----------

// Was die Vorschau zeigen soll. demo = die vorgeführte Bewegung (Seite Reactions); demoFlashColor = Farbe der Taste, die
// darin gedrückt wird (null = keine Taste mit Blitz), demoButton = ihr Name (leuchtet, wenn es A, B, X oder Y ist)
data class StageScene(val config: LightConfig, val demo: Boolean, val demoFlashColor: Int?, val demoButton: String)

// Die Vorschau links im Reiter: Sticks (Zeichnung) und darunter, was gerade läuft (summary) und was die Bewegung zeigt (legend)
@Composable
fun LightStage(
    scene: StageScene,
    clock: State<Long>,
    summary: String,
    legend: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(STAGE_CORNER)
    val textMeasurer = rememberTextMeasurer()
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(STAGE_TOP, STAGE_BOTTOM)))
            .border(1.dp, STAGE_BORDER, shape),
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().weight(1f)) {
            drawStage(scene, clock.value, textMeasurer)
        }
        StageCaption(summary, legend)
    }
}

@Composable
private fun StageCaption(summary: String, legend: String) {
    Column(modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PulsingDot()
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.lights_live_preview),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
                modifier = Modifier.alpha(0.55f),
            )
        }
        Text(
            text = summary,
            fontSize = StickLabDimens.BodySize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
        Text(
            text = legend,
            fontSize = 11.5.sp,
            lineHeight = 14.sp,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.alpha(0.7f),
        )
    }
}

// Roter Punkt vor "LIVE PREVIEW", der langsam pulsiert
@Composable
private fun PulsingDot() {
    val pulse = rememberInfiniteTransition(label = "livePulse")
    val strength by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse),
        label = "livePulseStrength",
    )
    Box(modifier = Modifier.size(6.dp).graphicsLayer { alpha = strength }.background(LIVE_RED, CircleShape))
}

// Zeichnet beide Sticks samt Trigger-Balken, Tasten und Steuerkreuz. Lage wie am Odin: linker Stick oben links,
// rechter Stick unten rechts, die Tasten A/B/X/Y darüber
private fun DrawScope.drawStage(scene: StageScene, timeMs: Long, textMeasurer: TextMeasurer) {
    val frame = if (scene.demo) LightDemo.frame(timeMs, scene.demoFlashColor) else null
    val input = frame?.input ?: LightInput()
    val leds = LightPreviewColors.leds(scene.config, timeMs, input, frame?.flashes ?: emptyList())
    val w = size.width
    val h = size.height
    val radius = min(w * STICK_RADIUS_OF_WIDTH, h * STICK_RADIUS_OF_HEIGHT)

    drawGauge(textMeasurer, "L2", Offset(w * 0.07f, h * 0.10f), w * 0.28f, input.l2, alignRight = false)
    drawGauge(textMeasurer, "R2", Offset(w * 0.65f, h * 0.10f), w * 0.28f, input.r2, alignRight = true)
    drawDpad(Offset(w * 0.30f, h * 0.81f), radius * 0.42f)
    drawFaceButtons(textMeasurer, Offset(w * 0.72f, h * 0.34f), radius * 0.37f, if (frame?.buttonDown == true) scene.demoButton else null, scene.demoFlashColor)
    drawLitStick(Offset(w * 0.30f, h * 0.40f), radius, leds.copyOfRange(0, LedLayout.LEDS_PER_STICK), 0, input.left)
    drawLitStick(Offset(w * 0.72f, h * 0.76f), radius, leds.copyOfRange(LedLayout.LEDS_PER_STICK, LedLayout.LED_COUNT), LedLayout.LEDS_PER_STICK, input.right)
}

// Ein Stick: dunkle Mulde, Lichtring (weicher Schein, scharfe Linie, helle Punkte an den LEDs) und die Kappe, die sich mit
// dem Stick bewegt und das Licht von unten milchig aufnimmt. firstLed: Nummer der ersten LED dieses Sticks (für die Winkel)
private fun DrawScope.drawLitStick(center: Offset, radius: Float, colors: IntArray, firstLed: Int, stick: LightStick) {
    val angles = FloatArray(colors.size) { LedLayout.angleRad(firstLed + it) }
    drawCircle(
        brush = Brush.radialGradient(listOf(WELL_INNER, WELL_OUTER), center = center + Offset(0f, -radius * 0.35f), radius = radius * 1.2f),
        radius = radius,
        center = center,
    )
    drawCircle(Color.White.copy(alpha = 0.07f), radius, center, style = Stroke(1.dp.toPx()))

    // Lichtring
    val ringRadius = radius * RING_RADIUS
    val ring = ringBrush(colors, angles, center)
    drawCircle(ring, ringRadius, center, alpha = 0.18f, style = Stroke(radius * 0.62f), blendMode = BlendMode.Plus)
    drawCircle(ring, ringRadius, center, alpha = 0.40f, style = Stroke(radius * 0.30f), blendMode = BlendMode.Plus)
    drawCircle(ring, ringRadius, center, alpha = 0.95f, style = Stroke(radius * 0.08f), blendMode = BlendMode.Plus)
    for (i in colors.indices) {
        val spot = center + Offset(sin(angles[i]) * ringRadius, -cos(angles[i]) * ringRadius)
        val color = composeColor(colors[i])
        drawCircle(
            brush = Brush.radialGradient(listOf(color.copy(alpha = 0.9f), color.copy(alpha = 0f)), center = spot, radius = radius * 0.36f),
            radius = radius * 0.36f,
            center = spot,
            blendMode = BlendMode.Plus,
        )
    }

    // Kappe
    val capRadius = radius * CAP_RADIUS
    val cap = center + Offset(stick.x * radius * CAP_TRAVEL, stick.y * radius * CAP_TRAVEL)
    drawCircle(Color.Black.copy(alpha = 0.55f), capRadius * 1.04f, cap + Offset(0f, radius * 0.07f))
    drawCircle(
        brush = Brush.radialGradient(listOf(CAP_LIGHT, CAP_DARK), center = cap + Offset(-capRadius * 0.35f, -capRadius * 0.45f), radius = capRadius * 1.3f),
        radius = capRadius,
        center = cap,
    )
    val glow = composeColor(LightColor.average(colors.toList()))
    drawCircle(
        brush = Brush.radialGradient(listOf(glow.copy(alpha = 0f), glow.copy(alpha = 0.4f)), center = cap, radius = capRadius),
        radius = capRadius,
        center = cap,
        blendMode = BlendMode.Plus,
    )
    drawCircle(
        brush = Brush.radialGradient(listOf(DISH_INNER, DISH_OUTER), center = cap + Offset(0f, capRadius * 0.15f), radius = capRadius * 0.72f),
        radius = capRadius * 0.72f,
        center = cap,
    )
    drawCircle(Color.White.copy(alpha = 0.14f), capRadius, cap, style = Stroke(1.dp.toPx()))
}

// Balken für L2/R2 oben: füllt sich mit dem Druck
private fun DrawScope.drawGauge(textMeasurer: TextMeasurer, label: String, topLeft: Offset, width: Float, value: Float, alignRight: Boolean) {
    val height = 5.dp.toPx()
    val corner = CornerRadius(height / 2)
    val text = textMeasurer.measure(label, LABEL_STYLE)
    val textX = if (alignRight) topLeft.x + width - text.size.width else topLeft.x
    drawText(text, color = Color.White.copy(alpha = 0.5f), topLeft = Offset(textX, topLeft.y - text.size.height - 2.dp.toPx()))
    drawRoundRect(Color.White.copy(alpha = 0.12f), topLeft, Size(width, height), corner)
    if (value <= 0f) return
    val filled = (width * value).coerceAtLeast(height)
    val start = if (alignRight) topLeft.x + width - filled else topLeft.x
    drawRoundRect(Color.White, Offset(start, topLeft.y), Size(filled, height), corner)
}

// Tasten A/B/X/Y als kleine Kreise; die gerade gedrückte (pressed = ihr Name) leuchtet in ihrer Blitz-Farbe
private fun DrawScope.drawFaceButtons(textMeasurer: TextMeasurer, center: Offset, spacing: Float, pressed: String?, flashColor: Int?) {
    val dot = spacing * 0.45f
    val buttons = listOf("Y" to Offset(0f, -spacing), "X" to Offset(-spacing, 0f), "B" to Offset(spacing, 0f), "A" to Offset(0f, spacing))
    for ((name, offset) in buttons) {
        val lit = name == pressed
        val fill = if (lit) composeColor(flashColor ?: WHITE_LIGHT) else Color.White.copy(alpha = 0.08f)
        drawCircle(fill, dot, center + offset)
        val text = textMeasurer.measure(name, LABEL_STYLE)
        drawText(
            text,
            color = if (lit) StickLabColors.InkOnLight else Color.White.copy(alpha = 0.45f),
            topLeft = center + offset - Offset(text.size.width / 2f, text.size.height / 2f),
        )
    }
}

// Steuerkreuz unter dem linken Stick, nur angedeutet
private fun DrawScope.drawDpad(center: Offset, arm: Float) {
    val thickness = arm * 0.62f
    val color = Color.White.copy(alpha = 0.08f)
    val corner = CornerRadius(thickness * 0.25f)
    drawRoundRect(color, center - Offset(thickness / 2, arm), Size(thickness, arm * 2), corner)
    drawRoundRect(color, center - Offset(arm, thickness / 2), Size(arm * 2, thickness), corner)
}

// ---------- Ring (Vorschau, Kacheln, Effekt-Knöpfe) ----------

// Farbverlauf rund um einen Stick: jede LED an ihrem Winkel, dazwischen weich gemischt
private fun ringBrush(colors: IntArray, angles: FloatArray, center: Offset): Brush {
    val stops = colors.indices.map { sweepFraction(angles[it]) to colors[it] }.sortedBy { it.first }
    val first = stops.first()
    val last = stops.last()
    // Farbe genau bei "3 Uhr" (Anfang und Ende des Verlaufs): zwischen der letzten und der ersten LED gemischt
    val gapAfterLast = 1f - last.first
    val wrap = LightColor.mix(last.second, first.second, gapAfterLast / (gapAfterLast + first.first))
    val all = listOf(0f to wrap) + stops + listOf(1f to wrap)
    return Brush.sweepGradient(*all.map { (at, color) -> at to composeColor(color) }.toTypedArray(), center = center)
}

// Compose dreht den Verlauf ab "3 Uhr" im Uhrzeigersinn, die LED-Winkel zählen ab "12 Uhr"
private fun sweepFraction(angleRad: Float): Float {
    val turns = angleRad / (2f * PI.toFloat()) - 0.25f
    return ((turns % 1f) + 1f) % 1f
}

// Kleiner leuchtender Ring (4 LEDs eines Sticks), z. B. auf einer Kachel
fun DrawScope.drawLightRing(colors: IntArray) {
    val angles = FloatArray(colors.size) { LedLayout.angleRad(it) }
    val radius = size.minDimension * 0.32f
    val width = size.minDimension * 0.16f
    val brush = ringBrush(colors, angles, center)
    drawCircle(brush, radius, center, alpha = 0.35f, style = Stroke(width * 2.2f))
    drawCircle(brush, radius, center, style = Stroke(width))
    drawCircle(RING_HOLE, radius - width / 2, center)
}

private fun composeColor(color: Int): Color = Color(LightColor.toArgb(color))

// ---------- Kacheln und Knöpfe ----------

// Kachel einer Grundart: hell, wenn gewählt; mit Fokus etwas größer und mit Ring (wie SwitchSegment)
@Composable
fun LightModeTile(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ring: DrawScope.() -> Unit,
) {
    val shape = RoundedCornerShape(TILE_CORNER)
    LightPressable(selected = selected, shape = shape, onClick = onClick, modifier = modifier.height(TILE_HEIGHT)) { ink ->
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Canvas(modifier = Modifier.size(TILE_RING_SIZE), onDraw = ring)
            Spacer(modifier = Modifier.height(3.dp))
            Text(text = text, color = ink, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

// Kleiner Knopf (Effekt, Umschalter, "Add"); ring = kleiner Ring davor, null = keiner. checkMark: zeigt "✓" wenn gewählt
// (für Umschalt-Knöpfe wie "Clockwise"), compact: niedriger (Tasten-Blitz)
@Composable
fun LightChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    ring: (DrawScope.() -> Unit)? = null,
    checkMark: Boolean = false,
    compact: Boolean = false,
) {
    val shape = RoundedCornerShape(50)
    val shown = if (checkMark && selected) "\u2713 $text" else text
    val height = if (compact) CHIP_HEIGHT_COMPACT else CHIP_HEIGHT
    LightPressable(selected = selected, shape = shape, onClick = onClick, enabled = enabled, modifier = modifier.height(height)) { ink ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(start = if (ring != null) 5.dp else 12.dp, end = 12.dp),
        ) {
            if (ring != null) Canvas(modifier = Modifier.size(CHIP_RING_SIZE), onDraw = ring)
            Text(text = shown, color = ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// Gemeinsames Verhalten von Kachel und Knopf: weiße Füllung wenn gewählt, Federn bei Fokus und Druck, Fokus-Ring.
// content bekommt die passende Schriftfarbe
@Composable
private fun LightPressable(
    selected: Boolean,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean = true,
    content: @Composable (Color) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val target = when {
        pressed -> StickLabMotion.PRESS_SCALE
        focused -> StickLabMotion.FOCUS_SCALE
        else -> 1f
    }
    val scale by animateFloatAsState(target, StickLabMotion.bouncy(), label = "lightPressableScale")
    val fill by animateColorAsState(if (selected) Color.White else StickLabColors.RowFill, label = "lightPressableFill")
    val ink by animateColorAsState(if (selected) StickLabColors.InkOnLight else StickLabColors.Ink, label = "lightPressableInk")
    val edge = if (selected) Color.White else StickLabColors.GlassBorder
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .focusRing(visible = focused, shape = shape)
            .clip(shape)
            .background(fill)
            .border(1.dp, edge, shape)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
    ) {
        content(ink)
    }
}

// ---------- Maße und Farben ----------

// Vorschau: Rundung und Farben der Fläche (etwas dunkler als die Karte, wie ein Fenster aufs Gerät)
private val STAGE_CORNER = 22.dp
private val STAGE_TOP = Color.White.copy(alpha = 0.05f)
private val STAGE_BOTTOM = Color.Black.copy(alpha = 0.35f)
private val STAGE_BORDER = Color.White.copy(alpha = 0.08f)
private val LIVE_RED = Color(0xFFFF453A)
private const val PULSE_MS = 800

// Größe eines Sticks im Verhältnis zur Vorschau (Werte aus dem Entwurf: Radius 46 bei 248 × 236)
private const val STICK_RADIUS_OF_WIDTH = 0.185f
private const val STICK_RADIUS_OF_HEIGHT = 0.19f
private const val RING_RADIUS = 0.86f     // Lichtring knapp innerhalb der Mulde
private const val CAP_RADIUS = 0.6f       // Kappe
private const val CAP_TRAVEL = 0.2f       // so weit wandert die Kappe bei voll gedrücktem Stick

// Farben von Mulde und Kappe (dunkles Grau wie die Sticks am Odin)
private val WELL_INNER = Color(0xFF1B1E26)
private val WELL_OUTER = Color(0xFF07080B)
private val CAP_LIGHT = Color(0xFF4B515E)
private val CAP_DARK = Color(0xFF1A1D24)
private val DISH_INNER = Color(0xFF14161B)
private val DISH_OUTER = Color(0xFF262A33)
private val RING_HOLE = Color(0xFF16181E)

// Gedrückte Taste ohne eigene Blitz-Farbe
private const val WHITE_LIGHT = 0xFFFFFF

// Schrift für L2/R2 und die Tasten in der Zeichnung
private val LABEL_STYLE = TextStyle(fontSize = 8.5.sp, fontWeight = FontWeight.Bold)

// Kacheln und Knöpfe
private val TILE_HEIGHT: Dp = 48.dp
private val TILE_CORNER = 18.dp
private val TILE_RING_SIZE = 24.dp
private val CHIP_HEIGHT: Dp = 32.dp
private val CHIP_HEIGHT_COMPACT: Dp = 28.dp
private val CHIP_RING_SIZE = 20.dp
private const val DISABLED_ALPHA = 0.4f
