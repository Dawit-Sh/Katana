package com.example.unifiedreader.feature.annotations

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChapterNamesTest {
    @Test
    fun `a chapter with a number reads the board's short way`() {
        assertEquals("ch. VIII", shortChapter("VIII. THE ADVENTURE OF THE SPECKLED BAND"))
        assertEquals("ch. II", shortChapter("ADVENTURE II. THE RED-HEADED LEAGUE"))
        assertEquals("ch. 3", shortChapter("Chapter 3: The Fall"))
    }

    @Test
    fun `a chapter without a number keeps its name, and a title page's line is no chapter`() {
        assertEquals("Prologue", shortChapter("  Prologue "))
        assertNull(shortChapter("BY"))
        assertNull(shortChapter(""))
        assertNull(shortChapter(null))
    }
}
