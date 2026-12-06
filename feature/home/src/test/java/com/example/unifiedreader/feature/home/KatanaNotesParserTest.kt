package com.example.unifiedreader.feature.home

import com.example.unifiedreader.feature.annotations.NoteKind
import com.example.unifiedreader.feature.annotations.NoteKinds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KatanaNotesParserTest {
    private fun fixture(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("katana/$name")) { "no fixture $name" }.readText()

    @Test
    fun `reads the desk's cards, the removed uuids and the kinds`() {
        val notes = KatanaNotesParser.notes(fixture("notes.json"))

        assertEquals(1764950400000L, notes.at)
        // The card with no uuid can't be told apart: left out.
        assertEquals(listOf("6f1c2a9e-1111-4c1d-9e0a-aa0000000012", "phone-1", "note-only"), notes.notes.map(DeskNote::uuid))
        val first = notes.notes[0]
        assertEquals(12L, first.id)
        assertEquals("40", first.bookId)
        assertEquals("The Prince", first.bookTitle)
        assertEquals("Niccolò Machiavelli", first.bookAuthor)
        assertEquals("idea", first.kind)
        assertEquals(listOf("decisions", "war"), first.tags)
        assertEquals("ch. III", first.chapter)
        assertEquals("23", first.page)
        assertEquals(0.21, first.fraction!!, 1e-9)
        assertNull(first.reviewAt)
        assertFalse(first.reviewOut)
        assertEquals(1767168000000L, notes.notes[1].reviewAt)

        val noteOnly = notes.notes[2]
        assertEquals("41", noteOnly.bookId)
        assertEquals("", noteOnly.text)
        assertEquals("Easy rise, hard summit.", noteOnly.note)
        // Tags written as text: split, lowercase, no '#'.
        assertEquals(listOf("rome", "ideas"), noteOnly.tags)
        assertEquals("", noteOnly.chapter)
        // A percent reads as a fraction; 1 reads as true.
        assertEquals(0.95, noteOnly.fraction!!, 1e-9)
        assertTrue(noteOnly.reviewOut)

        assertEquals(listOf("old-uuid"), notes.gone)
        // Colours lower-cased, a colour that isn't one falls back, Highlight always stays.
        assertEquals(
            listOf(
                NoteKind("idea", "Idea", "#ff8a6b"),
                NoteKind("q", "Question", "#b79cff"),
                NoteKind("insp", "Inspiration", "#ffd84d"),
                NoteKind("hl", "Highlight", "#b79cff"),
            ),
            notes.kinds,
        )
    }

    @Test
    fun `no kinds from the desk means the six defaults`() {
        assertEquals(NoteKinds.Defaults, KatanaNotesParser.notes("""{"at":1,"notes":[]}""").kinds)
    }

    @Test
    fun `a later answer laid over an earlier one`() {
        val first = KatanaNotesParser.notes(fixture("notes.json"))
        val later = DeskNotes(
            at = 1764950500000L,
            notes = listOf(first.notes[1].copy(note = "now with words", updatedAt = 1764950450000L)),
            gone = listOf("note-only"),
        )
        val both = first.then(later)

        assertEquals(1764950500000L, both.at)
        assertEquals(listOf("6f1c2a9e-1111-4c1d-9e0a-aa0000000012", "phone-1"), both.notes.map(DeskNote::uuid))
        assertEquals("now with words", both.notes[1].note)
        assertEquals(first.kinds, both.kinds)
    }

    @Test
    fun `reads a peek, and a hidden one shows nothing after the passage`() {
        val peek = KatanaNotesParser.peek(fixture("peek.json"))
        assertEquals("The paragraph before.", peek.before)
        assertEquals("a blunder ought never to be perpetrated to avoid war", peek.para.substring(peek.markStart, peek.markEnd))
        assertEquals("The paragraph after.", peek.after)
        assertFalse(peek.hidden)
        assertEquals("ch. III", peek.chapter)

        val hidden = KatanaNotesParser.peek(fixture("peek-hidden.json"))
        assertTrue(hidden.hidden)
        assertNull(hidden.after)
        // A mark past the end of the paragraph stays inside it.
        assertEquals(7, hidden.markStart)
        assertEquals(hidden.para.length, hidden.markEnd)
        assertEquals("", hidden.page)
    }

    @Test
    fun `reads the journal's days and books`() {
        val journal = KatanaNotesParser.journal(fixture("journal.json"))
        assertEquals("month", journal.period)
        assertEquals(listOf("2026-12-04", "2026-12-05"), journal.days.map(JournalDay::day))
        val day = journal.days[1]
        assertEquals(1500L, day.seconds)
        assertEquals(1080L, day.pcSeconds)
        assertEquals(420L, day.deviceSeconds)
        assertEquals(47L, day.pages)
        assertEquals(listOf(true, false, true), day.sittings.map(HomeSitting::onPc))
        assertEquals(listOf("40", "77", "9"), day.sittings.map(HomeSitting::bookId))
        assertEquals(listOf("40", "", "9"), day.books.map(JournalDayBook::bookId))
        assertEquals("both", day.books[2].device)
        // Kept: his own words only; a card with none is left out.
        assertEquals(listOf(JournalKept("6f1c2a9e-1111-4c1d-9e0a-aa0000000012", "insp", "Easy rise, hard summit.", "40", "ch. VII")), day.kept)
        assertEquals(2L, day.highlights)
        assertEquals(listOf(JournalWord("desist", "to stop doing something", "40")), day.words)
        assertEquals(1, journal.books.size)
        assertEquals(JournalBookRow("40", "The Prince", "Niccolò Machiavelli", 6420, 257, 9, 7, 11, 1764914280000L, 0.31), journal.books[0])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `an answer that isn't an object throws`() {
        KatanaNotesParser.notes("[1,2]")
    }

    @Test
    fun `the dashboard's round 3 fields`() {
        val d = HomeDashboardParser.parse(
            """{"kept":{"highlights":8,"words":26,"notes":7,"latest":[
                 {"type":"word","id":5,"kind":"word","text":"gruel · thin porridge","bookId":1,"chapter":null},
                 {"type":"note","id":"u-2","kind":"idea","text":"my own thought","bookId":"2","chapter":"ch. I"},
                 {"type":"note","id":3,"kind":"idea","text":"","bookId":2}]},
               "library":{"kinds":[["Unsorted",440,5],["Fiction",13827,10],["Comics",0,0]]},
               "devices":[{"id":"pc","name":"NZXT","kind":"pc","lastSeenAt":1764950400000,"online":true},
                          {"id":"ph1","name":"Galaxy A15","kind":"phone","lastSeenAt":null,"online":false}],
               "goalDays":[["2026-11-29",1800],["2026-12-05",1500]]}""",
        )
        assertEquals(
            listOf(
                HomeKeptItem(isWord = true, id = "5", kind = "word", text = "gruel · thin porridge", bookId = "1", chapter = ""),
                HomeKeptItem(isWord = false, id = "u-2", kind = "idea", text = "my own thought", bookId = "2", chapter = "ch. I"),
            ),
            d.keptLatest,
        )
        // Most books first; an empty kind left out.
        assertEquals(listOf("Fiction", "Unsorted"), d.library.kinds.map(HomeFormatShare::name))
        assertEquals(listOf(HomeDevice("pc", "NZXT", true, 1764950400000L, true), HomeDevice("ph1", "Galaxy A15", false, null, false)), d.devices)
        assertEquals(listOf(HomeYearDay("2026-11-29", 1800), HomeYearDay("2026-12-05", 1500)), d.goalDays)
    }
}
