package com.example.unifiedreader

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

private val KATANA_DESK_ITEM_PREFIX = SourceType.KATANA_DESK.remoteItemId("")
