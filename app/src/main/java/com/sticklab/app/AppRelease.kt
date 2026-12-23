package com.sticklab.app

// Eine Version von StickLab auf GitHub mit allem, was das Update braucht.
// name = Anzeige ohne "v" ("2.1-beta2"), notes = Änderungen als einfacher Text (ReleaseNotes),
// sha256 = Prüfsumme, die GitHub zur APK nennt
data class AppRelease(
    val name: String,
    val version: AppVersion,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val sha256: String,
)

// Rohdaten eines Releases, so wie GitHub sie liefert (GitHubReleases liest sie aus der Antwort)
data class ReleaseData(
    val tag: String,
    val isPrerelease: Boolean,
    val isDraft: Boolean,
    val body: String,
    val assets: List<AssetData>,
)

// Eine Datei an einem Release. digest = "sha256:<64 Zeichen>", leer = GitHub nennt keine Prüfsumme
data class AssetData(val name: String, val url: String, val sizeBytes: Long, val digest: String)

// Wählt aus allen Releases das passende Update. Nur Rechnung (geprüft auf dem Laptop: ReleaseSelectorTest)
object ReleaseSelector {

    // Nur Dateien aus dem eigenen Projekt auf GitHub (UPDATE_PLAN Regel 1)
    const val DOWNLOAD_PREFIX = "https://github.com/EmuMcLovin/StickLab/releases/download/"

    // StickLab hat rund 7 MB. Alles über 50 MB ist sicher keine StickLab-APK und wird nicht geladen
    const val MAX_APK_BYTES = 50L * 1024 * 1024

    private const val DIGEST_PREFIX = "sha256:"
    private val SHA256_FORMAT = Regex("^[0-9a-f]{64}$")

    // Das neueste Release, das neuer ist als die installierte Version, sonst null.
    // Testversionen bekommt nur angeboten, wer selbst eine Testversion hat (Entscheidung U4)
    fun newestUpdate(installed: AppVersion, releases: List<ReleaseData>): AppRelease? = releases
        .filter { !it.isDraft && (installed.isBeta || !it.isPrerelease) }
        .mapNotNull(::toAppRelease)
        .filter { it.version > installed && (installed.isBeta || !it.version.isBeta) }
        .maxByOrNull { it.version }

    // null = Name nicht lesbar oder nicht genau eine brauchbare APK
    private fun toAppRelease(data: ReleaseData): AppRelease? {
        val version = AppVersion.parse(data.tag) ?: return null
        val apk = data.assets.filter { it.name.endsWith(".apk") }.singleOrNull(::isUsable) ?: return null
        return AppRelease(
            name = data.tag.trim().removePrefix("v"),
            version = version,
            notes = ReleaseNotes.toPlainText(data.body),
            apkUrl = apk.url,
            sizeBytes = apk.sizeBytes,
            sha256 = sha256Of(apk.digest).orEmpty(),
        )
    }

    // Ohne Prüfsumme, mit fremder Adresse oder unmöglicher Größe wird eine Datei nie angeboten.
    // ".." wäre ein Weg aus dem eigenen Projekt heraus
    private fun isUsable(asset: AssetData): Boolean =
        asset.url.startsWith(DOWNLOAD_PREFIX) && ".." !in asset.url &&
            asset.sizeBytes in 1..MAX_APK_BYTES && sha256Of(asset.digest) != null

    private fun sha256Of(digest: String): String? =
        digest.takeIf { it.startsWith(DIGEST_PREFIX) }?.removePrefix(DIGEST_PREFIX)?.lowercase()?.takeIf(SHA256_FORMAT::matches)
}

// Macht aus dem Änderungstext von GitHub (Markdown = Text mit Zeichen für Überschriften, Fett und Listen) einfachen Text
// für das Fenster. Bilder fallen weg, von Links bleibt nur der Text (UPDATE_PLAN Regel 6).
// Nur Rechnung (geprüft auf dem Laptop: ReleaseNotesTest)
object ReleaseNotes {

    // Länger liest im Fenster niemand, der ganze Text steht auf GitHub
    const val MAX_LENGTH = 1500
    private const val CUT_MARK = " …"

    private val IMAGE = Regex("!\\[[^\\]]*]\\([^)]*\\)")
    private val LINK = Regex("\\[([^\\]]*)]\\([^)]*\\)")
    private val HEADING = Regex("^#{1,6}\\s+")
    private val QUOTE = Regex("^>\\s?")
    private val LIST_MARK = Regex("^(\\s*)[-*]\\s+")
    private val BOLD_OR_CODE = Regex("\\*\\*|`")
    private val MANY_EMPTY_LINES = Regex("\n{3,}")

    fun toPlainText(markdown: String): String {
        val plain = markdown.replace("\r\n", "\n").lines().joinToString("\n", transform = ::plainLine)
        return shorten(plain.replace(MANY_EMPTY_LINES, "\n\n").trim())
    }

    private fun plainLine(line: String): String = line
        .replace(IMAGE, "")
        .replace(LINK, "$1")
        .replace(QUOTE, "")
        .replace(HEADING, "")
        .replace(LIST_MARK, "$1• ")
        .replace(BOLD_OR_CODE, "")
        .trimEnd()

    // Zu lang: am letzten Leerzeichen abschneiden, damit kein Wort zerteilt wird
    private fun shorten(text: String): String {
        if (text.length <= MAX_LENGTH) return text
        val cut = text.take(MAX_LENGTH)
        val lastSpace = cut.indexOfLast(Char::isWhitespace)
        return (if (lastSpace > 0) cut.take(lastSpace) else cut).trimEnd() + CUT_MARK
    }
}
