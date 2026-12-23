package com.sticklab.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Reihenfolge der Versionen: Ein Fehler hier böte ein altes Update an oder verschwiege ein neues
class AppVersionTest {

    private fun version(text: String) = requireNotNull(AppVersion.parse(text)) { text }

    @Test
    fun versionsAreOrderedFromOldToNew() {
        val ordered = listOf("1.0", "2.0", "2.0.1", "2.1-beta1", "2.1-beta2", "2.1-beta10", "2.1", "2.1.1", "2.10", "3.0-beta1")
        assertEquals(ordered, ordered.shuffled().sortedBy(::version))
    }

    @Test
    fun tagAndAppNameAreTheSameVersion() {
        assertEquals(version("2.1-beta1"), version("v2.1-beta1"))
        assertEquals(0, version("2.1").compareTo(version("2.1.0")))
    }

    @Test
    fun knowsTestVersions() {
        assertTrue(version("2.1-beta1").isBeta)
        assertFalse(version("2.1").isBeta)
    }

    @Test
    fun otherFormatsAreNoVersion() {
        listOf(null, "", "latest", "2.", "2.1beta1", "2.1-beta", "2.1-rc1", "v", "2.1 beta 1", "99999999999.1").forEach {
            assertNull("$it", AppVersion.parse(it))
        }
    }
}
