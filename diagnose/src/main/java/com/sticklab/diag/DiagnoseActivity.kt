package com.sticklab.diag

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

// Der einzige Bildschirm: links Knöpfe und Status, rechts der Bericht, damit der Helfer ihn vor dem Senden liest.
// Gebaut nur mit Android-Bausteinen (keine Bibliothek), bedienbar per Touch und Steuerkreuz
class DiagnoseActivity : Activity() {

    private lateinit var reportView: TextView
    private lateinit var statusView: TextView
    private lateinit var recordButton: Button
    private lateinit var idleButtons: List<Button>

    private val handler = Handler(Looper.getMainLooper())
    private val countdown = Runnable { onCountdownTick() }

    // Bericht: Geräteteil (beim Start und nach dem Aufruf-Test gelesen), Aufruf-Test und Mitschnitt
    private var deviceSections: List<ReportSection>? = null
    private var serviceTestSection = ServiceCallCheck.NOT_RUN
    private var lightReadSection: ReportSection? = null
    private var lightSection = LIGHT_NOT_RUN
    private var recordingSection = StickRecorder.NOT_RECORDED
    private var reportText: String? = null

    // Mitschnitt läuft, solange recorder nicht null ist
    private var recorder: StickRecorder? = null
    private var secondsLeft = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildLayout())
        collectDeviceReport()
    }

    // Geht die App in den Hintergrund, endet der Mitschnitt mit dem, was bis dahin da ist
    override fun onPause() {
        super.onPause()
        finishRecording()
    }

    // ---------- Bericht ----------

    // Gerät im Hintergrund auslesen (Dienstsuche kann kurz dauern), dann anzeigen und Knöpfe freigeben
    private fun collectDeviceReport() {
        Thread {
            val sections = DeviceReport(applicationContext).sections()
            val lightRead = LightCheck(applicationContext).readOnlySection()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                deviceSections = sections
                lightReadSection = lightRead
                showReport()
                statusView.setText(R.string.ready)
                recordButton.isEnabled = true
                setIdleButtonsEnabled(true)
            }
        }.start()
    }

    private fun showReport() {
        val sections = deviceSections ?: return
        val light = listOfNotNull(lightReadSection, lightSection)
        reportText = ReportText.format(reportHeader(), sections + serviceTestSection + light + recordingSection).also { reportView.text = it }
    }

    private fun reportHeader(): List<String> = listOf(
        "StickLab Diagnose ${appVersion()}, report format ${ReportText.FORMAT_VERSION}",
        "created ${LocalDateTime.now().format(HEADER_TIME)}",
        if (lightSection === LIGHT_NOT_RUN) {
            "this app wrote no system settings. No serial numbers, accounts or app lists."
        } else {
            "the light check changed the joystick light color for a moment and set it back. No serial numbers, accounts or app lists."
        },
    )

    @Suppress("DEPRECATION") // Die neue Form mit PackageInfoFlags gibt es erst ab Android 13
    private fun appVersion(): String = packageManager.getPackageInfo(packageName, 0).versionName ?: "?"

    private fun saveReport() {
        val text = reportText ?: return
        val fileName = ReportFileName.create(Build.MODEL, LocalDateTime.now())
        val saved = ReportExport.saveToDownloads(this, fileName, text)
        statusView.text = if (saved) getString(R.string.saved, fileName) else getString(R.string.save_failed)
    }

    private fun shareReport() {
        val text = reportText ?: return
        startActivity(Intent.createChooser(ReportExport.shareIntent(text), getString(R.string.share_title)))
    }

    // ---------- Aufruf-Test beim AYN-Dienst (Stufe B1) ----------

    // Der Test ändert Werte für einen Augenblick. Das soll der Helfer wissen und selbst zustimmen
    private fun askBeforeServiceTest() {
        AlertDialog.Builder(this)
            .setTitle(R.string.service_test)
            .setMessage(R.string.service_test_question)
            .setPositiveButton(R.string.service_test_start) { _, _ -> runServiceTest() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // Test im Hintergrund, danach das Gerät neu auslesen: So passen Einstellungen und Testergebnis im Bericht zusammen
    private fun runServiceTest() {
        recordButton.isEnabled = false
        setIdleButtonsEnabled(false)
        statusView.setText(R.string.service_test_running)
        Thread {
            val result = MappingServiceClient(applicationContext).runServiceTest()
            val sections = DeviceReport(applicationContext).sections()
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                serviceTestSection = result
                deviceSections = sections
                showReport()
                recordButton.isEnabled = true
                setIdleButtonsEnabled(true)
                showServiceTestResult(getString(R.string.service_test_done, ServiceCallCheck.resultOf(result)))
            }
        }.start()
    }

    // Ergebnis auch als Fenster: Unter den Knöpfen ist zu wenig Platz, ein Abbruchgrund wäre dort abgeschnitten
    private fun showServiceTestResult(text: String) {
        statusView.text = text
        AlertDialog.Builder(this)
            .setTitle(R.string.service_test)
            .setMessage(text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    // ---------- Licht-Check (Diagnose 1.4, LICHT_PLAN.md) ----------

    // Die Sticks leuchten dabei bunt, und root wird benutzt: Das soll der Helfer vorher wissen und selbst zustimmen
    private fun askBeforeLightCheck() {
        AlertDialog.Builder(this)
            .setTitle(R.string.light_check)
            .setMessage(R.string.light_check_question)
            .setPositiveButton(R.string.light_check_start) { _, _ -> runLightCheck() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun runLightCheck() {
        recordButton.isEnabled = false
        setIdleButtonsEnabled(false)
        statusView.setText(R.string.light_check_running)
        Thread {
            val result = LightCheck(applicationContext).run { step -> runOnUiThread { statusView.text = step } }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                lightSection = result
                showReport()
                recordButton.isEnabled = true
                setIdleButtonsEnabled(true)
                statusView.setText(R.string.light_check_done)
                AlertDialog.Builder(this)
                    .setTitle(R.string.light_check)
                    .setMessage(R.string.light_check_done)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }.start()
    }

    // ---------- Mitschnitt der Sticks (Entscheidung P4) ----------
    // Läuft, bis der Helfer "Stop recording" antippt, höchstens MAX_RECORD_SECONDS
    // (Besitzer 23.11.2026: in festen 20 s nicht alle Tasten geschafft)

    private fun toggleRecording() {
        if (recorder == null) startRecording() else finishRecording()
    }

    private fun startRecording() {
        recorder = StickRecorder()
        secondsLeft = MAX_RECORD_SECONDS
        recordButton.setText(R.string.record_stop)
        setIdleButtonsEnabled(false)
        onCountdownTick()
    }

    private fun onCountdownTick() {
        if (recorder == null) return
        if (secondsLeft <= 0) {
            finishRecording()
            return
        }
        showRecordingStatus()
        secondsLeft--
        handler.postDelayed(countdown, ONE_SECOND_MS)
    }

    // Anleitung, Restzeit und die Tasten, die schon angekommen sind
    private fun showRecordingStatus() {
        val seen = recorder?.seenButtons().orEmpty().joinToString(", ").ifEmpty { "–" }
        statusView.text = getString(R.string.recording_status, secondsLeft, seen)
    }

    private fun finishRecording() {
        val finished = recorder ?: return
        recorder = null
        handler.removeCallbacks(countdown)
        recordingSection = finished.toSection()
        showReport()
        recordButton.setText(R.string.record)
        statusView.setText(R.string.recording_done)
        setIdleButtonsEnabled(true)
    }

    // Während des Mitschnitts gehen alle Tasten nur an den Mitschnitt: B oder Zurück schließen die App dann nicht,
    // und das Steuerkreuz springt nicht zwischen den Knöpfen
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val active = recorder ?: return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            active.onKeyDown(deviceName(event.device), "${KeyEvent.keyCodeToString(event.keyCode)} scan ${event.scanCode}")
            showRecordingStatus()
        }
        return true
    }

    // Stick- und Trigger-Bewegungen. Android fasst schnelle Werte zusammen, darum auch die älteren ("historical")
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val active = recorder
        if (active == null || !event.isFromSource(InputDevice.SOURCE_JOYSTICK)) {
            return super.dispatchGenericMotionEvent(event)
        }
        val device = event.device ?: return true
        val name = deviceName(device)
        for (range in device.motionRanges) {
            if (!range.isFromSource(InputDevice.SOURCE_JOYSTICK)) continue
            val axis = MotionEvent.axisToString(range.axis)
            for (step in 0 until event.historySize) active.onAxis(name, axis, event.getHistoricalAxisValue(range.axis, step))
            active.onAxis(name, axis, event.getAxisValue(range.axis))
        }
        return true
    }

    private fun deviceName(device: InputDevice?) = device?.name ?: "unknown"

    // ---------- Aufbau des Bildschirms ----------

    private fun buildLayout(): View {
        val gap = dp(SPACING_DP)
        statusView = TextView(this).apply { setText(R.string.collecting) }
        recordButton = actionButton(R.string.record) { toggleRecording() }
        idleButtons = listOf(
            actionButton(R.string.service_test) { askBeforeServiceTest() },
            actionButton(R.string.light_check) { askBeforeLightCheck() },
            actionButton(R.string.save) { saveReport() },
            actionButton(R.string.share) { shareReport() },
        )
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply { setText(R.string.app_name); textSize = TITLE_SIZE_SP })
            addView(TextView(context).apply { setText(R.string.intro); setPadding(0, gap, 0, gap) })
            addView(recordButton)
            idleButtons.forEach { addView(it) }
            addView(statusView.apply { setPadding(0, gap, 0, 0) })
        }
        reportView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = REPORT_SIZE_SP
            setTextIsSelectable(true)
        }
        recordButton.isEnabled = false
        setIdleButtonsEnabled(false)
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(ScrollView(context).apply { addView(controls) }, LinearLayout.LayoutParams(dp(CONTROLS_WIDTH_DP), MATCH))
            addView(
                ScrollView(context).apply { addView(reportView) },
                LinearLayout.LayoutParams(0, MATCH, 1f).apply { marginStart = gap },
            )
            keepClearOfSystemBars(this, gap)
        }
    }

    private fun actionButton(text: Int, onClick: () -> Unit) = Button(this).apply {
        setText(text)
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    // Aufruf-Test, Speichern und Teilen nur, wenn der Bericht fertig ist und nichts anderes läuft
    private fun setIdleButtonsEnabled(enabled: Boolean) = idleButtons.forEach { it.isEnabled = enabled }

    // Ab Android 15 zeichnen Apps bis unter Statusleiste und Kamera-Ausschnitt: Abstand dazu selbst einhalten
    private fun keepClearOfSystemBars(view: View, gap: Int) {
        view.setOnApplyWindowInsetsListener { target, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            target.setPadding(gap + bars.left, gap + bars.top, gap + bars.right, gap + bars.bottom)
            insets
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        // Höchstdauer des Mitschnitts. Normal endet er mit "Stop recording"; 60 s reichen für alle Aufgaben
        // in Ruhe (20 s waren zu knapp, Besitzer 23.11.2026), und die App hängt nie lange im Mitschnitt fest
        const val MAX_RECORD_SECONDS = 60
        const val ONE_SECOND_MS = 1000L

        // Maße des Bildschirms: Knopfspalte schmal genug für den Odin quer, Bericht klein, aber lesbar
        const val CONTROLS_WIDTH_DP = 280
        const val SPACING_DP = 16
        const val TITLE_SIZE_SP = 22f
        const val REPORT_SIZE_SP = 11f
        const val MATCH = LinearLayout.LayoutParams.MATCH_PARENT

        val HEADER_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

        // Licht-Check noch nicht gelaufen (eigenes Objekt, damit die Kopfzeile es erkennt)
        val LIGHT_NOT_RUN = ReportSection("light check", listOf("light_check" to "not run"))
    }
}
