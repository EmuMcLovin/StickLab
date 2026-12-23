package com.sticklab.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import java.io.File
import java.io.IOException

// Prüft eine geladene APK und gibt sie an den normalen Installations-Weg von Android (PackageInstaller).
// Nie über PServerBinder/root (UPDATE_PLAN Regel 3): So prüft Android die Unterschrift noch einmal selbst
class UpdateInstaller(private val context: Context) {

    private val packages = context.packageManager

    // Hat der Nutzer StickLab schon erlaubt, Apps zu installieren? (Android: "Install unknown apps")
    fun isAllowed(): Boolean = packages.canRequestPackageInstalls()

    // Ist das wirklich ein neueres StickLab mit derselben Unterschrift wie das installierte? (Regel 2)
    // Ohne lesbare Unterschrift gilt die Datei als falsch
    fun isGenuineUpdate(apk: File): Boolean {
        val candidate = packages.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
        if (candidate == null) {
            Log.w(TAG, "Update: Datei ist keine lesbare APK")
            return false
        }
        val installed = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val sameApp = candidate.packageName == installed.packageName
        val newer = candidate.longVersionCode > installed.longVersionCode
        val sameSigner = signersOf(candidate).let { it.isNotEmpty() && it == signersOf(installed) }
        if (!sameApp || !newer || !sameSigner) {
            Log.w(TAG, "Update abgelehnt: gleiche App $sameApp, neuer $newer, gleiche Unterschrift $sameSigner")
        }
        return sameApp && newer && sameSigner
    }

    private fun signersOf(info: PackageInfo) = info.signingInfo?.apkContentsSigners?.toSet().orEmpty()

    // Übergibt die APK an Android. Das Ergebnis kommt als Nachricht RESULT_ACTION (UpdateController hört zu).
    // Klappt es, beendet Android die App und startet sie nicht von selbst neu
    fun install(apk: File) {
        val installer = packages.packageInstaller
        val sessionId = installer.createSession(sessionParams(apk.length()))
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite(APK_ENTRY, 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                session.commit(resultSender(sessionId))
            }
        } catch (e: IOException) {
            abandon(sessionId)
            throw e
        } catch (e: SecurityException) {
            // Erlaubnis inzwischen entzogen
            abandon(sessionId)
            throw IOException(e)
        }
    }

    private fun sessionParams(sizeBytes: Long) =
        PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(sizeBytes)
            // Der Nutzer hat in StickLab schon "Update" getippt (Entscheidung U3). Android darf trotzdem noch einmal fragen
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }

    // Antwort von Android nur an diese App (setPackage). Veränderbar, weil Android das Ergebnis hineinschreibt
    private fun resultSender(sessionId: Int) = PendingIntent.getBroadcast(
        context,
        sessionId,
        Intent(RESULT_ACTION).setPackage(context.packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    ).intentSender

    private fun abandon(sessionId: Int) {
        try {
            packages.packageInstaller.abandonSession(sessionId)
        } catch (e: SecurityException) {
            Log.w(TAG, "Update: Sitzung $sessionId war schon beendet", e)
        }
    }

    companion object {
        const val RESULT_ACTION = "com.sticklab.app.UPDATE_RESULT"
        private const val APK_ENTRY = "StickLab.apk"
        private const val TAG = "StickLab"
    }
}
