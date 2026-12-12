package com.example.unifiedreader.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import com.example.unifiedreader.core.database.entity.HIGHLIGHT_WAITING

/**
 * Another server takes over a book's highlights and bookmarks (a different Katana Desk paired): their ids were
 * the old server's and mean nothing to the new one, which would read them as removed there. Each goes to the new
 * server as new (its place there, remoteCfi, stays: it's the book's, not the server's), and removals meant for
 * the old server are dropped.
 */
@Dao
abstract class ReaderMarkServerMoveDao {
    @Transaction
    open fun moveToNewServer(itemIds: List<String>) {
        if (itemIds.isEmpty()) return
        dropHighlightRemovals(itemIds)
        sendHighlightsAsNew(itemIds)
        dropBookmarkRemovals(itemIds)
        sendBookmarksAsNew(itemIds)
    }

    /**
     * A book's highlights, bookmarks and saved words move to another book id ([to]): a book of a Katana Desk's own
     * library when another desk is paired (its number means another book there), and back when it's paired again.
     * With [unsentOnly], only its highlights and bookmarks that never reached the server move (to its copy here).
     */
    @Transaction
    open fun moveBook(from: String, to: String, unsentOnly: Boolean = false) {
        moveHighlights(from, to, unsentOnly)
        moveBookmarks(from, to, unsentOnly)
        if (!unsentOnly) moveWords(from, to)
    }

    /** The books with highlights, bookmarks or saved words whose ids start with [prefix]. */
    @Query(
        "SELECT itemId FROM reader_highlights WHERE substr(itemId, 1, length(:prefix)) = :prefix " +
            "UNION SELECT itemId FROM reader_bookmarks WHERE substr(itemId, 1, length(:prefix)) = :prefix " +
            "UNION SELECT itemId FROM saved_words WHERE substr(itemId, 1, length(:prefix)) = :prefix",
    )
    abstract fun booksStartingWith(prefix: String): List<String>

    @Query("UPDATE reader_highlights SET itemId = :to WHERE itemId = :from AND (:unsentOnly = 0 OR remoteId IS NULL)")
    protected abstract fun moveHighlights(from: String, to: String, unsentOnly: Boolean)

    @Query("UPDATE reader_bookmarks SET itemId = :to WHERE itemId = :from AND (:unsentOnly = 0 OR remoteId IS NULL)")
    protected abstract fun moveBookmarks(from: String, to: String, unsentOnly: Boolean)

    @Query("UPDATE saved_words SET itemId = :to WHERE itemId = :from")
    protected abstract fun moveWords(from: String, to: String)

    @Query("DELETE FROM reader_highlights WHERE itemId IN (:itemIds) AND deleted = 1 AND remoteId IS NOT NULL")
    protected abstract fun dropHighlightRemovals(itemIds: List<String>)

    @Query(
        "UPDATE reader_highlights SET remoteId = NULL, syncState = '$HIGHLIGHT_WAITING' " +
            "WHERE itemId IN (:itemIds) AND deleted = 0 AND remoteId IS NOT NULL",
    )
    protected abstract fun sendHighlightsAsNew(itemIds: List<String>)

    @Query("DELETE FROM reader_bookmarks WHERE itemId IN (:itemIds) AND deleted = 1 AND remoteId IS NOT NULL")
    protected abstract fun dropBookmarkRemovals(itemIds: List<String>)

    @Query(
        "UPDATE reader_bookmarks SET remoteId = NULL, syncState = '$HIGHLIGHT_WAITING' " +
            "WHERE itemId IN (:itemIds) AND deleted = 0 AND remoteId IS NOT NULL",
    )
    protected abstract fun sendBookmarksAsNew(itemIds: List<String>)
}
