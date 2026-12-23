package com.sticklab.app

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

// Reiter "Lights", neu nach dem Entwurf LICHT_ENTWURF.html (vom Besitzer angenommen 13.12.2026). Karte über die ganze
// Breite, ohne Scrollen (Besitzer 25.10.2026):
//   links  – Live-Vorschau (LightStage): zeigt immer, was die Sticks gerade tun; auf der Seite Reactions mit vorgeführter
//            Bewegung (LightDemo)
//   rechts – Umschalter "Background · Reactions"
//     Background – vier Kacheln Off, Color, Effect, Ambilight: immer genau eine aktiv (vorher drei eigene Schalter, das
//                  wirkte, als könnten alle gleichzeitig laufen – Helfer am Portal, 13.12.2026), darunter ihre Einstellungen
//     Reactions  – Hauptschalter, Richtungslicht, Trigger glow, Tasten-Blitze (bis 12), zwei Helligkeiten nebeneinander
// Jede Änderung gilt sofort (LightsController). Farben ändert das Farbfenster (LightColorDialog)
@Composable
fun LightsTab(
    lights: LightsUi,
    actions: LightActions,
    ambilightRunning: Boolean,
    skipPrompt: Boolean,
    lightValues: Map<LightSlider, Int>,
    onAmbilightClick: () -> Unit,
    onSkipPromptChange: (Boolean) -> Unit,
    onLightChange: (LightSlider, Int) -> Unit,
    onDefaults: () -> Unit,
) {
    val clock = rememberLightClock()
    val config = lights.config
    val shownBase = if (ambilightRunning) LightBase.AMBILIGHT else config.base
    SettingsCard(maxWidth = Dp.Unspecified, modifier = Modifier.fillMaxHeight()) {
        Row(horizontalArrangement = Arrangement.spacedBy(STAGE_GAP), modifier = Modifier.fillMaxSize()) {
            PreviewStage(config.copy(base = shownBase), lights.page, clock, Modifier.width(STAGE_WIDTH).fillMaxHeight())
            Column(modifier = Modifier.weight(1f)) {
                TopRow(lights.page, actions::onLightPage)
                Spacer(modifier = Modifier.height(TOP_GAP))
                AnimatedContent(
                    targetState = lights.page,
                    transitionSpec = { pageTransition() },
                    label = "lightPage",
                ) { page ->
                    // Sicherheitsnetz: passt eine Seite am Odin doch um ein paar dp nicht, lässt sie sich schieben statt
                    // abgeschnitten zu werden. Gebaut ist alles so, dass nichts scrollen muss (am Odin mit Foto prüfen)
                    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        when (page) {
                            LightPage.BACKGROUND -> BackgroundPage(
                                lights, shownBase, clock, actions,
                                AmbilightControls(ambilightRunning, skipPrompt, lightValues, onAmbilightClick, onSkipPromptChange, onLightChange, onDefaults),
                            )
                            LightPage.REACTIONS -> ReactionsPage(lights, actions)
                        }
                    }
                }
            }
        }
    }
}

// Was die Ambilight-Teile brauchen (kommt aus MainUiState wie seit v1.0)
private class AmbilightControls(
    val running: Boolean,
    val skipPrompt: Boolean,
    val values: Map<LightSlider, Int>,
    val onClick: () -> Unit,
    val onSkipPromptChange: (Boolean) -> Unit,
    val onChange: (LightSlider, Int) -> Unit,
    val onDefaults: () -> Unit,
)

// Seitenwechsel: neue Seite blendet ein und rutscht ein Stück hoch (wie der Entwurf)
private fun pageTransition() =
    (fadeIn(tween(PAGE_FADE_MS)) + slideInVertically(tween(PAGE_FADE_MS)) { it / PAGE_SLIDE_PART }) togetherWith fadeOut(tween(PAGE_FADE_MS / 2))

// Überschrift und Umschalter "Background · Reactions"
@Composable
private fun TopRow(page: LightPage, onSelect: (LightPage) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        CardTitle(R.string.tab_lights)
        Spacer(modifier = Modifier.weight(1f))
        SwitchBar(modifier = Modifier.width(PAGE_SWITCH_WIDTH)) {
            for (each in LightPage.entries) {
                SwitchSegment(text = stringResource(pageName(each)), selected = each == page, pending = false, onClick = { onSelect(each) })
            }
        }
    }
}

// ---------- Live-Vorschau ----------

// Vorschau mit Zeile "was läuft" und Erklärung darunter. Auf der Seite Reactions erklärt sie die vorgeführte Bewegung
@Composable
private fun PreviewStage(config: LightConfig, page: LightPage, clock: State<Long>, modifier: Modifier) {
    val demo = page == LightPage.REACTIONS && config.reactiveActive
    val demoFlash = demoFlashButton(config)
    val demoButton = demoFlash?.let { LinuxButtonNames.nameOf(it.code) } ?: "A"
    val phase by remember { derivedStateOf { LightDemo.phase(clock.value) } }
    val legend = if (page == LightPage.REACTIONS) reactionLegend(config, phase, demoButton, demoFlash != null) else backgroundLegend(config)
    LightStage(
        scene = StageScene(config, demo, demoFlash?.color, demoButton),
        clock = clock,
        summary = summaryText(config),
        legend = legend,
        modifier = modifier,
    )
}

// Taste, die die vorgeführte Bewegung drückt: A, wenn A einen Blitz hat, sonst die erste Taste mit Blitz (keine Trigger,
// die färben nach Druck statt zu blitzen)
private fun demoFlashButton(config: LightConfig): ButtonFlash? {
    val flashes = config.buttonFlashes.filterNot { LightConfig.isTriggerKey(it.code) }
    return flashes.firstOrNull { it.code == KEY_A } ?: flashes.firstOrNull()
}

// Zeile "was läuft" unter der Vorschau
@Composable
private fun summaryText(config: LightConfig): String = when (config.base) {
    LightBase.OFF -> stringResource(if (config.reactiveActive) R.string.lights_sum_off_reactions else R.string.lights_sum_off)
    LightBase.STATIC -> stringResource(
        R.string.lights_sum_with_brightness,
        stringResource(if (config.linkedColors) R.string.lights_sum_same else R.string.lights_sum_color),
        config.brightness,
    )
    LightBase.EFFECT -> stringResource(
        R.string.lights_sum_with_brightness,
        stringResource(R.string.lights_sum_effect, stringResource(effectName(config.effect)), config.speed),
        config.brightness,
    )
    LightBase.AMBILIGHT -> stringResource(R.string.lights_sum_ambilight)
}

// Erklärung auf der Seite Background: was die gewählte Grundart tut
@Composable
private fun backgroundLegend(config: LightConfig): String = stringResource(
    when (config.base) {
        LightBase.OFF -> R.string.lights_off_text
        LightBase.STATIC -> R.string.lights_color_hint
        LightBase.EFFECT -> effectDescription(config.effect)
        LightBase.AMBILIGHT -> R.string.lights_ambilight_hint
    },
)

// Erklärung auf der Seite Reactions: was die vorgeführte Bewegung gerade zeigt
@Composable
private fun reactionLegend(config: LightConfig, phase: DemoPhase, button: String, buttonHasFlash: Boolean): String {
    if (config.base == LightBase.AMBILIGHT) return stringResource(R.string.lights_reactive_needs_base)
    if (!config.reactiveActive) return stringResource(R.string.lights_demo_reactions_off)
    return when (phase) {
        DemoPhase.LEFT_STICK -> stringResource(if (config.directionLight) R.string.lights_demo_left else R.string.lights_demo_direction_off)
        DemoPhase.RIGHT_STICK -> stringResource(if (config.directionLight) R.string.lights_demo_right else R.string.lights_demo_direction_off)
        DemoPhase.BUTTON ->
            if (buttonHasFlash) stringResource(R.string.lights_demo_flash, button) else stringResource(R.string.lights_demo_flash_none)
        DemoPhase.L2 -> triggerLegend(config, LightConfig.KEY_L2, "L2")
        DemoPhase.R2 -> triggerLegend(config, LightConfig.KEY_R2, "R2")
    }
}

@Composable
private fun triggerLegend(config: LightConfig, code: Int, name: String): String = when {
    config.buttonFlashes.any { it.code == code } -> stringResource(R.string.lights_demo_trigger_color, name)
    config.triggerGlow -> stringResource(R.string.lights_demo_trigger_glow, name)
    else -> stringResource(R.string.lights_demo_trigger_off, name)
}

// ---------- Seite Background ----------

@Composable
private fun BackgroundPage(
    lights: LightsUi,
    shownBase: LightBase,
    clock: State<Long>,
    actions: LightActions,
    ambilight: AmbilightControls,
) {
    val config = lights.config
    Row(horizontalArrangement = Arrangement.spacedBy(TILE_GAP), modifier = Modifier.fillMaxWidth()) {
        for ((index, base) in LightBase.entries.withIndex()) {
            LightModeTile(
                text = stringResource(baseName(base)),
                selected = base == shownBase,
                onClick = { onBaseTile(base, ambilight, actions) },
                modifier = Modifier.weight(1f).enterStaggered(index),
            ) { drawLightRing(LightPreviewColors.tileRing(base, config, clock.value)) }
        }
    }
    Spacer(modifier = Modifier.height(PANEL_GAP))
    AnimatedContent(targetState = shownBase, transitionSpec = { pageTransition() }, label = "lightBasePanel") { base ->
        Column {
            when (base) {
                LightBase.OFF -> OffPanel(actions)
                LightBase.STATIC -> ColorPanel(config, actions)
                LightBase.EFFECT -> EffectPanel(config, clock, actions)
                LightBase.AMBILIGHT -> AmbilightPanel(ambilight)
            }
        }
    }
}

// Kachel angetippt. Ambilight startet nur die App (Android fragt nach der Bildschirmaufnahme); läuft es schon, bleibt es.
// Jede andere Kachel beendet ein laufendes Ambilight (LightApplier)
private fun onBaseTile(base: LightBase, ambilight: AmbilightControls, actions: LightActions) {
    when {
        base != LightBase.AMBILIGHT -> actions.onLightBase(base, true)
        !ambilight.running -> ambilight.onClick()
    }
}

// Off: StickLab lässt die Sticks in Ruhe; mit Reaktionen leuchten nur sie
@Composable
private fun OffPanel(actions: LightActions) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .background(StickLabColors.RowFill, RoundedCornerShape(PANEL_CORNER))
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .enterStaggered(1),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = stringResource(R.string.lights_off_title), fontSize = StickLabDimens.BodySize, fontWeight = FontWeight.SemiBold)
            Text(text = stringResource(R.string.lights_off_text), fontSize = StickLabDimens.HintSize, modifier = Modifier.alpha(StickLabDimens.DIMMED_ALPHA))
        }
        StickLabButton(text = stringResource(R.string.lights_set_up_reactions), onClick = { actions.onLightPage(LightPage.REACTIONS) }, compact = true)
    }
}

// Color: Farbe je Stick, "Same color on both sticks", Helligkeit
@Composable
private fun ColorPanel(config: LightConfig, actions: LightActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(TILE_GAP)) {
        StickColorField(R.string.lights_left_stick, config.staticColors.left, enabled = true, Modifier.weight(1f).enterStaggered(1)) {
            actions.onEditColor(ColorTarget.Stick(left = true))
        }
        StickColorField(R.string.lights_right_stick, config.staticColors.right, enabled = !config.linkedColors, Modifier.weight(1f).enterStaggered(1)) {
            actions.onEditColor(ColorTarget.Stick(left = false))
        }
    }
    Spacer(modifier = Modifier.height(StickLabDimens.SmallGap))
    SwitchRow(
        text = stringResource(R.string.lights_same_color),
        checked = config.linkedColors,
        onCheckedChange = actions::onLinkedColors,
        modifier = Modifier.enterStaggered(2),
    )
    BrightnessSlider(config.brightness, actions::onBrightness, Modifier.enterStaggered(3))
}

// Farbfeld eines Sticks: leuchtender Punkt, Name und Farbcode. Antippen öffnet das Farbfenster. Bei "Same color on both
// sticks" ist das rechte Feld blass und folgt dem linken
@Composable
private fun StickColorField(@StringRes label: Int, color: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(PANEL_CORNER)
    val swatch = Color(LightColor.toArgb(color))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .height(STICK_FIELD_HEIGHT)
            .alpha(if (enabled) 1f else LINKED_ALPHA)
            .focusRing(visible = focused, shape = shape)
            .background(StickLabColors.RowFill, shape)
            .border(1.dp, StickLabColors.GlassBorder, shape)
            .clickable(interactionSource = interaction, indication = ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(SWATCH_DOT)
                .border(3.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                .padding(3.dp)
                .background(swatch, CircleShape),
        )
        Column {
            Text(text = stringResource(label), fontSize = StickLabDimens.LabelSize, fontWeight = FontWeight.SemiBold)
            Text(
                text = if (enabled) hexText(color) else stringResource(R.string.lights_same_as_left),
                fontSize = 11.5.sp,
                modifier = Modifier.alpha(StickLabDimens.DIMMED_ALPHA),
            )
        }
    }
}

// Effect: alle Effekte auf einen Blick in zwei Reihen (vorher seitlich schiebbar – Besitzer 13.12.2026: "nicht eindeutig,
// dass man nach rechts scrollen kann"), darunter eigene Farben bzw. Richtung, Tempo und Helligkeit. Alles ohne Scrollen
@Composable
private fun EffectPanel(config: LightConfig, clock: State<Long>, actions: LightActions) {
    Column(verticalArrangement = Arrangement.spacedBy(CHIP_GAP), modifier = Modifier.enterStaggered(1)) {
        for (rowEffects in LightEffect.entries.chunked(EFFECTS_PER_ROW)) {
            Row(horizontalArrangement = Arrangement.spacedBy(CHIP_GAP)) {
                for (effect in rowEffects) {
                    LightChip(
                        text = stringResource(effectName(effect)),
                        selected = effect == config.effect,
                        onClick = { actions.onEffect(effect) },
                        ring = { drawLightRing(LightPreviewColors.effectRing(config, effect, clock.value)) },
                        modifier = Modifier.weight(1f),
                    )
                }
                // Leere Stelle in der letzten Reihe, damit alle Knöpfe gleich breit bleiben
                repeat(EFFECTS_PER_ROW - rowEffects.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }
    }
    Spacer(modifier = Modifier.height(CHIP_GAP))
    // Zeile mit fester Höhe: links eigene Farben (oder "Fixed colors"), rechts die Richtung als kleiner Umschalt-Knopf.
    // Vorher war die Richtung eine ganze Schalterzeile; die nahm die volle Breite und drückte die Farben zusammen
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TILE_GAP),
        modifier = Modifier.height(OPTIONS_ROW_HEIGHT).enterStaggered(2),
    ) {
        if (config.effect.usesPalette) PaletteRow(config.palette, actions, Modifier.weight(1f))
        else Hint(R.string.lights_fixed_colors, Modifier.weight(1f))
        if (config.effect.usesDirection) {
            LightChip(
                text = stringResource(if (config.effect == LightEffect.WAVE) R.string.lights_left_to_right else R.string.lights_clockwise),
                selected = config.clockwise,
                onClick = { actions.onClockwise(!config.clockwise) },
                checkMark = true,
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(LIGHTS_GAP), modifier = Modifier.enterStaggered(3)) {
        SettingSlider(
            label = stringResource(R.string.lights_speed),
            valueText = config.speed.toString(),
            value = config.speed.toFloat(),
            valueRange = LightConfig.MIN_SPEED.toFloat()..LightConfig.MAX_SPEED.toFloat(),
            steps = LightConfig.MAX_SPEED - LightConfig.MIN_SPEED - 1,
            onValueChange = { actions.onSpeed(it.roundToInt()) },
            modifier = Modifier.weight(1f),
        )
        BrightnessSlider(config.brightness, actions::onBrightness, Modifier.weight(1f))
    }
}

// Eigene Farben (2–6): Punkte zum Ändern, "+" für eine weitere
@Composable
private fun PaletteRow(palette: List<Int>, actions: LightActions, modifier: Modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(PALETTE_GAP), verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        Text(text = stringResource(R.string.lights_palette), fontSize = StickLabDimens.LabelSize, modifier = Modifier.alpha(StickLabDimens.DIMMED_ALPHA))
        palette.forEachIndexed { index, color ->
            ColorSwatch(color = color, onClick = { actions.onEditColor(ColorTarget.Palette(index)) }, modifier = Modifier.size(PALETTE_DOT), round = true)
        }
        if (palette.size < LightConfig.MAX_PALETTE) {
            StickLabButton(text = "+", onClick = actions::onPaletteAdd, compact = true)
        }
    }
}

// Ambilight (wie seit v1.0): "Don't ask again", "Defaults" und die sechs Regler
@Composable
private fun AmbilightPanel(ambilight: AmbilightControls) {
    // Kleine Zeile (Umschalt-Knopf statt ganzer Schalterzeile), damit die sechs Regler ohne Scrollen darunter passen
    Row(
        horizontalArrangement = Arrangement.spacedBy(TILE_GAP),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().height(OPTIONS_ROW_HEIGHT).enterStaggered(1),
    ) {
        LightChip(
            text = stringResource(R.string.skip_prompt),
            selected = ambilight.skipPrompt,
            onClick = { ambilight.onSkipPromptChange(!ambilight.skipPrompt) },
            checkMark = true,
        )
        Spacer(modifier = Modifier.weight(1f))
        StickLabButton(text = stringResource(R.string.defaults), onClick = ambilight.onDefaults, compact = true)
    }
    LightSliderGrid(ambilight.values, ambilight.onChange)
}

// Die sechs Ambilight-Regler als Spalten nebeneinander: Spalte i enthält Regler i und i + 3
@Composable
private fun LightSliderGrid(lightValues: Map<LightSlider, Int>, onLightChange: (LightSlider, Int) -> Unit) {
    val sliders = LightSlider.entries
    val columnCount = (sliders.size + SLIDER_ROWS - 1) / SLIDER_ROWS
    Row(horizontalArrangement = Arrangement.spacedBy(LIGHTS_GAP), modifier = Modifier.fillMaxWidth()) {
        for (column in 0 until columnCount) {
            Column(modifier = Modifier.weight(1f)) {
                for (row in 0 until SLIDER_ROWS) {
                    val slider = sliders.getOrNull(row * columnCount + column) ?: continue
                    AmbilightSliderRow(slider, lightValues[slider] ?: slider.min, onLightChange, Modifier.enterStaggered(2 + slider.ordinal))
                }
            }
        }
    }
}

@Composable
private fun AmbilightSliderRow(slider: LightSlider, value: Int, onLightChange: (LightSlider, Int) -> Unit, modifier: Modifier) {
    SettingSlider(
        label = stringResource(slider.label),
        valueText = "$value${slider.unit}",
        value = value.toFloat(),
        valueRange = slider.min.toFloat()..slider.max.toFloat(),
        steps = slider.max - slider.min - 1,
        onValueChange = { onLightChange(slider, it.roundToInt()) },
        modifier = modifier,
    )
}

// ---------- Seite Reactions ----------

@Composable
private fun ReactionsPage(lights: LightsUi, actions: LightActions) {
    val config = lights.config
    val hint = when {
        !lights.motorSupported -> R.string.lights_reactive_odin3_only
        config.base == LightBase.AMBILIGHT -> R.string.lights_reactive_needs_base
        else -> R.string.lights_reactive_hint
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LIGHTS_GAP)) {
        SwitchRow(
            text = stringResource(R.string.lights_page_reactions),
            checked = config.reactionsOn,
            onCheckedChange = actions::onReactionsOn,
            modifier = Modifier.weight(1f).enterStaggered(0),
        )
        Hint(hint, Modifier.weight(HINT_WEIGHT))
    }
    Spacer(modifier = Modifier.height(CHIP_GAP))
    // Bei ausgeschalteten Reaktionen bleibt alles einstellbar, nur blasser (die Einstellungen gehen nicht verloren)
    Column(modifier = Modifier.alpha(if (config.reactionsOn && config.base != LightBase.AMBILIGHT) 1f else REACTIONS_OFF_ALPHA)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(TILE_GAP), modifier = Modifier.enterStaggered(1)) {
            SwitchRow(
                text = stringResource(R.string.lights_direction),
                checked = config.directionLight,
                onCheckedChange = actions::onDirectionLight,
                modifier = Modifier.weight(DIRECTION_WEIGHT),
            )
            ColorSwatch(config.directionColor, { actions.onEditColor(ColorTarget.Direction) }, Modifier.size(PALETTE_DOT), round = true)
            SwitchRow(
                text = stringResource(R.string.lights_trigger_glow),
                checked = config.triggerGlow,
                onCheckedChange = actions::onTriggerGlow,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(CHIP_GAP))
        ButtonFlashRow(lights, actions, Modifier.enterStaggered(2))
        Row(horizontalArrangement = Arrangement.spacedBy(LIGHTS_GAP), modifier = Modifier.enterStaggered(3)) {
            BrightnessSlider(config.brightness, actions::onBrightness, Modifier.weight(1f), R.string.lights_background_brightness)
            BrightnessSlider(config.reactiveBrightness, actions::onReactiveBrightness, Modifier.weight(1f), R.string.lights_reaction_brightness)
        }
    }
}

// "Button flash": links fest die Überschrift und "+ Add" (wandert nicht mehr mit – Besitzer 13.12.2026), rechts die Tasten
// als kleine Kappen in ihrer Farbe, 6 je Reihe, bis zu 2 Reihen = 12 Tasten (Entscheidung Besitzer 13.12.2026).
// Antippen einer Taste öffnet das Farbfenster (dort auch "Remove")
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonFlashRow(lights: LightsUi, actions: LightActions, modifier: Modifier) {
    val config = lights.config
    Row(modifier = modifier.height(FLASH_AREA_HEIGHT)) {
        Column(modifier = Modifier.width(FLASH_LABEL_WIDTH)) {
            Text(text = stringResource(R.string.lights_button_flash), fontSize = StickLabDimens.LabelSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(modifier = Modifier.height(6.dp))
            LightChip(
                text = stringResource(if (lights.learning) R.string.lights_press_short else R.string.lights_add_short),
                selected = lights.learning,
                onClick = actions::onAddButton,
                enabled = !lights.learning && config.buttonFlashes.size < LightConfig.MAX_BUTTON_FLASHES,
                compact = true,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        if (config.buttonFlashes.isEmpty()) {
            Hint(R.string.lights_flash_empty, Modifier.weight(1f).padding(top = 2.dp))
            return@Row
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(CHIP_GAP),
            verticalArrangement = Arrangement.spacedBy(CHIP_GAP),
            maxItemsInEachRow = FLASH_KEYS_PER_ROW,
            modifier = Modifier.weight(1f),
        ) {
            config.buttonFlashes.forEachIndexed { index, flash ->
                FlashKey(LinuxButtonNames.nameOf(flash.code), flash.color) { actions.onEditColor(ColorTarget.Button(index)) }
            }
        }
    }
}

// Eine Taste mit Blitz als kleine Kappe: in ihrer Farbe getönt, mit Rand in ihrer Farbe und dem Namen darauf
@Composable
private fun FlashKey(name: String, color: Int, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(FLASH_KEY_CORNER)
    val tint = Color(LightColor.toArgb(color))
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(FLASH_KEY_WIDTH, FLASH_KEY_HEIGHT)
            .focusRing(visible = focused, shape = shape)
            .background(tint.copy(alpha = FLASH_KEY_TINT), shape)
            .border(1.5.dp, tint.copy(alpha = FLASH_KEY_EDGE), shape)
            .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button, onClick = onClick),
    ) {
        Text(text = name, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

// ---------- Gemeinsame Teile ----------

@Composable
private fun BrightnessSlider(
    value: Int,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    @StringRes label: Int = R.string.brightness,
) {
    SettingSlider(
        label = stringResource(label),
        valueText = "$value %",
        value = value.toFloat(),
        valueRange = LightConfig.MIN_BRIGHTNESS.toFloat()..LightConfig.MAX_BRIGHTNESS.toFloat(),
        steps = (LightConfig.MAX_BRIGHTNESS - LightConfig.MIN_BRIGHTNESS) / BRIGHTNESS_STEP - 1,
        onValueChange = { onChange(it.roundToInt()) },
        modifier = modifier,
    )
}

@Composable
private fun Hint(@StringRes text: Int, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(text),
        fontSize = StickLabDimens.HintSize,
        modifier = modifier.alpha(StickLabDimens.DIMMED_ALPHA),
    )
}

// Farbfläche zum Antippen (mit dem Steuerkreuz erreichbar, Fokus mit Ring wie die Profilfarben). round = Kreis
@Composable
fun ColorSwatch(color: Int, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, round: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = if (round) CircleShape else RoundedCornerShape(SWATCH_CORNER)
    Box(
        modifier = modifier
            .focusRing(visible = selected || focused, shape = shape)
            .background(Color(LightColor.toArgb(color)), shape)
            .border(2.dp, Color.White.copy(alpha = 0.18f), shape)
            .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button, onClick = onClick),
    )
}

// Farbcode zum Anzeigen, z. B. "#0A84FF"
private fun hexText(color: Int): String = "#%06X".format(color and 0xFFFFFF)

// Namen der Seiten, Grundarten und Effekte (Texte EN/DE)
private fun pageName(page: LightPage): Int = when (page) {
    LightPage.BACKGROUND -> R.string.lights_page_background
    LightPage.REACTIONS -> R.string.lights_page_reactions
}

private fun baseName(base: LightBase): Int = when (base) {
    LightBase.OFF -> R.string.lights_base_off
    LightBase.STATIC -> R.string.lights_base_color
    LightBase.EFFECT -> R.string.lights_base_effect
    LightBase.AMBILIGHT -> R.string.ambilight
}

fun effectName(effect: LightEffect): Int = when (effect) {
    LightEffect.RAINBOW -> R.string.lights_effect_rainbow
    LightEffect.PALETTE -> R.string.lights_effect_palette
    LightEffect.WAVE -> R.string.lights_effect_wave
    LightEffect.BREATHING -> R.string.lights_effect_breathing
    LightEffect.CHROMA -> R.string.lights_effect_chroma
    LightEffect.FIRE_ICE -> R.string.lights_effect_fire_ice
    LightEffect.BATTERY -> R.string.lights_effect_battery
}

private fun effectDescription(effect: LightEffect): Int = when (effect) {
    LightEffect.RAINBOW -> R.string.lights_about_rainbow
    LightEffect.PALETTE -> R.string.lights_about_palette
    LightEffect.WAVE -> R.string.lights_about_wave
    LightEffect.BREATHING -> R.string.lights_about_breathing
    LightEffect.CHROMA -> R.string.lights_about_chroma
    LightEffect.FIRE_ICE -> R.string.lights_about_fire_ice
    LightEffect.BATTERY -> R.string.lights_about_battery
}

// Linux-Tastennummer von A (BTN_SOUTH): die vorgeführte Bewegung drückt bevorzugt A
private const val KEY_A = 304

// Vorschau links: Breite aus dem Entwurf (248 dp bei 832 dp Bildschirm), etwas schmaler, damit rechts Platz bleibt
private val STAGE_WIDTH = 210.dp
private val STAGE_GAP = 16.dp

// Umschalter oben: breit genug für "Hintergrund · Reaktionen"
private val PAGE_SWITCH_WIDTH = 250.dp
private val TOP_GAP = 8.dp
private const val PAGE_FADE_MS = 300
private const val PAGE_SLIDE_PART = 12   // neue Seite rutscht 1/12 ihrer Höhe hoch

// Kacheln, Felder und Knöpfe
private val TILE_GAP = 8.dp
private val PANEL_GAP = 10.dp
private val PANEL_CORNER = 18.dp
private val STICK_FIELD_HEIGHT = 48.dp
private val SWATCH_DOT = 30.dp
private const val LINKED_ALPHA = 0.45f
private val CHIP_GAP = 6.dp

// Effekte: 4 je Reihe, 7 Effekte = 2 Reihen, alle auf einen Blick
private const val EFFECTS_PER_ROW = 4

// Zeile unter den Effekten bzw. über den Ambilight-Reglern: feste kleine Höhe
private val OPTIONS_ROW_HEIGHT = 34.dp

// Tasten-Blitze: links Überschrift + "Add" (fest), rechts 6 Kappen je Reihe, 2 Reihen = 12 (MAX_BUTTON_FLASHES).
// 6 × 50 dp + 5 × 6 dp = 330 dp passen in die ca. 344 dp neben der Überschrift (rechte Spalte ca. 450 dp)
private val FLASH_AREA_HEIGHT = 62.dp
private val FLASH_LABEL_WIDTH = 96.dp
private const val FLASH_KEYS_PER_ROW = 6
private val FLASH_KEY_WIDTH = 50.dp
private val FLASH_KEY_HEIGHT = 28.dp
private val FLASH_KEY_CORNER = 10.dp
private const val FLASH_KEY_TINT = 0.35f   // Füllung in der Tastenfarbe, blass genug für weiße Schrift
private const val FLASH_KEY_EDGE = 0.9f    // Rand in der Tastenfarbe, fast voll
private val PALETTE_DOT = 26.dp
private val PALETTE_GAP = 8.dp
private val SWATCH_CORNER = 12.dp

// Abstand zwischen den Teilen einer Zeile und zwischen den Regler-Spalten
private val LIGHTS_GAP = 16.dp

// Seite Reactions: Hinweis neben dem Hauptschalter etwas breiter; "Direction light" braucht mehr Platz als "Trigger glow"
private const val HINT_WEIGHT = 1.3f
private const val DIRECTION_WEIGHT = 1.25f
private const val REACTIONS_OFF_ALPHA = 0.45f

// Zwei Reihen Ambilight-Regler (eine Regler-Zeile ist ca. 78 dp hoch; drei Reihen wären zu hoch)
private const val SLIDER_ROWS = 2

// Helligkeit in 5-%-Schritten (10–100 %): fein genug, und der Regler springt nicht in 1-%-Schritten
private const val BRIGHTNESS_STEP = 5

// Vorschau in Android Studio (Größe wie der Inhalt quer auf dem Odin)
@Preview(widthDp = 716, heightDp = 325)
@Composable
private fun LightsTabPreview() {
    StickLabTheme {
        LightsTab(
            lights = LightsUi().apply { config = LightConfig(base = LightBase.EFFECT) },
            actions = PreviewLightActions,
            ambilightRunning = false,
            skipPrompt = true,
            lightValues = LightSlider.entries.associateWith { it.read() },
            onAmbilightClick = {},
            onSkipPromptChange = {},
            onLightChange = { _, _ -> },
            onDefaults = {},
        )
    }
}

// Für Vorschauen: tut nichts
internal object PreviewLightActions : LightActions {
    override fun onLightPage(page: LightPage) = Unit
    override fun onLightBase(base: LightBase, on: Boolean) = Unit
    override fun onEffect(effect: LightEffect) = Unit
    override fun onSpeed(value: Int) = Unit
    override fun onBrightness(value: Int) = Unit
    override fun onReactiveBrightness(value: Int) = Unit
    override fun onReactionsOn(on: Boolean) = Unit
    override fun onLinkedColors(on: Boolean) = Unit
    override fun onClockwise(on: Boolean) = Unit
    override fun onDirectionLight(on: Boolean) = Unit
    override fun onTriggerGlow(on: Boolean) = Unit
    override fun onPaletteAdd() = Unit
    override fun onAddButton() = Unit
    override fun onEditColor(target: ColorTarget) = Unit
    override fun onColorChosen(color: Int) = Unit
    override fun onRemoveTarget() = Unit
    override fun onColorDialogClosed() = Unit
}
