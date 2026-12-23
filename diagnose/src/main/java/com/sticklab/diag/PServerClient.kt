package com.sticklab.diag

import android.os.IBinder
import android.os.Parcel

// Leitung zum eingebauten AYN-Dienst PServerBinder, nur für den Licht-Check (Diagnose 1.4, LICHT_PLAN.md).
// PServerBinder führt Befehle als root aus. Darum schickt die Diagnose-App nur die festen Befehle aus LightCheck,
// nie Text von außen. Aufrufformat wie in StickLab (PServerLink): Code 0, Textfeld [Befehl, "0"].
// Am Portal bewiesen: das Ambilight von StickLab setzt die LED-Farbe auf genau diesem Weg (Bericht 12.12.2026)
object PServerClient {

    // pservice führt nur ca. die ersten 183–256 Zeichen aus (StickLab A38), darum mit Abstand darunter
    const val MAX_COMMAND = 180

    // Gibt es den Dienst auf diesem Gerät? (schickt nichts)
    fun isAvailable(): Boolean = find() != null

    // Schickt einen festen Befehl. true = PServerBinder hat ihn angenommen (heißt nicht: gelungen)
    fun send(command: String): Boolean {
        if (command.length > MAX_COMMAND) return false
        val service = find() ?: return false
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeStringArray(arrayOf(command, "0"))
            service.transact(0, data, reply, 0)
        } catch (t: Throwable) {
            false
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    // Holt den Dienst über die versteckte Android-Klasse ServiceManager (wie StickLab)
    private fun find(): IBinder? = try {
        val serviceManager = Class.forName("android.os.ServiceManager")
        val getService = serviceManager.getDeclaredMethod("getService", String::class.java)
        getService.invoke(null, "PServerBinder") as? IBinder
    } catch (t: Throwable) {
        null
    }
}
