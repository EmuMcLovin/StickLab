package com.sticklab.app

import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

// Was der Bildschirm mit Updates tun kann (Karte "Updates" im Reiter Settings und das Fenster)
interface UpdateActions {
    fun onUpdateCheck()
    fun onUpdateAutoChanged(enabled: Boolean)
    fun onUpdateShow()
    fun onUpdateConfirmed()
    fun onUpdateSkipped()
    fun onUpdateClosed()
}

// Stand des Updates, wie ihn Karte und Fenster zeigen
sealed interface UpdateState {
    data object NotChecked : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data object CheckFailed : UpdateState

    // Ab hier gibt es eine neue Version
    sealed interface WithRelease : UpdateState { val release: AppRelease }

    // problem = warum es beim letzten Versuch nicht ging, null = noch kein Versuch
    data class Available(override val release: AppRelease, @get:StringRes val problem: Int? = null) : WithRelease
    data class Downloading(override val release: AppRelease, val percent: Int) : WithRelease
    data class Installing(override val release: AppRelease) : WithRelease
}

class UpdateUi {
    var state by mutableStateOf<UpdateState>(UpdateState.NotChecked)
    var autoCheck by mutableStateOf(true)
    var installedName by mutableStateOf("")
}

// Abläufe des Updates (UPDATE_PLAN): suchen → Fenster → laden → prüfen → installieren.
// Alles Langsame läuft in einem eigenen Thread, der Zustand (ui.update) ändert sich nur im Haupt-Thread.
// Ohne Internet oder bei Fehlern der automatischen Suche bleibt die App still.
// isBusy = läuft gerade etwas, das ein Update stören würde (Curve mode, Ambilight, Auto-Set; Regel 4)?
class UpdateController(
    private val context: Context,
    private val ui: MainUiState,
    private val isBusy: () -> Boolean,
) : UpdateActions {

    private val update get() = ui.update
    private val installer = UpdateInstaller(context)
    private val appPrefs = AppStorage.open(context, AppStorage.AppFile.APP)
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val apkFile = File(context.cacheDir, APK_FILE_NAME)

    // Laden abbrechen (Fenster geschlossen, App beendet). Wird auch im Arbeits-Thread gelesen
    @Volatile private var cancelled = false

    // Wartet auf die Rückkehr aus dem Android-Bildschirm "Install unknown apps"
    private var waitingForPermission = false

    // Antwort von Android auf die Installation. Bei Erfolg kommt sie nicht mehr an, weil Android die App vorher beendet
    private val resultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onInstallResult(intent)
    }

    // Beim Öffnen der App: Merker laden, Reste vom letzten Mal löschen, ggf. von selbst suchen.
    // introShown = Begrüßung schon bestätigt. Vorher geht die App nie ins Internet
    fun start(introShown: Boolean) {
        update.autoCheck = appPrefs.getBoolean(AppStorage.AppKeys.UPDATE_AUTO_CHECK, true)
        update.installedName = installedName()
        apkFile.delete()
        ContextCompat.registerReceiver(
            context, resultReceiver, IntentFilter(UpdateInstaller.RESULT_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        // Android kann die App beenden, wenn man "Install unknown apps" erlaubt. Dann hier gleich weitermachen
        val resumeAfterPermission = appPrefs.getBoolean(AppStorage.AppKeys.UPDATE_RESUME, false)
        if (resumeAfterPermission) appPrefs.edit { remove(AppStorage.AppKeys.UPDATE_RESUME) }
        val lastCheck = appPrefs.getLong(AppStorage.AppKeys.UPDATE_LAST_CHECK, 0L)
        val due = update.autoCheck && UpdateSchedule.isDue(System.currentTimeMillis(), lastCheck)
        if (introShown && (due || resumeAfterPermission)) check(byUser = resumeAfterPermission)
    }

    fun stop() {
        cancelled = true
        handler.removeCallbacksAndMessages(null)
        context.unregisterReceiver(resultReceiver)
        worker.shutdownNow()
    }

    // Zurück in der App: War man im Android-Bildschirm für die Erlaubnis, jetzt weitermachen
    fun onResume() {
        if (!waitingForPermission) return
        waitingForPermission = false
        appPrefs.edit { remove(AppStorage.AppKeys.UPDATE_RESUME) }
        val release = (update.state as? UpdateState.WithRelease)?.release ?: return
        if (installer.isAllowed()) download(release) else showProblem(release, R.string.update_problem_permission)
    }

    // ---------- Suchen ----------

    override fun onUpdateCheck() = check(byUser = true)

    override fun onUpdateAutoChanged(enabled: Boolean) {
        update.autoCheck = enabled
        appPrefs.edit { putBoolean(AppStorage.AppKeys.UPDATE_AUTO_CHECK, enabled) }
    }

    // byUser = Knopf gedrückt: dann auch Fehler und eine übersprungene Version zeigen
    private fun check(byUser: Boolean) {
        if (isWorking()) return
        update.state = UpdateState.Checking
        worker.execute {
            val result = search()
            handler.post { showCheckResult(result, byUser) }
        }
    }

    private fun isWorking(): Boolean = when (update.state) {
        is UpdateState.Checking, is UpdateState.Downloading, is UpdateState.Installing -> true
        else -> false
    }

    // Läuft im Arbeits-Thread
    private fun search(): UpdateState {
        val installed = AppVersion.parse(installedName()) ?: return UpdateState.CheckFailed
        return try {
            val release = ReleaseSelector.newestUpdate(installed, GitHubClient.loadReleases())
            if (release == null) UpdateState.UpToDate else UpdateState.Available(release)
        } catch (e: IOException) {
            Log.i(TAG, "Update-Suche ohne Ergebnis: ${e.message}")
            UpdateState.CheckFailed
        } catch (e: JSONException) {
            Log.w(TAG, "Update-Suche: Antwort nicht lesbar", e)
            UpdateState.CheckFailed
        }
    }

    // Nur eine gelungene Suche zählt für "höchstens einmal am Tag", nach einem Fehler sucht das nächste Öffnen neu
    private fun showCheckResult(result: UpdateState, byUser: Boolean) {
        update.state = if (result == UpdateState.CheckFailed && !byUser) UpdateState.NotChecked else result
        if (result == UpdateState.CheckFailed) return
        appPrefs.edit { putLong(AppStorage.AppKeys.UPDATE_LAST_CHECK, System.currentTimeMillis()) }
        val release = (result as? UpdateState.Available)?.release ?: return
        val skipped = release.name == appPrefs.getString(AppStorage.AppKeys.UPDATE_SKIPPED, null)
        // Von selbst nie über ein offenes Fenster oder ein laufendes Auto-Set springen. Die Karte in Settings zeigt es trotzdem
        val quiet = ui.dialog != MainDialog.NONE || ui.autoSet != AutoSetUi.Idle
        if (byUser || (!skipped && !quiet)) ui.dialog = MainDialog.UPDATE
    }

    // Installierte Version. Nur die Debug-App kann zum Testen eine ältere vortäuschen (UpdateBuild)
    private fun installedName(): String =
        UpdateBuild.testVersion(context) ?: context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    // ---------- Fenster ----------

    override fun onUpdateShow() {
        if (update.state is UpdateState.WithRelease) ui.dialog = MainDialog.UPDATE
    }

    override fun onUpdateSkipped() {
        val release = (update.state as? UpdateState.Available)?.release ?: return
        appPrefs.edit { putString(AppStorage.AppKeys.UPDATE_SKIPPED, release.name) }
        ui.dialog = MainDialog.NONE
    }

    // "Later", "Cancel", daneben tippen. Läuft das Laden, wird es abgebrochen
    override fun onUpdateClosed() {
        if (update.state is UpdateState.Downloading) cancelled = true
        ui.dialog = MainDialog.NONE
    }

    // Tipp auf "Update": ohne diesen Tipp wird nie etwas geladen oder installiert (Regel 4)
    override fun onUpdateConfirmed() {
        val release = (update.state as? UpdateState.Available)?.release ?: return
        when {
            isBusy() -> showProblem(release, R.string.update_problem_busy)
            installer.isAllowed() -> download(release)
            else -> askForPermission(release)
        }
    }

    // Android-Bildschirm "Install unknown apps" für StickLab öffnen. Weiter geht es in onResume bzw. start
    private fun askForPermission(release: AppRelease) {
        waitingForPermission = true
        // commit: muss gespeichert sein, bevor Android die App vielleicht beendet
        appPrefs.edit(commit = true) { putBoolean(AppStorage.AppKeys.UPDATE_RESUME, true) }
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()),
            )
        } catch (e: ActivityNotFoundException) {
            // Gerät ohne diesen Bildschirm
            Log.w(TAG, "Update: kein Bildschirm für die Erlaubnis", e)
            waitingForPermission = false
            appPrefs.edit { remove(AppStorage.AppKeys.UPDATE_RESUME) }
            showProblem(release, R.string.update_problem_permission)
        }
    }

    private fun showProblem(release: AppRelease, @StringRes problem: Int) {
        update.state = UpdateState.Available(release, problem)
    }

    // ---------- Laden und installieren ----------

    private fun download(release: AppRelease) {
        cancelled = false
        update.state = UpdateState.Downloading(release, percent = 0)
        worker.execute {
            val problem = downloadAndVerify(release)
            handler.post { onDownloadFinished(release, problem) }
        }
    }

    // Läuft im Arbeits-Thread. null = Datei geladen und geprüft, sonst der Grund
    @StringRes
    private fun downloadAndVerify(release: AppRelease): Int? {
        var shownPercent = 0
        try {
            GitHubClient.downloadApk(
                release,
                apkFile,
                onProgress = { percent ->
                    if (percent != shownPercent) {
                        shownPercent = percent
                        handler.post { showProgress(release, percent) }
                    }
                },
                isCancelled = { cancelled },
            )
        } catch (e: IOException) {
            Log.w(TAG, "Update nicht geladen: ${e.message}")
            return R.string.update_problem_download
        }
        if (installer.isGenuineUpdate(apkFile)) return null
        apkFile.delete()
        return R.string.update_problem_file
    }

    private fun showProgress(release: AppRelease, percent: Int) {
        if (!cancelled && update.state is UpdateState.Downloading) update.state = UpdateState.Downloading(release, percent)
    }

    private fun onDownloadFinished(release: AppRelease, @StringRes problem: Int?) {
        when {
            cancelled -> {
                apkFile.delete()
                update.state = UpdateState.Available(release)
            }
            problem != null -> showProblem(release, problem)
            // Seit dem Tipp kann z. B. Curve mode über die Kachel oder das Fenster daneben gestartet worden sein
            isBusy() -> showProblem(release, R.string.update_problem_busy)
            else -> install(release)
        }
    }

    private fun install(release: AppRelease) {
        update.state = UpdateState.Installing(release)
        worker.execute {
            try {
                installer.install(apkFile)
            } catch (e: IOException) {
                Log.w(TAG, "Update nicht installiert", e)
                handler.post { showProblem(release, R.string.update_problem_install) }
            }
        }
    }

    // Android fragt doch noch einmal nach → dessen Fenster zeigen. Abgelehnt oder Fehler → zurück zum Angebot
    private fun onInstallResult(intent: Intent) {
        val release = (update.state as? UpdateState.Installing)?.release ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        Log.i(TAG, "Update: Antwort von Android $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                if (question != null) context.startActivity(question) else showProblem(release, R.string.update_problem_install)
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> update.state = UpdateState.Available(release)
            else -> showProblem(release, R.string.update_problem_install)
        }
    }

    private companion object {
        const val TAG = "StickLab"
        const val APK_FILE_NAME = "StickLab-update.apk"
    }
}
