package com.sticklab.diag

import android.content.Context
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.io.IOException
import java.security.MessageDigest

// Licht-Check der Diagnose-App 1.4 (LICHT_PLAN.md, Besitzer 12.12.2026: "Erst Diagnose 1.4"): Klärt am Odin 3 Portal, ob der
// Licht-Motor von StickLab dort die 4 LEDs je Stick einzeln steuern kann, und zeigt im Video die Lage der LEDs.
//
// readOnlySection: nur lesen, ohne root (läuft beim Start mit): I2C-Geräte und ihre Namen, LED-Dateien, SELinux-Modus.
// run: erst nach Nachfrage beim Helfer. Ein festes Skript läuft als root über PServerBinder:
//   SELinux-Modus, I2C-Geräte, alte LED-Farbe lesen → Sticks über die Einstellung dunkelgrau einschalten (bewiesener Weg
//   des Ambilights) → Licht-Motor starten (dieselbe Datei wie in StickLab, Prüfsumme geprüft; er prüft die Chip-Namen und
//   schreibt sonst nichts) → die App verbindet sich und schickt LightCheckFrames → Motor endet → alte Farbe zurück.
// Kein Befehl aus freiem Text, kein Befehl länger als PServerClient.MAX_COMMAND. Keine Kalibrierung, keine Deadzone,
// keine Tasten-Belegung
class LightCheck(private val context: Context) {

    // Ergebnis für den Bericht
    fun readOnlySection(): ReportSection = ReportSection(TITLE_READ, buildList {
        add("i2c_devices" to i2cDevices())
        for (side in listOf("l", "r")) add("led_files_$side" to ledFiles(side))
        add("selinux_enforce_app_view" to (readText(SELINUX_ENFORCE) ?: "not readable"))
    })

    // Der ganze Check (dauert ca. 15 s, nicht im Haupt-Thread aufrufen). progress meldet Zwischenstände für die Anzeige
    fun run(progress: (String) -> Unit): ReportSection {
        val entries = mutableListOf<Pair<String, String>>()
        val program = File(context.applicationInfo.nativeLibraryDir ?: "", PROGRAM_NAME)
        val sha = sha256(program)
        entries += "program" to (if (sha == PROGRAM_SHA256) "ok" else "wrong or missing (${sha ?: "unreadable"})")
        if (sha != PROGRAM_SHA256 || !PServerClient.isAvailable()) {
            entries += "pserverbinder" to PServerClient.isAvailable().toString()
            return ReportSection(TITLE_RUN, entries)
        }
        File(context.filesDir, RESULT_NAME).delete()
        val script = File(context.filesDir, SCRIPT_NAME)
        script.writeText(script(program.absolutePath))
        val command = "umask 022; sh ${script.absolutePath} < /dev/null > /dev/null 2>&1 &"
        entries += "command_accepted" to PServerClient.send(command).toString()
        progress("Starting the light motor…")
        val link = connect()
        entries += "motor_connected" to (link != null).toString()
        if (link != null) {
            progress("Lights on: film both sticks now")
            entries += show(link)
        }
        progress("Waiting for the result…")
        entries += rootLog()
        return ReportSection(TITLE_RUN, entries)
    }

    // Das Skript, das als root läuft. Alle Werte kommen aus Android (Ordner, Paket, Benutzernummer), nichts vom Helfer
    private fun script(programPath: String): String {
        val uid = Process.myUid()
        val result = File(context.filesDir, RESULT_NAME).absolutePath
        return listOf(
            "P=$programPath; K=$LED_KEY; L=$ROOT_LOG; O=$result",
            "{",
            "echo \"selinux=\$(getenforce 2>&1)\"",
            "for d in /sys/bus/i2c/devices/*; do echo \"i2c \${d##*/} \$(cat \$d/name 2>&1)\"; done",
            "ls -la /sys/devices/virtual/sn3112l/led /sys/devices/virtual/sn3112r/led 2>&1",
            "OLD=\$(settings get system \$K); echo \"old_color=\$OLD\"",
            "settings put system \$K '$WAKE_COLORS'",
            "for s in l r; do echo 1 > /sys/devices/virtual/sn3112\$s/led/enable; done 2>&1",
            "sleep 1",
            "if pidof $PROGRAM_NAME > /dev/null; then echo motor_already_running; else",
            "set -- \$(sha256sum \$P); if [ \"\$1\" = $PROGRAM_SHA256 ]; then \$P run ${socketName()} $uid < /dev/null; echo \"motor_rc=\$?\"; else echo motor_checksum_wrong; fi",
            "fi",
            "case \"\$OLD\" in '#'*) settings put system \$K '$NUDGE_COLORS'; settings put system \$K \"\$OLD\";; esac",
            "echo \"color_now=\$(settings get system \$K)\"",
            "} > \$L 2>&1",
            "cp \$L \$O; chown $uid:$uid \$O; chmod 600 \$O",
            // Kopie für den Helfer: Bei strengem SELinux darf die App die Datei von root evtl. nicht lesen
            "cp \$L $DOWNLOAD_COPY",
        ).joinToString("\n", postfix = "\n")
    }

    private fun socketName() = SOCKET_PREFIX + context.packageName

    // Mit dem Motor verbinden (er braucht nach dem Start ein paar Sekunden: Farbe setzen, 1 s warten, Prüfsumme)
    private fun connect(): LocalSocket? {
        val deadline = SystemClock.elapsedRealtime() + CONNECT_LIMIT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            val socket = LocalSocket()
            try {
                socket.connect(LocalSocketAddress(socketName(), LocalSocketAddress.Namespace.ABSTRACT))
                return socket
            } catch (_: IOException) {
                try { socket.close() } catch (_: IOException) {}
                SystemClock.sleep(CONNECT_RETRY_MS)
            }
        }
        return null
    }

    // Bilder schicken (TOTAL_MS lang), dabei die Meldungen des Motors (Tasten/Achsen) zählen, dann "Ende" schicken
    private fun show(socket: LocalSocket): List<Pair<String, String>> {
        val events = intArrayOf(0)
        val reader = Thread {
            val buffer = ByteArray(EVENT_SIZE)
            try {
                while (socket.inputStream.read(buffer) > 0) events[0]++
            } catch (_: IOException) {
            }
        }.apply { start() }
        val start = SystemClock.elapsedRealtime()
        var frames = 0
        var sendError = "none"
        try {
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - start
                if (elapsed >= LightCheckFrames.TOTAL_MS) break
                socket.outputStream.write(byteArrayOf(FRAME_TAG) + LightCheckFrames.frameAt(elapsed))
                frames++
                SystemClock.sleep(FRAME_MS)
            }
            socket.outputStream.write(byteArrayOf(QUIT_TAG))
        } catch (e: IOException) {
            sendError = e.javaClass.simpleName
        }
        try {
            socket.shutdownOutput()
            socket.close()
        } catch (_: IOException) {
        }
        reader.join(READER_JOIN_MS)
        return listOf("frames_sent" to frames.toString(), "send_error" to sendError, "motor_messages" to events[0].toString())
    }

    // Protokoll des Skripts abwarten (Motor-Ende, Farbe zurück) und Zeile für Zeile in den Bericht
    private fun rootLog(): List<Pair<String, String>> {
        val file = File(context.filesDir, RESULT_NAME)
        val deadline = SystemClock.elapsedRealtime() + RESULT_LIMIT_MS
        while (!file.canRead() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(CONNECT_RETRY_MS)
        val lines = (if (file.canRead()) readText(file.absolutePath) else null)?.lines()?.filter { it.isNotBlank() }
            ?: return listOf("root_log" to "not received")
        return lines.take(MAX_LOG_LINES).mapIndexed { index, line -> "root.%02d".format(index + 1) to line }
    }

    private fun i2cDevices(): String {
        val devices = File(I2C_DEVICES).listFiles() ?: return "not readable"
        return devices.sortedBy { it.name }.joinToString("; ") { "${it.name}=${readText("${it.path}/name") ?: "?"}" }
    }

    private fun ledFiles(side: String): String {
        val dir = File("/sys/devices/virtual/sn3112$side/led")
        if (!dir.exists()) return ReportText.MISSING
        return listOf("brightness", "enable", "breath").joinToString(", ") { name ->
            val file = File(dir, name)
            "$name ${if (file.exists()) "exists" else "missing"}"
        }
    }

    private fun readText(path: String): String? = try {
        File(path).readText().trim()
    } catch (t: Throwable) {
        null
    }

    private fun sha256(file: File): String? = try {
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
    } catch (t: Throwable) {
        null
    }

    private companion object {
        const val TITLE_READ = "light check (read only)"
        const val TITLE_RUN = "light check"

        // Licht-Motor: dieselbe Datei wie in StickLab (LightMotor.PROGRAM_SHA256), aus tools/light/sticklab_light.c
        const val PROGRAM_NAME = "libsllight.so"
        const val PROGRAM_SHA256 = "b2798b92ff1122c8d0d69c78b68e033220a63c05459d63b07e4d80274d6de3e7"
        const val SOCKET_PREFIX = "sticklab_light_"

        const val SCRIPT_NAME = "lightcheck.sh"
        const val RESULT_NAME = "lightcheck_result.txt"
        const val ROOT_LOG = "/data/local/tmp/sticklab_diag_light.txt"
        const val DOWNLOAD_COPY = "/sdcard/Download/StickLab_light_check_log.txt"

        // Systemeinstellung der LED-Farbe; dunkelgrau schaltet die LED-Chips sicher ein (AYN schaltet sie bei Schwarz ab);
        // NUDGE kurz vor dem Zurückstellen, damit AYNs Treiber die alte Farbe wirklich neu schreibt
        const val LED_KEY = "joystick_led_light_picker_color"
        const val WAKE_COLORS = "#ff404040,#ff404040"
        const val NUDGE_COLORS = "#ff000001,#ff000001"

        const val I2C_DEVICES = "/sys/bus/i2c/devices"
        const val SELINUX_ENFORCE = "/sys/fs/selinux/enforce"

        // Nachrichten wie in sticklab_light.c
        const val FRAME_TAG = 'F'.code.toByte()
        const val QUIT_TAG = 'Q'.code.toByte()
        const val EVENT_SIZE = 8

        // Zeiten: Bildtakt 25 Bilder/s, bis 8 s auf den Motor warten (Farbe + 1 s + Prüfsumme), bis 10 s aufs Protokoll
        const val FRAME_MS = 40L
        const val CONNECT_LIMIT_MS = 8_000L
        const val CONNECT_RETRY_MS = 150L
        const val RESULT_LIMIT_MS = 10_000L
        const val READER_JOIN_MS = 1_000L
        const val MAX_LOG_LINES = 80
    }
}
