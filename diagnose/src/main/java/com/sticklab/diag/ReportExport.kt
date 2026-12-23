package com.sticklab.diag

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore

// Gibt den Bericht weiter. Die App selbst schickt nichts weg (keine Internet-Berechtigung):
// Der Helfer speichert ihn in "Downloads" oder teilt ihn selbst, z. B. per Discord
object ReportExport {

    private const val MIME_TEXT = "text/plain"
    private const val SHARE_SUBJECT = "StickLab Diagnose report"

    // Legt die Datei im Ordner Downloads an. Ab Android 10 braucht eine App dafür keine Berechtigung
    fun saveToDownloads(context: Context, fileName: String, text: String): Boolean {
        val resolver = context.contentResolver
        val pending = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME_TEXT)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            // Solange die Datei geschrieben wird, sehen andere Apps sie nicht
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, pending) ?: return false
        return try {
            resolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                ?: error("no output stream")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            true
        } catch (_: Exception) {
            // Halb geschriebene Datei wieder entfernen
            resolver.delete(uri, null, null)
            false
        }
    }

    // Teilen als Text: Android zeigt die Auswahl der Apps, der Helfer entscheidet
    fun shareIntent(text: String): Intent = Intent(Intent.ACTION_SEND).apply {
        type = MIME_TEXT
        putExtra(Intent.EXTRA_SUBJECT, SHARE_SUBJECT)
        putExtra(Intent.EXTRA_TEXT, text)
    }
}
