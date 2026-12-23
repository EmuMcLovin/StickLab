package com.sticklab.app

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.SystemClock
import android.util.Log
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

// Verbindung zum laufenden Licht-Motor (LightMotor, tools/light/sticklab_light.c): schickt LED-Bilder, empfängt
// Tasten und Achsen. Ein Unix-Socket im abstrakten Namensraum; der Motor nimmt nur diese App an (Benutzernummer).
// Schließt die App die Verbindung, endet der Motor von selbst (Not-Aus).
class LightMotorLink private constructor(
    private val socket: LocalSocket,
    private val output: OutputStream,
    private val input: InputStream,
) {

    // Was der Motor meldet. Tasten: code = Linux-Tastennummer, pressed. Achsen: code = Linux-Achse, value -1..1 bzw. 0..1
    interface Listener {
        fun onKey(code: Int, pressed: Boolean)
        fun onAxis(code: Int, value: Float)
        fun onClosed()
    }

    @Volatile
    var isOpen = true
        private set

    // Schickt ein Bild: 8 Farben (LedLayout), wird zu 24 Kanalwerten (je LED Rot, Grün, Blau – Reihenfolge der Chips,
    // Test L0g). false = Verbindung weg
    // balanced = Farbabgleich der LEDs (LightBalance.chipValues); false = nur Helligkeitskurve (Ambilight, LightBalance.gammaOnly)
    fun sendFrame(frame: IntArray, balanced: Boolean = true): Boolean {
        if (!isOpen) return false
        val message = ByteArray(FRAME_SIZE)
        message[0] = FRAME_TAG
        for (led in 0 until LedLayout.LED_COUNT) {
            val chip = if (balanced) LightBalance.chipValues(frame[led]) else LightBalance.gammaOnly(frame[led])
            for (channel in 0 until CHANNELS_PER_LED) message[1 + led * CHANNELS_PER_LED + channel] = chip[channel].toByte()
        }
        return try {
            output.write(message)
            output.flush()
            true
        } catch (e: IOException) {
            close()
            false
        }
    }

    // Schließt die Verbindung so, dass der Motor sofort aufhört: erst ausdrücklich "Ende" ('Q'), dann beide Richtungen
    // zumachen. Nur close() kam beim Motor nicht immer an, solange der Lese-Thread noch wartete – dann gingen die LEDs erst
    // nach seinem Not-Aus (10 s) aus (Besitzer 12.12.2026: "die Sticks schalten sich nicht sofort aus")
    fun close() {
        if (!isOpen) return
        isOpen = false
        try {
            output.write(byteArrayOf(QUIT_TAG))
            output.flush()
        } catch (_: IOException) {
        }
        try {
            socket.shutdownOutput()
            socket.shutdownInput()
        } catch (_: IOException) {
        }
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }

    // Liest die Meldungen des Motors, bis die Verbindung endet (eigener Thread)
    private fun readLoop(listener: Listener) {
        val message = ByteArray(EVENT_SIZE)
        try {
            while (isOpen) {
                if (!readFully(message)) break
                val code = (message[2].toInt() and 0xFF) or ((message[3].toInt() and 0xFF) shl 8)
                val value = (message[4].toInt() and 0xFF) or ((message[5].toInt() and 0xFF) shl 8) or
                    ((message[6].toInt() and 0xFF) shl 16) or (message[7].toInt() shl 24)
                when (message[0]) {
                    KEY_TAG -> listener.onKey(code, value == 1)
                    AXIS_TAG -> listener.onAxis(code, value / AXIS_SCALE)
                }
            }
        } catch (_: IOException) {
        }
        close()
        listener.onClosed()
    }

    private fun readFully(buffer: ByteArray): Boolean {
        var have = 0
        while (have < buffer.size) {
            val n = input.read(buffer, have, buffer.size - have)
            if (n < 0) return false
            have += n
        }
        return true
    }

    companion object {
        private const val TAG = "LightMotorLink"

        // Nachrichten wie in sticklab_light.c: 'F' + 24 Bytes hin, 8 Bytes je Meldung zurück
        private const val FRAME_TAG = 'F'.code.toByte()
        private const val QUIT_TAG = 'Q'.code.toByte()
        private const val KEY_TAG = 'K'.code.toByte()
        private const val AXIS_TAG = 'A'.code.toByte()
        // Je LED drei Kanäle am Chip: Rot, Grün, Blau (Test L0g)
        private const val CHANNELS_PER_LED = 3
        private const val FRAME_SIZE = 1 + LedLayout.LED_COUNT * CHANNELS_PER_LED
        private const val EVENT_SIZE = 8

        // Der Motor meldet Achsen als -1000..1000 bzw. 0..1000
        private const val AXIS_SCALE = 1000f

        // Der Motor braucht nach dem Start einen Moment (Prüfsumme, Chips prüfen). So lange und so oft versuchen
        private const val CONNECT_LIMIT_MS = 4_000L
        private const val CONNECT_RETRY_MS = 150L

        // Verbindet sich mit dem Motor (wartet bis CONNECT_LIMIT_MS) und startet das Lesen. null = kein Motor erreichbar.
        // Nicht im Haupt-Thread aufrufen
        fun connect(socketName: String, listener: Listener): LightMotorLink? {
            val deadline = SystemClock.elapsedRealtime() + CONNECT_LIMIT_MS
            while (SystemClock.elapsedRealtime() < deadline) {
                val socket = LocalSocket()
                try {
                    socket.connect(LocalSocketAddress(socketName, LocalSocketAddress.Namespace.ABSTRACT))
                    val link = LightMotorLink(socket, socket.outputStream, socket.inputStream)
                    Thread({ link.readLoop(listener) }, "lightmotor-read").start()
                    Log.i(TAG, "Verbunden mit $socketName")
                    return link
                } catch (_: IOException) {
                    try {
                        socket.close()
                    } catch (_: IOException) {
                    }
                    SystemClock.sleep(CONNECT_RETRY_MS)
                }
            }
            Log.w(TAG, "Motor nicht erreichbar: $socketName")
            return null
        }
    }
}
