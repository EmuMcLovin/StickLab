package com.sticklab.diag

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

// Liest alles, was StickLab vom Gerät braucht, und gibt es als Abschnitte des Berichts zurück.
// Nur lesen (PORTAL_PLAN.md, Stufe A): Es wird keine Einstellung geschrieben. com.odin.mapping und PServerBinder
// werden hier nur gesucht. Die einzige Ausnahme ist der Aufruf-Test, den der Helfer selbst startet (MappingServiceClient).
// Kein Root. Darf etwas länger dauern, darum nicht im Haupt-Thread aufrufen
class DeviceReport(private val context: Context) {

    fun sections(): List<ReportSection> = listOf(
        device(),
        aynServices(),
        stickLabSettings(),
        settingsScan("System settings with controller words", Settings.System.CONTENT_URI),
        settingsScan("Secure settings with controller words", Settings.Secure.CONTENT_URI),
        settingsScan("Global settings with controller words", Settings.Global.CONTENT_URI),
        displays(),
        kernelInputDevices(),
    ) + inputDevices()

    // Eingangsnummern aus der Linux-Liste (Curve mode braucht die Nummer des Controllers).
    // Darf die App die Datei nicht lesen, steht das im Bericht; dann hilft nur ADB beim Helfer
    private fun kernelInputDevices(): ReportSection {
        val title = "Kernel input devices (${KernelInputDevices.SOURCE_PATH})"
        val entries = try {
            KernelInputDevices.parse(java.io.File(KernelInputDevices.SOURCE_PATH).readText())
                .ifEmpty { listOf("result" to "empty") }
        } catch (e: Exception) {
            listOf("result" to "not readable (${e.javaClass.simpleName})")
        }
        return ReportSection(title, entries)
    }

    // Gerät und Firmware. StickLab erkennt den Odin 3 an "model" und "firmware" (app: DeviceCheck).
    // Bewusst nicht dabei: Seriennummer und alles, was ein einzelnes Gerät erkennbar macht
    private fun device(): ReportSection {
        val entries = mutableListOf(
            "model" to Build.MODEL,
            "device" to Build.DEVICE,
            "product" to Build.PRODUCT,
            "manufacturer" to Build.MANUFACTURER,
            "brand" to Build.BRAND,
            "board" to Build.BOARD,
            "hardware" to Build.HARDWARE,
            "firmware" to Build.DISPLAY,
            "fingerprint" to Build.FINGERPRINT,
            "build_type" to Build.TYPE,
            "android" to Build.VERSION.RELEASE,
            "sdk" to Build.VERSION.SDK_INT.toString(),
            "security_patch" to Build.VERSION.SECURITY_PATCH,
        )
        // Chipname gibt Android erst ab Version 12 heraus
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            entries += "soc" to "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}"
        }
        return ReportSection("Device", entries)
    }

    // Die AYN-Dienste, über die StickLab am Odin 3 alles einstellt (app: PServerLink, OdinMapping).
    // Nur nachsehen, ob es sie gibt
    private fun aynServices() = ReportSection(
        "AYN services (only looked up)",
        listOf(
            "service_$PSERVER_SERVICE" to systemServiceState(PSERVER_SERVICE),
            "services_with_ayn_words" to servicesWithAynWords(),
            "package_$MAPPING_PACKAGE" to packageState(MAPPING_PACKAGE),
            "mapping_service_in_package" to mappingServices(inMappingPackageOnly = true),
            "mapping_service_any_package" to mappingServices(inMappingPackageOnly = false),
        ),
    )

    // Holt den Dienst beim Android-Dienstverzeichnis, genau wie StickLab, schickt ihm aber nichts
    private fun systemServiceState(name: String): String = try {
        val getService = Class.forName(SERVICE_MANAGER).getDeclaredMethod("getService", String::class.java)
        if (getService.invoke(null, name) as? IBinder != null) "present" else "missing"
    } catch (e: Exception) {
        "check failed (${e.javaClass.simpleName})"
    }

    // Namen aller Dienste mit AYN-typischen Wörtern: zeigt, ob der Portal Dienste anders nennt oder neue hat
    private fun servicesWithAynWords(): String = try {
        val names = Class.forName(SERVICE_MANAGER).getDeclaredMethod("listServices").invoke(null) as? Array<*>
        names?.map { it.toString() }.orEmpty()
            .filter { name -> AYN_SERVICE_WORDS.any { name.lowercase().contains(it) } }
            .sorted()
            .joinToString(", ")
            .ifEmpty { "none" }
    } catch (e: Exception) {
        "check failed (${e.javaClass.simpleName})"
    }

    @Suppress("DEPRECATION") // Die neue Form mit PackageInfoFlags gibt es erst ab Android 13, die App läuft ab Android 11
    private fun packageState(packageName: String): String = try {
        val info = context.packageManager.getPackageInfo(packageName, 0)
        "installed, version ${info.versionName} (${info.longVersionCode})"
    } catch (_: PackageManager.NameNotFoundException) {
        "not installed"
    }

    // Wo der Dienst für Deadzone, Sensitivity und Trigger liegt. "any package" findet ihn auch,
    // falls AYN ihn am Portal in ein anderes Paket gelegt hat
    @Suppress("DEPRECATION") // wie oben: ResolveInfoFlags erst ab Android 13
    private fun mappingServices(inMappingPackageOnly: Boolean): String {
        val intent = Intent(MAPPING_ACTION)
        if (inMappingPackageOnly) intent.setPackage(MAPPING_PACKAGE)
        return context.packageManager.queryIntentServices(intent, 0)
            .map { "${it.serviceInfo.packageName}/${it.serviceInfo.name}" }
            .sorted()
            .joinToString(", ")
            .ifEmpty { "none" }
    }

    // Die Einstellungen, die StickLab am Odin 3 benutzt, einzeln gelesen
    private fun stickLabSettings() = ReportSection(
        "Settings StickLab uses on the Odin 3",
        SettingsFilter.STICKLAB_KEYS.map { key -> key to readSystemSetting(key) },
    )

    private fun readSystemSetting(key: String): String = try {
        Settings.System.getString(context.contentResolver, key) ?: ReportText.MISSING
    } catch (e: Exception) {
        "not readable (${e.javaClass.simpleName})"
    }

    // Ganze Tabelle lesen und nur Controller-Einstellungen behalten. "settings_total" zeigt, ob Android
    // die Tabelle überhaupt herausgibt (0 = nicht lesbar). Das prüfen wir zuerst am Odin 3
    private fun settingsScan(title: String, table: Uri): ReportSection {
        val all = try {
            readTable(table)
        } catch (e: Exception) {
            return ReportSection(title, listOf("scan" to "not readable (${e.javaClass.simpleName})"))
        } ?: return ReportSection(title, listOf("scan" to "no answer"))
        val matching = all.filterKeys(SettingsFilter::isControllerSetting).toSortedMap()
        return ReportSection(
            title,
            listOf("settings_total" to all.size.toString()) + matching.map { (key, value) -> key to (value ?: ReportText.MISSING) },
        )
    }

    // null = Android hat gar nicht geantwortet
    private fun readTable(table: Uri): Map<String, String?>? {
        val columns = arrayOf(Settings.NameValueTable.NAME, Settings.NameValueTable.VALUE)
        return context.contentResolver.query(table, columns, null, null, null)?.use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val name = cursor.getString(0) ?: continue
                    put(name, cursor.getString(1))
                }
            }
        }
    }

    // Bildschirm: Ambilight nimmt ein kleines Bild davon auf (app: AmbilightService, 96×54)
    private fun displays(): ReportSection {
        val entries = mutableListOf<Pair<String, String>>()
        for (display in context.getSystemService(DisplayManager::class.java).displays) {
            val prefix = "display${display.displayId}"
            entries += "${prefix}_name" to display.name
            entries += "${prefix}_mode" to describe(display.mode)
            entries += "${prefix}_supported_modes" to display.supportedModes.joinToString(", ") { describe(it) }
        }
        entries += "density_dpi" to context.resources.displayMetrics.densityDpi.toString()
        return ReportSection("Display", entries)
    }

    private fun describe(mode: Display.Mode) =
        "${mode.physicalWidth}x${mode.physicalHeight} @ ${ReportText.number(mode.refreshRate)} Hz"

    // Alle Eingabegeräte mit Achsen und Tasten, ein Abschnitt je Gerät, nach Name sortiert
    private fun inputDevices(): List<ReportSection> {
        val manager = context.getSystemService(InputManager::class.java)
        return manager.inputDeviceIds.toList()
            .mapNotNull(manager::getInputDevice)
            .sortedWith(compareBy({ it.name }, { it.id }))
            .map(::describeInputDevice)
    }

    private fun describeInputDevice(device: InputDevice): ReportSection {
        val entries = mutableListOf(
            "id" to device.id.toString(),
            "vendor_id" to hex(device.vendorId),
            "product_id" to hex(device.productId),
            "sources" to describeSources(device.sources),
            "virtual" to device.isVirtual.toString(),
            "external" to device.isExternal.toString(),
            "controller_number" to device.controllerNumber.toString(),
            "gamepad_keys" to presentGamepadKeys(device),
        )
        // Vibration und Lichter am Controller meldet Android erst ab Version 12
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            entries += "vibrators" to device.vibratorManager.vibratorIds.size.toString()
            entries += "lights" to device.lightsManager.lights
                .joinToString(", ") { "${it.name} (type ${it.type})" }
                .ifEmpty { "none" }
        }
        // Achsen mit Wertebereich, Ruhezone ("flat") und Rauschen ("fuzz"), so wie Android sie meldet
        for (range in device.motionRanges.sortedWith(compareBy({ it.axis }, { it.source }))) {
            entries += "axis.${MotionEvent.axisToString(range.axis)}.${describeSources(range.source)}" to
                "min ${ReportText.number(range.min)} max ${ReportText.number(range.max)} " +
                "flat ${ReportText.number(range.flat)} fuzz ${ReportText.number(range.fuzz)} " +
                "resolution ${ReportText.number(range.resolution)}"
        }
        return ReportSection("Input device: ${device.name}", entries)
    }

    // Welche Controller-Tasten das Gerät laut Android hat
    private fun presentGamepadKeys(device: InputDevice): String {
        val present = device.hasKeys(*GAMEPAD_KEYS)
        return GAMEPAD_KEYS.filterIndexed { index, _ -> present[index] }
            .joinToString(", ") { KeyEvent.keyCodeToString(it).removePrefix("KEYCODE_") }
            .ifEmpty { "none" }
    }

    // Quellen eines Geräts als lesbare Namen, z. B. "keyboard+gamepad+joystick (0x1000511)"
    private fun describeSources(bits: Int): String {
        val names = SOURCE_NAMES.filter { (bit, _) -> (bits and bit) == bit }.joinToString("+") { it.second }
        return "${names.ifEmpty { "none" }} (${hex(bits)})"
    }

    private fun hex(value: Int) = "0x" + Integer.toHexString(value)

    private companion object {
        // Name des Dienstes, über den StickLab Root-Befehle schickt (app: PServerLink)
        const val PSERVER_SERVICE = "PServerBinder"
        const val SERVICE_MANAGER = "android.os.ServiceManager"

        // Dienst für Deadzone, Sensitivity und Trigger (app: OdinMapping)
        const val MAPPING_PACKAGE = "com.odin.mapping"
        const val MAPPING_ACTION = "com.ro.mapping.action.MAPPING_SERVICE"

        // Wörter in Dienstnamen, die nach AYN oder Controller aussehen
        val AYN_SERVICE_WORDS = listOf("odin", "ayn", "pserver", "mapping", "joystick", "gamepad", "handle")

        // Tasten, nach denen gefragt wird: alle Controller-Tasten des Odin 3 und ein paar, die andere Controller haben
        val GAMEPAD_KEYS = intArrayOf(
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
            KeyEvent.KEYCODE_BUTTON_THUMBL, KeyEvent.KEYCODE_BUTTON_THUMBR,
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_MODE,
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_C, KeyEvent.KEYCODE_BUTTON_Z,
            KeyEvent.KEYCODE_BUTTON_1, KeyEvent.KEYCODE_BUTTON_2, KeyEvent.KEYCODE_BUTTON_3, KeyEvent.KEYCODE_BUTTON_4,
        )

        // Arten von Eingabegeräten. Prüfung "alle Bits gesetzt", weil z. B. gamepad die Klasse "button" mit enthält
        val SOURCE_NAMES = listOf(
            InputDevice.SOURCE_KEYBOARD to "keyboard",
            InputDevice.SOURCE_DPAD to "dpad",
            InputDevice.SOURCE_GAMEPAD to "gamepad",
            InputDevice.SOURCE_TOUCHSCREEN to "touchscreen",
            InputDevice.SOURCE_MOUSE to "mouse",
            InputDevice.SOURCE_STYLUS to "stylus",
            InputDevice.SOURCE_TRACKBALL to "trackball",
            InputDevice.SOURCE_TOUCHPAD to "touchpad",
            InputDevice.SOURCE_JOYSTICK to "joystick",
            InputDevice.SOURCE_ROTARY_ENCODER to "rotary",
            InputDevice.SOURCE_SENSOR to "sensor",
        )
    }
}
