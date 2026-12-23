package com.sticklab.app

import android.content.Context
import android.os.Process
import android.util.Log
import java.io.File
import java.security.MessageDigest

// Startet und stoppt den Licht-Motor (LICHT_PLAN.md, LD2 und LD7 vom 12.12.2026): ein kleines Programm, das als root
// die 4 LEDs je Stick einzeln über I2C beschreibt und Tasten/Sticks nur mitliest (Quelle tools/light/sticklab_light.c).
// Aufbau wie MirrorControl (Curve mode): Das Programm kommt mit der App (app/src/main/jniLibs/arm64-v8a/libsllight.so),
// Android packt es in den nativeLibraryDir aus. Es muss genau PROGRAM_SHA256 haben; das Skript prüft dieselbe Prüfsumme
// noch einmal als root direkt vor dem Start. Kein Befehl aus freiem Text, kein Befehl länger als PServerLink.MAX_COMMAND.
// Nur wo DeviceSupport.usesLightMotor (Odin 3 mit bekannter Firmware; Odin 3 Portal seit dem Beweis mit Diagnose 1.4 vom
// 12.12.2026). Sonst gilt der Weg über die Einstellung (ganzer Stick)
internal object LightMotor {

    private const val TAG = "LightMotor"

    // Höchstens 15 Zeichen, sonst kürzt Linux den Prozessnamen und pkill -x findet ihn nicht (wie libslmirror.so)
    private const val PROGRAM_NAME = "libsllight.so"

    // SHA-256 von libsllight.so (gebaut 12.12.2026 aus tools/light/sticklab_light.c, zweimal bitgleich; zweite Fassung:
    // jedes Register als eigene I2C-Nachricht, die erste mit allen in einem Aufruf lehnte die Leitung ab;
    // dritte Fassung: Nachricht 'Q' = sofort aufhören, damit die LEDs beim Ausschalten nicht erst nach dem Not-Aus ausgehen;
    // vierte Fassung: erstes Bild bis 3 s wiederholen, weil AYNs Treiber den Chip bei Schwarz abschaltet;
    // fünfte Fassung, 14.12.2026: Chips jede Sekunde aufwecken + voller Strom (LED_CONTROL 0x01), Schreibfehler bis 60 s
    // aushalten statt beenden, dabei jede Sekunde auch das ganze Bild neu (feste Farbe kommt nach "Kachel an" zurück) –
    // Sticks leuchten nach Standby wieder; Kachel "Joystick light" aus = dunkel, so gewollt, LICHT_PLAN.md 17)
    const val PROGRAM_SHA256 = "547409da75dd14fb7768e13fbbede6a7ba5f9d8c3933ff7acacb3fbff8bd3327"

    // Name der Verbindung (abstrakter Unix-Socket), je App-Version eigener, damit Debug- und echte App sich nicht treffen
    private const val SOCKET_PREFIX = "sticklab_light_"

    // Paketnamen bestehen nur aus Buchstaben, Ziffern, Punkt und Unterstrich (wie OdinService)
    private val PACKAGE_NAME_FORMAT = Regex("[A-Za-z0-9_.]+")

    // Systemeinstellung der LED-Farbe (wie OdinService.LED_COLOR_KEY)
    private const val LED_KEY = OdinService.LED_COLOR_KEY

    // Zwei Farben, die nie jemand einstellt: Nach dem Ende kurz darauf und zurück, damit AYNs Treiber die aktuelle Farbe
    // neu schreibt (ändert sich die Einstellung nicht, schreibt er nichts; Tests L0–L0g)
    private const val NUDGE_A = "#ff000001,#ff000001"
    private const val NUDGE_B = "#ff000002,#ff000002"

    // Protokoll des Skripts (für ADB lesbar, wie sticklab_5_log.txt bei Curve mode)
    private const val LOG_PATH = "/data/local/tmp/sticklab_light_log.txt"

    private const val SCRIPT_NAME = "light.sh"

    // Name der Verbindung zu dieser App
    fun socketName(context: Context): String? {
        val name = context.packageName
        return if (PACKAGE_NAME_FORMAT.matches(name)) SOCKET_PREFIX + name else null
    }

    // Kann der Licht-Motor auf diesem Gerät laufen? (Odin 3 mit bekannter Firmware, Dienst da)
    fun isSupported(): Boolean = DeviceCheck.current.usesLightMotor && PServerLink.isAvailable()

    // Startet das Programm im Hintergrund. true = Befehl angenommen; ob es läuft, zeigt die Verbindung (LightMotorLink).
    // Nicht im Haupt-Thread aufrufen
    @Synchronized
    fun start(context: Context): Boolean {
        if (!isSupported()) return refuse("Gerät nicht freigegeben oder Dienst fehlt")
        val socket = socketName(context) ?: return refuse("Paketname unerwartet")
        val libDir = context.applicationInfo.nativeLibraryDir ?: return refuse("Programm-Ordner fehlt")
        val program = File(libDir, PROGRAM_NAME)
        val sha = sha256(program)
        if (sha != PROGRAM_SHA256) return refuse("Prüfsumme falsch oder Programm fehlt (${sha ?: "nicht lesbar"})")
        val scriptFile = File(context.filesDir, SCRIPT_NAME)
        if (!writeScript(scriptFile, script(program.absolutePath, socket, Process.myUid()))) {
            return refuse("Skript nicht geschrieben")
        }
        val command = "umask 022; sh ${scriptFile.absolutePath} < /dev/null > $LOG_PATH 2>&1 &"
        return send(command)
    }

    // Beendet das Programm (normalerweise endet es schon, wenn die App die Verbindung schließt). Immer erlaubt
    fun stop(): Boolean = send("pkill -x $PROGRAM_NAME")

    // Das Skript, das als root läuft: Doppelstart? → Prüfsumme → Programm (wartet bis zum Ende) → Odin-Farbe neu schreiben.
    // Die Werte kommen nur aus Android (Ordner, Paketname, Benutzernummer) und sind vorher geprüft
    private fun script(programPath: String, socket: String, uid: Int) = listOf(
        "P=$programPath; K=$LED_KEY",
        "if pidof $PROGRAM_NAME > /dev/null; then echo ABBRUCH_laeuft_schon; exit 1; fi",
        "set -- \$(sha256sum \$P 2>&1)",
        "if [ \"\$1\" != $PROGRAM_SHA256 ]; then echo \"ABBRUCH_pruefsumme \$1\"; exit 1; fi",
        "echo \"start \$(date +%T.%N)\"",
        // LED-Chips einschalten wie die Odin-Einstellungen (Datei enable, Test L0f); AYNs Treiber schaltet sie bei Schwarz ab
        "for s in l r; do echo 1 > /sys/devices/virtual/sn3112\$s/led/enable; done",
        "\$P run $socket $uid < /dev/null",
        "echo \"motor_rc=\$? \$(date +%T.%N)\"",
        "C=\$(settings get system \$K); T='$NUDGE_A'; [ \"\$C\" = \"\$T\" ] && T='$NUDGE_B'",
        // Nur zurückschreiben, was wie eine Farbe aussieht ("#…"); fehlt die Einstellung, liefert settings "null"
        "case \"\$C\" in '#'*) settings put system \$K \"\$T\"; settings put system \$K \"\$C\";; esac",
        "echo \"farbe_neu \$C \$(date +%T.%N)\"",
    ).joinToString("\n", postfix = "\n")

    private fun send(command: String): Boolean {
        if (command.length > PServerLink.MAX_COMMAND) return refuse("Befehl zu lang (${command.length})")
        val result = PServerLink.send(command)
        Log.i(TAG, "\"$command\" → $result")
        return result is PServerLink.SendResult.Sent && result.accepted
    }

    // Wie MirrorControl.writeScript: frisch schreiben, zurücklesen, muss genau gleich sein
    private fun writeScript(file: File, content: String): Boolean = try {
        file.writeText(content)
        file.readText() == content
    } catch (t: Throwable) {
        Log.e(TAG, "Skript schreiben fehlgeschlagen", t)
        false
    }

    private fun sha256(file: File): String? = try {
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
    } catch (t: Throwable) {
        null
    }

    private fun refuse(reason: String): Boolean {
        Log.w(TAG, "Nicht gestartet: $reason")
        return false
    }
}
