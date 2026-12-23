package com.sticklab.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

// Die einzige Stelle in StickLab, die ins Internet geht (UPDATE_PLAN Regel 1). Sie holt nur zwei Dinge vom eigenen
// GitHub-Projekt: die Liste der Releases und die APK eines Releases. Geschickt wird dabei nichts über den Nutzer oder das
// Gerät; GitHub sieht wie bei jeder Webseite die Internet-Adresse.
// Alle Funktionen warten auf das Netz, darum nie im Haupt-Thread aufrufen. Fehler kommen als IOException oder JSONException
object GitHubClient {

    private const val RELEASES_URL = "https://api.github.com/repos/EmuMcLovin/StickLab/releases?per_page=20"

    // GitHub verlangt einen Namen des Programms. Bewusst ohne Version und Gerät
    private const val USER_AGENT = "StickLab"

    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 20_000

    // 20 Releases mit Text sind unter 200 KB. Mehr als 1 MB ist keine normale Antwort
    private const val MAX_LIST_BYTES = 1024 * 1024
    private const val BUFFER_BYTES = 64 * 1024

    fun loadReleases(): List<ReleaseData> {
        val text = open(RELEASES_URL) { connection ->
            connection.inputStream.use { readLimited(it, MAX_LIST_BYTES) }.toString(Charsets.UTF_8)
        }
        val list = JSONArray(text)
        return (0 until list.length()).map { releaseOf(list.getJSONObject(it)) }
    }

    // Lädt die APK in target und prüft dabei Größe und Prüfsumme (Regel 2). Passt etwas nicht, ist die Datei wieder weg.
    // onProgress meldet 0–100, isCancelled beendet das Laden mit einer IOException
    fun downloadApk(release: AppRelease, target: File, onProgress: (Int) -> Unit, isCancelled: () -> Boolean) {
        try {
            val sha256 = open(release.apkUrl) { connection ->
                connection.inputStream.use { copyAndHash(it, target, release.sizeBytes, onProgress, isCancelled) }
            }
            if (target.length() != release.sizeBytes) throw IOException("Größe ${target.length()} statt ${release.sizeBytes}")
            if (sha256 != release.sha256) throw IOException("Prüfsumme passt nicht")
        } catch (e: IOException) {
            target.delete()
            throw e
        }
    }

    // Öffnet eine Adresse, gibt die Verbindung weiter und schließt sie. Java folgt Weiterleitungen nur innerhalb von HTTPS
    // (GitHub leitet den Download auf einen eigenen Dateiserver um); zur Sicherheit wird das am Ende noch einmal geprüft
    private fun <T> open(address: String, read: (HttpsURLConnection) -> T): T {
        val connection = URL(address).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("User-Agent", USER_AGENT)
            val status = connection.responseCode
            if (status != HttpsURLConnection.HTTP_OK) throw IOException("GitHub antwortet mit $status")
            if (connection.url.protocol != "https") throw IOException("Weiterleitung ohne HTTPS")
            return read(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
        val bytes = input.readNBytesCompat(maxBytes + 1)
        if (bytes.size > maxBytes) throw IOException("Antwort zu groß")
        return bytes
    }

    // InputStream.readNBytes gibt es erst ab Android 13, StickLab läuft ab Android 11
    private fun InputStream.readNBytesCompat(limit: Int): ByteArray {
        val result = ByteArray(limit)
        var filled = 0
        while (filled < limit) {
            val count = read(result, filled, limit - filled)
            if (count < 0) break
            filled += count
        }
        return result.copyOf(filled)
    }

    // Schreibt den Strom in die Datei und rechnet die Prüfsumme gleich mit. Kommt mehr als angekündigt, sofort Schluss
    private fun copyAndHash(
        input: InputStream,
        target: File,
        expectedBytes: Long,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_BYTES)
        var total = 0L
        target.outputStream().use { output ->
            while (true) {
                if (isCancelled()) throw IOException("Abgebrochen")
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > expectedBytes) throw IOException("Datei größer als angekündigt")
                output.write(buffer, 0, count)
                digest.update(buffer, 0, count)
                onProgress((total * 100 / expectedBytes).toInt())
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun releaseOf(json: JSONObject): ReleaseData {
        val assets = json.getJSONArray("assets")
        return ReleaseData(
            tag = json.getString("tag_name"),
            isPrerelease = json.getBoolean("prerelease"),
            isDraft = json.getBoolean("draft"),
            body = json.textOrEmpty("body"),
            assets = (0 until assets.length()).map { assetOf(assets.getJSONObject(it)) },
        )
    }

    private fun assetOf(json: JSONObject) = AssetData(
        name = json.getString("name"),
        url = json.getString("browser_download_url"),
        sizeBytes = json.getLong("size"),
        digest = json.textOrEmpty("digest"),
    )

    // optString macht aus einem leeren Feld (null) das Wort "null", darum vorher nachsehen
    private fun JSONObject.textOrEmpty(key: String): String = if (isNull(key)) "" else getString(key)
}
