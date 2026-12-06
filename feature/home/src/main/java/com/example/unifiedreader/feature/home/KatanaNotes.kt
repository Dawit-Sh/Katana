package com.example.unifiedreader.feature.home

import androidx.compose.runtime.Immutable
import com.example.unifiedreader.feature.annotations.NoteKind

/**
 * A card on Katana Desk (`GET /katana-sync/v1/notes`): a highlight or a note of his, its kind, tags and Review state.
 * Times are epoch milliseconds. [text] is the passage ("" for a note with no passage); [bookId] the desk's book id.
 */
@Immutable
data class DeskNote(
    val id: Long,
    val uuid: String,
    val bookId: String,
    val bookTitle: String = "",
    val bookAuthor: String = "",
    val kind: String,
    val tags: List<String> = emptyList(),
    val text: String = "",
    val note: String = "",
    val chapter: String = "",
    val page: String = "",
    val fraction: Double? = null,
    val cfi: String = "",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val reviewAt: Long? = null,
    val reviewOut: Boolean = false,
)

/** The desk's answer to `/notes?since=`: the cards changed since then, the uuids removed, and his kinds. */
@Immutable
data class DeskNotes(
    val at: Long = 0L,
    val notes: List<DeskNote> = emptyList(),
    val gone: List<String> = emptyList(),
    val kinds: List<NoteKind> = emptyList(),
) {
    /** This answer with a later one ([newer], asked with `since` = [at]) laid over it. */
    fun then(newer: DeskNotes): DeskNotes {
        val byUuid = LinkedHashMap<String, DeskNote>()
        notes.forEach { byUuid[it.uuid] = it }
        newer.gone.forEach(byUuid::remove)
        newer.notes.forEach { byUuid[it.uuid] = it }
        return DeskNotes(
            at = maxOf(at, newer.at),
            notes = byUuid.values.toList(),
            gone = emptyList(),
            kinds = newer.kinds.ifEmpty { kinds },
        )
    }
}

/**
 * The passage of a card in its paragraph (`/notes/{uuid}/peek`): [before] the paragraphs before, [para] the passage's
 * paragraph with the passage at [markStart] until [markEnd] (UTF-16 indices), [after] what follows, null when [hidden]:
 * the passage is at or past his place, so nothing after it shows.
 */
@Immutable
data class NotePeek(
    val before: String = "",
    val para: String = "",
    val markStart: Int = 0,
    val markEnd: Int = 0,
    val after: String? = null,
    val hidden: Boolean = false,
    val chapter: String = "",
    val page: String = "",
)

/** The desk's Journal (`/katana-sync/v1/journal`): days, newest last, and the Books table for [period]. */
@Immutable
data class DeskJournal(
    val at: Long = 0L,
    val days: List<JournalDay> = emptyList(),
    val period: String = "month",
    val books: List<JournalBookRow> = emptyList(),
)

/**
 * One day of the Journal: time (PC and phone), pages, sittings, the books, the cards with his own words he made
 * ([kept]: his words only, never a passage), how many passages he highlighted, and the words he looked up.
 */
@Immutable
data class JournalDay(
    val day: String,
    val seconds: Long = 0L,
    val pcSeconds: Long = 0L,
    val deviceSeconds: Long = 0L,
    val pages: Long = 0L,
    val sittings: List<HomeSitting> = emptyList(),
    val books: List<JournalDayBook> = emptyList(),
    val noteUuids: List<String> = emptyList(),
    val kept: List<JournalKept> = emptyList(),
    val highlights: Long = 0L,
    val words: List<JournalWord> = emptyList(),
)

/** A book read on a day: on the PC, a phone or both ([device] "pc", "device" or "both"). */
@Immutable
data class JournalDayBook(val bookId: String, val title: String, val seconds: Long, val pages: Long, val device: String)

/** A card he wrote words in that day: its kind and his words (the note), never the passage. */
@Immutable
data class JournalKept(val uuid: String, val kind: String, val text: String, val bookId: String, val chapter: String)

/** A word looked up that day, with its meaning. */
@Immutable
data class JournalWord(val word: String, val meaning: String, val bookId: String)

/** A row of the Journal's Books table. */
@Immutable
data class JournalBookRow(
    val bookId: String,
    val title: String,
    val author: String = "",
    val seconds: Long = 0L,
    val pages: Long = 0L,
    val sittings: Long = 0L,
    val notes: Long = 0L,
    val words: Long = 0L,
    val lastAt: Long? = null,
    val fraction: Double? = null,
)
