package com.example.unifiedreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
    fun theBooksOfAnEarlierDeskStayOutWithAnyOtherDesk() {
        val stored = mapOf(
            "study" to setOf("katana_desk:item:18", "katana_desk:item:20"),
            "old" to setOf("katana_desk:item:3"),
        )

        assertEquals(setOf("katana_desk:item:18", "katana_desk:item:20", "katana_desk:item:3"), katanaDeskLeftBehind(stored, "new"))
        // Paired again with the desk they came from, its own books sync once more.
        assertEquals(setOf("katana_desk:item:3"), katanaDeskLeftBehind(stored, "study"))
    }
}
