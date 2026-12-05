package com.example.unifiedreader.feature.reader.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.primaryAuthor
import com.example.unifiedreader.core.model.runSuspendCatching
import com.example.unifiedreader.feature.annotations.PageBookmarkSources
import com.example.unifiedreader.feature.annotations.rememberPageBookmarks
import com.example.unifiedreader.feature.reader.core.ReaderDocumentState
import com.example.unifiedreader.feature.reader.core.ReaderOpenFailure
import com.example.unifiedreader.feature.reader.core.ReaderOpenMode
import com.example.unifiedreader.feature.reader.core.ReaderSessionStore
import com.example.unifiedreader.feature.reader.core.ReaderTapSide
import com.example.unifiedreader.feature.reader.core.ReaderZoomLayout
import com.example.unifiedreader.feature.reader.core.ReaderZoomViewportState
import com.example.unifiedreader.feature.reader.core.ReportReaderOpening
import com.example.unifiedreader.feature.reader.core.StreamedBooks
import com.example.unifiedreader.feature.reader.core.detectReaderZoomGestures
import com.example.unifiedreader.feature.reader.core.readerFileMissingFailure
import com.example.unifiedreader.feature.reader.core.readerOpenFailureOf
import com.example.unifiedreader.feature.reader.core.readerTapSide
import com.example.unifiedreader.feature.reader.core.rememberReaderDocument
import com.example.unifiedreader.feature.reader.core.unfinishedDownloadFailure
import com.example.unifiedreader.feature.reader.preferences.InMemoryReaderComfortPreferencesStore
import com.example.unifiedreader.feature.reader.preferences.InMemoryReaderPageNumberPreferencesStore
import com.example.unifiedreader.feature.reader.preferences.InMemoryReaderPagesPreferencesStore
import com.example.unifiedreader.feature.reader.preferences.ReaderComfortPreferencesStore
import com.example.unifiedreader.feature.reader.preferences.ReaderPageNumberPreferencesStore
import com.example.unifiedreader.feature.reader.preferences.ReaderPagesPreferencesStore
import com.example.unifiedreader.journal.JournalReadingSessionRecorder
import com.example.unifiedreader.ui.components.AppCircularProgress
import java.util.LinkedHashMap
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * The PDF and DjVu reader. Its pages turn one at a time or scroll as one strip ("Pages" in its settings,
 * kept per book); the place, the reading session and the chrome are the same in both.
 */
@Composable
fun PdfReaderScreen(
    item: ReadableItem,
    documentUri: Uri? = null,
    documentUriProvider: (suspend (ReadableItem) -> Uri?)? = null,
    sessionStore: ReaderSessionStore? = null,
    journalReadingSessionRecorder: JournalReadingSessionRecorder? = null,
    pageNumberPreferences: ReaderPageNumberPreferencesStore = remember { InMemoryReaderPageNumberPreferencesStore() },
    pagesPreferences: ReaderPagesPreferencesStore = remember { InMemoryReaderPagesPreferencesStore() },
    comfortPreferences: ReaderComfortPreferencesStore = remember { InMemoryReaderComfortPreferencesStore() },
    bookmarkSources: PageBookmarkSources? = null,
    // Books read from their server as they are shown: a PDF by range, a DjVu book a page at a time.
    streamedBooks: StreamedBooks? = null,
    openMode: ReaderOpenMode = ReaderOpenMode.Default,
    onBack: () -> Unit = {},
    onCompletionRequested: () -> Unit = {},
) {
    val context = LocalContext.current
    // Try again asks for the file again.
    var openAttempt by remember(item.id) { mutableIntStateOf(0) }
    val documentState by rememberReaderDocument(item, documentUri, documentUriProvider, openAttempt)
    val streamed = (documentState as? ReaderDocumentState.Ready)?.uri?.let { uri -> streamedBooks?.isStreamed(uri) } == true
    val documentInfo by rememberPdfDocumentInfo(item, documentState, streamedBooks)
    val pageCount = (documentInfo as? PdfDocumentInfoState.Ready)?.pageCount ?: 0
    val pages = rememberPdfPagesChoice(item, sessionStore, pagesPreferences)
    val place = rememberPdfReaderPlace(item, documentState, pageCount, openMode, pages.mode, sessionStore)
    val actions = rememberPdfReaderSessionActions(
        item = item,
        place = place,
        pageCount = pageCount,
        sessionStore = sessionStore,
        journalReadingSessionRecorder = journalReadingSessionRecorder,
        scope = rememberCoroutineScope(),
        onBack = onBack,
        onCompletionRequested = onCompletionRequested,
    )
    val pageRenderer = remember(item.id, item.format, streamedBooks) { pageImageRenderer(context.applicationContext, item, streamedBooks) }
    val marks = rememberPdfTextMarks(item, documentState, bookmarkSources?.annotations, pageCount, streamedBooks)
    if (item.format == FormatType.DJVU) {
        DisposableEffect(item.id) { onDispose(::releaseDjvuDocument) }
    }
    // The opening state stays until the first page is drawn.
    val opening = remember(item.id) { PdfOpeningState() }
    ReportReaderOpening(
        status = pdfOpenStatus(documentInfo, documentState, opening.pageFailed, opening.firstPageShown, item, streamed),
        retry = { openAttempt++ },
    )
    PdfReaderContent(
        parts = PdfReaderParts(
            book = PdfReaderBook(item, documentState, pageCount, pageRenderer, marks, streamedBooks),
            place = place,
            pages = pages,
            actions = actions,
            opening = opening,
            bookmarks = rememberPageBookmarks(bookmarkSources, item.id, item.title, item.bookMetadata?.primaryAuthor()),
        ),
        pageNumberPreferences = pageNumberPreferences,
        volumeKeysTurnPages = comfortPreferences.comfortFlow.collectAsStateWithLifecycle().value.volumeKeysTurnPages,
        turnPages = { navigation -> PdfTurnPages(item, documentState, pageCount, place, pageRenderer, opening, navigation, marks) },
    )
}

/**
 * The page count, read once the file is here: PdfRenderer for a PDF, DjVuLibre for a DjVu book; the server's page
 * list for a DjVu book it streams.
 */
@Composable
private fun rememberPdfDocumentInfo(
    item: ReadableItem,
    documentState: ReaderDocumentState,
    streamedBooks: StreamedBooks?,
): State<PdfDocumentInfoState> {
    val context = LocalContext.current
    return produceState<PdfDocumentInfoState>(
        initialValue = PdfDocumentInfoState.Loading,
        key1 = documentState.cacheKey,
    ) {
        value = when (val document = documentState) {
            ReaderDocumentState.Loading -> PdfDocumentInfoState.Loading
            is ReaderDocumentState.Failed -> PdfDocumentInfoState.Error(document.failure)
            is ReaderDocumentState.Ready -> withContext(Dispatchers.IO) {
                val streamedPages = streamedBooks?.pages(document.uri)
                when {
                    streamedPages != null -> inspectStreamedPages(streamedPages, item)
                    item.format == FormatType.DJVU ->
                        inspectDjvuDocument(context = context.applicationContext, item = item, documentUri = document.uri)
                    else -> inspectPdfDocument(
                        context = context.applicationContext,
                        item = item,
                        documentUri = document.uri,
                        streamedBooks = streamedBooks,
                    )
                }
            }
        }
    }
}

/**
 * Turn pages: one page at a time, drawn when it is turned to (sharper when zoomed), as before scrolling
 * came. Nothing of the scrolling view runs here.
 */
@Composable
private fun PdfTurnPages(
    item: ReadableItem,
    documentState: ReaderDocumentState,
    pageCount: Int,
    place: PdfReaderPlace,
    pageRenderer: PageImageRenderer,
    opening: PdfOpeningState,
    navigation: PdfNavigation,
    marks: PdfTextMarks?,
    modifier: Modifier = Modifier,
) {
    val currentPageIndex = place.pageIndex
    var renderLongEdgePx by remember(item.id, documentState.cacheKey, currentPageIndex) {
        mutableIntStateOf(PDF_RENDER_LONG_EDGE_PX)
    }
    // Nothing is drawn until the saved page is known: drawing page 1 first would hold PDFium while the saved
    // page waits, so a book reopened mid-way showed its page later than it needed to.
    val restored = place.restored
    val pageState by produceState<PdfPageRenderState>(
        initialValue = PdfPageRenderState.Loading,
        documentState.cacheKey,
        currentPageIndex,
        pageCount,
        renderLongEdgePx,
        restored,
    ) {
        val uri = (documentState as? ReaderDocumentState.Ready)?.uri
        val targetPageIndex = currentPageIndex.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
        val renderedState = when {
            !restored && pageCount > 0 -> return@produceState
            uri == null || pageCount <= 0 -> PdfPageRenderState.Empty
            else -> withContext(Dispatchers.IO) { pageRenderer(uri, targetPageIndex, renderLongEdgePx) }
        }
        val previousReadyPage = value as? PdfPageRenderState.Ready
        if (renderedState is PdfPageRenderState.Error && previousReadyPage?.pageIndex == targetPageIndex) {
            return@produceState
        }
        value = renderedState
    }
    LaunchedEffect(pageState) {
        if (pageState is PdfPageRenderState.Ready) opening.firstPageShown = true
        opening.pageFailed = pageState is PdfPageRenderState.Error
    }
    PdfPageViewport(
        pageState = pageState,
        modifier = modifier.fillMaxSize(),
        onToggleOverlay = navigation.toggleOverlay,
        onPrevious = navigation.previous,
        onNext = navigation.next,
        onRenderLongEdgeRequested = { pageIndex, requestedLongEdge ->
            if (pageIndex == place.pageIndex && requestedLongEdge > renderLongEdgePx) {
                renderLongEdgePx = requestedLongEdge
            }
        },
        marks = marks,
    )
}

internal fun pdfRenderLongEdgeBucket(requiredLongEdgePx: Int): Int = when {
    requiredLongEdgePx <= PDF_RENDER_LONG_EDGE_PX -> PDF_RENDER_LONG_EDGE_PX
    requiredLongEdgePx <= PDF_RENDER_MEDIUM_LONG_EDGE_PX -> PDF_RENDER_MEDIUM_LONG_EDGE_PX
    else -> PDF_RENDER_MAX_LONG_EDGE_PX
}

private suspend fun inspectPdfDocument(
    context: Context,
    item: ReadableItem,
    documentUri: Uri,
    streamedBooks: StreamedBooks? = null,
): PdfDocumentInfoState = runSuspendCatching {
    context.contentResolver.openFileDescriptor(documentUri, "r")?.use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            val pageCount = renderer.pageCount
            if (pageCount <= 0) {
                PdfDocumentInfoState.Error(ReaderOpenFailure.NoPdfPages)
            } else {
                PdfDocumentInfoState.Ready(pageCount = pageCount)
            }
        }
    } ?: PdfDocumentInfoState.Error(readerFileMissingFailure(item))
}.getOrElse { error ->
    // A file that can't be found is gone; one PdfRenderer refuses is an unfinished download when an end of it is
    // empty, else damaged or locked; a streamed one whose reads failed is its server not answering.
    val said = readerOpenFailureOf(error, item) as? ReaderOpenFailure.ServerSaid
        ?: streamedBooks?.lastProblem(documentUri)?.let { ReaderOpenFailure.ServerSaid(item.sourceType, it) }
    val failure = when {
        said != null -> said
        (streamedBooks?.readFailures(documentUri) ?: 0) > 0 -> ReaderOpenFailure.ServerUnreachable(item.sourceType)
        else -> context.unfinishedDownloadFailure(item, documentUri, streamedBooks?.bytes(documentUri))
            ?: readerOpenFailureOf(error, item).takeUnless { it == ReaderOpenFailure.Unknown }
            ?: ReaderOpenFailure.PdfUnreadable
    }
    PdfDocumentInfoState.Error(failure)
}

/**
 * Page [pageIndex] drawn [targetLongEdgePx] on its long edge. A PDF its server streams ([streamedBooks]) whose reads
 * failed while the page was drawn shows that rather than a page with parts missing.
 */
internal suspend fun renderPdfPage(
    context: Context,
    documentUri: Uri,
    pageIndex: Int,
    targetLongEdgePx: Int = PDF_RENDER_LONG_EDGE_PX,
    streamedBooks: StreamedBooks? = null,
): PdfPageRenderState {
    var unownedBitmap: Bitmap? = null
    val failuresBefore = streamedBooks?.readFailures(documentUri) ?: 0
    fun lostReads(): Boolean = (streamedBooks?.readFailures(documentUri) ?: 0) != failuresBefore
    return try {
        val renderedState = context.contentResolver.openFileDescriptor(documentUri, "r")
            ?.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    if (renderer.pageCount <= 0) {
                        return PdfPageRenderState.Error("This PDF has no pages.")
                    }
                    val safePageIndex = pageIndex.coerceIn(0, renderer.pageCount - 1)
                    renderer.openPage(safePageIndex).use { page ->
                        val scale = targetLongEdgePx.toFloat() /
                            maxOf(page.width, page.height).coerceAtLeast(1)
                        val width = (page.width * scale).roundToInt().coerceAtLeast(1)
                        val height = (page.height * scale).roundToInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        unownedBitmap = bitmap
                        bitmap.eraseColor(android.graphics.Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        currentCoroutineContext().ensureActive()
                        PdfPageRenderState.Ready(
                            bitmap = bitmap,
                            pageIndex = safePageIndex,
                        )
                    }
                }
            }
            ?: PdfPageRenderState.Error("Unable to open this PDF.")
        if (renderedState is PdfPageRenderState.Ready && lostReads()) {
            return PdfPageRenderState.Error(StreamLostMessage).also { unownedBitmap?.recycle() }
        }
        if (renderedState is PdfPageRenderState.Ready) {
            unownedBitmap = null
        }
        renderedState
    } catch (error: CancellationException) {
        unownedBitmap?.recycle()
        throw error
    } catch (_: Throwable) {
        unownedBitmap?.recycle()
        PdfPageRenderState.Error(if (lostReads()) StreamLostMessage else "Unable to open this PDF.")
    }
}

private fun pdfProgressLabel(
    currentPageIndex: Int,
    pageCount: Int,
): String = if (pageCount > 0) {
    "Page ${currentPageIndex + 1} of $pageCount"
} else {
    "Preparing PDF"
}

internal sealed interface PdfDocumentInfoState {
    data object Loading : PdfDocumentInfoState
    data class Ready(val pageCount: Int) : PdfDocumentInfoState
    data class Error(val failure: ReaderOpenFailure) : PdfDocumentInfoState
}

internal sealed interface PdfPageRenderState {
    val cacheKey: String

    data object Empty : PdfPageRenderState {
        override val cacheKey: String = "empty"
    }

    data object Loading : PdfPageRenderState {
        override val cacheKey: String = "loading"
    }

    data class Ready(
        val bitmap: Bitmap,
        val pageIndex: Int,
    ) : PdfPageRenderState {
        override val cacheKey: String = "page:$pageIndex"
        /** "Page 5" for screen readers, as in scroll mode; the same for PDF and DjVu books. */
        val contentDescription: String = "Page ${pageIndex + 1}"
    }

    data class Error(val message: String) : PdfPageRenderState {
        override val cacheKey: String = "error:$message"
    }
}

internal class PdfPreviewBitmapCache(
    private val maxEntries: Int,
) {
    private val lock = Any()
    private var closed = false
    private val cache = object : LinkedHashMap<Int, PdfPageRenderState.Ready>(
        maxEntries,
        0.75f,
        true,
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Int, PdfPageRenderState.Ready>,
        ): Boolean {
            val shouldRemove = size > maxEntries
            if (shouldRemove) {
                eldest.value.recycle()
            }
            return shouldRemove
        }
    }

    fun get(pageIndex: Int): PdfPageRenderState.Ready? = synchronized(lock) {
        if (closed) return@synchronized null
        cache[pageIndex]?.takeUnless { state -> state.bitmap.isRecycled }
    }

    fun put(
        pageIndex: Int,
        state: PdfPageRenderState.Ready,
    ) {
        synchronized(lock) {
            if (closed) {
                state.recycle()
                return@synchronized
            }
            cache.put(pageIndex, state)?.recycle()
        }
    }

    fun clear() {
        synchronized(lock) {
            closed = true
            cache.values.forEach(PdfPageRenderState.Ready::recycle)
            cache.clear()
        }
    }
}

private fun PdfPageRenderState.Ready.recycle() {
    if (!bitmap.isRecycled) {
        bitmap.recycle()
    }
}

private const val PDF_RENDER_LONG_EDGE_PX = 2200
private const val PDF_RENDER_MEDIUM_LONG_EDGE_PX = 3200
private const val PDF_RENDER_MAX_LONG_EDGE_PX = 4096
