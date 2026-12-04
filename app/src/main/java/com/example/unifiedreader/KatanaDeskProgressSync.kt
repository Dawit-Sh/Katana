package com.example.unifiedreader

import com.example.unifiedreader.core.model.ReadStatusStore
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.progress.ProgressSyncStore
import com.example.unifiedreader.feature.reader.core.ReaderSessionStore
import io.ktor.client.HttpClient

/**
 * Places of the Katana Desk source's books, through the desk's Grimmory-shaped routes: a book opened asks the desk
 * for its place and status (`GET /api/v1/books/{id}`; a place behind this device's is offered, never jumped to), and
 * places read here go up (`POST /api/v1/books/progress`, or a reset) with the other waiting uploads. Statuses set
 * here go up through [KatanaDeskLibrarySync].
 */
class KatanaDeskProgressSync(
    private val httpClient: HttpClient,
    private val sessionStore: KatanaDeskSessionStore,
    private val readerSessionStore: ReaderSessionStore,
    private val readStatusStore: ReadStatusStore? = null,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
) : SourceProgressSync {
    override val sourceType: SourceType = SourceType.KATANA_DESK

    private val progressSyncStore: ProgressSyncStore = ReaderSessionProgressStoreAdapter(readerSessionStore)

    override suspend fun syncItem(
        item: ReadableItem,
    ) {
        if (!supports(item)) return
        val session = sessionStore.currentSession() ?: return
        val bookId = item.remoteId ?: return
        val entry = runWithStoredSessionAddressFailover(
            sessionStore = sessionStore,
            session = session,
            createApi = ::apiFor,
        ) { api, activeSession ->
            api.grimmory.getBookEntry(accessToken = activeSession.accessToken, bookId = bookId)
        } ?: return
        // The answer is shaped as Grimmory's, ids and all: the book here is [item], the place and status are the desk's.
        val now = nowEpochMillis()
        readStatusStore?.let { store ->
            val places = readerSessionStore.progressByItemIdFlow.value
            store.applyServerStatuses(
                statuses = listOf(entry.toServerBookStatus().copy(itemId = item.id)),
                placeOf = places::get,
                placeUnsent = { itemId -> places[itemId].waitsToGoUp() },
                nowEpochMillis = now,
            )
        }
        val local = progressSyncStore.getProgress(item)
        val remote = entry.progress?.copy(itemId = item.id)?.let { place ->
            // The library's share of the same read is made precise: the place's own time wins the tie.
            if (katanaDeskRemoteRefinesLocal(local, place) && local != null) {
                place.copy(updatedAtEpochMillis = maxOf(place.updatedAtEpochMillis ?: 0L, local.updatedAtEpochMillis + 1))
            } else {
                place
            }
        }
        applyOrOfferRemoteProgress(
            store = progressSyncStore,
            item = item,
            pageCount = item.pageCount,
            decision = decideRemoteProgressSync(
                local = local,
                remote = remote,
                nowEpochMillis = now,
                missingRemoteClearsLocal = entry.isExplicitUnreadReset,
                remoteClearOverridesLocal = false,
                localRefinesRemote = ::katanaDeskLocalRefinesRemote,
            ),
            offeredBy = KATANA_DESK_NAME,
        )
    }

    override suspend fun pushPendingProgress(
        items: List<ReadableItem>,
    ): List<SourceProgressSyncFailure> {
        val session = sessionStore.currentSession() ?: return emptyList()
        val deskItems = items.filter(::supports)
        if (deskItems.isEmpty()) return emptyList()
        return runWithStoredSessionAddressFailover(
            sessionStore = sessionStore,
            session = session,
            createApi = ::apiFor,
        ) { api, activeSession ->
            // The desk's pass doesn't expire: no refresh token, nothing to renew.
            pushDirtyGrimmoryProgress(
                api = api.grimmory,
                initialAccessToken = activeSession.accessToken,
                initialRefreshToken = null,
                items = deskItems,
                readerSessionStore = readerSessionStore,
            ).value.map { throwable ->
                SourceProgressSyncFailure(
                    sourceType = sourceType,
                    throwable = throwable,
                    blocksDependentArtifacts = throwable.isRemoteServerAddressRetryableFailure() ||
                        throwable is KatanaDeskRefused ||
                        throwable is com.example.unifiedreader.data.grimmory.GrimmoryUnauthorizedException,
                )
            }
        }
    }

    private fun apiFor(baseUrl: String) = KatanaDeskApi(httpClient, baseUrl)
}
