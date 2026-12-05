package com.example.unifiedreader

import android.content.Context
import android.util.Log
import com.example.unifiedreader.core.common.ApplicationScope
import com.example.unifiedreader.core.database.entity.toEntity
import com.example.unifiedreader.core.model.ReadStatus
import com.example.unifiedreader.core.model.ReadStatusRecord
import com.example.unifiedreader.core.model.ReadStatusStore
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.ReadingProgress
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.progress.ProgressSyncStore
import com.example.unifiedreader.core.model.remoteItemId
import com.example.unifiedreader.core.model.remoteItemSourceType
import com.example.unifiedreader.core.model.runSuspendCatching
import com.example.unifiedreader.feature.reader.core.ReaderProgressSnapshot
import com.example.unifiedreader.feature.reader.core.ReaderSessionStore
import com.example.unifiedreader.feature.reader.core.ReaderWorkCoordinator
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A desk book as a row here, with the desk's place for it. */
internal data class KatanaDeskEntry(
    val book: KatanaDeskLibraryBook,
    val item: ReadableItem,
) {
    val progress: ReadingProgress? get() = book.toReadingProgress(item.id)
}

/** What a look at the desk's library wrote here. [cursor] is the next look's `since`. */
internal data class KatanaDeskCatalogPullResult(
    val cursor: Long,
    val total: Int,
    val entries: List<KatanaDeskEntry>,
    val removedItemIds: Set<String>,
    val libraryCount: Int,
    val hasCatalogChanges: Boolean,
)

/**
 * The desk's library into Room: [full] reads every page and writes them as the source's whole catalog in one go
 * (one transaction, so the library is never half there and its grid is worked out once); [delta] writes only the
 * books that changed or went since the last look. The places in the rows are applied as a library sync applies
 * them (the most recent read wins, a place behind this device's waits to be asked about when the book opens).
 */
internal class KatanaDeskCatalogPull(
    private val writer: RemoteCatalogWriter,
    private val progressStore: ProgressSyncStore?,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
    // The rows as stored, by id: a delta writes only the books whose row differs.
    private val storedItems: (suspend (itemIds: List<String>) -> List<ReadableItem>)? = null,
) {
    // The source's libraries as stored, by name: a delta writes them all again (the writer replaces the list).
    private var knownLibraries: Set<String>? = null

    suspend fun full(
        api: KatanaDeskApi,
        token: String,
        onProgress: (SourceSyncProgress) -> Unit = {},
    ): KatanaDeskCatalogPullResult {
        val (cursor, total, books, _) = readPages(api, token, since = 0L) { listed, total ->
            onProgress(
                SourceSyncProgress(
                    message = "Listing the desk's books (${"%,d".format(listed)} of ${"%,d".format(total)}).",
                    fraction = if (total > 0) LISTING_SHARE * listed / total else null,
                ),
            )
        }
        val entries = books.mapNotNull(KatanaDeskLibraryBook::toEntry)
        val libraryNames = entries.mapTo(sortedSetOf()) { entry -> entry.book.libraryName() }
        val incomingIds = entries.mapTo(mutableSetOf()) { entry -> entry.item.id }
        val removed = writer.getItemsForSourceType(SourceType.KATANA_DESK)
            .mapNotNullTo(mutableSetOf()) { item -> item.id.takeUnless(incomingIds::contains) }
        onProgress(SourceSyncProgress("Saving ${"%,d".format(entries.size)} books.", SAVING_SHARE))
        val now = nowEpochMillis()
        writer.replaceSourceCatalog(
            sourceType = SourceType.KATANA_DESK,
            libraries = libraryNames.map { name -> katanaDeskLibrary(name).toEntity() },
            items = entries.map { entry -> entry.item.toEntity(updatedAtEpochMillis = now) },
        )
        knownLibraries = libraryNames
        clearRemoteCatalogProgressItems(itemIds = removed, progressSyncStore = progressStore)
        onProgress(SourceSyncProgress("Applying the desk's places.", PLACES_SHARE))
        applyPlaces(entries)
        return KatanaDeskCatalogPullResult(
            cursor = cursor,
            total = total,
            entries = entries,
            removedItemIds = removed,
            libraryCount = libraryNames.size,
            hasCatalogChanges = true,
        )
    }

    suspend fun delta(
        api: KatanaDeskApi,
        token: String,
        since: Long,
    ): KatanaDeskCatalogPullResult {
        val (cursor, total, books, gone) = readPages(api, token, since = since)
        val entries = books.mapNotNull(KatanaDeskLibraryBook::toEntry)
        val keptIds = entries.mapTo(mutableSetOf()) { entry -> entry.item.id }
        // Gone for good, gone from the library (file missing), or now in a format Katana doesn't read.
        val removed = (gone + books.filter { book -> book.toReadableItem() == null }.map(KatanaDeskLibraryBook::id))
            .mapTo(mutableSetOf()) { bookId -> SourceType.KATANA_DESK.remoteItemId(bookId) }
            .minus(keptIds)
        val libraryNames = storedLibraries() + entries.map { entry -> entry.book.libraryName() }
        // A book can come again with its row here the same (what changed isn't kept here): writing it would lay its
        // whole library out again. Only rows that differ are written.
        val stored = storedItems?.invoke(entries.map { entry -> entry.item.id })?.associateBy(ReadableItem::id).orEmpty()
        val changed = entries.filter { entry -> stored[entry.item.id] != entry.item }
        if (changed.isNotEmpty() || removed.isNotEmpty()) {
            val now = nowEpochMillis()
            writer.applySourceCatalogDelta(
                RemoteCatalogDelta(
                    sourceType = SourceType.KATANA_DESK,
                    libraries = libraryNames.sorted().map { name -> katanaDeskLibrary(name).toEntity() },
                    upsertItems = changed.map { entry -> entry.item.toEntity(updatedAtEpochMillis = now) },
                    removeItemIds = removed,
                ),
            )
            knownLibraries = libraryNames
            clearRemoteCatalogProgressItems(itemIds = removed, progressSyncStore = progressStore)
        }
        applyPlaces(entries)
        return KatanaDeskCatalogPullResult(
            cursor = cursor,
            total = total,
            entries = entries,
            removedItemIds = removed,
            libraryCount = libraryNames.size,
            hasCatalogChanges = changed.isNotEmpty() || removed.isNotEmpty(),
        )
    }

    /** Forgets the libraries it knows (the catalog was emptied). */
    fun forgetLibraries() {
        knownLibraries = emptySet()
    }

    private suspend fun storedLibraries(): Set<String> = knownLibraries
        ?: writer.getItemsForSourceType(SourceType.KATANA_DESK)
            .mapTo(mutableSetOf()) { item -> item.libraryId.removePrefix(KATANA_DESK_LIBRARY_ID_PREFIX) }
            .also { knownLibraries = it }

    private fun applyPlaces(entries: List<KatanaDeskEntry>) {
        applyRemoteCatalogProgress(
            entries = entries,
            progressSyncStore = progressStore,
            nowEpochMillis = nowEpochMillis(),
            itemOf = KatanaDeskEntry::item,
            progressOf = KatanaDeskEntry::progress,
            // The desk lists every book: one without a place has none (read again from the start, or reset there).
            missingRemoteClearsLocal = { true },
            remoteClearOverridesLocal = { false },
            localRefinesRemote = ::katanaDeskLocalRefinesRemote,
        )
    }

    // Every page from the first (after=0), following `next`; the FIRST page's cursor is the next look's since.
    private suspend fun readPages(
        api: KatanaDeskApi,
        token: String,
        since: Long,
        onPage: (listed: Int, total: Int) -> Unit = { _, _ -> },
    ): Pages {
        val books = ArrayList<KatanaDeskLibraryBook>()
        val gone = mutableSetOf<String>()
        var cursor: Long? = null
        var total = 0
        var after = 0L
        while (true) {
            val page = api.library(token = token, since = since, after = after)
            if (cursor == null) cursor = page.cursor
            total = page.total
            gone += page.gone
            page.books.forEach { book -> if (book.gone) gone += book.id else books += book }
            onPage(books.size, total)
            val next = page.next ?: break
            // A page that doesn't move on would ask for itself forever.
            check(next > after) { "Katana Desk's library pages went back (after $after, then $next)." }
            after = next
        }
        return Pages(cursor = requireNotNull(cursor), total = total, books = books, gone = gone)
    }

    private data class Pages(
        val cursor: Long,
        val total: Int,
        val books: List<KatanaDeskLibraryBook>,
        val gone: Set<String>,
    )

    private companion object {
        const val LISTING_SHARE = 0.85f
        const val SAVING_SHARE = 0.9f
        const val PLACES_SHARE = 0.97f
    }
}

private fun KatanaDeskLibraryBook.toEntry(): KatanaDeskEntry? = toReadableItem()?.let { item -> KatanaDeskEntry(this, item) }

/** How long `/changes` waits for news before answering anyway. */
internal const val KATANA_DESK_CHANGES_WAIT_MILLIS = 25_000L

/**
 * The latest place of each book in a `/changes` answer (a place may come twice, or move twice in one answer), by the
 * desk's book id.
 */
internal fun latestKatanaDeskPlaces(places: List<KatanaDeskPlace>): Map<String, KatanaDeskPlace> =
    places.groupBy(KatanaDeskPlace::bookId).mapValues { (_, moves) -> moves.maxBy { move -> move.at ?: Long.MIN_VALUE } }

/**
 * What a live place does here, as a library sync's does: the most recent read wins, the same place (often this
 * device's own) stays, and a place behind this device's waits: the open book asks before going back
 * ([applyOrOfferRemoteProgress]), a closed one asks when it is opened.
 */
internal fun applyKatanaDeskPlace(
    store: ProgressSyncStore,
    item: ReadableItem,
    place: KatanaDeskPlace,
    isOpen: Boolean,
    nowEpochMillis: Long,
) {
    // A place without a share (reset on the desk) comes with the library's next delta, which knows the whole book.
    val remote = place.toReadingProgress(item.id) ?: return
    val local = store.getProgress(item)
    val decision = decideRemoteProgressSync(
        local = local,
        remote = remote,
        nowEpochMillis = nowEpochMillis,
        missingRemoteClearsLocal = false,
        remoteClearOverridesLocal = false,
        localRefinesRemote = ::katanaDeskLocalRefinesRemote,
    )
    if (isOpen) {
        applyOrOfferRemoteProgress(store = store, item = item, pageCount = item.pageCount, decision = decision, offeredBy = KATANA_DESK_NAME)
    } else {
        applyRemoteProgressSyncDecision(store = store, item = item, pageCount = item.pageCount, decision = decision.askingBeforeGoingBack(local))
    }
}

/**
 * Keeps the Katana Desk source's books in step with the desk: the whole library the first time a desk serves it, then
 * what changed (on start, each time Katana comes on screen, and whenever the desk says its library moved); places
 * that move on the desk come at once while Katana is on screen (`/changes`, a long poll that stops in the background);
 * the reading statuses set here go up. Forgetting the desk (or pairing another) takes its books away.
 */
@Singleton
class KatanaDeskLibrarySync @Inject constructor(
    @param:ApplicationContext context: Context,
    @param:ApplicationScope private val scope: CoroutineScope,
    private val httpClient: HttpClient,
    private val connection: KatanaDeskConnection,
    private val sessionStore: KatanaDeskSessionStore,
    private val writer: RemoteCatalogWriter,
    private val readerSessionStore: ReaderSessionStore,
    private val readStatuses: ReadStatusStore,
    private val itemLookup: dagger.Lazy<ReadableItemLookup>,
    private val readerWork: ReaderWorkCoordinator,
    private val connectivity: RemoteSourceConnectivityPolicy,
    // The desk's covers kept here (the screens' cover controller lives with them, and lets go of what isn't listed).
    private val covers: KatanaDeskCoverDataSource,
    private val sourceSyncTimes: SourceSyncTimeStore,
) {
    private val prefs = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val progressStore = ReaderSessionProgressStoreAdapter(readerSessionStore)
    private val pull = KatanaDeskCatalogPull(
        writer = writer,
        progressStore = progressStore,
        storedItems = { itemIds -> itemLookup.get().getItemsByIds(itemIds) },
    )
    private val mutex = Mutex()
    private val started = AtomicBoolean(false)
    private val foreground = MutableStateFlow(false)
    private val libraryCursor = MutableStateFlow(prefs.getLong(KEY_LIBRARY_CURSOR, 0L))
    private val requests = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val changeSignals = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Each time the desk's live changes say something moved (a place, the library): Home asks for its figures again. */
    val changesSeen: SharedFlow<Unit> = changeSignals.asSharedFlow()

    /** Whether Katana is on screen (the live changes run only then). */
    val onScreen: StateFlow<Boolean> = foreground.asStateFlow()

    @OptIn(FlowPreview::class)
    fun start() {
        if (!started.compareAndSet(false, true)) return
        // One look at a time; a request while one runs makes one more look after it.
        scope.launch {
            requests.collect {
                runSuspendCatching { sync() }.onFailure { failure -> Log.w(LOG_TAG, "The desk's library didn't sync.", failure) }
            }
        }
        // A desk that serves its library: its books come (all of them the first time). No desk, or another desk: the
        // books here go.
        scope.launch {
            sessionStore.sessionFlow.map { session -> session?.username }.distinctUntilChanged().collect { deskId ->
                val syncedDesk = prefs.getString(KEY_DESK, null)
                if (syncedDesk != null && syncedDesk != deskId) runSuspendCatching { mutex.withLock { clearCatalog() } }
                if (deskId != null) requestSync()
            }
        }
        // A desk paired (or paired anew) says what it serves straight away, not at Katana's next start.
        scope.launch {
            connection.paired.map { paired -> paired?.let { it.deskId to it.baseUrl } }.distinctUntilChanged().collect { paired ->
                if (paired != null) runSuspendCatching { refreshHello() }
            }
        }
        scope.launch {
            foreground.debounce { onScreen -> if (onScreen) 0L else BACKGROUND_GRACE_MILLIS }.distinctUntilChanged().collectLatest { onScreen ->
                if (!onScreen) return@collectLatest
                refreshHello()
                requestSync()
                followChanges()
            }
        }
        // A status set here for a desk book goes up a moment later, once its place has gone up.
        scope.launch {
            combine(readStatuses.records, readerSessionStore.progressByItemIdFlow, sessionStore.sessionFlow) { records, places, session ->
                if (session == null) emptySet() else waitingStatuses(records, places)
            }
                .distinctUntilChanged()
                .debounce(STATUS_SETTLE_MILLIS)
                .collect { waiting -> if (waiting.isNotEmpty()) runSuspendCatching { sendStatuses() } }
        }
    }

    /** Katana came on screen ([onScreen]) or left it: the live changes follow it. */
    fun onForegroundChanged(onScreen: Boolean) {
        foreground.value = onScreen
    }

    fun requestSync() {
        if (sessionStore.sessionFlow.value != null || sessionStore.currentSession() != null) requests.tryEmit(Unit)
    }

    /**
     * Looks at the desk's library now: all of it the first time or with [full], else what changed since the last
     * look. Throws when the desk can't be reached or refuses.
     */
    internal suspend fun sync(
        full: Boolean = false,
        onProgress: (SourceSyncProgress) -> Unit = {},
    ): KatanaDeskCatalogPullResult = mutex.withLock {
        val session = sessionStore.currentSession() ?: error("Pair with Katana Desk on your PC to see its books.")
        withContext(Dispatchers.IO) {
            if (prefs.getString(KEY_DESK, null).let { it != null && it != session.username }) clearCatalog()
            val since = if (full) 0L else libraryCursor.value
            val result = try {
                runWithStoredSessionAddressFailover(
                    sessionStore = sessionStore,
                    session = session,
                    createApi = ::apiFor,
                ) { api, activeSession ->
                    if (since == 0L) {
                        pull.full(api, activeSession.accessToken, onProgress)
                    } else {
                        pull.delta(api, activeSession.accessToken, since)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                connectivity.markFromFailure(SourceType.KATANA_DESK, failure)
                throw failure
            }
            connectivity.markReachable(SourceType.KATANA_DESK)
            sourceSyncTimes.markSynced(SourceType.KATANA_DESK)
            prefs.edit().putString(KEY_DESK, session.username).putLong(KEY_LIBRARY_CURSOR, result.cursor).apply()
            libraryCursor.value = result.cursor
            takeStatuses(result.entries)
            result
        }
    }.also { runSuspendCatching { sendStatuses() } }

    // What the desk's hello says now (what it serves, its addresses), asked where it answered last.
    private suspend fun refreshHello() {
        val paired = connection.paired.value ?: return
        val addresses = sessionStore.currentSession()?.baseUrlCandidates() ?: listOf(paired.baseUrl)
        for (address in addresses) {
            val hello = runSuspendCatching { withContext(Dispatchers.IO) { apiFor(address).hello() } }.getOrNull() ?: continue
            if (paired.deskId.isEmpty() || hello.deskId == paired.deskId) sessionStore.saveHello(hello)
            return
        }
    }

    // The long poll, while Katana is on screen: places move here at once, a library change brings a look at it.
    private suspend fun followChanges() {
        var failures = 0
        while (true) {
            val session = sessionStore.sessionFlow.first { it != null } ?: continue
            val since = prefs.getLong(KEY_CHANGES_CURSOR, 0L).takeIf { it > 0L }
                ?: libraryCursor.first { it > 0L }
            try {
                val changes = runWithStoredSessionAddressFailover(
                    sessionStore = sessionStore,
                    session = session,
                    createApi = ::apiFor,
                ) { api, activeSession ->
                    api.changes(token = activeSession.accessToken, since = since, waitMillis = KATANA_DESK_CHANGES_WAIT_MILLIS)
                }
                connectivity.markReachable(SourceType.KATANA_DESK)
                if (changes.problem != null) {
                    // The desk answered but couldn't look (its library busy): ask again in a while, from the same time.
                    Log.w(LOG_TAG, "Katana Desk couldn't say what changed: ${changes.problem}")
                    failures++
                    delay((RETRY_BASE_MILLIS * failures).coerceAtMost(RETRY_MAX_MILLIS))
                    continue
                }
                failures = 0
                // A full answer (50 places) means more moved: the next look, straight after, brings the rest.
                prefs.edit().putLong(KEY_CHANGES_CURSOR, changes.nextSince(since)).apply()
                if (changes.places.isNotEmpty()) takePlaces(changes.places)
                if (changes.library) requestSync()
                if (changes.places.isNotEmpty() || changes.library) changeSignals.tryEmit(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                connectivity.markFromFailure(SourceType.KATANA_DESK, failure)
                failures++
                delay((RETRY_BASE_MILLIS * failures).coerceAtMost(RETRY_MAX_MILLIS))
            }
        }
    }

    private suspend fun takePlaces(places: List<KatanaDeskPlace>) {
        val latest = latestKatanaDeskPlaces(places)
        val items = itemLookup.get().getItemsByIds(latest.keys.map { bookId -> SourceType.KATANA_DESK.remoteItemId(bookId) })
        val open = readerWork.activeReaderItemIds.value
        val now = System.currentTimeMillis()
        items.forEach { item ->
            val place = item.remoteId?.let(latest::get) ?: return@forEach
            applyKatanaDeskPlace(store = progressStore, item = item, place = place, isOpen = item.id in open, nowEpochMillis = now)
        }
    }

    // The desk's statuses in the rows: kept here as Grimmory's are (decideServerReadStatus).
    private fun takeStatuses(entries: List<KatanaDeskEntry>) {
        if (entries.isEmpty()) return
        val places = readerSessionStore.progressByItemIdFlow.value
        readStatuses.applyServerStatuses(
            statuses = entries.map { entry -> ServerBookStatus(itemId = entry.item.id, status = entry.book.readStatus) },
            placeOf = places::get,
            placeUnsent = { itemId -> places[itemId].waitsToGoUp() },
            nowEpochMillis = System.currentTimeMillis(),
        )
    }

    /** Sends the statuses set here for desk books (`POST /api/v1/books/status`); the desk's answer is kept. */
    internal suspend fun sendStatuses() {
        val session = sessionStore.currentSession() ?: return
        val waiting = waitingStatuses(readStatuses.records.value, readerSessionStore.progressByItemIdFlow.value)
        if (waiting.isEmpty()) return
        runWithStoredSessionAddressFailover(sessionStore = sessionStore, session = session, createApi = ::apiFor) { api, activeSession ->
            waiting.forEach { itemId ->
                val record = readStatuses.get(itemId)?.takeIf(ReadStatusRecord::unsent) ?: return@forEach
                val bookId = itemId.removePrefix(KATANA_DESK_ITEM_ID_PREFIX)
                runSuspendCatching {
                    api.grimmory.setReadStatus(accessToken = activeSession.accessToken, bookId = bookId, status = record.status.serverName)
                }.onSuccess { answer ->
                    val kept = ReadStatus.fromServer(answer.status) ?: record.status
                    readStatuses.replaceIfCurrent(itemId, record, record.copy(status = kept, unsent = false))
                }.onFailure { failure ->
                    failure.rethrowIfServerAddressUnreachable()
                    Log.w(LOG_TAG, "Katana Desk refused the status of $itemId.", failure)
                }
            }
        }
    }

    // The desk's books whose status waits here, once their place isn't waiting to go up first.
    private fun waitingStatuses(records: Map<String, ReadStatusRecord>, places: Map<String, ReaderProgressSnapshot>): Set<String> =
        records.filter { (itemId, record) ->
            record.unsent && remoteItemSourceType(itemId) == SourceType.KATANA_DESK && !places[itemId].waitsToGoUp()
        }.keys

    // The desk is forgotten, or another is paired: its books, their places here and their covers go.
    private suspend fun clearCatalog() = withContext(Dispatchers.IO) {
        val itemIds = writer.getItemsForSourceType(SourceType.KATANA_DESK).mapTo(mutableSetOf(), ReadableItem::id)
        writer.replaceSourceCatalog(sourceType = SourceType.KATANA_DESK, libraries = emptyList(), items = emptyList())
        clearRemoteCatalogProgressItems(itemIds = itemIds, progressSyncStore = progressStore)
        pull.forgetLibraries()
        prefs.edit().remove(KEY_DESK).remove(KEY_LIBRARY_CURSOR).remove(KEY_CHANGES_CURSOR).apply()
        libraryCursor.value = 0L
        covers.clearCachedCovers()
    }

    private fun apiFor(baseUrl: String) = KatanaDeskApi(httpClient, baseUrl)

    private companion object {
        const val LOG_TAG = "KatanaDeskLibrary"
        const val PREFERENCES = "katana_desk_library_sync"
        const val KEY_DESK = "desk"
        const val KEY_LIBRARY_CURSOR = "library_cursor"
        const val KEY_CHANGES_CURSOR = "changes_cursor"
        // A rotation stops and starts the activity: the long poll carries on through it.
        const val BACKGROUND_GRACE_MILLIS = 2_000L
        const val STATUS_SETTLE_MILLIS = 3_000L
        const val RETRY_BASE_MILLIS = 5_000L
        const val RETRY_MAX_MILLIS = 60_000L
    }
}

internal val KATANA_DESK_ITEM_ID_PREFIX = "${SourceType.KATANA_DESK.name.lowercase()}:item:"
internal val KATANA_DESK_LIBRARY_ID_PREFIX = "${SourceType.KATANA_DESK.name.lowercase()}:library:"
