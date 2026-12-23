package com.sticklab.app

import android.content.Context

// Echte App: Die Update-Suche nimmt immer die wirklich installierte Version (Debug-Fassung siehe src/debug)
internal object UpdateBuild {
    @Suppress("UNUSED_PARAMETER")
    fun testVersion(context: Context): String? = null
}
