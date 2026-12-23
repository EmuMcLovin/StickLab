package com.sticklab.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Änderungstext fürs Fenster, Beispiele in der Form der echten Release-Texte
class ReleaseNotesTest {

    @Test
    fun markdownBecomesPlainText() {
        val markdown = "Test version. Stable: [2.0](https://example.com).\r\n\r\n![Profiles](https://example.com/p.png)\r\n\r\n" +
            "## Fixed\r\n\r\n- **Saving a profile** works with `M2`.\r\n* Second\r\n  - Nested"
        val expected = "Test version. Stable: 2.0.\n\nFixed\n\n• Saving a profile works with M2.\n• Second\n  • Nested"
        assertEquals(expected, ReleaseNotes.toPlainText(markdown))
    }

    @Test
    fun emptyTextStaysEmpty() {
        assertEquals("", ReleaseNotes.toPlainText(" \r\n\r\n"))
    }

    @Test
    fun longTextIsCutBetweenWords() {
        val text = ReleaseNotes.toPlainText("word ".repeat(1000))
        assertTrue(text.length <= ReleaseNotes.MAX_LENGTH + 2)
        assertTrue(text.endsWith("word …"))
    }
}
