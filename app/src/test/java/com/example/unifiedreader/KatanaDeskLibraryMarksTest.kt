package com.example.unifiedreader

import com.example.unifiedreader.feature.home.HomeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KatanaDeskLibraryMarksTest {
    @Test
    fun aBookOfTheDesksLibraryHasItsDeskId() {
        assertEquals("18", katanaDeskLibraryBookId("katana_desk:item:18"))
    }

    @Test
    fun otherBooksHaveNone() {
        assertNull(katanaDeskLibraryBookId("document-d5b0eba0"))
        assertNull(katanaDeskLibraryBookId("grimmory:item:18"))
        assertNull(katanaDeskLibraryBookId("katana_desk:item:"))
        assertNull(katanaDeskLibraryBookId("katana_desk:library:Books"))
    }

    @Test
    fun linksKeepOnlyTheDesksOwnBooks() {
        val links = katanaDeskLibraryLinks(listOf("katana_desk:item:18", "document-5fe5eb29", "katana_desk:item:9"))

        assertEquals(mapOf("katana_desk:item:18" to "18", "katana_desk:item:9" to "9"), links)
    }

    @Test
    fun aBookOfAnEarlierDesksLibrarySyncsWithNoDeskAndComesBackWithItsOwn() {
        val leftBehind = katanaDeskLeftBehindId("old", "katana_desk:item:18")

        // Another desk's book 18 is another book: the marks left behind aren't a book of any desk's library.
        assertNull(katanaDeskLibraryBookId(leftBehind))
        assertTrue(isKatanaDeskLeftBehind(leftBehind))
        assertEquals(emptyMap<String, String>(), katanaDeskLibraryLinks(listOf(leftBehind)))
        // Paired again with the desk they came from, they're its book 18 once more; never another desk's.
        assertEquals("katana_desk:item:18", katanaDeskBookBack("old", leftBehind))
        assertNull(katanaDeskBookBack("new", leftBehind))
    }

    @Test
    fun aBookOfAnEarlierDesksLibrarySaysWhereItIsWhenOpened() {
        val otherwise = "That book isn't on this device's list yet."

        assertEquals(KATANA_DESK_OTHER_PC_BOOK, katanaDeskBookNotHere(katanaDeskLeftBehindId("old", "katana_desk:item:18"), otherwise))
        assertEquals(otherwise, katanaDeskBookNotHere("katana_desk:item:18", otherwise))
        assertEquals(otherwise, katanaDeskBookNotHere(null, otherwise))
    }

    @Test
    fun aBookNotHereOnAPhoneWithNoDeskIsGoneNotWaitingForASync() {
        assertEquals("That book isn't in this device's library anymore.", bookNotHereText("document-1", HomeSource.Phone))
        assertEquals(
            "That book isn't on this device's list yet. It comes with the next sync.",
            bookNotHereText("katana_desk:item:18", HomeSource.Desk),
        )
        assertEquals(KATANA_DESK_OTHER_PC_BOOK, bookNotHereText(katanaDeskLeftBehindId("old", "katana_desk:item:18"), HomeSource.Phone))
    }

    @Test
    fun aBookOfTheDesksLibraryWithALinkedCopyHereOpensAsTheCopy() {
        val links = mapOf("document-a" to "18", "katana_desk:item:18" to "18", "document-b" to "7")

        assertEquals("document-a", katanaDeskCopyOf("katana_desk:item:18", links))
        assertEquals("document-b", katanaDeskCopyOf("katana_desk:item:7", links))
        // No copy here, or not a book of the desk's library: it opens as itself.
        assertNull(katanaDeskCopyOf("katana_desk:item:20", links))
        assertNull(katanaDeskCopyOf("document-a", links))
    }
}
