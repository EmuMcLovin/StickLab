package com.sticklab.app

import android.content.ContentResolver
import android.provider.Settings

// Einzige Stelle der App, die Android-Systemeinstellungen (settings system) liest.
// Lesen geht ohne root und ohne Berechtigung (seit v1.0 für die Deadzone so benutzt).
// Geschrieben wird nie hier, sondern nur über OdinService (feste Befehle, Plan Regel 7)
object SystemSettings {

    // Wert als Text, null = von Android verweigert (oder nicht vorhanden, wenn whenMissing fehlt).
    // whenMissing = was gilt, solange es die Einstellung noch gar nicht gibt. Das ist an einem Odin normal:
    // Sie entsteht erst, wenn man sie im Odin-Menü das erste Mal ändert (Fehlerbericht und Portal, 09.12.2026)
    fun readText(resolver: ContentResolver, key: String, whenMissing: String? = null): String? =
        try {
            Settings.System.getString(resolver, key) ?: whenMissing
        } catch (t: Throwable) {
            null
        }

    // Wert als Zahl, null = nicht vorhanden, verweigert oder keine Zahl
    fun readFloat(resolver: ContentResolver, key: String): Float? =
        readText(resolver, key)?.toFloatOrNull()
}
