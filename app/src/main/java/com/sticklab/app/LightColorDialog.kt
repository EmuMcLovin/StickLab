package com.sticklab.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

// Farbfenster des Reiters Lights (W2, W3, W4, W6). Seit dem Test vom 12.12.2026 mit Farbkreis (Besitzer: 12 Felder waren
// zu wenig, Vorbild das Prinzip des AYN-Menüs "Joystick light"): Winkel = Farbton, Abstand zur Mitte = Sättigung.
// Bedienung mit Touch (tippen, ziehen) oder mit dem Steuerkreuz, wenn der Kreis gewählt ist (links/rechts Farbton,
// hoch/runter Sättigung). Daneben 8 fertige Farben und Regler für Farbton und Sättigung. Jede Wahl gilt sofort.
// "Remove" nur bei eigenen Farben (wenn mehr als 2) und Tasten-Blitzen
@Composable
fun LightColorDialog(
    target: ColorTarget,
    config: LightConfig,
    onChoose: (Int) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val current = currentColor(target, config)
    val hue = LightColor.hueOf(current)
    val saturation = LightColor.saturationOf(current)
    StickLabDialogFrame(onDismiss = onDismiss, wide = true) {
        Text(text = stringResource(titleOf(target)), fontSize = StickLabDimens.CardTitleSize, fontWeight = FontWeight.SemiBold)
        Spacer(modifier = Modifier.height(StickLabDimens.SmallGap))
        Row(horizontalArrangement = Arrangement.spacedBy(WHEEL_GAP), verticalAlignment = Alignment.CenterVertically) {
            ColorWheel(hue, saturation, onPick = { h, s -> onChoose(LightColor.hsv(h, s)) })
            Column(modifier = Modifier.weight(1f)) {
                PresetRow(current, onChoose)
                Spacer(modifier = Modifier.height(StickLabDimens.SectionGap))
                SettingSlider(
                    label = stringResource(R.string.lights_hue),
                    valueText = "${(hue * FULL_CIRCLE_DEGREES).roundToInt()}°",
                    value = hue * FULL_CIRCLE_DEGREES,
                    valueRange = 0f..HUE_MAX_DEGREES,
                    steps = 0,
                    onValueChange = { onChoose(LightColor.hsv(it / FULL_CIRCLE_DEGREES, saturation)) },
                )
                SettingSlider(
                    label = stringResource(R.string.lights_saturation),
                    valueText = "${(saturation * PERCENT).roundToInt()} %",
                    value = saturation,
                    valueRange = 0f..1f,
                    steps = 0,
                    onValueChange = { onChoose(LightColor.hsv(hue, it)) },
                )
                Spacer(modifier = Modifier.height(StickLabDimens.SmallGap))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    if (canRemove(target, config)) {
                        StickLabButton(text = stringResource(R.string.lights_remove), onClick = onRemove, modifier = Modifier.weight(1f))
                    }
                    StickLabButton(
                        text = stringResource(R.string.profile_close),
                        onClick = onDismiss,
                        primary = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

// Farbkreis: Farbton läuft im Uhrzeigersinn ab oben (Rot oben), zur Mitte hin weißer. Ring = gewählte Farbe
@Composable
private fun ColorWheel(hue: Float, saturation: Float, onPick: (Float, Float) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val latestHue by rememberUpdatedState(hue)
    val latestSaturation by rememberUpdatedState(saturation)
    val pick by rememberUpdatedState(onPick)
    Canvas(
        modifier = Modifier
            .size(WHEEL_SIZE)
            .focusRing(visible = focused, shape = CircleShape, gap = 4.dp)
            .focusable(interactionSource = interaction)
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionRight -> pick(LightColor.wrap(latestHue + HUE_KEY_STEP), latestSaturation)
                    Key.DirectionLeft -> pick(LightColor.wrap(latestHue - HUE_KEY_STEP), latestSaturation)
                    Key.DirectionUp -> pick(latestHue, (latestSaturation + SATURATION_KEY_STEP).coerceAtMost(1f))
                    Key.DirectionDown -> pick(latestHue, (latestSaturation - SATURATION_KEY_STEP).coerceAtLeast(0f))
                    else -> return@onKeyEvent false
                }
                true
            }
            .pointerInput(Unit) { detectTapGestures { position -> pickAt(position, size, pick) } }
            .pointerInput(Unit) { detectDragGestures { change, _ -> pickAt(change.position, size, pick) } },
    ) {
        val radius = size.minDimension / 2
        // sweepGradient beginnt rechts (3 Uhr); um 90° zurückgedreht beginnt Rot oben, wie bei hueOf/hsv
        rotate(degrees = -QUARTER_TURN_DEGREES) {
            drawCircle(brush = Brush.sweepGradient(HUE_STOPS, center), radius = radius)
        }
        drawCircle(brush = Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), center, radius), radius = radius)
        val angle = hue * 2 * PI
        val marker = Offset(
            center.x + (sin(angle) * saturation * radius).toFloat(),
            center.y - (cos(angle) * saturation * radius).toFloat(),
        )
        drawCircle(color = Color(LightColor.toArgb(LightColor.hsv(hue, saturation))), radius = MARKER_RADIUS.toPx(), center = marker)
        drawCircle(color = Color.White, radius = MARKER_RADIUS.toPx(), center = marker, style = Stroke(width = MARKER_STROKE.toPx()))
        drawCircle(color = Color.Black.copy(alpha = 0.5f), radius = MARKER_RADIUS.toPx() + MARKER_STROKE.toPx(), center = marker, style = Stroke(width = 1.dp.toPx()))
    }
}

// Punkt im Kreis → Farbton (Winkel im Uhrzeigersinn ab oben) und Sättigung (Abstand zur Mitte, außen = 1)
private fun pickAt(position: Offset, size: IntSize, onPick: (Float, Float) -> Unit) {
    val radius = minOf(size.width, size.height) / 2f
    val dx = position.x - size.width / 2f
    val dy = position.y - size.height / 2f
    val hue = LightColor.wrap((atan2(dx, -dy) / (2 * PI)).toFloat())
    val saturation = (hypot(dx, dy) / radius).coerceIn(0f, 1f)
    onPick(hue, saturation)
}

// Eine Reihe fertiger Farben (schnell wählen, auch mit dem Steuerkreuz)
@Composable
private fun PresetRow(current: Int, onChoose: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(PRESET_GAP)) {
        for (color in LightsController.PRESETS) {
            ColorSwatch(color = color, onClick = { onChoose(color) }, selected = color == current, modifier = Modifier.size(PRESET_SIZE))
        }
    }
}

// Die Farbe, die gerade geändert wird
private fun currentColor(target: ColorTarget, config: LightConfig): Int = when (target) {
    is ColorTarget.Stick -> if (target.left) config.staticColors.left else config.staticColors.right
    is ColorTarget.Palette -> config.palette.getOrElse(target.index) { LightColor.BLACK }
    ColorTarget.Direction -> config.directionColor
    is ColorTarget.Button -> config.buttonFlashes.getOrNull(target.index)?.color ?: LightColor.BLACK
}

private fun canRemove(target: ColorTarget, config: LightConfig): Boolean = when (target) {
    is ColorTarget.Palette -> config.palette.size > LightConfig.MIN_PALETTE
    is ColorTarget.Button -> true
    else -> false
}

private fun titleOf(target: ColorTarget): Int = when (target) {
    is ColorTarget.Stick -> if (target.left) R.string.lights_left_stick else R.string.lights_right_stick
    is ColorTarget.Palette -> R.string.lights_palette
    ColorTarget.Direction -> R.string.lights_direction
    is ColorTarget.Button -> R.string.lights_button_flash
}

// Farbkreis: 12 Stützfarben rund um den Kreis (und wieder Rot am Ende), damit der Verlauf gleichmäßig ist
private val HUE_STOPS = List(HUE_STOP_COUNT + 1) { Color(LightColor.toArgb(LightColor.hue(it / HUE_STOP_COUNT.toFloat()))) }
private const val HUE_STOP_COUNT = 12

// Größe des Kreises: passt neben Regler und Farbreihe ins breite Fenster (quer auf dem Odin)
private val WHEEL_SIZE = 210.dp
private val WHEEL_GAP = 24.dp
private val MARKER_RADIUS = 11.dp
private val MARKER_STROKE = 3.dp

// Steuerkreuz am Kreis: 1/72 Runde (5°) bzw. 5 % Sättigung je Druck
private const val HUE_KEY_STEP = 1f / 72f
private const val SATURATION_KEY_STEP = 0.05f

private val PRESET_SIZE = 34.dp
private val PRESET_GAP = 8.dp

private const val QUARTER_TURN_DEGREES = 90f
private const val FULL_CIRCLE_DEGREES = 360f
private const val HUE_MAX_DEGREES = 359f
private const val PERCENT = 100f
