package com.example.unifiedreader.feature.reader.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.publication.Href
import org.readium.r2.shared.publication.Link
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class EpubTocTitlesTest {
    // The first file of AMF's "The Adventures of Sherlock Holmes": its title page, the contents, then Adventure I.
    private val sherlock = """
        <?xml version="1.0" encoding="utf-8"?>
        <!DOCTYPE html>
        <html xmlns="http://www.w3.org/1999/xhtml" lang="en"><head><title>BY</title></head><body>
        <center><h1>THE ADVENTURES OF<br/>SHERLOCK HOLMES</h1><br/><h3>BY</h3><br/><h2>SIR ARTHUR CONAN DOYLE</h2>
        <h2>CONTENTS</h2></center>
        <p>I. A Scandal in Bohemia</p>
        <h3><a id="1">ADVENTURE  I.  A SCANDAL IN BOHEMIA</a></h3>
        <h4>I.</h4>
        <p>To Sherlock Holmes she is always <i>the</i> woman.</p>
        <h3>ADVENTURE II. THE RED-HEADED LEAGUE</h3>
        </body></html>
    """.trimIndent()

    @Test
    fun aTitlePageLineIsNoChapterName() {
        assertFalse(isEpubChapterName("BY"))
        assertFalse(isEpubChapterName(" by "))
        assertFalse(isEpubChapterName("OF THE"))
        assertFalse(isEpubChapterName("* * *"))
        assertFalse(isEpubChapterName(""))
        assertFalse(isEpubChapterName(null))
        assertTrue(isEpubChapterName("ADVENTURE  II.  THE RED-HEADED LEAGUE"))
        assertTrue(isEpubChapterName("I"))
        assertTrue(isEpubChapterName("Of Mice"))
        assertTrue(isEpubChapterName("Contents"))
    }

    @Test
    fun theChapterHeadingAfterTheTitlePageLine() {
        val bytes = sherlock.toByteArray()

        assertEquals("ADVENTURE I. A SCANDAL IN BOHEMIA", epubHeadingAfter(bytes, isHtml = false, title = "BY"))
        assertEquals("ADVENTURE I. A SCANDAL IN BOHEMIA", epubHeadingAfter(bytes, isHtml = true, title = "by"))
        // A title no heading reads: nothing to go by.
        assertNull(epubHeadingAfter(bytes, isHtml = false, title = "Preface"))
    }

    @Test
    fun aTitleThatNamesNoChapterIsNotShown() {
        val entries = listOf(
            tocEntry(id = "0", title = "The Adventures of Sherlock Holmes", href = "title.xhtml", progression = 0.0),
            tocEntry(id = "1", title = "BY", href = "c0001.xhtml", progression = 0.01),
            tocEntry(id = "2", title = "ADVENTURE  II.  THE RED-HEADED LEAGUE", href = "c0002.xhtml", progression = 0.1),
        )

        assertNull(entries.currentEpubChapterTitle(currentProgress = 0.05, currentHref = "c0001.xhtml"))
        assertEquals(
            "ADVENTURE  II.  THE RED-HEADED LEAGUE",
            entries.currentEpubChapterTitle(currentProgress = 0.12, currentHref = "c0002.xhtml"),
        )
    }

    private fun tocEntry(id: String, title: String, href: String, progression: Double?): EpubTocEntry = EpubTocEntry(
        id = id,
        title = title,
        depth = 0,
        href = href,
        progression = progression,
        position = null,
        link = Link(href = checkNotNull(Href(href)), title = title),
    )
}
