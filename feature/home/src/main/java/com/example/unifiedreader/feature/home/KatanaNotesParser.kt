package com.example.unifiedreader.feature.home

import com.example.unifiedreader.feature.annotations.NoteKind
import com.example.unifiedreader.feature.annotations.NoteKinds
import com.example.unifiedreader.feature.annotations.parseTags
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Reads Katana Desk's notes, peek and journal answers (round3-build.md "Data contract"). Forgiving like
 * [HomeDashboardParser]: a missing or odd field takes its empty value; only an answer that isn't a JSON object throws
 * [IllegalArgumentException]. A card without a uuid or a book can't be kept apart from the others, so it is left out.
 */
object KatanaNotesParser {
    private val json = Json { isLenient = true }

    fun notes(text: String): DeskNotes {
        val root = root(text, "notes")
        return DeskNotes(
            at = root.long("at"),
            notes = root.objects("notes").mapNotNull(::note),
            gone = (root["gone"] as? JsonArray)?.mapNotNull { it.text() }.orEmpty(),
            kinds = kinds(root["kinds"]),
        )
    }

    /** One card, as `PUT /notes/{uuid}` answers. */
    fun note(text: String): DeskNote? = note(root(text, "note"))

    fun peek(text: String): NotePeek {
        val root = root(text, "passage")
        val para = root.string("para")
        val mark = root["mark"] as? JsonArray
        val start = (mark?.getOrNull(0)?.long() ?: 0L).toInt().coerceIn(0, para.length)
        val end = (mark?.getOrNull(1)?.long() ?: start.toLong()).toInt().coerceIn(start, para.length)
        val hidden = root["hidden"]?.bool() ?: false
        return NotePeek(
            before = root.string("before"),
            para = para,
            markStart = start,
            markEnd = end,
            after = if (hidden) null else (root["after"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content,
            hidden = hidden,
            chapter = root.string("chapter"),
            page = root.string("page"),
        )
    }

    fun journal(text: String): DeskJournal {
        val root = root(text, "journal")
        return DeskJournal(
            at = root.long("at"),
            days = root.objects("days").mapNotNull(::day),
            period = root.string("period").ifBlank { "month" },
            books = root.objects("books").mapNotNull { row ->
                val id = row.id("bookId") ?: return@mapNotNull null
                JournalBookRow(
                    bookId = id,
                    title = row.string("title"),
                    author = row.string("author"),
                    seconds = row.long("seconds"),
                    pages = row.long("pages"),
                    sittings = row.long("sittings"),
                    notes = row.long("notes"),
                    words = row.long("words"),
                    lastAt = row["lastAt"]?.long(),
                    fraction = row["fraction"]?.fraction(),
                )
            },
        )
    }

    /** His kinds as the desk keeps them; the six defaults when it sends none. Highlight always stays. */
    fun kinds(value: JsonElement?): List<NoteKind> {
        val list = (value as? JsonArray)?.filterIsInstance<JsonObject>()?.mapNotNull { kind ->
            val id = kind.string("id").trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
            NoteKind(id = id, name = kind.string("name").ifBlank { id }, color = colour(kind.string("color")))
        }.orEmpty().distinctBy(NoteKind::id)
        if (list.isEmpty()) return NoteKinds.Defaults
        return if (list.any { it.id == NoteKinds.PLAIN }) list else list + NoteKinds.Defaults.last()
    }

    private fun note(card: JsonObject): DeskNote? {
        val uuid = card.string("uuid").trim().takeIf(String::isNotEmpty) ?: return null
        val bookId = card.id("bookId") ?: return null
        return DeskNote(
            id = card.long("id"),
            uuid = uuid,
            bookId = bookId,
            bookTitle = card.string("bookTitle"),
            bookAuthor = card.string("bookAuthor"),
            kind = card.string("kind").ifBlank { NoteKinds.defaultFor(card.string("note")) },
            tags = when (val tags = card["tags"]) {
                is JsonArray -> parseTags(tags.mapNotNull { it.text() }.joinToString(" "))
                is JsonPrimitive -> if (tags is JsonNull) emptyList() else parseTags(tags.content)
                else -> emptyList()
            },
            text = card.string("text"),
            note = card.string("note"),
            chapter = card.string("chapter").ifBlank { card.string("chapterTitle") },
            page = card.string("page"),
            fraction = card["fraction"]?.fraction(),
            cfi = card.string("cfi"),
            createdAt = card.long("createdAt"),
            updatedAt = card.long("updatedAt"),
            reviewAt = card["reviewAt"]?.long(),
            reviewOut = card["reviewOut"]?.bool() ?: false,
        )
    }

    private fun day(day: JsonObject): JournalDay? {
        val date = day.string("day").takeIf(String::isNotBlank) ?: return null
        return JournalDay(
            day = date,
            seconds = day.long("seconds"),
            pcSeconds = day.long("pcSeconds"),
            deviceSeconds = day.long("deviceSeconds"),
            pages = day.long("pages"),
            sittings = (day["sittings"] as? JsonArray)?.filterIsInstance<JsonArray>()?.mapNotNull { row ->
                val start = row.getOrNull(0)?.long() ?: return@mapNotNull null
                val end = row.getOrNull(1)?.long() ?: return@mapNotNull null
                HomeSitting(start, end.coerceAtLeast(start), isPcDevice(row.getOrNull(2)?.text().orEmpty()), row.getOrNull(3)?.text().orEmpty())
            }.orEmpty(),
            books = day.objects("books").map { book ->
                JournalDayBook(
                    bookId = book.id("bookId").orEmpty(),
                    title = book.string("title"),
                    seconds = book.long("seconds"),
                    pages = book.long("pages"),
                    device = book.string("device").ifBlank { "pc" },
                )
            },
            noteUuids = (day["noteUuids"] as? JsonArray)?.mapNotNull { it.text() }.orEmpty(),
            kept = day.objects("kept").mapNotNull { kept ->
                val text = kept.string("text").takeIf(String::isNotBlank) ?: return@mapNotNull null
                JournalKept(
                    uuid = kept.string("uuid"),
                    kind = kept.string("kind").ifBlank { NoteKinds.IDEA },
                    text = text,
                    bookId = kept.id("bookId").orEmpty(),
                    chapter = kept.string("chapter"),
                )
            },
            highlights = day.long("highlights"),
            words = day.objects("words").mapNotNull { word ->
                val w = word.string("word").takeIf(String::isNotBlank) ?: return@mapNotNull null
                JournalWord(word = w, meaning = word.string("meaning"), bookId = word.id("bookId").orEmpty())
            },
        )
    }

    // "#ff8a6b"; anything else falls back to the Highlight colour.
    private fun colour(value: String): String {
        val hex = value.trim()
        return if (Regex("#[0-9a-fA-F]{6}").matches(hex)) hex.lowercase() else NoteKinds.Defaults.last().color
    }

    private fun root(text: String, what: String): JsonObject =
        json.parseToJsonElement(text) as? JsonObject ?: throw IllegalArgumentException("Katana Desk's $what isn't a JSON object.")

    private fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

    private fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content.orEmpty()

    private fun JsonObject.long(key: String): Long = this[key]?.long() ?: 0L

    // An id the desk wrote as a number or a string.
    private fun JsonObject.id(key: String): String? = this[key]?.text()

    private fun JsonElement.text(): String? = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content?.takeIf(String::isNotBlank)

    private fun JsonElement.long(): Long? {
        val value = this as? JsonPrimitive ?: return null
        if (value is JsonNull || value.isString && value.content.isBlank()) return null
        return value.longOrNull ?: value.doubleOrNull?.takeIf { it.isFinite() }?.let { Math.round(it) }
    }

    private fun JsonElement.bool(): Boolean? {
        val value = this as? JsonPrimitive ?: return null
        if (value is JsonNull) return null
        return value.booleanOrNull ?: value.longOrNull?.let { it != 0L }
    }

    private fun JsonElement.fraction(): Double? {
        val value = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.doubleOrNull?.takeIf { it.isFinite() } ?: return null
        return (if (value > 1.0) value / 100.0 else value).coerceIn(0.0, 1.0)
    }
}
