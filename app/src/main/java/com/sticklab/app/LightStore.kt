package com.sticklab.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences

// Merkt sich die eingestellte Licht-Einstellung (LICHT_PLAN.md) in der App-Einstellungsdatei "lights", wie CurveStore die
// Kurven: Der Reiter Lights schreibt hierher, "Use" und die Kachel laden aus dem Profil hierher (LD4), "Save to profile"
// nimmt sie von hier mit. Außerdem die LED-Farbe von bevor StickLab das Licht steuert, damit "aus" sie zurückstellen kann
class LightStore(context: Context) {

    private val prefs: SharedPreferences = AppStorage.open(context, AppStorage.AppFile.LIGHTS)

    // Ohne gespeicherte oder bei kaputten Werten: Standard (StickLab steuert das Licht nicht)
    fun load(): LightConfig = LightConfigCodec.decode(prefs.getString(AppStorage.LightEffectKeys.CONFIG, null))

    // Sofort auf den Speicher (commit), Ergebnis true = gespeichert. Bewusst nicht edit { } (Lint UseKtx, wie CurveStore)
    @SuppressLint("UseKtx")
    fun save(config: LightConfig): Boolean =
        prefs.edit().putString(AppStorage.LightEffectKeys.CONFIG, LightConfigCodec.encode(config)).commit()

    // Farbe von vor StickLab: nur merken, wenn noch keine gemerkt ist (sonst würde eine StickLab-Farbe zum "Original")
    @SuppressLint("UseKtx")
    fun rememberOriginalIfMissing(ledSetting: String?): Boolean {
        if (prefs.contains(AppStorage.LightEffectKeys.ORIGINAL)) return true
        if (LedColors.parse(ledSetting) == null) return false
        return prefs.edit().putString(AppStorage.LightEffectKeys.ORIGINAL, ledSetting).commit()
    }

    // Gemerkte Farbe von vor StickLab, null = keine (oder unbekanntes Format)
    fun original(): String? =
        prefs.getString(AppStorage.LightEffectKeys.ORIGINAL, null)?.takeIf { LedColors.parse(it) != null }

    @SuppressLint("UseKtx")
    fun forgetOriginal(): Boolean = prefs.edit().remove(AppStorage.LightEffectKeys.ORIGINAL).commit()
}
