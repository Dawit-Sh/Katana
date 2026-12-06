package com.example.unifiedreader.feature.annotations

import com.example.unifiedreader.core.database.entity.HIGHLIGHT_IN_STEP
import com.example.unifiedreader.core.database.entity.HIGHLIGHT_WAITING
import com.example.unifiedreader.core.database.entity.HighlightRowPurge
import com.example.unifiedreader.core.database.entity.HighlightRowWrite
import com.example.unifiedreader.core.database.entity.ReaderHighlightEntity
import com.example.unifiedreader.core.model.clampedToNowIfBeyondLimit
import com.example.unifiedreader.core.model.trustedAt

/**
 * A highlight as the book's server has it. [cfi] is its place (an EPUB CFI range), null when the
 * list it came in leaves places out (Grimmory's list of every book's highlights). [updatedAtEpochMillis]
 * is the server's time of its last change.
 */
data class RemoteHighlight(
    val remoteId: String,
    val cfi: String?,
    val text: String,
    val note: String?,
    val color: HighlightColor,
    val style: HighlightStyle,
    val chapterTitle: String?,
    val createdAtEpochMillis: Long?,
    val updatedAtEpochMillis: Long?,
    /** Its kind, tags and Review place, from a server that keeps them (Katana Desk); null from one that doesn't. */
    val noteMeta: NoteMeta? = null,
)

/** A card's kind, tags and Review place, as Katana Desk keeps them. */
data class NoteMeta(
    val kind: String,
    val tags: List<String>,
    val reviewAtEpochMillis: Long?,
    val reviewOut: Boolean,
)

val ReaderHighlightEntity.noteMeta: NoteMeta
    get() = NoteMeta(kind, tags.storedTagsToList(), reviewAtEpochMillis, reviewOut)

/** A change for the server, made from a highlight on this device as it was when the sync read it ([expectedUpdatedAt]). */
sealed interface HighlightUpload {
    val localId: String
    val expectedUpdatedAt: Long

    data class Create(
        override val localId: String,
        override val expectedUpdatedAt: Long,
        val cfi: String,
        val text: String,
        val note: String?,
        val color: HighlightColor,
        val style: HighlightStyle,
        val chapterTitle: String?,
        val noteMeta: NoteMeta = NoteMeta(NoteKinds.PLAIN, emptyList(), null, false),
    ) : HighlightUpload

    data class Update(
        override val localId: String,
        override val expectedUpdatedAt: Long,
        val remoteId: String,
        val note: String?,
        val color: HighlightColor,
        val style: HighlightStyle,
        val noteMeta: NoteMeta = NoteMeta(NoteKinds.PLAIN, emptyList(), null, false),
    ) : HighlightUpload

    data class Delete(
        override val localId: String,
        override val expectedUpdatedAt: Long,
        val remoteId: String,
    ) : HighlightUpload
}

/** What a sync of one book does: [writes] and [purges] on this device, then [uploads] to the server. */
data class HighlightSyncPlan(
    val writes: List<HighlightRowWrite> = emptyList(),
    val purges: List<HighlightRowPurge> = emptyList(),
    val uploads: List<HighlightUpload> = emptyList(),
    /**
     * The server's list came without places and has a highlight that may be one this device has under
     * another or no id yet (one it made and hasn't heard back about, or one KOReader made again when it
     * was changed there): only the book's own list, with places, can tell. Nothing else in the plan.
     */
    val needsPlaces: Boolean = false,
)

/**
 * How much newer the server's copy of a highlight has to be than a change on this device not yet
 * sent, to win over it: the same margin as reading progress, since the server stamps a change with
 * its own clock when it lands, which may run ahead of this device's.
 */
const val HIGHLIGHT_CLOCK_MARGIN_MILLIS: Long = 2 * 60 * 1000L

/**
 * Brings one book's highlights on this device ([local], removed ones included) and on the server
 * ([remote], the book's complete list there) in step. The rules:
 * - A highlight is the same on both sides by the server's id; one this device made that has no id
 *   yet (or one whose id the server dropped) is matched by its place or its words in the chapter, so
 *   a lost answer, KOReader making a changed highlight again, or the same words highlighted in
 *   KOReader and here don't leave two.
 * - The last change wins. A change on this device not yet sent loses only to a server copy newer by
 *   [HIGHLIGHT_CLOCK_MARGIN_MILLIS]; a highlight in step simply takes the server's copy. A time more than
 *   a day ahead of this device's clock doesn't count: a server's is read as no time, one here as now.
 * - A highlight removed on one side is removed on the other, unless the other side changed it later
 *   (a change on this device not yet sent puts it back on the server).
 * - A new highlight on this device goes up once its place on the server is worked out (by the reader).
 * - A note with no passage goes only to a server that [keepsNotesWithoutPassage] (Katana Desk), which leaves it out of
 *   [remote]: not being there doesn't remove it; a change or removal here goes up by its id. Elsewhere it stays here.
 */
fun planHighlightSync(
    book: AnnotatedBook,
    local: List<ReaderHighlightEntity>,
    remote: List<RemoteHighlight>,
    nowEpochMillis: Long,
    newId: () -> String,
    keepsNotesWithoutPassage: Boolean = false,
): HighlightSyncPlan {
    val (notesWithoutPassage, highlights) = local.partition(ReaderHighlightEntity::isWithoutPassage)
    val plan = planListedHighlights(book, highlights, remote, nowEpochMillis, newId) ?: return HighlightSyncPlan(needsPlaces = true)
    if (keepsNotesWithoutPassage) notesWithoutPassage.forEach(plan::unlisted)
    return plan.build()
}

private fun ReaderHighlightEntity.isWithoutPassage(): Boolean = text.isBlank()

// The plan for the highlights a server lists; null when the server's list needs places first.
private fun planListedHighlights(
    book: AnnotatedBook,
    local: List<ReaderHighlightEntity>,
    remote: List<RemoteHighlight>,
    nowEpochMillis: Long,
    newId: () -> String,
): PlanBuilder? {
    val serverList = remote.map { server -> server.withTrustedTimes(nowEpochMillis) }
    val remoteIds = serverList.mapTo(mutableSetOf(), RemoteHighlight::remoteId)
    val byRemoteId = local.filter { row -> row.remoteId != null }.associateBy { row -> row.remoteId }
    // Highlights the server may have under an id this device doesn't know.
    val unmatchedOnServer = local.filter { row -> row.remoteId == null || row.remoteId !in remoteIds }
    val placesKnown = serverList.all { highlight -> highlight.cfi != null }
    if (!placesKnown && serverList.any { it.remoteId !in byRemoteId } && unmatchedOnServer.any(::mayBeOnServerUnderAnotherId)) {
        return null
    }

    val plan = PlanBuilder(nowEpochMillis)
    val matchedLocalIds = mutableSetOf<String>()
    serverList.forEach { server ->
        val row = byRemoteId[server.remoteId]
            ?: unmatchedOnServer.firstOrNull { row -> row.id !in matchedLocalIds && row.isSameHighlightAs(server) }
        if (row == null) {
            // The same words made here and not yet placed the server's way: wait until they are, to match them.
            if (local.none { it.isUnplacedNew() && wordsKey(it.text) == wordsKey(server.text) }) {
                plan.writes += HighlightRowWrite(server.toNewRow(book, newId(), nowEpochMillis), expectedUpdatedAt = null)
            }
        } else {
            matchedLocalIds += row.id
            plan.matched(row, server)
        }
    }
    local.filterNot { row -> row.id in matchedLocalIds }.forEach(plan::notOnServer)
    return plan
}

/**
 * A highlight here that is [server]'s under another id (or none yet): at the same place, however
 * the CFI is written, or the same words in the same chapter (two readers may count a place's
 * characters a little differently). One removed here before it ever reached the server is no one's.
 */
private fun ReaderHighlightEntity.isSameHighlightAs(server: RemoteHighlight): Boolean {
    val place = remoteCfi?.takeUnless { deleted && remoteId == null }
    val serverPlace = server.cfi
    return place != null && serverPlace != null && (
        sameCfiPlace(place, serverPlace) ||
            (cfiChapterKey(place) == cfiChapterKey(serverPlace) && wordsKey(text) == wordsKey(server.text))
        )
}

private fun ReaderHighlightEntity.isUnplacedNew(): Boolean =
    !deleted && remoteId == null && remoteCfi == null && syncState == HIGHLIGHT_WAITING

// A highlight this device has that the server may hold under an id this device doesn't know: one
// whose id the server dropped, or one sent without hearing back (only a placed one is ever sent).
private fun mayBeOnServerUnderAnotherId(row: ReaderHighlightEntity): Boolean =
    !row.deleted && (row.remoteId != null || (row.syncState == HIGHLIGHT_WAITING && row.remoteCfi != null))

// Server times more than a day ahead of this device's clock are no times to go by.
private fun RemoteHighlight.withTrustedTimes(nowEpochMillis: Long) = copy(
    createdAtEpochMillis = createdAtEpochMillis?.trustedAt(nowEpochMillis),
    updatedAtEpochMillis = updatedAtEpochMillis?.trustedAt(nowEpochMillis),
)

private class PlanBuilder(private val nowEpochMillis: Long) {
    val writes = mutableListOf<HighlightRowWrite>()
    val purges = mutableListOf<HighlightRowPurge>()
    val uploads = mutableListOf<HighlightUpload>()

    fun build() = HighlightSyncPlan(writes = writes, purges = purges, uploads = uploads)

    fun matched(row: ReaderHighlightEntity, server: RemoteHighlight) {
        val linked = row.copy(remoteId = server.remoteId, remoteCfi = row.remoteCfi ?: server.cfi)
        // A change made here while this device's clock ran days ahead counts as made now.
        val changedHereAt = row.updatedAtEpochMillis.clampedToNowIfBeyondLimit(nowEpochMillis)
        val serverNewer = server.updatedAtEpochMillis?.let { it > changedHereAt + HIGHLIGHT_CLOCK_MARGIN_MILLIS } ?: false
        when {
            row.syncState == HIGHLIGHT_IN_STEP && !row.deleted ->
                write(row, if (row.differsFrom(server)) linked.takingServerCopy(server) else linked)
            serverNewer -> write(row, linked.takingServerCopy(server).copy(deleted = false))
            row.deleted -> {
                write(row, linked)
                uploads += HighlightUpload.Delete(row.id, row.updatedAtEpochMillis, server.remoteId)
            }
            row.differsFrom(server) -> {
                write(row, linked)
                uploads += row.toUpdate(server.remoteId)
            }
            // The same on both sides already: nothing to send.
            else -> write(row, linked.copy(syncState = HIGHLIGHT_IN_STEP))
        }
    }

    fun notOnServer(row: ReaderHighlightEntity) {
        when {
            // Removed on the server, or on both sides; or removed here before it ever got there.
            row.deleted || (row.remoteId != null && row.syncState == HIGHLIGHT_IN_STEP) ->
                purges += HighlightRowPurge(row.id, row.updatedAtEpochMillis)
            row.syncState != HIGHLIGHT_WAITING -> Unit
            else -> {
                // Changed here after it was removed there, or never sent: it goes (back) up.
                if (row.remoteId != null) write(row, row.copy(remoteId = null))
                row.toCreate()?.let(uploads::add)
            }
        }
    }

    // A note with no passage the server keeps without listing it: once there, only a change here goes up.
    fun unlisted(row: ReaderHighlightEntity) {
        val remoteId = row.remoteId ?: return notOnServer(row)
        when {
            row.deleted -> uploads += HighlightUpload.Delete(row.id, row.updatedAtEpochMillis, remoteId)
            row.syncState == HIGHLIGHT_WAITING -> uploads += row.toUpdate(remoteId)
        }
    }

    // Nothing when [row] is [stored] as it is.
    private fun write(stored: ReaderHighlightEntity, row: ReaderHighlightEntity) {
        if (row != stored) writes += HighlightRowWrite(row, expectedUpdatedAt = stored.updatedAtEpochMillis)
    }

    private fun ReaderHighlightEntity.takingServerCopy(server: RemoteHighlight): ReaderHighlightEntity {
        val changedHereAt = updatedAtEpochMillis.clampedToNowIfBeyondLimit(nowEpochMillis)
        val meta = server.noteMeta
        return copy(
            note = server.note,
            color = server.color.name,
            style = server.style.name,
            kind = meta?.kind ?: kind,
            tags = meta?.tags?.toStoredTags() ?: tags,
            reviewAtEpochMillis = if (meta != null) meta.reviewAtEpochMillis else reviewAtEpochMillis,
            reviewOut = meta?.reviewOut ?: reviewOut,
            updatedAtEpochMillis = maxOf(changedHereAt, server.updatedAtEpochMillis ?: changedHereAt),
            syncState = HIGHLIGHT_IN_STEP,
        )
    }
}

private fun ReaderHighlightEntity.differsFrom(server: RemoteHighlight): Boolean =
    note.asNote() != server.note.asNote() ||
        HighlightColor.fromStored(color) != server.color ||
        HighlightStyle.fromStored(style) != server.style ||
        (server.noteMeta != null && noteMeta != server.noteMeta)

private fun String?.asNote(): String? = this?.trim()?.takeIf(String::isNotEmpty)

private fun ReaderHighlightEntity.toUpdate(remoteId: String) = HighlightUpload.Update(
    localId = id,
    expectedUpdatedAt = updatedAtEpochMillis,
    remoteId = remoteId,
    note = note,
    color = HighlightColor.fromStored(color),
    style = HighlightStyle.fromStored(style),
    noteMeta = noteMeta,
)

private fun ReaderHighlightEntity.toCreate(): HighlightUpload.Create? {
    val cfi = remoteCfi ?: return null
    return HighlightUpload.Create(
        localId = id,
        expectedUpdatedAt = updatedAtEpochMillis,
        cfi = cfi,
        text = text,
        note = note,
        color = HighlightColor.fromStored(color),
        style = HighlightStyle.fromStored(style),
        chapterTitle = chapterTitle,
        noteMeta = noteMeta,
    )
}

// A highlight new to this device: no place in its copy of the book yet (the reader finds it there).
private fun RemoteHighlight.toNewRow(book: AnnotatedBook, id: String, nowEpochMillis: Long): ReaderHighlightEntity {
    val updatedAt = updatedAtEpochMillis ?: createdAtEpochMillis ?: nowEpochMillis
    return ReaderHighlightEntity(
        id = id,
        itemId = book.itemId,
        bookTitle = book.title,
        bookAuthor = book.author,
        href = "",
        locatorJson = "",
        text = text.trim(),
        chapterTitle = chapterTitle,
        progression = null,
        style = style.name,
        color = color.name,
        note = note.asNote(),
        createdAtEpochMillis = createdAtEpochMillis ?: updatedAt,
        updatedAtEpochMillis = updatedAt,
        deleted = false,
        syncState = HIGHLIGHT_IN_STEP,
        remoteId = remoteId,
        remoteCfi = cfi,
        kind = noteMeta?.kind ?: NoteKinds.defaultFor(note),
        tags = noteMeta?.tags?.toStoredTags().orEmpty(),
        reviewAtEpochMillis = noteMeta?.reviewAtEpochMillis,
        reviewOut = noteMeta?.reviewOut ?: false,
    )
}
