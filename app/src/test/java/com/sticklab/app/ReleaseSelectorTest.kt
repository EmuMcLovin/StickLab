package com.sticklab.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Welches Update wird angeboten? Wichtigste Regeln: Testversionen nur für Tester, nie eine ältere Version,
// nie eine Datei ohne Prüfsumme oder von einer fremden Adresse
class ReleaseSelectorTest {

    private val sha = "fa70215af0a9957d5987d0b7835d2938bdd06fc7d0dfe0521ab14772d118535f"

    private fun apk(
        tag: String,
        url: String = "${ReleaseSelector.DOWNLOAD_PREFIX}$tag/StickLab.apk",
        size: Long = 6_905_544,
        digest: String = "sha256:$sha",
    ) = AssetData("StickLab.apk", url, size, digest)

    private fun release(
        tag: String,
        prerelease: Boolean = false,
        draft: Boolean = false,
        assets: List<AssetData> = listOf(apk(tag)),
    ) = ReleaseData(tag, prerelease, draft, "Notes", assets)

    private fun offered(installed: String, vararg releases: ReleaseData): String? =
        ReleaseSelector.newestUpdate(requireNotNull(AppVersion.parse(installed)), releases.toList())?.name

    @Test
    fun offersTheNewestVersionInAnyOrder() {
        assertEquals("2.2", offered("2.0", release("v2.1"), release("v2.2"), release("v2.0")))
    }

    @Test
    fun offersNothingWhenUpToDateOrNewer() {
        assertNull(offered("2.1", release("v2.1"), release("v2.0")))
        assertNull(offered("2.2", release("v2.1")))
        assertNull(offered("2.1"))
    }

    @Test
    fun finishedVersionNeverGetsATestVersion() {
        assertNull(offered("2.0", release("v2.1-beta2", prerelease = true)))
        // Auch dann nicht, wenn nur eins von beiden Zeichen gesetzt ist (Haken "Pre-release" vergessen)
        assertNull(offered("2.0", release("v2.1-beta2", prerelease = false)))
        assertNull(offered("2.0", release("v2.1", prerelease = true)))
    }

    @Test
    fun testVersionGetsTestVersionsAndTheFinishedOne() {
        assertEquals("2.1-beta2", offered("2.1-beta1", release("v2.0"), release("v2.1-beta2", prerelease = true)))
        assertEquals("2.1", offered("2.1-beta1", release("v2.1-beta2", prerelease = true), release("v2.1")))
    }

    @Test
    fun draftsAndUnreadableNamesAreIgnored() {
        assertNull(offered("2.0", release("v2.1", draft = true), release("nightly")))
    }

    @Test
    fun unsafeFilesAreNeverOffered() {
        val prefix = ReleaseSelector.DOWNLOAD_PREFIX
        val unsafe = listOf(
            apk("v2.1", url = "https://example.com/StickLab.apk"),
            apk("v2.1", url = prefix.replace("https", "http") + "v2.1/StickLab.apk"),
            apk("v2.1", url = prefix + "../../../Other/App/releases/download/v1/App.apk"),
            apk("v2.1", digest = ""),
            apk("v2.1", digest = "sha256:abc"),
            apk("v2.1", digest = "md5:$sha"),
            apk("v2.1", size = 0),
            apk("v2.1", size = ReleaseSelector.MAX_APK_BYTES + 1),
        )
        unsafe.forEach { assertNull("$it", offered("2.0", release("v2.1", assets = listOf(it)))) }
        assertNull(offered("2.0", release("v2.1", assets = emptyList())))
        // Zwei APKs: unklar, welche die richtige ist
        assertNull(offered("2.0", release("v2.1", assets = listOf(apk("v2.1"), apk("v2.1")))))
    }

    @Test
    fun checksumIsStoredWithoutPrefix() {
        val installed = requireNotNull(AppVersion.parse("2.0"))
        val upper = release("v2.1", assets = listOf(apk("v2.1", digest = "sha256:${sha.uppercase()}")))
        assertEquals(sha, ReleaseSelector.newestUpdate(installed, listOf(upper))?.sha256)
    }
}
