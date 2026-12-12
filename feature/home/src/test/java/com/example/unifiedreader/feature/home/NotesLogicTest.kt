package com.example.unifiedreader.feature.home

import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.ReadableItemKind
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.feature.annotations.AnnotatedBook
import com.example.unifiedreader.feature.annotations.AnnotationPlace
import com.example.unifiedreader.feature.annotations.HighlightColor
import com.example.unifiedreader.feature.annotations.HighlightStyle
import com.example.unifiedreader.feature.annotations.NoteKinds
import com.example.unifiedreader.feature.annotations.ReaderHighlight
import com.example.unifiedreader.feature.annotations.chapterName
import com.example.unifiedreader.journal.JournalMediaType
import com.example.unifiedreader.journal.JournalReadingSession
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesLogicTest {
    private val zone = ZoneOffset.UTC
    private val kinds = NoteKinds.Defaults
    private val prince = AnnotatedBook("item-prince", "The Prince", "Niccolò Machiavelli")
    private val links = mapOf("item-prince" to "40")

    private fun at(text: String): Long = LocalDateTime.parse(text).toInstant(zone).toEpochMilli()

    private fun local(
        id: String,
        text: String,
        note: String? = null,
        kind: String = NoteKinds.defaultFor(note),
        updated: Long = 1_000L,
        remoteId: String? = null,
        waiting: Boolean = false,
        progression: Double = 0.2,
        chapter: String? = "ch. III",
        book: AnnotatedBook = prince,
    ) = ReaderHighlight(
        id = id,
        book = book,
        place = AnnotationPlace("ch3.xhtml", "{\"href\":\"ch3.xhtml\"}", chapter, progression),
        text = text,
        style = HighlightStyle.Highlight,
        color = HighlightColor.Yellow,
        note = note,
        createdAtEpochMillis = 500L,
        updatedAtEpochMillis = updated,
        kind = kind,
        remoteId = remoteId,
        waiting = waiting,
    )

    private fun desk(id: Long, uuid: String, bookId: String = "40", note: String = "", kind: String = "hl", updated: Long = 1_000L, text: String = "passage") =
        DeskNote(id = id, uuid = uuid, bookId = bookId, bookTitle = "Desk title $bookId", kind = kind, text = text, note = note, updatedAt = updated, createdAt = 400L, page = "23")

    @Test
    fun `one card per uuid, matched by uuid or by the desk id in the same book`() {
        val cards = unionNotes(
            local = listOf(
                local("phone-1", "made on the phone"),
                local("phone-2", "came from the desk", remoteId = "13"),
                local("phone-3", "a grimmory id that clashes", remoteId = "14", book = AnnotatedBook("item-other", "Other", null)),
            ),
            desk = listOf(desk(11, "phone-1"), desk(13, "desk-13"), desk(14, "desk-14", bookId = "40"), desk(15, "desk-only", bookId = "77")),
            deskBookOf = links::get,
            itemOf = { links.entries.firstOrNull { e -> e.value == it }?.key },
        )

        assertEquals(listOf("phone-1", "desk-13", "item-other-key", "desk-14", "desk-only"), cards.map { if (it.localId == "phone-3") "item-other-key" else it.key })
        val byUuid = cards.single { it.key == "phone-1" }
        assertEquals("phone-1", byUuid.localId)
        assertEquals("phone-1", byUuid.deskUuid)
        assertEquals("desk:40", byUuid.bookKey)
        assertEquals("23", byUuid.page)
        // The phone-3 card isn't in a desk book: its server id is another server's.
        val other = cards.single { it.localId == "phone-3" }
        assertNull(other.deskUuid)
        assertEquals("item:item-other", other.bookKey)
        val deskOnly = cards.single { it.key == "desk-only" }
        assertNull(deskOnly.localId)
        assertNull(deskOnly.itemId)
        assertEquals("Desk title 77", deskOnly.bookTitle)
    }

    @Test
    fun `the same desk note on two copies of a book here is still one card`() {
        val streamed = AnnotatedBook("katana_desk:item:40", "The Prince", "Niccolò Machiavelli")
        val books = links + ("katana_desk:item:40" to "40")

        val cards = unionNotes(
            local = listOf(
                local("copy", "came from the desk", remoteId = "13"),
                local("streamed", "came from the desk", remoteId = "13", book = streamed),
            ),
            desk = listOf(desk(13, "desk-13")),
            deskBookOf = books::get,
        ) { "item-prince" }

        assertEquals(listOf("desk-13"), cards.map { it.key })
        assertEquals("copy", cards.single().localId)
    }

    @Test
    fun `the newer change wins unless the phone's waits to reach the desk`() {
        fun one(phone: ReaderHighlight, theirs: DeskNote) = unionNotes(listOf(phone), listOf(theirs), links::get) { null }.single()

        val deskNewer = one(local("p", "x", note = "old words", updated = 1_000L), desk(1, "p", note = "new words", kind = "q", updated = 2_000L))
        assertEquals("new words", deskNewer.note)
        assertEquals("q", deskNewer.kind)

        val waiting = one(local("p", "x", note = "mine", updated = 1_000L, waiting = true), desk(1, "p", note = "theirs", kind = "q", updated = 2_000L))
        assertEquals("mine", waiting.note)
        assertEquals(NoteKinds.IDEA, waiting.kind)
    }

    @Test
    fun `search covers passage, note, book, kind and tags, and a tag search matches tags only`() {
        val cards = listOf(
            NoteCard(key = "a", bookKey = "b", bookTitle = "The Prince", text = "avoid war", note = "hard call", kind = "idea", tags = listOf("decisions")),
            NoteCard(key = "b", bookKey = "b", bookTitle = "The Prince", text = "sanjaks", kind = "fact", tags = listOf("history")),
            NoteCard(key = "c", bookKey = "z", bookTitle = "Zarathustra", note = "decisions are cheap", kind = "insp"),
        )
        assertEquals(listOf("a", "c"), cards.matching(ALL_KINDS, "decisions", kinds).map(NoteCard::key))
        assertEquals(listOf("a"), cards.matching(ALL_KINDS, "#dec", kinds).map(NoteCard::key))
        assertEquals(listOf("b"), cards.matching("fact", "", kinds).map(NoteCard::key))
        assertEquals(listOf("c"), cards.matching(ALL_KINDS, "inspiration", kinds).map(NoteCard::key))
        assertEquals(listOf("a", "b"), cards.matching(ALL_KINDS, "prince", kinds).map(NoteCard::key))
        assertTrue(cards.matching("q", "", kinds).isEmpty())
    }

    @Test
    fun `chapters in reading order and books newest first`() {
        val cards = listOf(
            NoteCard(key = "4", bookKey = "p", bookTitle = "P", chapter = "ch. IV", fraction = 0.4, updatedAt = 5),
            NoteCard(key = "3", bookKey = "p", bookTitle = "P", chapter = "ch. III", fraction = 0.3, updatedAt = 1),
            NoteCard(key = "3b", bookKey = "p", bookTitle = "P", chapter = "ch. III", fraction = 0.31, updatedAt = 2),
            NoteCard(key = "z", bookKey = "z", bookTitle = "Z", chapter = "Prologue", fraction = 0.1, updatedAt = 9),
        )
        assertEquals(listOf("ch. III" to listOf("3", "3b"), "ch. IV" to listOf("4")), cards.filter { it.bookKey == "p" }.chapters().map { (c, l) -> c to l.map(NoteCard::key) })
        assertEquals(listOf("z" to 1, "p" to 3), cards.books().map { it.key to it.count })
        assertEquals("Chapter III", chapterHeading("ch. III"))
        assertEquals("ch. III · p. 23", NoteCard(key = "k", bookKey = "b", bookTitle = "B", chapter = "Chapter III", page = "23").place)
    }

    @Test
    fun `a card's place the board's short way, never cut`() {
        assertEquals("ch. VIII · p. 23", chapterPlace("VIII.  THE ADVENTURE OF THE SPECKLED BAND", "23"))
        assertEquals("ch. II", chapterPlace("ADVENTURE  II.  THE RED-HEADED LEAGUE", null))
        assertEquals("ch. I", chapterPlace("ADVENTURE  I.  A SCANDAL IN BOHEMIA", ""))
        assertEquals("ch. 3 · p. 7", chapterPlace("Chapter 3: The Fall", "7"))
        assertEquals("ch. III · p. 23", chapterPlace("CHAPTER III — CONCERNING MIXED PRINCIPALITIES", "23"))
        assertEquals("ch. IV", chapterPlace("ch. iv", null))
        assertEquals("ch. I", chapterPlace("STAVE I. MARLEY'S GHOST", null))
        assertEquals("ch. 4", chapterPlace("Book II, Chapter 4", null))
        assertEquals("p. 23", chapterPlace(null, "23"))
        assertEquals("p. 23", chapterPlace("", " 23 "))
        assertNull(chapterPlace(null, null))
        assertNull(chapterPlace("", "0"))
        // A chapter with no number goes in whole, with the page alone for a line it doesn't fit.
        assertEquals(listOf("Prologue · p. 4", "p. 4"), placeOptions("Prologue", "4"))
        assertEquals(listOf("The Adventures of Sherlock Holmes"), placeOptions("The Adventures of Sherlock Holmes", null))
        assertEquals("I Am Legend", chapterPlace("I Am Legend", null))
        assertEquals("Mix", chapterPlace("Mix", null))
        // "BY", a title page's line, names no chapter.
        assertNull(chapterName("BY"))
        assertNull(chapterName(" of the "))
        assertNull(chapterName("* * *"))
        assertEquals("ADVENTURE I. A SCANDAL", chapterName("  ADVENTURE  I.\u00A0 A SCANDAL "))
        assertNull(chapterPlace("BY", null))
        assertEquals("p. 4", chapterPlace("BY", "4"))
        assertEquals("ch. VIII", chapterShort("VIII. THE ADVENTURE OF THE SPECKLED BAND"))
    }

    @Test
    fun `a card's chapter is this copy's when it names one, else the desk's, and never a title page line`() {
        fun one(phoneChapter: String?, deskChapter: String) =
            unionNotes(listOf(local("p", "x", chapter = phoneChapter)), listOf(desk(1, "p").copy(chapter = deskChapter)), links::get) { null }.single()

        assertEquals("ch. III", one("ch. III", "ch. I").chapter)
        assertEquals("ch. I", one("BY", "ch. I").chapter)
        assertEquals("ch. I", one(null, "ch. I").chapter)
        val by = one("BY", "")
        assertEquals("", by.chapter)
        assertEquals("p. 23", by.place)
        assertEquals("ADVENTURE I. A SCANDAL IN BOHEMIA", one("ADVENTURE  I.  A SCANDAL IN BOHEMIA", "").chapter)
        val deskOnly = unionNotes(emptyList(), listOf(desk(2, "d").copy(chapter = "BY")), links::get) { null }.single()
        assertEquals("", deskOnly.chapter)
    }

    @Test
    fun `review picks three due cards, the never reviewed first`() {
        val now = at("2026-12-05T12:00")
        val cards = listOf(
            NoteCard(key = "out", bookKey = "b", bookTitle = "B", reviewOut = true, createdAt = 1),
            NoteCard(key = "later", bookKey = "b", bookTitle = "B", reviewAt = now + 1, createdAt = 2),
            NoteCard(key = "due-old", bookKey = "b", bookTitle = "B", reviewAt = now - 10_000, createdAt = 3),
            NoteCard(key = "new-1", bookKey = "b", bookTitle = "B", createdAt = 40),
            NoteCard(key = "new-0", bookKey = "b", bookTitle = "B", createdAt = 30),
            NoteCard(key = "due-new", bookKey = "b", bookTitle = "B", reviewAt = now - 1, createdAt = 5),
        )
        assertEquals(listOf("new-0", "new-1", "due-old"), reviewPick(cards, now).map(NoteCard::key))
        assertEquals(now + 30L * 24 * 60 * 60 * 1000, reviewAgainAt(now))
        assertFalse(cards[0].dueForReview(now))
    }

    @Test
    fun `the exports`() {
        val cards = listOf(
            NoteCard(key = "1", bookKey = "p", bookTitle = "The Prince", bookAuthor = "Machiavelli", chapter = "ch. III", page = "23", fraction = 0.2,
                text = "avoid war", note = "hard call", kind = "idea", tags = listOf("decisions"), createdAt = at("2026-11-29T10:00")),
            NoteCard(key = "2", bookKey = "p", bookTitle = "The Prince", bookAuthor = "Machiavelli", chapter = "ch. IV", fraction = 0.3,
                text = "sanjaks, \"governors\"", kind = "fact", createdAt = at("2026-12-01T10:00")),
            NoteCard(key = "3", bookKey = "z", bookTitle = "Thus: Spake?", note = "Easy rise", kind = "insp", createdAt = at("2026-12-05T07:51")),
        )
        val book = NotesExports.book(cards.books().single { it.key == "p" }, cards.filter { it.bookKey == "p" }, kinds, zone)
        assertEquals("The Prince.md", book.name)
        assertEquals(
            "# The Prince\n*Machiavelli*\n\n## Chapter III\n\n> avoid war\n\nhard call\n\nIdea · p. 23 · #decisions · 2026-11-29\n\n---\n\n" +
                "## Chapter IV\n\n> sanjaks, \"governors\"\n\nFact · 2026-12-01\n\n---\n\n",
            book.text,
        )
        assertEquals(listOf("The Prince.md", "Thus Spake.md"), NotesExports.everyBook(cards, kinds, zone).map(ExportFile::name))
        assertEquals(listOf("Idea.md", "Fact.md", "Inspiration.md"), NotesExports.byKind(cards, kinds, zone).map(ExportFile::name))
        val csv = NotesExports.csv(cards, kinds, zone).text.split("\r\n")
        assertEquals("book,author,chapter,page,kind,tags,passage,note,created,updated", csv[0])
        assertEquals("The Prince,Machiavelli,ch. IV,,Fact,,\"sanjaks, \"\"governors\"\"\",,2026-12-01T10:00:00,", csv[2])
    }

    @Test
    fun `the phone's own journal, and its exports`() {
        val now = at("2026-12-05T18:00")
        val sessions = listOf(
            session("s1", "moby", "Moby-Dick", "2026-12-05T07:49", 16, fromPage = 10, toPage = 30, toPercent = 30.0),
            session("s2", "moby", "Moby-Dick", "2026-12-05T13:00", 9, fromPage = 30, toPage = 38, toPercent = 33.0),
            session("s3", "emma", "Emma", "2026-12-01T21:00", 30, fromPage = 0, toPage = 12, toPercent = 10.0),
        )
        val cards = listOf(
            NoteCard(key = "n1", bookKey = "item:moby", bookTitle = "Moby-Dick", itemId = "moby", note = "Ishmael is me", kind = "idea", createdAt = at("2026-12-05T08:00")),
            NoteCard(key = "h1", bookKey = "item:moby", bookTitle = "Moby-Dick", itemId = "moby", text = "Call me Ishmael", createdAt = at("2026-12-05T08:01")),
        )
        val words = listOf(JournalWordIn("leviathan", "a sea monster", "moby", at("2026-12-05T08:02")))
        val journal = LocalJournal.from(sessions, cards, words, JournalPeriod.Week, now, days = 7, zone = zone)

        assertEquals(7, journal.days.size)
        val today = journal.days.last()
        assertEquals("2026-12-05", today.day)
        assertEquals(25L * 60, today.seconds)
        assertEquals(28L, today.pages)
        assertEquals(2, today.sittings.size)
        assertEquals(listOf(JournalDayBook("moby", "Moby-Dick", 25L * 60, 28L, "device")), today.books)
        assertEquals(listOf(JournalKept("n1", "idea", "Ishmael is me", "moby", "")), today.kept)
        assertEquals(1L, today.highlights)
        assertEquals(listOf(JournalWord("leviathan", "a sea monster", "moby")), today.words)
        // This week: Monday 30 November to today.
        // Most time first: Emma's 30 minutes, then Moby-Dick's 25.
        assertEquals(listOf("emma", "moby"), journal.books.map(JournalBookRow::bookId))
        assertEquals(0.33, journal.books[1].fraction!!, 1e-9)
        assertEquals(2L, journal.books[1].notes)

        val days = JournalExports.days(journal, cards, kinds, zone)
        assertEquals(listOf("2026-12-01.md", "2026-12-05.md"), days.map(ExportFile::name))
        assertTrue(days[1].text.startsWith("# Saturday 5 December 2026\n\nRead 25 m in 2 sittings, ≈ 28 pages."))
        assertTrue(days[1].text.contains("- 07:49–08:05 · Moby-Dick · phone\n"))
        assertTrue(days[1].text.contains("- Idea: Ishmael is me\n"))
        // No passage in the journal.
        assertFalse(days[1].text.contains("Call me Ishmael"))
        val log = JournalExports.readingLog(journal, cards, zone).text.split("\r\n")
        assertEquals("2026-12-05,07:49,08:05,16,Moby-Dick,phone,18", log.first { it.startsWith("2026-12-05,07:49") })
        assertTrue(JournalExports.everything(journal, cards, kinds, 30, zone).text.contains("\"goalMinutes\":30"))
    }

    private fun session(id: String, item: String, title: String, start: String, minutes: Int, fromPage: Int, toPage: Int, toPercent: Double) =
        JournalReadingSession(
            id = id,
            itemId = item,
            sourceType = SourceType.LOCAL,
            libraryId = "local",
            itemTitle = title,
            coverUrl = null,
            itemKind = ReadableItemKind.BOOK,
            format = FormatType.EPUB,
            mediaType = JournalMediaType.BOOK,
            startedAtEpochMillis = at(start),
            endedAtEpochMillis = at(start) + minutes * 60_000L,
            durationMillis = minutes * 60_000L,
            fromPercent = null,
            toPercent = toPercent,
            fromPage = fromPage,
            toPage = toPage,
            pageCount = null,
        )
}
