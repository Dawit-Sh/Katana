package com.example.unifiedreader

import com.example.unifiedreader.core.model.ComicReaderFormats
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.libraryDisplayLabel
import com.example.unifiedreader.feature.reader.comics.ComicPageMetadata
import com.example.unifiedreader.feature.reader.comics.ComicPagePrefetchWindow
import com.example.unifiedreader.feature.reader.comics.ComicPageSpec
import com.example.unifiedreader.feature.reader.comics.ComicPagesUnavailableDiagnostic
import com.example.unifiedreader.feature.reader.comics.ComicPagesUnavailableKind
import com.example.unifiedreader.feature.reader.core.ReaderOpenFailure
import com.example.unifiedreader.feature.reader.core.ReaderWorkCoordinator
import com.example.unifiedreader.feature.reader.core.serverAnswer
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A desk comic (CBZ, CBR, CB7, CBT) read a page at a time, the archive staying on the PC: the desk lists its pages and their
 * sizes (`/pages`), then sends each page as it is in the archive. Pages are kept on the disk ([KatanaDeskStreams]) and
 * in memory; a few ahead of the page being read come early, and one behind. A page that can't come (the desk stopped
 * answering at both addresses, twice) says so, and is asked for again when it is shown again.
 */
class KatanaDeskPageSource(
    private val streams: KatanaDeskStreams,
    private val sessionStore: SourceSessionStore<KatanaDeskStoredSession>,
    private val remoteSourceConnectivityPolicy: RemoteSourceConnectivityPolicy = RemoteSourceConnectivityPolicy(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    scope: CoroutineScope,
    readerWorkCoordinator: ReaderWorkCoordinator = ReaderWorkCoordinator(),
) : RemoteComicPageSource<KatanaDeskStoredSession>(
    sourceType = SourceType.KATANA_DESK,
    supportedFormats = ComicReaderFormats,
    missingSessionMessage = "Pair with Katana Desk on your PC before opening its books.",
    ioDispatcher = ioDispatcher,
    scope = scope,
    readerWorkCoordinator = readerWorkCoordinator,
) {
    private val pageLists = ConcurrentHashMap<String, KatanaDeskPages>()
    private val unreachable = ConcurrentHashMap.newKeySet<String>()

    // The desk's own words for why it can't list a comic's pages ("... looks like an unfinished download ...").
    private val deskSaid = ConcurrentHashMap<String, String>()

    private val listing = Mutex()
    private val listFailedAt = ConcurrentHashMap<String, Long>()

    override val pageLoadFailureMessage: String = "Lost the connection to Katana Desk. Turn back to this page to try again."

    override fun activeSessionFor(
        item: ReadableItem,
    ): KatanaDeskStoredSession? = sessionStore.sessionFlow.value?.takeIf { item.sourceType == SourceType.KATANA_DESK }

    override fun getPages(
        item: ReadableItem,
    ): List<ComicPageSpec> = pageLists[item.id]?.let { list -> pageSpecs(item, list.count) }.orEmpty()

    // The page list comes from the desk the first time the comic opens; a desk that doesn't answer leaves it empty.
    override fun observePages(
        item: ReadableItem,
    ): Flow<List<ComicPageSpec>> = flow {
        emit(getPages(item))
        if (pageLists[item.id] == null && loadPageList(item)) emit(getPages(item))
    }.flowOn(ioDispatcher)

    override fun pagesUnavailableDiagnostic(
        item: ReadableItem,
    ): ComicPagesUnavailableDiagnostic {
        val list = pageLists[item.id]
        val (title, kind) = when {
            item.format !in ComicReaderFormats -> "Katana Desk streams CBZ, CBR, CB7 and CBT comics only" to ComicPagesUnavailableKind.Unsupported
            activeSessionFor(item) == null -> "Katana Desk isn't paired" to ComicPagesUnavailableKind.NotConnected
            deskSaid.containsKey(item.id) -> "Katana Desk said why it can't list the comic's pages" to ComicPagesUnavailableKind.Unavailable
            item.id in unreachable -> "Katana Desk didn't answer for the comic's pages" to ComicPagesUnavailableKind.Unreachable
            list == null -> "Katana Desk is listing the comic's pages" to ComicPagesUnavailableKind.Loading
            else -> "Katana Desk found no pages in the comic" to ComicPagesUnavailableKind.NoPages
        }
        return ComicPagesUnavailableDiagnostic(
            title = title,
            detail = "itemId=${item.id}, source=${item.sourceType}, format=${item.format}, remoteId=${item.remoteId.orEmpty()}, " +
                "pages=${list?.count ?: "not listed"}",
            kind = kind,
            failure = deskSaid[item.id]?.let { words -> ReaderOpenFailure.ServerSaid(SourceType.KATANA_DESK, words) },
        )
    }

    override fun observePagesUnavailableDiagnostic(
        item: ReadableItem,
    ): Flow<ComicPagesUnavailableDiagnostic> = flow {
        emit(pagesUnavailableDiagnostic(item))
        if (pageLists[item.id] == null) {
            loadPageList(item)
            emit(pagesUnavailableDiagnostic(item))
        }
    }.flowOn(ioDispatcher)

    // The desk measured every page: a page's shape is known before it comes.
    override suspend fun loadPageMetadata(
        item: ReadableItem,
        page: ComicPageSpec,
    ): ComicPageMetadata? = pageLists[item.id]?.sizes?.getOrNull(page.pageIndex)
        ?.let { size -> ComicPageMetadata(width = size.width, height = size.height) }
        ?: super.loadPageMetadata(item, page)

    // A few pages ahead and one behind: a page of a big comic is megabytes.
    override fun prefetchAround(
        item: ReadableItem,
        settledPageIndex: Int,
        pageCount: Int,
        window: ComicPagePrefetchWindow,
    ) {
        super.prefetchAround(item, settledPageIndex, pageCount, katanaDeskPrefetchWindow(window))
    }

    override suspend fun downloadPageBytes(
        session: KatanaDeskStoredSession,
        item: ReadableItem,
        page: ComicPageSpec,
    ): ByteArray = streams.page(item, page.pageIndex).also {
        remoteSourceConnectivityPolicy.recordReaderContentSuccess(SourceType.KATANA_DESK)
    }

    override fun onReaderContentFailure(
        item: ReadableItem,
        throwable: Throwable,
    ) {
        remoteSourceConnectivityPolicy.recordReaderContentFailure(
            sourceType = SourceType.KATANA_DESK,
            throwable = throwable,
        )
    }

    override fun clear() {
        pageLists.clear()
        unreachable.clear()
        deskSaid.clear()
        listFailedAt.clear()
        super.clear()
    }

    // Asks the desk for the page list once; Try again (a new look at the pages) asks again. The pages and the reason
    // there are none look at the same time: the second waits for the first's answer rather than asking again.
    private suspend fun loadPageList(item: ReadableItem): Boolean = listing.withLock {
        if (pageLists[item.id] != null) return@withLock true
        if (activeSessionFor(item) == null || item.format !in ComicReaderFormats) return@withLock false
        val failedAt = listFailedAt[item.id]
        if (failedAt != null && System.currentTimeMillis() - failedAt < LIST_ANSWER_KEPT_MILLIS) return@withLock false
        try {
            pageLists[item.id] = streams.pageList(item)
            unreachable.remove(item.id)
            deskSaid.remove(item.id)
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            // the desk answered and said why (the file is gone, an unfinished download...), or it didn't answer
            val words = error.serverAnswer()?.message?.takeIf(String::isNotBlank)
            if (words != null) deskSaid[item.id] = words else unreachable += item.id
            listFailedAt[item.id] = System.currentTimeMillis()
            onReaderContentFailure(item, error)
            false
        }
    }

    private fun pageSpecs(
        item: ReadableItem,
        count: Int,
    ): List<ComicPageSpec> = List(count) { index ->
        ComicPageSpec(
            id = index.toString(),
            pageIndex = index,
            contentDescription = "${item.libraryDisplayLabel()} page ${index + 1}",
        )
    }
}

/** The pages fetched early around the one being read: the reader's ahead (at most four), and one behind. */
internal fun katanaDeskPrefetchWindow(window: ComicPagePrefetchWindow): ComicPagePrefetchWindow = ComicPagePrefetchWindow(
    forwardCount = window.forwardCount.coerceAtMost(KATANA_DESK_PAGES_AHEAD),
    backwardCount = window.backwardCount.coerceAtMost(1),
)

private const val KATANA_DESK_PAGES_AHEAD = 4

/** A failed page list stands this long, for the look that comes with it. */
private const val LIST_ANSWER_KEPT_MILLIS = 1_000L
