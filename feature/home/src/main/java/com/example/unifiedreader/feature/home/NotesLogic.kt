package com.example.unifiedreader.feature.home

import androidx.compose.runtime.Immutable
import com.example.unifiedreader.feature.annotations.NoteKind
import com.example.unifiedreader.feature.annotations.NoteKinds
import com.example.unifiedreader.feature.annotations.ReaderHighlight
import com.example.unifiedreader.feature.annotations.chapterName
import com.example.unifiedreader.feature.annotations.chapterNumeral
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A card on the Notes screen: a passage he kept (a highlight) or his own note, from this phone, Katana Desk or both.
 * [key] is the uuid both sides share (a card made here keeps the phone's id as its desk uuid). [localId] is the phone's
 * highlight id when the phone has it, [deskUuid] the desk's uuid when the desk has it. [bookKey] groups a book's cards
 * ("desk:<id>" for a desk book, else "item:<phone item id>"); [itemId] is the phone's copy of the book to open, when it
 * has one. [text] is the passage ("" for a note with no passage), [note] his own words.
 */
@Immutable
data class NoteCard(
    val key: String,
    val localId: String? = null,
    val deskUuid: String? = null,
    val bookKey: String,
    val bookTitle: String,
    val bookAuthor: String = "",
    val itemId: String? = null,
    val deskBookId: String? = null,
    val locatorJson: String? = null,
    val kind: String = NoteKinds.PLAIN,
    val tags: List<String> = emptyList(),
    val text: String = "",
    val note: String = "",
    val chapter: String = "",
    val page: String = "",
    val fraction: Double? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val reviewAt: Long? = null,
    val reviewOut: Boolean = false,
) {
    val isNoteOnly: Boolean get() = text.isBlank()

    /** "ch. III · p. 23", "ch. III", "p. 23" or "" as the card's footer says where it is ([chapterPlace]). */
    val place: String
        get() = chapterPlace(chapter, page).orEmpty()

    /** Where it is, the fullest way first, for a line that shows the first that fits ([placeOptions]). */
    val placeOptions: List<String>
        get() = placeOptions(chapter, page)

    fun dueForReview(now: Long): Boolean = !reviewOut && (reviewAt == null || reviewAt <= now)
}

/**
 * The Notes screen's cards: the phone's own [local] cards and the desk's [desk] ones, one card per uuid. A phone card
 * and a desk card are the same card when the desk's uuid is the phone's id, or the phone card's server id is the desk
 * card's id in the same desk book. Of the two, the newer change wins, except while the phone's change still waits to
 * reach the desk. [deskBookOf] says which desk book a phone item is (null: not a desk book); [itemOf] which phone item
 * holds a desk book.
 */
fun unionNotes(
    local: List<ReaderHighlight>,
    desk: List<DeskNote>,
    deskBookOf: (itemId: String) -> String?,
    itemOf: (deskBookId: String) -> String?,
): List<NoteCard> {
    val byUuid = desk.associateBy(DeskNote::uuid)
    val byId = desk.filter { it.id > 0L }.associateBy(DeskNote::id)
    val matched = HashSet<String>()
    val cards = ArrayList<NoteCard>(local.size + desk.size)
    for (mine in local) {
        val deskBook = deskBookOf(mine.book.itemId)
        val theirs = byUuid[mine.id]
            ?: mine.remoteId?.toLongOrNull()?.let(byId::get)?.takeIf { deskBook != null && it.bookId == deskBook }
        // One card per desk note: a second copy of it here (the same book on the phone twice) adds nothing.
        if (theirs != null && !matched.add(theirs.uuid)) continue
        cards += mine.toCard(deskBook, theirs)
    }
    for (theirs in desk) {
        if (theirs.uuid in matched) continue
        cards += theirs.toCard(itemOf(theirs.bookId))
    }
    return cards
}

private fun ReaderHighlight.toCard(deskBook: String?, desk: DeskNote?): NoteCard {
    // While his change here waits to reach the desk, or it is the newer one, the phone's words stand.
    val phoneWins = desk == null || waiting || updatedAtEpochMillis >= desk.updatedAt
    return NoteCard(
        key = desk?.uuid ?: id,
        localId = id,
        deskUuid = desk?.uuid,
        bookKey = deskBook?.let { "desk:$it" } ?: "item:${book.itemId}",
        bookTitle = book.title.ifBlank { desk?.bookTitle.orEmpty() },
        bookAuthor = book.author.orEmpty().ifBlank { desk?.bookAuthor.orEmpty() },
        itemId = book.itemId,
        deskBookId = deskBook,
        locatorJson = place.locatorJson.takeIf(String::isNotBlank),
        kind = if (phoneWins) kind else desk!!.kind,
        tags = if (phoneWins) tags else desk!!.tags,
        text = text.ifBlank { desk?.text.orEmpty() },
        note = (if (phoneWins) note else desk!!.note).orEmpty().trim(),
        // This copy's chapter when it names one, else the desk's: never a title page's "BY" ([chapterName]).
        chapter = chapterName(place.chapterTitle) ?: chapterName(desk?.chapter).orEmpty(),
        page = desk?.page.orEmpty(),
        fraction = place.progression ?: desk?.fraction,
        createdAt = minOf(createdAtEpochMillis, desk?.createdAt?.takeIf { it > 0L } ?: createdAtEpochMillis),
        updatedAt = maxOf(updatedAtEpochMillis, desk?.updatedAt ?: 0L),
        reviewAt = if (phoneWins) reviewAtEpochMillis else desk!!.reviewAt,
        reviewOut = if (phoneWins) reviewOut else desk!!.reviewOut,
    )
}

private fun DeskNote.toCard(itemId: String?): NoteCard = NoteCard(
    key = uuid,
    deskUuid = uuid,
    bookKey = "desk:$bookId",
    bookTitle = bookTitle,
    bookAuthor = bookAuthor,
    itemId = itemId,
    deskBookId = bookId,
    kind = kind,
    tags = tags,
    text = text,
    note = note.trim(),
    chapter = chapterName(chapter).orEmpty(),
    page = page,
    fraction = fraction,
    createdAt = createdAt,
    updatedAt = updatedAt,
    reviewAt = reviewAt,
    reviewOut = reviewOut,
)

/** The board's three views: By book (chapters in reading order), All cards (newest first), By kind (boxes). */
enum class NotesView(val label: String) { Book("Books"), All("All"), Kind("Kinds") }

const val ALL_KINDS = "all"

/** The cards of [kind] ([ALL_KINDS]: every kind) that hold every word of [query] (passage, note, book, chapter, kind, #tags). */
fun List<NoteCard>.matching(kind: String, query: String, kinds: List<NoteKind>): List<NoteCard> {
    val words = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter(String::isNotEmpty)
    return filter { card ->
        (kind == ALL_KINDS || card.kind == kind) && words.all { word ->
            if (word.startsWith("#") && word.length > 1) {
                card.tags.any { it.startsWith(word.drop(1)) }
            } else {
                card.searchText(kinds).contains(word)
            }
        }
    }
}

private fun NoteCard.searchText(kinds: List<NoteKind>): String =
    listOf(text, note, bookTitle, bookAuthor, chapter, kindOf(kind, kinds).name, tags.joinToString(" ") { "#$it" })
        .joinToString(" ").lowercase(Locale.ROOT)

/** [id]'s kind in [kinds]; an id no longer there reads as a plain highlight. */
fun kindOf(id: String, kinds: List<NoteKind>): NoteKind =
    kinds.firstOrNull { it.id == id } ?: kinds.firstOrNull { it.id == NoteKinds.PLAIN } ?: NoteKinds.Defaults.last()

/** A book on the Notes screen: its cards' count, newest card first. */
@Immutable
data class NotesBook(val key: String, val title: String, val author: String, val count: Int, val latest: Long, val itemId: String?, val deskBookId: String?)

fun List<NoteCard>.books(): List<NotesBook> = groupBy(NoteCard::bookKey).map { (key, cards) ->
    val first = cards.first()
    NotesBook(key, first.bookTitle, first.bookAuthor, cards.size, cards.maxOf(NoteCard::updatedAt), cards.firstNotNullOfOrNull(NoteCard::itemId), first.deskBookId)
}.sortedByDescending(NotesBook::latest)

/** One book's cards in reading order, under their chapters (in the order the book reaches them). */
fun List<NoteCard>.chapters(): List<Pair<String, List<NoteCard>>> {
    val ordered = sortedWith(compareBy<NoteCard>({ it.fraction ?: Double.MAX_VALUE }, NoteCard::createdAt))
    val out = ArrayList<Pair<String, MutableList<NoteCard>>>()
    ordered.forEach { card ->
        val chapter = card.chapter
        val last = out.lastOrNull()
        if (last != null && last.first == chapter) last.second += card else out += chapter to mutableListOf(card)
    }
    return out
}

/** "ch. III" -> "Chapter III" for the chapter heads; anything else as it is. */
fun chapterHeading(chapter: String): String = when {
    chapter.isBlank() -> "No chapter"
    chapter.startsWith("ch. ") -> "Chapter " + chapter.removePrefix("ch. ")
    else -> chapter
}

/**
 * Where a card is, the board's short way: "ch. VIII · p. 23", "ch. VIII", "p. 23", or null when neither is known. A
 * chapter whose name has no number ("Prologue") goes in whole; [placeOptions] has the shorter ways for a line it
 * doesn't fit. The page is the card's own (a page number from the desk), never one worked out.
 */
internal fun chapterPlace(chapter: String?, page: String?): String? = placeOptions(chapter, page).firstOrNull()

/** [chapterPlace] and, after it, what's left for a line it doesn't fit: the page alone, or nothing. */
internal fun placeOptions(chapter: String?, page: String?): List<String> {
    val pg = page?.trim()?.takeIf { it.isNotEmpty() && it.trimStart('0').isNotEmpty() }?.let { "p. $it" }
    val name = chapterName(chapter)
    val ch = name?.let(::chapterNumeral)?.let { "ch. $it" }
    return when {
        ch != null -> listOf(listOfNotNull(ch, pg).joinToString(" · "))
        name != null -> listOfNotNull(listOfNotNull(name, pg).joinToString(" · "), pg)
        pg != null -> listOf(pg)
        else -> emptyList()
    }
}

/**
 * Today's Review: up to [count] cards due ([NoteCard.dueForReview]), the ones never reviewed first, then the longest
 * waiting. The same cards all day: the pick depends on the day, not on the time.
 */
fun reviewPick(cards: List<NoteCard>, now: Long, count: Int = REVIEW_A_DAY): List<NoteCard> =
    cards.filter { it.dueForReview(now) }
        .sortedWith(compareBy<NoteCard>({ it.reviewAt != null }, { it.reviewAt ?: it.createdAt }, NoteCard::key))
        .take(count)

/** When a card kept in Review comes back: a month later. */
fun reviewAgainAt(now: Long): Long = now + REVIEW_AGAIN_MILLIS

const val REVIEW_A_DAY = 3
private const val REVIEW_AGAIN_MILLIS = 30L * 24 * 60 * 60 * 1000

// ---------- exports ----------

/** A file an export writes: its name and text. */
data class ExportFile(val name: String, val mime: String, val text: String)

/** The Notes exports (the board's EXPORTS.notes). */
object NotesExports {
    /** One book's cards in reading order, ready for Obsidian. */
    fun book(book: NotesBook, cards: List<NoteCard>, kinds: List<NoteKind>, zone: ZoneId = ZoneId.systemDefault()): ExportFile =
        ExportFile("${safeName(book.title)}.md", MARKDOWN, bookMarkdown(book.title, book.author, cards, kinds, zone))

    /** One Markdown file per book. */
    fun everyBook(cards: List<NoteCard>, kinds: List<NoteKind>, zone: ZoneId = ZoneId.systemDefault()): List<ExportFile> =
        cards.books().map { book -> book(book, cards.filter { it.bookKey == book.key }, kinds, zone) }.uniqueNames()

    /** One Markdown file per kind, newest card first. */
    fun byKind(cards: List<NoteCard>, kinds: List<NoteKind>, zone: ZoneId = ZoneId.systemDefault()): List<ExportFile> =
        cards.groupBy { kindOf(it.kind, kinds).id }.map { (id, list) ->
            val kind = kindOf(id, kinds)
            val text = buildString {
                append("# ").append(kind.name).append("\n\n")
                list.sortedByDescending(NoteCard::createdAt).forEach { card ->
                    append("## ").append(card.bookTitle)
                    if (card.place.isNotEmpty()) append(" · ").append(card.place)
                    append("\n\n")
                    appendCard(card, kinds, zone, withKind = false)
                }
            }
            ExportFile("${safeName(kind.name)}.md", MARKDOWN, text)
        }.uniqueNames()

    /** Every card, one row each. */
    fun csv(cards: List<NoteCard>, kinds: List<NoteKind>, zone: ZoneId = ZoneId.systemDefault()): ExportFile {
        val rows = listOf(listOf("book", "author", "chapter", "page", "kind", "tags", "passage", "note", "created", "updated")) +
            cards.sortedWith(compareBy<NoteCard>(NoteCard::bookTitle, { it.fraction ?: Double.MAX_VALUE })).map { card ->
                listOf(
                    card.bookTitle, card.bookAuthor, card.chapter, card.page, kindOf(card.kind, kinds).name,
                    card.tags.joinToString(" ") { "#$it" }, card.text, card.note, isoTime(card.createdAt, zone), isoTime(card.updatedAt, zone),
                )
            }
        return ExportFile("Notes.csv", CSV, rows.joinToString("\r\n") { row -> row.joinToString(",", transform = ::csvCell) } + "\r\n")
    }

    internal fun bookMarkdown(title: String, author: String, cards: List<NoteCard>, kinds: List<NoteKind>, zone: ZoneId): String = buildString {
        append("# ").append(title).append("\n")
        if (author.isNotBlank()) append("*").append(author).append("*\n")
        append("\n")
        cards.chapters().forEach { (chapter, list) ->
            append("## ").append(chapterHeading(chapter)).append("\n\n")
            list.forEach { appendCard(it, kinds, zone, withKind = true) }
        }
    }

    private fun StringBuilder.appendCard(card: NoteCard, kinds: List<NoteKind>, zone: ZoneId, withKind: Boolean) {
        if (card.text.isNotBlank()) append(card.text.trim().lines().joinToString("\n") { "> $it" }).append("\n\n")
        if (card.note.isNotBlank()) append(card.note.trim()).append("\n\n")
        val meta = listOfNotNull(
            kindOf(card.kind, kinds).name.takeIf { withKind },
            card.page.takeIf(String::isNotBlank)?.let { "p. $it" },
            card.tags.takeIf(List<String>::isNotEmpty)?.joinToString(" ") { "#$it" },
            isoDay(card.createdAt, zone),
        )
        append(meta.joinToString(" · ")).append("\n\n---\n\n")
    }
}

internal fun List<ExportFile>.uniqueNames(): List<ExportFile> {
    val seen = HashMap<String, Int>()
    return map { file ->
        val n = (seen[file.name.lowercase(Locale.ROOT)] ?: 0) + 1
        seen[file.name.lowercase(Locale.ROOT)] = n
        if (n == 1) file else file.copy(name = file.name.substringBeforeLast('.') + " ($n)." + file.name.substringAfterLast('.'))
    }
}

/** A file name from a title: no characters Android's folders or Windows refuse, not too long. */
fun safeName(title: String): String =
    title.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").replace(Regex("\\s+"), " ").trim().trimEnd('.').take(MAX_NAME).ifBlank { "Untitled" }

internal fun csvCell(value: String): String =
    if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value

internal fun isoDay(millis: Long, zone: ZoneId): String =
    if (millis <= 0L) "" else Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toString()

internal fun isoTime(millis: Long, zone: ZoneId): String =
    if (millis <= 0L) "" else Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime().withNano(0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)

/** "29 Nov" for a card's head; "Sun 29 Nov" when [weekday]. */
fun cardDay(millis: Long, zone: ZoneId = ZoneId.systemDefault(), weekday: Boolean = true): String {
    if (millis <= 0L) return ""
    val date: LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    return date.format(DateTimeFormatter.ofPattern(if (weekday) "EEE d MMM" else "d MMM", Locale.ENGLISH))
}

const val MARKDOWN = "text/markdown"
const val CSV = "text/csv"
const val JSON_MIME = "application/json"
private const val MAX_NAME = 120
