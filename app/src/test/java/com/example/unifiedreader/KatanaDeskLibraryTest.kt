package com.example.unifiedreader

import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.LocatorType
import com.example.unifiedreader.core.model.ReadableItemKind
import com.example.unifiedreader.core.model.ReadingProgress
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.SyncState
import com.example.unifiedreader.core.model.progress.ProgressSyncSnapshot
import com.example.unifiedreader.feature.reader.core.ReaderProgressSnapshot
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KatanaDeskLibraryTest {
    @After
    fun tearDown() = BackwardProgressOffers.clear()

    @Test
    fun `a page of the library reads as the desk sends it`() {
        val page = parseKatanaDeskLibraryPage(FIRST_PAGE)

        assertEquals(1_795_000_000_000L, page.cursor)
        assertEquals(25_312, page.total)
        assertEquals(12L, page.next)
        assertEquals(emptyList<String>(), page.gone)
        assertEquals(listOf("7", "9", "12"), page.books.map(KatanaDeskLibraryBook::id))
        assertEquals(
            KatanaDeskLibraryBook(
                id = "7",
                title = "A Wizard of Earthsea",
                author = "Ursula K. Le Guin",
                format = "epub",
                bookType = "EPUB",
                sizeBytes = 524_288L,
                folder = "Fiction/Le Guin",
                library = "Books",
                addedAt = 1_790_000_000_000L,
                updatedAt = 1_794_000_000_000L,
                hasCover = true,
                coverVersion = 0L,
                percentage = 41.5,
                readStatus = "READING",
                finishedAt = null,
                lastReadAt = 1_794_900_000_000L,
                md5 = "9e107d9d372bb6826bd81d3542a419d6",
            ),
            page.books[0],
        )
        // the last page
        assertNull(parseKatanaDeskLibraryPage("""{"cursor":5,"total":0,"books":[],"gone":[],"next":null}""").next)
    }

    @Test
    fun `a look at what changed says which books went`() {
        val page = parseKatanaDeskLibraryPage(
            """{"cursor":1795000100000,"total":25310,"gone":[3,4],"next":null,"books":[
                {"id":9,"gone":true},
                {"id":7,"title":"A Wizard of Earthsea","format":"epub","bookType":"EPUB","size":524288,"folder":"",
                 "library":"Books","cover":true,"coverV":1795000050000,"percentage":44.0,"readStatus":"READING",
                 "finishedAt":null,"lastReadAt":1795000090000}
            ]}""",
        )

        assertEquals(listOf("3", "4"), page.gone)
        assertEquals(KatanaDeskLibraryBook(id = "9", gone = true), page.books[0])
        assertNull(page.books[0].toReadableItem())
        assertEquals(1_795_000_050_000L, page.books[1].coverVersion)
    }

    @Test
    fun `an answer that isn't a library page never reads as an empty library`() {
        assertThrows(IllegalArgumentException::class.java) { parseKatanaDeskLibraryPage("""{"status":401}""") }
        assertThrows(IllegalArgumentException::class.java) { parseKatanaDeskLibraryPage("""{"books":[]}""") }
        assertThrows(Exception::class.java) { parseKatanaDeskLibraryPage("<html>Router</html>") }
        assertThrows(IllegalArgumentException::class.java) { parseKatanaDeskChanges("""{"places":[]}""") }
    }

    @Test
    fun `a desk book is a row of its own library, its folder kept as its tag`() {
        val item = requireNotNull(parseKatanaDeskLibraryPage(FIRST_PAGE).books[0].toReadableItem())

        assertEquals("katana_desk:item:7", item.id)
        assertEquals(SourceType.KATANA_DESK, item.sourceType)
        assertEquals("katana_desk:library:Books", item.libraryId)
        assertEquals("7", item.remoteId)
        assertEquals("EPUB", item.remoteFileType)
        assertEquals(512L, item.remoteFileSizeKb)
        assertEquals(FormatType.EPUB, item.format)
        assertEquals(ReadableItemKind.BOOK, item.kind)
        assertEquals("/katana-sync/v1/books/7/cover?v=0", item.coverUrl)
        assertEquals(1_790_000_000_000L, item.addedAtEpochMillis)
        assertEquals("Ursula K. Le Guin", item.bookMetadata?.author)
        assertEquals(listOf("Fiction/Le Guin"), item.bookMetadata?.tags)
        assertEquals(SourceType.KATANA_DESK, katanaDeskLibrary("Books").sourceType)
        assertEquals(item.libraryId, katanaDeskLibrary("Books").id)
    }

    @Test
    fun `a comic keeps the desk's type for its progress, and a new cover is a new cover`() {
        val comic = requireNotNull(parseKatanaDeskLibraryPage(FIRST_PAGE).books[1].toReadableItem())

        assertEquals(FormatType.CBZ, comic.format)
        assertEquals(ReadableItemKind.COMIC, comic.kind)
        assertEquals("CBX", comic.remoteFileType)
        assertEquals("katana_desk:library:Comics", comic.libraryId)
        // a cover set by hand on the PC is versioned: the cover's address (its cache key here) changes with it
        assertEquals("/katana-sync/v1/books/9/cover?v=1794000000123", comic.coverUrl)
        assertNull(comic.bookMetadata)
        assertEquals(emptyList<String>(), comic.comicMetadata?.tags)
    }

    @Test
    fun `a book Katana can't read has no row, and one with no library goes in Library`() {
        val books = parseKatanaDeskLibraryPage(FIRST_PAGE).books

        assertNull(books[2].toReadableItem())
        assertEquals("Library", books[2].libraryName())
        val noCover = books[2].copy(format = "pdf", bookType = "PDF").toReadableItem()
        assertEquals("katana_desk:library:Library", noCover?.libraryId)
        assertNull(noCover?.coverUrl)
        // the file's own extension tells AZW3 from AZW
        assertEquals(FormatType.AZW3, books[0].copy(format = "azw3", bookType = "AZW3").toReadableItem()?.format)
    }

    @Test
    fun `the desk's place is a share of the book, the end once it is read`() {
        val books = parseKatanaDeskLibraryPage(FIRST_PAGE).books

        assertEquals(
            ReadingProgress(
                itemId = "katana_desk:item:7",
                locatorType = LocatorType.PERCENT,
                percent = 0.415,
                updatedAtEpochMillis = 1_794_900_000_000L,
            ),
            books[0].toReadingProgress("katana_desk:item:7"),
        )
        val read = requireNotNull(books[1].toReadingProgress("katana_desk:item:9"))
        assertTrue(read.isFinished)
        assertEquals(1.0, read.percent!!, 0.0)
        assertEquals(1_793_000_000_000L, read.updatedAtEpochMillis)
        // finished once, now read again: the place it is at
        val again = books[1].copy(readStatus = "READING", percentage = 12.0, lastReadAt = 1_795_000_000_000L)
        assertEquals(0.12, again.toReadingProgress("i")!!.percent!!, 1e-9)
        assertFalse(again.toReadingProgress("i")!!.isFinished)
        // never opened
        assertNull(books[2].toReadingProgress("i"))
    }

    @Test
    fun `changes read with each book's latest place`() {
        val changes = parseKatanaDeskChanges(
            """{"cursor":1795000200000,"library":true,"places":[
                {"bookId":7,"percentage":44.0,"at":1795000100000,"fromDevice":false},
                {"bookId":12,"percentage":3.5,"at":1795000110000,"fromDevice":true},
                {"bookId":7,"percentage":45.5,"at":1795000150000,"fromDevice":false},
                {"percentage":1.0,"at":1}
            ]}""",
        )

        assertEquals(1_795_000_200_000L, changes.cursor)
        assertTrue(changes.library)
        assertNull(changes.problem)
        assertEquals(3, changes.places.size)
        assertTrue(changes.places[1].fromDevice)
        val latest = latestKatanaDeskPlaces(changes.places)
        assertEquals(setOf("7", "12"), latest.keys)
        assertEquals(45.5, latest.getValue("7").percentage!!, 0.0)
        assertEquals(0.455, latest.getValue("7").toReadingProgress("katana_desk:item:7")!!.percent!!, 1e-9)
        assertEquals(1_795_000_200_000L, changes.nextSince(since = 1L))
    }

    @Test
    fun `a full answer goes on from the desk's cursor, and a desk that couldn't look is asked again from the same time`() {
        val places = (1..KATANA_DESK_CHANGES_PLACES_MAX).map { index ->
            KatanaDeskPlace(bookId = "$index", percentage = 10.0, at = 1_000L + index, fromDevice = false)
        }
        // the desk's cursor is just before the last place it listed: the next look brings the rest
        val full = KatanaDeskChanges(cursor = 1_000L + KATANA_DESK_CHANGES_PLACES_MAX - 1, library = false, places = places)
        assertEquals(1_000L + KATANA_DESK_CHANGES_PLACES_MAX - 1, full.nextSince(since = 500L))

        val troubled = parseKatanaDeskChanges("""{"cursor":500,"library":false,"places":[],"problem":"database is locked"}""")
        assertEquals("database is locked", troubled.problem)
        assertEquals(500L, troubled.nextSince(since = 500L))
        // an older desk's quiet answer
        assertEquals(
            KatanaDeskChanges(cursor = 7L, library = false, places = emptyList()),
            parseKatanaDeskChanges("""{"cursor":7}"""),
        )
    }

    @Test
    fun `a precise place here at the desk's share is the same place`() {
        val local = snapshot(locatorType = LocatorType.CFI, cfi = "epubcfi(/6/8)", percent = 0.4153)
        val remote = ReadingProgress(itemId = ITEM, locatorType = LocatorType.PERCENT, percent = 0.415, updatedAtEpochMillis = 2L)

        assertTrue(katanaDeskLocalRefinesRemote(local, remote))
        assertFalse(katanaDeskLocalRefinesRemote(local, remote.copy(percent = 0.43)))
        assertFalse(katanaDeskLocalRefinesRemote(local.copy(locatorType = LocatorType.PERCENT), remote))
        assertFalse(katanaDeskLocalRefinesRemote(local, remote.copy(isFinished = true)))
        assertFalse(katanaDeskLocalRefinesRemote(local, null))
    }

    @Test
    fun `the book's own answer makes the library's share precise`() {
        val local = snapshot(locatorType = LocatorType.PERCENT, percent = 0.415, updatedAt = 10L)
        val remote = ReadingProgress(
            itemId = ITEM,
            locatorType = LocatorType.CFI,
            cfi = "epubcfi(/6/8)",
            percent = 0.4153,
            updatedAtEpochMillis = 10L,
        )

        assertTrue(katanaDeskRemoteRefinesLocal(local, remote))
        // an older read, a place still going up, or another share: the usual rules decide
        assertFalse(katanaDeskRemoteRefinesLocal(local, remote.copy(updatedAtEpochMillis = 9L)))
        assertFalse(katanaDeskRemoteRefinesLocal(local.copy(syncState = SyncState.DIRTY), remote))
        assertFalse(katanaDeskRemoteRefinesLocal(local, remote.copy(percent = 0.6)))
    }

    @Test
    fun `a live place ahead moves the book, one behind an open book is asked about`() {
        val item = requireNotNull(parseKatanaDeskLibraryPage(FIRST_PAGE).books[0].toReadableItem())
        val sessions = FakeReaderSessionStore(
            initialProgress = mapOf(
                item.id to ReaderProgressSnapshot(
                    itemId = item.id,
                    locatorType = LocatorType.PERCENT,
                    percent = 0.30,
                    updatedAtEpochMillis = 1_000L,
                ),
            ),
        )
        val store = ReaderSessionProgressStoreAdapter(sessions)

        applyKatanaDeskPlace(store, item, KatanaDeskPlace("7", 50.0, at = 2_000L, fromDevice = false), isOpen = true, nowEpochMillis = 3_000L)
        assertEquals(0.50, store.getProgress(item)!!.percent!!, 1e-9)

        applyKatanaDeskPlace(store, item, KatanaDeskPlace("7", 20.0, at = 2_500L, fromDevice = false), isOpen = true, nowEpochMillis = 3_000L)
        assertEquals(0.50, store.getProgress(item)!!.percent!!, 1e-9)
        val offer = BackwardProgressOffers.current(item.id)
        assertNotNull(offer)
        assertEquals(KATANA_DESK_NAME, offer!!.from)
        assertEquals(0.20, offer.server.percent!!, 1e-9)

        // a closed book keeps its place and asks when it opens: no offer now, no jump
        BackwardProgressOffers.clear()
        applyKatanaDeskPlace(store, item, KatanaDeskPlace("7", 20.0, at = 2_600L, fromDevice = false), isOpen = false, nowEpochMillis = 3_000L)
        assertEquals(0.50, store.getProgress(item)!!.percent!!, 1e-9)
        assertNull(BackwardProgressOffers.current(item.id))
    }

    private fun snapshot(
        locatorType: LocatorType,
        cfi: String? = null,
        percent: Double?,
        updatedAt: Long = 1L,
    ) = ProgressSyncSnapshot(
        itemId = ITEM,
        locatorType = locatorType,
        cfi = cfi,
        percent = percent,
        syncState = SyncState.CLEAN,
        updatedAtEpochMillis = updatedAt,
    )

    private companion object {
        const val ITEM = "katana_desk:item:7"

        // Shaped as the desk's library_json writes it (katana-desk-sync src-tauri/src/peer/library.rs).
        const val FIRST_PAGE = """{"cursor":1795000000000,"total":25312,"gone":[],"next":12,"books":[
            {"id":7,"title":"A Wizard of Earthsea","author":"Ursula K. Le Guin","format":"epub","bookType":"EPUB",
             "size":524288,"folder":"Fiction/Le Guin","library":"Books","addedAt":1790000000000,
             "updatedAt":1794000000000,"cover":true,"coverV":0,"percentage":41.5,"readStatus":"READING",
             "finishedAt":null,"lastReadAt":1794900000000,"md5":"9e107d9d372bb6826bd81d3542a419d6"},
            {"id":9,"title":"Saga 001","author":null,"format":"cbz","bookType":"CBX","size":10485760,"folder":"",
             "library":"Comics","addedAt":1790000000001,"updatedAt":1794000000123,"cover":true,
             "coverV":1794000000123,"percentage":100.0,"readStatus":"READ","finishedAt":1793000000000,
             "lastReadAt":1793000000000,"md5":null},
            {"id":12,"title":"Taxes 2025","author":null,"format":"docx","bookType":"DOCX","size":100,"folder":"",
             "library":null,"addedAt":1790000000002,"updatedAt":1790000000002,"cover":false,"coverV":0,
             "percentage":null,"readStatus":null,"finishedAt":null,"lastReadAt":null,"md5":null}
        ]}"""
    }
}
