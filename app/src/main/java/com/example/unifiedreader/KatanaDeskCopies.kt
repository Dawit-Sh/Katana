package com.example.unifiedreader

import com.example.unifiedreader.core.database.dao.ReaderMarkServerMoveDao
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.remoteItemId
import javax.inject.Inject

/**
 * The linked copy here of a book of the paired desk's library ([itemId]), from the desk's [links] (local book to the
 * desk's book id); null when it has none or isn't a book of the desk's library.
 */
internal fun katanaDeskCopyOf(itemId: String, links: Map<String, String>): String? = katanaDeskCopies(links)[itemId]

/**
 * A book of Katana Desk's library that's also here as a linked copy (brought from the PC) opens as the copy: one book
 * here, whose place, notes and words go to the desk, instead of two that would each keep their own.
 */
class KatanaDeskCopies @Inject constructor(
    private val connection: KatanaDeskConnection,
    private val localDocuments: LocalDocumentDataSource,
) {
    /** The linked copy here to open for [item]; null to open [item] itself (no copy, or not a book of the desk's). */
    fun copyFor(item: ReadableItem): ReadableItem? {
        val copyId = katanaDeskCopyOf(item.id, connection.links.value) ?: return null
        return localDocuments.getImportedItems().firstOrNull { it.id == copyId }
    }
}

/**
 * The books of the desk's library that are here as linked copies too, as the library's item id to the copy's, from
 * the desk's [links] (local book to the desk's book id).
 */
internal fun katanaDeskCopies(links: Map<String, String>): Map<String, String> {
    val copies = LinkedHashMap<String, String>()
    links.forEach { (local, book) ->
        if (katanaDeskLibraryBookId(local) == null) copies.putIfAbsent(SourceType.KATANA_DESK.remoteItemId(book), local)
    }
    return copies
}

/**
 * The highlights and bookmarks made on a book of the desk's library before its copy came here (brought from the PC)
 * that never reached the desk go to the copy, which syncs them: the library's book stops syncing once it has a copy.
 */
internal fun ReaderMarkServerMoveDao.moveUnsentToCopies(links: Map<String, String>) {
    katanaDeskCopies(links).forEach { (libraryItem, copy) -> moveBook(libraryItem, copy, unsentOnly = true) }
}
