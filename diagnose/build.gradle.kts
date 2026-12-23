// StickLab Diagnose: eigene kleine App, die nur liest, was StickLab vom Gerät braucht (PORTAL_PLAN.md, Stufe A).
// Eigener Paketname (Entscheidung P1), damit sie kein installiertes StickLab überschreibt.
// Keine Bibliotheken: nur Android selbst, damit nichts Neues ins Projekt kommt
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.sticklab.diag"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.sticklab.diag"
        // Gleich wie StickLab (app/build.gradle.kts)
        minSdk = 30
        targetSdk = 37
        versionCode = 5
        versionName = "1.4"
    }

    // Licht-Check (1.4): der Licht-Motor von StickLab liegt als libsllight.so in src/main/jniLibs. Beim Installieren auspacken
    // (ausführbare Datei im nativeLibraryDir) und nicht verändern, sonst stimmt die Prüfsumme in LightCheck nicht
    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/libsllight.so"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    testImplementation(libs.junit)
}
