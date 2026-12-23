package com.sticklab.app

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ---------- Karte "Updates" im Reiter Settings ----------

// Installierte Version mit Stand der Suche, Schalter für die tägliche Suche, Knopf zum Suchen bzw. zum Zeigen des Updates
@Composable
fun ColumnScope.UpdateCard(update: UpdateUi, actions: UpdateActions) {
    val state = update.state
    CardTitle(R.string.update_card_title)
    Text(
        text = stringResource(R.string.update_card_version, update.installedName, stateText(state)),
        fontSize = StickLabDimens.SubtitleSize,
        lineHeight = TEXT_LINE_HEIGHT,
        maxLines = 1,
        modifier = Modifier.padding(bottom = StickLabDimens.SmallGap).alpha(StickLabDimens.DIMMED_ALPHA),
    )
    SwitchRow(stringResource(R.string.update_auto_check), update.autoCheck, actions::onUpdateAutoChanged)
    Spacer(Modifier.weight(1f))
    if (state is UpdateState.WithRelease) {
        StickLabButton(stringResource(R.string.update_show), actions::onUpdateShow, Modifier.fillMaxWidth(), primary = true)
    } else {
        StickLabButton(
            text = stringResource(R.string.update_check_now),
            onClick = actions::onUpdateCheck,
            enabled = state != UpdateState.Checking,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun stateText(state: UpdateState): String = when (state) {
    UpdateState.NotChecked -> stringResource(R.string.update_state_not_checked)
    UpdateState.Checking -> stringResource(R.string.update_state_checking)
    UpdateState.UpToDate -> stringResource(R.string.update_state_up_to_date)
    UpdateState.CheckFailed -> stringResource(R.string.update_state_failed)
    is UpdateState.WithRelease -> stringResource(R.string.update_state_available, state.release.name)
}

// ---------- Fenster "StickLab … is available" ----------

// Je nach Stand: Angebot mit den Änderungen, Laden mit Fortschritt oder Installieren.
// Daneben tippen oder "Zurück" wirkt wie "Later" bzw. bricht das Laden ab
@Composable
fun UpdateDialog(update: UpdateUi, actions: UpdateActions) {
    val state = update.state as? UpdateState.WithRelease ?: return
    StickLabDialogFrame(onDismiss = actions::onUpdateClosed, wide = true) {
        Text(
            text = stringResource(R.string.update_dialog_title, state.release.name),
            fontSize = StickLabDimens.CardTitleSize,
            fontWeight = FontWeight.SemiBold,
        )
        when (state) {
            is UpdateState.Available -> UpdateOffer(state, update.installedName, actions)
            is UpdateState.Downloading -> UpdateDownload(state.percent, actions::onUpdateClosed)
            is UpdateState.Installing -> DialogText(R.string.update_installing)
        }
    }
}

// Angebot: installierte Version, Änderungen (scrollen, wenn sie nicht passen), ggf. Grund des letzten Fehlschlags, Knöpfe
@Composable
private fun ColumnScope.UpdateOffer(state: UpdateState.Available, installedName: String, actions: UpdateActions) {
    // "Update" hat gleich den Fokus, wie "OK" in den anderen Fenstern
    val updateFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { updateFocus.requestFocus() }
    Text(
        text = stringResource(R.string.update_dialog_installed, installedName),
        fontSize = StickLabDimens.SubtitleSize,
        lineHeight = TEXT_LINE_HEIGHT,
        modifier = Modifier.alpha(StickLabDimens.DIMMED_ALPHA),
    )
    Text(
        text = state.release.notes.ifEmpty { stringResource(R.string.update_no_notes) },
        fontSize = DIALOG_TEXT_SIZE,
        lineHeight = NOTES_LINE_HEIGHT,
        modifier = Modifier
            .padding(vertical = 10.dp)
            .heightIn(max = NOTES_MAX_HEIGHT)
            .verticalScroll(rememberScrollState())
            .alpha(NOTES_ALPHA),
    )
    Text(
        text = stringResource(state.problem ?: R.string.update_dialog_hint),
        color = if (state.problem != null) StickLabColors.Warning else Color.Unspecified,
        fontSize = StickLabDimens.HintSize,
        lineHeight = HINT_LINE_HEIGHT,
        modifier = Modifier.padding(bottom = 12.dp).alpha(if (state.problem != null) 1f else StickLabDimens.DIMMED_ALPHA),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StickLabButton(stringResource(R.string.update_skip), actions::onUpdateSkipped, Modifier.weight(SKIP_WEIGHT), dense = true)
        StickLabButton(stringResource(R.string.update_later), actions::onUpdateClosed, Modifier.weight(1f), dense = true)
        StickLabButton(
            text = stringResource(R.string.update_now),
            onClick = actions::onUpdateConfirmed,
            primary = true,
            dense = true,
            modifier = Modifier.weight(1f).focusRequester(updateFocus),
        )
    }
}

// Laden: Balken, Prozent und Abbrechen
@Composable
private fun ColumnScope.UpdateDownload(percent: Int, onCancel: () -> Unit) {
    Text(
        text = stringResource(R.string.update_downloading, percent),
        fontSize = DIALOG_TEXT_SIZE,
        lineHeight = NOTES_LINE_HEIGHT,
        modifier = Modifier.padding(vertical = 10.dp),
    )
    LinearProgressIndicator(
        progress = { percent / 100f },
        color = Color.White,
        trackColor = StickLabColors.RowFill,
        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
    )
    StickLabButton(stringResource(android.R.string.cancel), onCancel, Modifier.fillMaxWidth())
}

@Composable
private fun DialogText(@StringRes text: Int) {
    Text(stringResource(text), fontSize = DIALOG_TEXT_SIZE, lineHeight = NOTES_LINE_HEIGHT, modifier = Modifier.padding(top = 10.dp))
}

private val TEXT_LINE_HEIGHT = 17.5.sp
private val NOTES_LINE_HEIGHT = 19.sp
private val HINT_LINE_HEIGHT = 16.sp
private const val NOTES_ALPHA = 0.85f

// "Skip this version" ist der längste Text der drei Knöpfe
private const val SKIP_WEIGHT = 1.5f

// Höhe der Änderungen: Der Bildschirm ist quer rund 468 dp hoch. Rand, Titel, Hinweis und Knöpfe brauchen davon rund 190
private val NOTES_MAX_HEIGHT = 200.dp

// Aktionen ohne Wirkung, nur für die Vorschauen in Android Studio
internal object PreviewUpdateActions : UpdateActions {
    override fun onUpdateCheck() = Unit
    override fun onUpdateAutoChanged(enabled: Boolean) = Unit
    override fun onUpdateShow() = Unit
    override fun onUpdateConfirmed() = Unit
    override fun onUpdateSkipped() = Unit
    override fun onUpdateClosed() = Unit
}

// Vorschau der Karte in Android Studio (Größe der rechten Karte unten)
@Preview(widthDp = 283, heightDp = 195)
@Composable
private fun UpdateCardPreview() {
    StickLabTheme {
        SettingsCard { UpdateCard(UpdateUi().apply { installedName = "2.1-beta2" }, PreviewUpdateActions) }
    }
}
