package com.sticklab.diag

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.provider.Settings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Einzige Stelle der Diagnose-App, die mit dem AYN-Dienst com.odin.mapping spricht (Aufruf-Test, Stufe B1).
// Läuft nur, wenn der Helfer den Test selbst startet und bestätigt. Was gefragt wird und wann Schluss ist,
// entscheidet ServiceCallCheck. Wartet auf Antworten, darum nie im Haupt-Thread aufrufen
class MappingServiceClient(private val context: Context) {

    // Verbindet sich, führt den Test durch und trennt die Verbindung wieder
    fun runServiceTest(): ReportSection {
        val spec = ALLOWED_MODELS[Build.MODEL] ?: return notStarted("unknown device ${Build.MODEL}")
        val connection = WaitingConnection()
        return try {
            // Flags 0: nur an den laufenden Dienst anhängen, ihn nicht selbst starten (wie StickLab)
            val found = context.bindService(Intent(MAPPING_ACTION).setPackage(MAPPING_PACKAGE), connection, 0)
            val service = if (found) connection.await() else null
            when {
                service == null -> notStarted("service did not connect")
                // Standard-Frage von Android "wer bist du?", löst beim Dienst nichts aus
                service.interfaceDescriptor != DESCRIPTOR -> notStarted("service has another interface")
                else -> ServiceCallCheck(::readSystemSetting, BinderCalls(service), spec.lastCode, spec.minStickDeadzone).run()
            }
        } catch (e: Exception) {
            notStarted("connection failed (${e.javaClass.simpleName})")
        } finally {
            // Laut Android-Doku auch nötig, wenn bindService false lieferte
            runCatching { context.unbindService(connection) }
        }
    }

    private fun notStarted(reason: String) =
        ReportSection(ServiceCallCheck.TITLE, listOf("result" to "NOT STARTED, nothing was changed: $reason"))

    // null = nicht vorhanden oder nicht lesbar; dann startet der Test nicht (ServiceCallCheck)
    private fun readSystemSetting(key: String): String? =
        runCatching { Settings.System.getString(context.contentResolver, key) }.getOrNull()

    // Die echten Aufrufe. Nummern kommen nur aus TunedValue, freie Nummern gibt es nur bei probe (falsche Kennung)
    private class BinderCalls(private val service: IBinder) : MappingCalls {

        override fun read(value: TunedValue, side: Side, guard: Float): Reply =
            send(value.readCode, DESCRIPTOR) {
                it.writeInt(side.index)
                it.writeFloat(guard)
            }

        override fun write(value: TunedValue, side: Side, number: Float): Reply =
            send(value.writeCode, DESCRIPTOR) {
                it.writeInt(side.index)
                it.writeFloat(number)
            }

        override fun probe(code: Int): Reply = send(code, WRONG_DESCRIPTOR) {}

        private fun send(code: Int, descriptor: String, writeArgs: (Parcel) -> Unit): Reply {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            return try {
                data.writeInterfaceToken(descriptor)
                writeArgs(data)
                if (!service.transact(code, data, reply, 0)) return Reply.Unknown
                reply.readException()
                // Ohne diese Prüfung sähe eine leere Antwort aus wie "0"
                if (reply.dataAvail() < Float.SIZE_BYTES) Reply.Empty else Reply.Number(reply.readFloat())
            } catch (e: Exception) {
                Reply.Rejected(e.javaClass.simpleName)
            } finally {
                reply.recycle()
                data.recycle()
            }
        }
    }

    // Verbindung, auf die man warten kann. Android meldet sich im Haupt-Thread, gewartet wird im Hintergrund
    private class WaitingConnection : ServiceConnection {
        private val connected = CountDownLatch(1)

        @Volatile
        private var service: IBinder? = null

        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = binder
            connected.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }

        fun await(): IBinder? {
            connected.await(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            return service
        }
    }

    private companion object {
        // Adresse des Dienstes, wie in StickLab (app: OdinMapping)
        const val MAPPING_PACKAGE = "com.odin.mapping"
        const val MAPPING_ACTION = "com.ro.mapping.action.MAPPING_SERVICE"
        const val DESCRIPTOR = "com.ro.mapping.sdk.IServerApi"

        // Absichtlich falsche Kennung für probe: Der Dienst lehnt jeden Aufruf damit ab
        const val WRONG_DESCRIPTOR = "com.sticklab.diag.WrongToken"

        data class ModelSpec(val lastCode: Int, val minStickDeadzone: Float = 0.0f)

        // Nur Geräte, deren Diagnose-Bericht wir kennen, mit ihrer erwarteten letzten Aufrufnummer
        val ALLOWED_MODELS = mapOf(
            "Odin3" to ModelSpec(ServiceCallCheck.LAST_CODE_ODIN3),
            "Odin3 Portal" to ModelSpec(ServiceCallCheck.LAST_CODE_ODIN3),
            "AYN Thor" to ModelSpec(ServiceCallCheck.LAST_CODE_THOR, ServiceCallCheck.MIN_STICK_DEADZONE_THOR),
        )

        // Der Dienst läuft schon, die Verbindung steht am Odin 3 sofort. Danach gilt er als nicht erreichbar
        const val CONNECT_TIMEOUT_S = 3L
    }
}
