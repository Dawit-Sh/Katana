package com.example.unifiedreader.feature.annotations

import com.example.unifiedreader.core.database.dao.ReaderAnnotationDao
import com.example.unifiedreader.core.database.dao.ReaderBookmarkDao
import com.example.unifiedreader.core.database.dao.SavedWordStudyDao
import com.example.unifiedreader.core.database.entity.HIGHLIGHT_WAITING
import com.example.unifiedreader.core.database.entity.ReaderHighlightEntity
import com.example.unifiedreader.core.database.entity.SavedWordEntity
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** The reader's highlights, bookmarks and saved words on this device. */
interface ReaderAnnotationStore : ReaderBookmarkStore, SavedWordStudyStore, HighlightRemovalStore {
    /** One book's highlights in reading order. */
    fun highlights(itemId: String): Flow<List<ReaderHighlight>>

    /** Every book's highlights, the latest change first. */
    val allHighlights: Flow<List<ReaderHighlight>>

    /** One book's saved words in reading order. */
    fun words(itemId: String): Flow<List<SavedWord>>

    /** Every saved word, the newest first. */
    val allWords: Flow<List<SavedWord>>

    /** The look of the last highlight made or changed, which a new one takes. */
    suspend fun lastLook(): HighlightLook

    suspend fun addHighlight(
        book: AnnotatedBook,
        place: AnnotationPlace,
        text: String,
        look: HighlightLook,
        note: String? = null,
        kind: String? = null,
        tags: List<String> = emptyList(),
    ): ReaderHighlight

    /**
     * A note with no passage: his own words at [place] ([note]), of [kind] with [tags]. A row with no text, which the
     * reader doesn't mark on the page; it syncs like a highlight.
     */
    suspend fun addNote(
        book: AnnotatedBook,
        place: AnnotationPlace,
        note: String,
        kind: String? = null,
        tags: List<String> = emptyList(),
    ): ReaderHighlight = addHighlight(book, place, "", HighlightLook(), note, kind ?: NoteKinds.IDEA, tags)

    /**
     * Changes a card's kind, tags or note (null leaves that part as it is; a blank note removes it). A change like any
     * other: it waits for its server.
     */
    suspend fun updateNoteMeta(
        id: String,
        kind: String? = null,
        tags: List<String>? = null,
        note: String? = null,
    ): ReaderHighlight? = null

    /** Review: [reviewAtEpochMillis] when it shows again (null: due now); [reviewOut] that he let it go. */
    suspend fun setReview(id: String, reviewAtEpochMillis: Long?, reviewOut: Boolean): ReaderHighlight? = null

    /**
     * Katana Desk's kind, tags and Review place for a card this phone has too, taken when the Desk's are newer; not a
     * change made here, so it isn't sent back, and a card with a change of its own waiting keeps that. True when the
     * card changed.
     */
    suspend fun takeServerNoteMeta(
        id: String,
        kind: String,
        tags: List<String>,
        reviewAtEpochMillis: Long?,
        reviewOut: Boolean,
    ): Boolean = false

    /** Changes a highlight's style, colour or note; null leaves that part as it is, a blank note removes it. */
    suspend fun updateHighlight(
        id: String,
        style: HighlightStyle? = null,
        color: HighlightColor? = null,
        note: String? = null,
    ): ReaderHighlight?

    suspend fun saveWord(
        book: AnnotatedBook,
        word: String,
        sentence: String?,
        place: AnnotationPlace?,
    ): SavedWord

    suspend fun deleteWord(id: String)

    /**
     * Puts back a word [deleteWord] took away, exactly as it was: the same id, sentence, place, note
     * and review state (Undo). Nothing for a store that can't.
     */
    suspend fun restoreWord(word: SavedWord) = Unit

    /**
     * Where the reader works out the places of a book's highlights for their server sync; nothing
     * for a store that doesn't sync.
     */
    val placement: HighlightPlacementStore
        get() = HighlightPlacementStore.None

    /**
     * Puts right the chapter names saved with a book's highlights and bookmarks: [chapterOf] names the
     * chapter at a place (its file and how far through the book), and only names that differ are
     * written. Marks made before 1.0.6 in a book whose chapters share one file were all named after
     * the last chapter. Nothing for a store that keeps no marks.
     */
    suspend fun correctChapterNames(itemId: String, chapterOf: (href: String, progression: Double?) -> String?) = Unit
}

class RoomReaderAnnotationStore(
    private val dao: ReaderAnnotationDao,
    bookmarkDao: ReaderBookmarkDao,
    studyDao: SavedWordStudyDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : ReaderAnnotationStore,
    ReaderBookmarkStore by RoomReaderBookmarkStore(bookmarkDao, ioDispatcher, now, newId),
    SavedWordStudyStore by RoomSavedWordStudyStore(studyDao, ioDispatcher, now),
    HighlightRemovalStore by RoomHighlightRemovalStore(dao, ioDispatcher, now) {

    override suspend fun correctChapterNames(
        itemId: String,
        chapterOf: (href: String, progression: Double?) -> String?,
    ) = io {
        // A mark without its place in the book can't be named again for sure, so it keeps its name.
        dao.highlightChapterPlaces(itemId).filter { it.progression != null }.forEach { mark ->
            val name = chapterOf(mark.href, mark.progression)
            if (name != mark.chapterTitle) dao.setHighlightChapter(mark.id, name)
        }
        dao.bookmarkChapterPlaces(itemId).filter { it.progression != null }.forEach { mark ->
            val name = chapterOf(mark.href, mark.progression)
            if (name != mark.chapterTitle) dao.setBookmarkChapter(mark.id, name)
        }
    }

    override fun highlights(itemId: String): Flow<List<ReaderHighlight>> =
        dao.observeHighlights(itemId).map { rows -> rows.map(ReaderHighlightEntity::toModel) }.flowOn(ioDispatcher)

    override val allHighlights: Flow<List<ReaderHighlight>> =
        dao.observeAllHighlights().map { rows -> rows.map(ReaderHighlightEntity::toModel) }.flowOn(ioDispatcher)

    override fun words(itemId: String): Flow<List<SavedWord>> =
        dao.observeWords(itemId).map { rows -> rows.map(SavedWordEntity::toModel) }.flowOn(ioDispatcher)

    override val allWords: Flow<List<SavedWord>> =
        dao.observeAllWords().map { rows -> rows.map(SavedWordEntity::toModel) }.flowOn(ioDispatcher)

    override suspend fun lastLook(): HighlightLook = io {
        dao.getLatestHighlight()?.let { row ->
            HighlightLook(HighlightStyle.fromStored(row.style), HighlightColor.fromStored(row.color))
        } ?: HighlightLook()
    }

    override suspend fun addHighlight(
        book: AnnotatedBook,
        place: AnnotationPlace,
        text: String,
        look: HighlightLook,
        note: String?,
        kind: String?,
        tags: List<String>,
    ): ReaderHighlight = io {
        val at = now()
        val row = ReaderHighlightEntity(
            id = newId(),
            itemId = book.itemId,
            bookTitle = book.title,
            bookAuthor = book.author,
            href = place.href,
            locatorJson = place.locatorJson,
            text = text.trim(),
            chapterTitle = place.chapterTitle,
            progression = place.progression,
            style = look.style.name,
            color = look.color.name,
            note = note?.trim()?.takeIf(String::isNotEmpty),
            createdAtEpochMillis = at,
            updatedAtEpochMillis = at,
            deleted = false,
            syncState = SYNC_DIRTY,
            remoteId = null,
            remoteCfi = null,
            kind = kind?.trim()?.takeIf(String::isNotEmpty) ?: NoteKinds.defaultFor(note),
            tags = tags.toStoredTags(),
        )
        dao.upsertHighlight(row)
        row.toModel()
    }

    override suspend fun updateNoteMeta(
        id: String,
        kind: String?,
        tags: List<String>?,
        note: String?,
    ): ReaderHighlight? = io {
        val stored = dao.getHighlight(id)?.takeUnless(ReaderHighlightEntity::deleted) ?: return@io null
        val changed = stored.copy(
            kind = kind?.trim()?.takeIf(String::isNotEmpty) ?: stored.kind,
            tags = tags?.toStoredTags() ?: stored.tags,
            note = if (note == null) stored.note else note.trim().takeIf(String::isNotEmpty),
        )
        if (changed == stored) return@io stored.toModel()
        val saved = changed.copy(updatedAtEpochMillis = now(), syncState = SYNC_DIRTY)
        dao.upsertHighlight(saved)
        saved.toModel()
    }

    override suspend fun setReview(id: String, reviewAtEpochMillis: Long?, reviewOut: Boolean): ReaderHighlight? = io {
        val stored = dao.getHighlight(id)?.takeUnless(ReaderHighlightEntity::deleted) ?: return@io null
        val saved = stored.copy(
            reviewAtEpochMillis = reviewAtEpochMillis,
            reviewOut = reviewOut,
            updatedAtEpochMillis = now(),
            syncState = SYNC_DIRTY,
        )
        dao.upsertHighlight(saved)
        saved.toModel()
    }

    override suspend fun takeServerNoteMeta(
        id: String,
        kind: String,
        tags: List<String>,
        reviewAtEpochMillis: Long?,
        reviewOut: Boolean,
    ): Boolean = io {
        dao.takeServerNoteMeta(id, kind, tags.toStoredTags(), reviewAtEpochMillis, reviewOut) > 0
    }

    override suspend fun updateHighlight(
        id: String,
        style: HighlightStyle?,
        color: HighlightColor?,
        note: String?,
    ): ReaderHighlight? = io {
        val stored = dao.getHighlight(id)?.takeUnless(ReaderHighlightEntity::deleted) ?: return@io null
        val changed = stored.copy(
            style = style?.name ?: stored.style,
            color = color?.name ?: stored.color,
            note = if (note == null) stored.note else note.trim().takeIf(String::isNotEmpty),
            updatedAtEpochMillis = now(),
            syncState = SYNC_DIRTY,
        )
        dao.upsertHighlight(changed)
        changed.toModel()
    }

    override suspend fun saveWord(
        book: AnnotatedBook,
        word: String,
        sentence: String?,
        place: AnnotationPlace?,
    ): SavedWord = io {
        val row = SavedWordEntity(
            id = newId(),
            itemId = book.itemId,
            bookTitle = book.title,
            bookAuthor = book.author,
            word = word.trim(),
            sentence = sentence?.trim()?.takeIf(String::isNotEmpty),
            chapterTitle = place?.chapterTitle,
            locatorJson = place?.locatorJson,
            progression = place?.progression,
            note = null,
            createdAtEpochMillis = now(),
        )
        dao.upsertWord(row)
        row.toModel()
    }

    override suspend fun deleteWord(id: String) = io { dao.deleteWord(id) }

    override suspend fun restoreWord(word: SavedWord) = io { dao.upsertWord(word.toEntity()) }

    private suspend fun <T> io(block: () -> T): T = withContext(ioDispatcher) { block() }

    private companion object {
        /** A change no server has yet; the Grimmory sync sends these. */
        const val SYNC_DIRTY = HIGHLIGHT_WAITING
    }
}

internal fun ReaderHighlightEntity.toModel(): ReaderHighlight = ReaderHighlight(
    id = id,
    book = AnnotatedBook(itemId = itemId, title = bookTitle, author = bookAuthor),
    place = AnnotationPlace(
        href = href,
        locatorJson = locatorJson,
        chapterTitle = chapterTitle,
        progression = progression,
    ),
    text = text,
    style = HighlightStyle.fromStored(style),
    color = HighlightColor.fromStored(color),
    note = note,
    createdAtEpochMillis = createdAtEpochMillis,
    updatedAtEpochMillis = updatedAtEpochMillis,
    kind = kind,
    tags = tags.storedTagsToList(),
    reviewAtEpochMillis = reviewAtEpochMillis,
    reviewOut = reviewOut,
    remoteId = remoteId,
    waiting = syncState == HIGHLIGHT_WAITING,
)

internal fun SavedWordEntity.toModel(): SavedWord = SavedWord(
    id = id,
    book = AnnotatedBook(itemId = itemId, title = bookTitle, author = bookAuthor),
    word = word,
    sentence = sentence,
    place = locatorJson?.let { json ->
        AnnotationPlace(href = "", locatorJson = json, chapterTitle = chapterTitle, progression = progression)
    },
    note = note,
    createdAtEpochMillis = createdAtEpochMillis,
    reviewLevel = reviewLevel,
    reviewDueAtEpochMillis = reviewDueAtEpochMillis,
    reviewedAtEpochMillis = reviewedAtEpochMillis,
)

internal fun SavedWord.toEntity(): SavedWordEntity = SavedWordEntity(
    id = id,
    itemId = book.itemId,
    bookTitle = book.title,
    bookAuthor = book.author,
    word = word,
    sentence = sentence,
    chapterTitle = place?.chapterTitle,
    locatorJson = place?.locatorJson,
    progression = place?.progression,
    note = note,
    createdAtEpochMillis = createdAtEpochMillis,
    reviewLevel = reviewLevel,
    reviewDueAtEpochMillis = reviewDueAtEpochMillis,
    reviewedAtEpochMillis = reviewedAtEpochMillis,
)
