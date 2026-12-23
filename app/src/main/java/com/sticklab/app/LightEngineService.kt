package com.sticklab.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.content.ContextCompat

// Hält die App im Hintergrund am Leben, solange ein Lichteffekt läuft (LICHT_PLAN.md, LD3), mit Benachrichtigung und
// Stopp-Knopf (wie MirrorService beim Curve mode). Die eigentliche Arbeit macht LightEngine.
// Nicht von außen startbar: Start nur über LightApplier (Reiter Lights, Profil, Kachel)
class LightEngineService : Service() {

    companion object {
        const val ACTION_STOP = "com.sticklab.app.LIGHTS_STOP"

        private const val TAG = "LightEngineService"
        private const val CHANNEL_ID = "lights"
        private const val NOTIFICATION_ID = 3   // 1 = AmbilightService, 2 = MirrorService

        // Startet den Dienst (oder weckt den laufenden). false = Android hat den Start abgelehnt
        // (z. B. aus der Kachel, wenn die App ganz im Hintergrund ist); dann läuft kein Effekt
        fun start(context: Context): Boolean = try {
            context.startForegroundService(Intent(context, LightEngineService::class.java))
            true
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Start abgelehnt", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Start abgelehnt", e)
            false
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LightEngineService::class.java))
        }
    }

    // Bildschirm wieder an: Der Licht-Motor kann im Standby beendet worden sein (Chip abgeschaltet), gleich neu versuchen
    private val screenOnReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = LightEngine.retryMotorSoon()
    }

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(this, screenOnReceiver, IntentFilter(Intent.ACTION_SCREEN_ON), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Nach startForegroundService verlangt Android sofort startForeground, auch beim Stopp
        showForegroundNotification()
        if (intent?.action == ACTION_STOP) {
            // Stopp aus der Benachrichtigung: Licht aus, Farbe von vor StickLab zurück (wie "aus" im Reiter)
            LightApplier.apply(this, LightStore(this).load().copy(base = LightBase.OFF))
            return START_NOT_STICKY
        }
        LightEngine.start(this, LightStore(this).load())
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(screenOnReceiver)
        LightEngine.stop()
        super.onDestroy()
    }

    private fun showForegroundNotification() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.lights_notification_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, LightEngineService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.lights_notification_title))
            .setContentText(getString(R.string.lights_notification_text))
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(null as Icon?, getString(R.string.lights_notification_stop), stopIntent).build())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }
}
