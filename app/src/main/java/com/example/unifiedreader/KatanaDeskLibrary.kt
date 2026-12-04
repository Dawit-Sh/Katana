package com.example.unifiedreader

import com.example.unifiedreader.core.model.BookMetadata
import com.example.unifiedreader.core.model.ComicMetadata
import com.example.unifiedreader.core.model.Library
import com.example.unifiedreader.core.model.LibraryContentType
import com.example.unifiedreader.core.model.LocatorType
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.ReadableItemKind
import com.example.unifiedreader.core.model.ReadingProgress
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.SyncState
import com.example.unifiedreader.core.model.isComicReaderFormat
import com.example.unifiedreader.core.model.progress.ProgressSyncSnapshot
import com.example.unifiedreader.core.model.remoteItemId
import com.example.unifiedreader.core.model.remoteLibraryId
import com.example.unifiedreader.core.model.toReadableFormatTypeOrNull
import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/**
 * A book of the desk's whole library as `GET /katana-sync/v1/library` lists it, or one that left it ([gone]: a
 * delta's `{id, gone: true}`). [percentage] is the desk's 0-100; [folder] is where the file sits under its library
 * folder ("Fiction/Le Guin").
 */
internal data class KatanaDeskLibraryBook(
    val id: String,
    val gone: Boolean = false,
    val title: String = "",
    val author: String? = null,
    val format: String? = null,
    val bookType: String? = null,
    val sizeBytes: Long? = null,
    val folder: String? = null,
    val library: String? = null,
    val addedAt: Long? = null,
    val updatedAt: Long? = null,
    val hasCover: Boolean = false,
    val coverVersion: Long = 0L,
    val percentage: Double? = null,
    val readStatus: String? = null,
    val finishedAt: Long? = null,
    val lastReadAt: Long? = null,
    val md5: String? = null,
)

/**
 * One page of the library. [cursor] is the desk's time when it answered: the first page's is the next look's
 * `since`. [next] is the `after` of the following page (null: the last). [gone] are books deleted for good (only on
 * a delta's first page).
 */
internal data class KatanaDeskLibraryPage(
    val cursor: Long,
    val total: Int,
    val next: Long?,
    val gone: List<String>,
    val books: List<KatanaDeskLibraryBook>,
)

/** A reading place the desk heard of ([percentage] 0-100, [at] when it was read); [fromDevice]: a phone sent it. */
internal data class KatanaDeskPlace(
    val bookId: String,
    val percentage: Double?,
    val at: Long?,
    val fromDevice: Boolean,
)

/**
 * What `/changes` answers: the next `since`, whether the library changed, and the places that moved (oldest first,
 * at most [KATANA_DESK_CHANGES_PLACES_MAX]). [problem]: the desk couldn't look (its answer then changes nothing).
 */
internal data class KatanaDeskChanges(
    val cursor: Long,
    val library: Boolean,
    val places: List<KatanaDeskPlace>,
    val problem: String? = null,
)

/** The most places one `/changes` answer lists. */
internal const val KATANA_DESK_CHANGES_PLACES_MAX = 50

/**
 * The `since` of the next `/changes`. A full answer may have left places out (the desk lists the oldest 50 and still
 * answers with its own time), so the next look goes on from the last place listed instead: a place may then come
 * twice, which changes nothing, but none is missed.
 */
internal fun KatanaDeskChanges.nextSince(since: Long): Long {
    if (problem != null) return since
    val lastAt = places.mapNotNull(KatanaDeskPlace::at).maxOrNull()
    return if (places.size >= KATANA_DESK_CHANGES_PLACES_MAX && lastAt != null) minOf(cursor, lastAt - 1) else cursor
}

/** [body] read as a library page; throws when it isn't one, so a broken answer never empties the library here. */
internal fun parseKatanaDeskLibraryPage(body: String): KatanaDeskLibraryPage {
    val json = JSONObject(body)
    require(json.has("cursor") && json.has("books")) { "Katana Desk's library answer has no cursor or books." }
    val books = json.getJSONArray("books")
    return KatanaDeskLibraryPage(
        cursor = json.getLong("cursor"),
        total = json.optInt("total", 0),
        next = json.optLongOrNull("next"),
        gone = json.optJSONArray("gone").ids(),
        books = (0 until books.length()).mapNotNull { index -> books.optJSONObject(index)?.toLibraryBook() },
    )
}

/** [body] read as a `/changes` answer; throws when it isn't one. */
internal fun parseKatanaDeskChanges(body: String): KatanaDeskChanges {
    val json = JSONObject(body)
    require(json.has("cursor")) { "Katana Desk's changes answer has no cursor." }
    val places = json.optJSONArray("places") ?: JSONArray()
    return KatanaDeskChanges(
        cursor = json.getLong("cursor"),
        library = json.optBoolean("library", false),
        problem = json.optStringOrNull("problem"),
        places = (0 until places.length()).mapNotNull { index ->
            val place = places.optJSONObject(index) ?: return@mapNotNull null
            val bookId = place.idOrNull("bookId") ?: return@mapNotNull null
            KatanaDeskPlace(
                bookId = bookId,
                percentage = place.optDoubleOrNull("percentage"),
                at = place.optLongOrNull("at"),
                fromDevice = place.optBoolean("fromDevice", false),
            )
        },
    )
}

private fun JSONObject.toLibraryBook(): KatanaDeskLibraryBook? {
    val id = idOrNull("id") ?: return null
    if (optBoolean("gone", false)) return KatanaDeskLibraryBook(id = id, gone = true)
    return KatanaDeskLibraryBook(
        id = id,
        title = optStringOrNull("title").orEmpty(),
        author = optStringOrNull("author"),
        format = optStringOrNull("format"),
        bookType = optStringOrNull("bookType"),
        sizeBytes = optLongOrNull("size"),
        folder = optStringOrNull("folder"),
        library = optStringOrNull("library"),
        addedAt = optLongOrNull("addedAt"),
        updatedAt = optLongOrNull("updatedAt"),
        hasCover = optBoolean("cover", false),
        coverVersion = optLongOrNull("coverV") ?: 0L,
        percentage = optDoubleOrNull("percentage"),
        readStatus = optStringOrNull("readStatus"),
        finishedAt = optLongOrNull("finishedAt"),
        lastReadAt = optLongOrNull("lastReadAt"),
        md5 = optStringOrNull("md5"),
    )
}

/**
 * The book as a row of the Katana Desk source: `katana_desk:item:<id>` in the library named after its `library`.
 * Its folder is kept as its tag (the Tag filter finds it; a folder view can read it from there). Null for a book
 * gone, or in a format Katana doesn't read.
 */
internal fun KatanaDeskLibraryBook.toReadableItem(): ReadableItem? {
    if (gone) return null
    // The file's own extension first: it tells AZW from AZW3, and CBZ from CBR where the type says CBX.
    val itemFormat = format.toReadableFormatTypeOrNull() ?: bookType.toReadableFormatTypeOrNull() ?: return null
    val isComic = itemFormat.isComicReaderFormat()
    val tags = listOfNotNull(folder?.trim()?.trim('/')?.takeIf(String::isNotEmpty))
    val writer = author?.trim()?.takeIf(String::isNotEmpty)
    return ReadableItem(
        id = SourceType.KATANA_DESK.remoteItemId(id),
        sourceType = SourceType.KATANA_DESK,
        libraryId = SourceType.KATANA_DESK.remoteLibraryId(libraryName()),
        remoteId = id,
        // The desk's own type ("CBX" for comics) is what its progress route expects, as Grimmory's does.
        remoteFileType = bookType?.trim()?.takeIf(String::isNotEmpty) ?: itemFormat.name,
        remoteFileSizeKb = sizeBytes?.takeIf { it > 0 }?.div(BYTES_PER_KB),
        title = title.trim().ifEmpty { "Book $id" },
        format = itemFormat,
        kind = if (isComic) ReadableItemKind.COMIC else ReadableItemKind.BOOK,
        coverUrl = if (hasCover) katanaDeskCoverPath(id, coverVersion) else null,
        addedAtEpochMillis = addedAt,
        bookMetadata = if (isComic) null else BookMetadata(author = writer, authors = listOfNotNull(writer), tags = tags),
        comicMetadata = if (isComic) ComicMetadata(writers = listOfNotNull(writer), tags = tags) else null,
    )
}

/** The desk library the book is in, by name ("Books"); one library here per name. */
internal fun KatanaDeskLibraryBook.libraryName(): String = library?.trim()?.takeIf(String::isNotEmpty) ?: DEFAULT_LIBRARY

/** The library named [name] as a library of the Katana Desk source. */
internal fun katanaDeskLibrary(name: String): Library = Library(
    id = SourceType.KATANA_DESK.remoteLibraryId(name),
    sourceType = SourceType.KATANA_DESK,
    title = name,
    remoteId = name,
    contentType = LibraryContentType.UNKNOWN,
)

/**
 * The book's cover on the desk, relative to whichever address answers. [coverVersion] changes when a cover is set by
 * hand on the PC, so it is part of the cover's identity and a new cover is fetched again.
 */
internal fun katanaDeskCoverPath(bookId: String, coverVersion: Long): String =
    "$KATANA_DESK_COVER_PATH_PREFIX$bookId/cover?v=$coverVersion"

/**
 * The desk's place for the book as a share of it (the library lists only a percentage): the end when the desk
 * finished it and still calls it read, else the percentage at its last read. Null when the desk has no place.
 */
internal fun KatanaDeskLibraryBook.toReadingProgress(itemId: String): ReadingProgress? {
    if (gone) return null
    val read = readStatus?.trim()?.takeIf(String::isNotEmpty)?.equals("READ", ignoreCase = true) ?: true
    if (finishedAt != null && read) {
        return ReadingProgress(
            itemId = itemId,
            locatorType = LocatorType.PERCENT,
            percent = 1.0,
            isFinished = true,
            updatedAtEpochMillis = finishedAt,
        )
    }
    return katanaDeskPercentProgress(itemId, percentage, lastReadAt)
}

/** A live place from `/changes` as a share of the book. */
internal fun KatanaDeskPlace.toReadingProgress(itemId: String): ReadingProgress? =
    katanaDeskPercentProgress(itemId, percentage, at)

private fun katanaDeskPercentProgress(itemId: String, percentage: Double?, at: Long?): ReadingProgress? {
    val share = percentage?.takeIf { it.isFinite() && it > 0.0 }?.div(PERCENT_SCALE)?.coerceAtMost(1.0) ?: return null
    return ReadingProgress(
        itemId = itemId,
        locatorType = LocatorType.PERCENT,
        percent = share,
        updatedAtEpochMillis = at,
    )
}

/**
 * The desk's library and live places carry only a percentage. A place here that is precise (a CFI, a page) and at
 * the same share is the same place, often this device's own coming back: it stays, so the book never jumps to the
 * rounded share of where it already is.
 */
internal fun katanaDeskLocalRefinesRemote(local: ProgressSyncSnapshot, remote: ReadingProgress?): Boolean {
    if (remote == null || remote.locatorType != LocatorType.PERCENT) return false
    if (local.locatorType == LocatorType.PERCENT || local.isExplicitUnreadReset) return false
    if (local.isFinished != remote.isFinished) return false
    val here = local.percent ?: return false
    val there = remote.percent ?: return false
    return abs(here - there) <= BACKWARD_PROGRESS_MARGIN
}

/**
 * The other way round, when a book is opened: a place here that has only the library's share (no CFI or page yet,
 * in step with the desk) and a precise place from the book's own answer at that share, from the same read or a
 * later one. The precise place replaces it, so the book opens on its line, not at the rounded share.
 */
internal fun katanaDeskRemoteRefinesLocal(local: ProgressSyncSnapshot?, remote: ReadingProgress?): Boolean {
    if (local == null || remote == null) return false
    if (local.locatorType != LocatorType.PERCENT || local.syncState != SyncState.CLEAN || local.isExplicitUnreadReset) return false
    if (remote.locatorType == LocatorType.PERCENT || remote.isFinished != local.isFinished) return false
    val at = remote.updatedAtEpochMillis ?: return false
    if (at < local.updatedAtEpochMillis) return false
    val here = local.percent ?: return false
    val there = remote.percent ?: return false
    return abs(here - there) <= BACKWARD_PROGRESS_MARGIN
}

private fun JSONArray?.ids(): List<String> {
    if (this == null) return emptyList()
    return (0 until length()).mapNotNull { index ->
        opt(index)?.takeUnless { it == JSONObject.NULL }
            ?.let { value -> (value as? Number)?.toLong()?.toString() ?: value.toString().trim() }
            ?.takeIf(String::isNotEmpty)
    }
}

private fun JSONObject.idOrNull(key: String): String? =
    opt(key)?.takeUnless { it == JSONObject.NULL }?.let { value ->
        // A whole number may come as 12 or 12.0; the id is "12" either way.
        (value as? Number)?.toLong()?.toString() ?: value.toString().trim()
    }?.takeIf(String::isNotEmpty)

private fun JSONObject.optStringOrNull(key: String): String? =
    opt(key)?.takeUnless { it == JSONObject.NULL }?.toString()?.trim()?.takeIf(String::isNotEmpty)

private fun JSONObject.optLongOrNull(key: String): Long? =
    (opt(key)?.takeUnless { it == JSONObject.NULL } as? Number)?.toLong()

private fun JSONObject.optDoubleOrNull(key: String): Double? =
    (opt(key)?.takeUnless { it == JSONObject.NULL } as? Number)?.toDouble()?.takeIf(Double::isFinite)

private const val BYTES_PER_KB = 1024L
private const val PERCENT_SCALE = 100.0
private const val DEFAULT_LIBRARY = "Library"
internal const val KATANA_DESK_COVER_PATH_PREFIX = "/katana-sync/v1/books/"
