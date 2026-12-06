package com.example.unifiedreader.feature.home

import com.example.unifiedreader.feature.annotations.NoteKind
import com.example.unifiedreader.journal.JournalReadingSession
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The Journal's period switch (the board's Week / 30 days / Year) and what the desk calls it. */
enum class JournalPeriod(val label: String, val wire: String, val home: HomePeriod) {
    Week("Week", "week", HomePeriod.Week),
    Month("30 days", "month", HomePeriod.Month),
    Year("Year", "year", HomePeriod.Year),
}

/** A word he saved, for the Journal's days: when, and its meaning (never the sentence it came from). */
data class JournalWordIn(val word: String, val meaning: String, val bookId: String, val savedAtEpochMillis: Long)

/**
 * The Journal from the phone's own reading, for a phone not paired with Katana Desk: the same shape as the desk's
 * answer. Every sitting is a phone sitting; pages from the places the sessions moved through; a day's kept cards are
 * the ones he wrote words in that day, its highlights the passages kept that day.
 */
object LocalJournal {
    fun from(
        sessions: List<JournalReadingSession>,
        cards: List<NoteCard>,
        words: List<JournalWordIn>,
        period: JournalPeriod,
        nowEpochMillis: Long,
        days: Int = JOURNAL_DAYS,
        zone: ZoneId = ZoneId.systemDefault(),
    ): DeskJournal {
        val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zone).toLocalDate()
        fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val read = sessions.filter { it.durationMillis > 0L }.sortedBy(JournalReadingSession::startedAtEpochMillis)
        val byDay = read.groupBy { dayOf(it.startedAtEpochMillis) }
        val cardsByDay = cards.groupBy { dayOf(it.createdAt) }
        val wordsByDay = words.groupBy { dayOf(it.savedAtEpochMillis) }
        val list = (days - 1 downTo 0).map { back ->
            val date = today.minusDays(back.toLong())
            val todays = byDay[date].orEmpty()
            val dayCards = cardsByDay[date].orEmpty()
            JournalDay(
                day = date.toString(),
                seconds = todays.sumOf { it.durationMillis } / MILLIS,
                pcSeconds = 0L,
                deviceSeconds = todays.sumOf { it.durationMillis } / MILLIS,
                pages = todays.sumOf(::pagesOf),
                sittings = todays.map { HomeSitting(it.startedAtEpochMillis, it.endedAtEpochMillis, onPc = false, bookId = it.itemId) },
                books = todays.groupBy(JournalReadingSession::itemId).map { (id, list) ->
                    JournalDayBook(id, list.last().itemTitle, list.sumOf { it.durationMillis } / MILLIS, list.sumOf(::pagesOf), DEVICE)
                }.sortedByDescending(JournalDayBook::seconds),
                noteUuids = dayCards.filter { it.note.isNotBlank() }.map(NoteCard::key),
                kept = dayCards.filter { it.note.isNotBlank() }.sortedBy(NoteCard::createdAt).map { card ->
                    JournalKept(card.key, card.kind, card.note, card.itemId.orEmpty(), card.chapter)
                },
                highlights = dayCards.count { it.text.isNotBlank() }.toLong(),
                words = wordsByDay[date].orEmpty().sortedBy(JournalWordIn::savedAtEpochMillis).map { JournalWord(it.word, it.meaning, it.bookId) },
            )
        }
        val from = when (period) {
            JournalPeriod.Week -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            JournalPeriod.Month -> today.minusDays(MONTH_DAYS - 1)
            JournalPeriod.Year -> today.withDayOfYear(1)
        }
        val inPeriod = read.filter { dayOf(it.startedAtEpochMillis) in from..today }
        val books = inPeriod.groupBy(JournalReadingSession::itemId).map { (id, list) ->
            val last = read.filter { it.itemId == id }.maxBy(JournalReadingSession::endedAtEpochMillis)
            JournalBookRow(
                bookId = id,
                title = last.itemTitle,
                seconds = list.sumOf { it.durationMillis } / MILLIS,
                pages = list.sumOf(::pagesOf),
                sittings = list.size.toLong(),
                notes = cards.count { it.itemId == id && dayOf(it.createdAt) in from..today }.toLong(),
                words = words.count { it.bookId == id && dayOf(it.savedAtEpochMillis) in from..today }.toLong(),
                lastAt = last.endedAtEpochMillis,
                fraction = last.toPercent?.let { (it / PERCENT).coerceIn(0.0, 1.0) },
            )
        }.sortedByDescending(JournalBookRow::seconds)
        return DeskJournal(at = nowEpochMillis, days = list, period = period.wire, books = books)
    }

    private fun pagesOf(session: JournalReadingSession): Long {
        val from = session.fromPage ?: return 0L
        val to = session.toPage ?: return 0L
        return (to - from).coerceAtLeast(0).toLong()
    }

    private const val DEVICE = "device"
    private const val MILLIS = 1000L
    private const val PERCENT = 100.0
    private const val MONTH_DAYS = 30L
}

const val JOURNAL_DAYS = 28

/** "Today · Saturday" / "Friday" and "5 December" for a day page's head. */
fun journalDayLabel(day: String, today: String): Pair<String, String> {
    val date = runCatching { LocalDate.parse(day) }.getOrNull() ?: return "" to day
    val weekday = date.format(DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH))
    return (if (day == today) "Today · $weekday" else weekday) to date.format(DateTimeFormatter.ofPattern("d MMMM", Locale.ENGLISH))
}

/** The Journal exports (the board's EXPORTS.journal). Spoiler-free: his note words and word meanings, never passages. */
object JournalExports {
    /** One Markdown file for each day he read. */
    fun days(journal: DeskJournal, cards: List<NoteCard>, kinds: List<NoteKind>, zone: ZoneId = ZoneId.systemDefault()): List<ExportFile> =
        journal.days.filter { it.seconds > 0L || it.kept.isNotEmpty() || it.words.isNotEmpty() }.map { day ->
            val titles = day.books.associate { it.bookId to it.title }
            val text = buildString {
                val date = runCatching { LocalDate.parse(day.day) }.getOrNull()
                append("# ").append(date?.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH)) ?: day.day).append("\n\n")
                if (day.seconds > 0L) {
                    append("Read ").append(formatSeconds(day.seconds)).append(" in ").append(day.sittings.size)
                        .append(if (day.sittings.size == 1) " sitting" else " sittings")
                    if (day.pages > 0L) append(", ≈ ").append(day.pages).append(" pages")
                    append(".\n\n## Sittings\n\n")
                    day.sittings.forEach { s ->
                        append("- ").append(clock(s.startEpochMillis, zone)).append("–").append(clock(s.endEpochMillis, zone)).append(" · ")
                            .append(titles[s.bookId] ?: cards.firstOrNull { it.deskBookId == s.bookId || it.itemId == s.bookId }?.bookTitle ?: "A book")
                            .append(" · ").append(if (s.onPc) "PC" else "phone").append("\n")
                    }
                    append("\n## Books\n\n")
                    day.books.forEach { b ->
                        append("- ").append(b.title.ifBlank { "A book" }).append(" · ").append(formatSeconds(b.seconds))
                        if (b.pages > 0L) append(" · ≈ ").append(b.pages).append(" pages")
                        append(" · ").append(deviceWords(b.device)).append("\n")
                    }
                    append("\n")
                }
                if (day.kept.isNotEmpty()) {
                    append("## Kept\n\n")
                    day.kept.forEach { k -> append("- ").append(kindOf(k.kind, kinds).name).append(": ").append(k.text.trim().replace("\n", " ")).append("\n") }
                    append("\n")
                }
                if (day.words.isNotEmpty()) {
                    append("## Words looked up\n\n")
                    day.words.forEach { w -> append("- ").append(w.word).append(if (w.meaning.isNotBlank()) " — ${w.meaning}" else "").append("\n") }
                    append("\n")
                }
            }
            ExportFile("${day.day}.md", MARKDOWN, text)
        }

    /** Every sitting, one row each. */
    fun readingLog(journal: DeskJournal, cards: List<NoteCard>, zone: ZoneId = ZoneId.systemDefault()): ExportFile {
        val rows = mutableListOf(listOf("date", "start", "end", "minutes", "book", "device", "pages"))
        journal.days.forEach { day ->
            val books = day.books.associateBy(JournalDayBook::bookId)
            day.sittings.forEach { s ->
                val book = books[s.bookId]
                val seconds = (s.endEpochMillis - s.startEpochMillis) / 1000L
                // A sitting's share of the book's pages that day.
                val pages = if (book != null && book.seconds > 0L) Math.round(book.pages.toDouble() * seconds / book.seconds) else 0L
                rows += listOf(
                    day.day, clock(s.startEpochMillis, zone), clock(s.endEpochMillis, zone), (seconds / 60L).toString(),
                    book?.title ?: cards.firstOrNull { it.deskBookId == s.bookId || it.itemId == s.bookId }?.bookTitle.orEmpty(),
                    if (s.onPc) "PC" else "phone", pages.toString(),
                )
            }
        }
        return ExportFile("Reading log.csv", CSV, rows.joinToString("\r\n") { r -> r.joinToString(",", transform = ::csvCell) } + "\r\n")
    }

    /** Sittings, books, notes (his words), words and the goal, as one JSON file. */
    fun everything(journal: DeskJournal, cards: List<NoteCard>, kinds: List<NoteKind>, goalMinutes: Int, zone: ZoneId = ZoneId.systemDefault()): ExportFile {
        val json: JsonObject = buildJsonObject {
            put("exportedAt", isoTime(System.currentTimeMillis(), zone))
            put("goalMinutes", goalMinutes)
            put("days", JsonArray(journal.days.map { day ->
                buildJsonObject {
                    put("day", day.day)
                    put("seconds", day.seconds)
                    put("pcSeconds", day.pcSeconds)
                    put("phoneSeconds", day.deviceSeconds)
                    put("pages", day.pages)
                    put("sittings", JsonArray(day.sittings.map { s ->
                        buildJsonObject {
                            put("start", isoTime(s.startEpochMillis, zone))
                            put("end", isoTime(s.endEpochMillis, zone))
                            put("device", if (s.onPc) "pc" else "phone")
                            put("bookId", s.bookId)
                        }
                    }))
                    put("books", JsonArray(day.books.map { b ->
                        buildJsonObject {
                            put("bookId", b.bookId)
                            put("title", b.title)
                            put("seconds", b.seconds)
                            put("pages", b.pages)
                            put("device", b.device)
                        }
                    }))
                    put("words", JsonArray(day.words.map { w -> buildJsonObject { put("word", w.word); put("meaning", w.meaning) } }))
                }
            }))
            put("books", JsonArray(journal.books.map { b ->
                buildJsonObject {
                    put("bookId", b.bookId)
                    put("title", b.title)
                    put("author", b.author)
                    put("seconds", b.seconds)
                    put("pages", b.pages)
                    put("sittings", b.sittings)
                    put("notes", b.notes)
                    put("words", b.words)
                    b.fraction?.let { put("fraction", it) }
                }
            }))
            put("notes", JsonArray(cards.map { c ->
                buildJsonObject {
                    put("book", c.bookTitle)
                    put("kind", kindOf(c.kind, kinds).name)
                    put("tags", buildJsonArray { c.tags.forEach { add(JsonPrimitive(it)) } })
                    put("passage", c.text)
                    put("note", c.note)
                    put("chapter", c.chapter)
                    put("page", c.page)
                    put("created", isoTime(c.createdAt, zone))
                }
            }))
        }
        return ExportFile("Katana journal.json", JSON_MIME, json.toString())
    }

    private fun clock(millis: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))
}

/** "PC", "phone" or "PC and phone" for a day's book. */
fun deviceWords(device: String): String = when (device.lowercase(Locale.ROOT)) {
    "both" -> "PC and phone"
    "pc" -> "PC"
    else -> "phone"
}
