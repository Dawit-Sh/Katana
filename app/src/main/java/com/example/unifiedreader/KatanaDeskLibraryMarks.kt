package com.example.unifiedreader

import com.example.unifiedreader.core.database.dao.ReaderMarkServerMoveDao
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.remoteItemId
import com.example.unifiedreader.feature.annotations.BookmarkSyncStore
import com.example.unifiedreader.feature.annotations.HighlightSyncStore
import com.example.unifiedreader.feature.reader.core.ReaderSessionStore

/** The desk's book id of a book of its own library here (`katana_desk:item:<id>`), or null for any other book. */
internal fun katanaDeskLibraryBookId(itemId: String): String? =
    itemId.takeIf { it.startsWith(KATANA_DESK_ITEM_PREFIX) }?.removePrefix(KATANA_DESK_ITEM_PREFIX)?.takeIf(String::isNotBlank)

/** Each of [itemIds] that is a book of the desk's own library, as item id to the desk's book id. */
internal fun katanaDeskLibraryLinks(itemIds: Collection<String>): Map<String, String> =
    itemIds.mapNotNull { itemId -> katanaDeskLibraryBookId(itemId)?.let { itemId to it } }.toMap()

/**
 * The books of the desk's own library whose highlights, bookmarks and words sync with it: the ones read here
 * (they have a place) or with marks on their way to the desk. Only those, not the whole library, which can hold
 * thousands of books.
 */
internal class KatanaDeskMarkBooks(
    private val itemLookup: dagger.Lazy<ReadableItemLookup>,
    private val highlights: HighlightSyncStore,
    private val bookmarks: BookmarkSyncStore,
    private val readerSessionStore: ReaderSessionStore,
) {
    /** Those books, as item id to the desk's book id. */
    suspend fun libraryLinks(): Map<String, String> = katanaDeskLibraryLinks(
        readerSessionStore.progressByItemIdFlow.value.keys + highlights.booksOnServer() + bookmarks.booksOnServer(),
    )

    /** The books of [links] still in the library here (a book gone from the desk is left alone). */
    suspend fun items(links: Map<String, String>): List<ReadableItem> =
        if (links.isEmpty()) emptyList() else itemLookup.get().getItemsByIds(links.keys.toList()).filter { it.id in links }
}

/**
 * The book id a book of [deskId]'s own library ([itemId]) takes here once another desk is paired: a desk numbers its
 * books itself, so the same number means another book on another desk. Its marks and words keep it, sync with no
 * desk, and go back to [itemId] if [deskId] is paired again.
 */
internal fun katanaDeskLeftBehindId(deskId: String, itemId: String): String = katanaDeskLeftBehindPrefix(deskId) + itemId

/** The start of the ids of [deskId]'s books left behind ([katanaDeskLeftBehindId]). */
internal fun katanaDeskLeftBehindPrefix(deskId: String): String = "$KATANA_DESK_LEFT_BEHIND$deskId:"

/** The book's own id again, for a book of [deskId]'s library left behind; null for any other id. */
internal fun katanaDeskBookBack(deskId: String, leftBehindId: String): String? =
    leftBehindId.takeIf { it.startsWith(katanaDeskLeftBehindPrefix(deskId)) }?.removePrefix(katanaDeskLeftBehindPrefix(deskId))

/** Whether [itemId] is a book of an earlier desk's library ([katanaDeskLeftBehindId]). */
internal fun isKatanaDeskLeftBehind(itemId: String?): Boolean = itemId?.startsWith(KATANA_DESK_LEFT_BEHIND) == true

/** What opening a book that isn't here says: [otherwise], or for a book of an earlier desk's library, where it is. */
internal fun katanaDeskBookNotHere(itemId: String?, otherwise: String): String =
    if (isKatanaDeskLeftBehind(itemId)) KATANA_DESK_OTHER_PC_BOOK else otherwise

/**
 * Desk [to] is paired after desk [from]: the marks and words of [from]'s own books here ([leaving]) go under its id,
 * where they sync with no desk ([katanaDeskLeftBehindId]); [to]'s own, left behind before, come back.
 */
internal fun ReaderMarkServerMoveDao.moveDeskLibraryBooks(leaving: Collection<String>, from: String, to: String) {
    leaving.forEach { itemId -> moveBook(itemId, katanaDeskLeftBehindId(from, itemId)) }
    booksStartingWith(katanaDeskLeftBehindPrefix(to)).forEach { leftBehind ->
        katanaDeskBookBack(to, leftBehind)?.let { itemId -> moveBook(leftBehind, itemId) }
    }
}

internal const val KATANA_DESK_OTHER_PC_BOOK =
    "That book is in the library of the Katana Desk you paired before, not this one. Pair that PC again to open it."

private const val KATANA_DESK_LEFT_BEHIND = "katana_desk_left:"

private val KATANA_DESK_ITEM_PREFIX = SourceType.KATANA_DESK.remoteItemId("")
