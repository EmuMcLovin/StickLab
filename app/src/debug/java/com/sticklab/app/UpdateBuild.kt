package com.sticklab.app

import android.content.Context
import java.io.File

// Nur Debug-App: Zum Testen der Update-Suche kann sie so tun, als wäre eine ältere Version installiert. Dann bietet
// GitHub ihr ein echtes Release an (Fenster, Laden, Prüfsumme). Installiert wird es nie, weil die Debug-App einen anderen
// Paketnamen hat (UpdateInstaller lehnt ab). Eingeschaltet nur per ADB, z. B.:
//   run-as com.sticklab.app.debug sh -c 'echo 1.0 > files/update_test_version'
// Ohne die Datei verhält sie sich wie die echte App. Die echte App hat diesen Weg nicht (src/release)
internal object UpdateBuild {
    private const val FILE_NAME = "update_test_version"

    fun testVersion(context: Context): String? =
        File(context.filesDir, FILE_NAME).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
}
