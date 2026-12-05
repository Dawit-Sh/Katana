package com.example.unifiedreader.feature.reader.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.feature.reader.core.ReaderOpenFailure
import com.example.unifiedreader.feature.reader.core.StreamedBookPages
import com.example.unifiedreader.feature.reader.core.readerOpenFailureOf
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * A DjVu book its server draws a page at a time (Katana Desk's), so nothing waits for the whole file: the page count
 * and each page's shape come from the server's page list, each page as an image drawn about as wide as it is shown.
 * A server that doesn't answer is said as much, and the page isn't shown as drawn.
 */
internal suspend fun inspectStreamedPages(
    pages: StreamedBookPages,
    item: ReadableItem,
): PdfDocumentInfoState = try {
    val pageCount = pages.pageCount()
    if (pageCount <= 0) PdfDocumentInfoState.Error(ReaderOpenFailure.NoPdfPages) else PdfDocumentInfoState.Ready(pageCount)
} catch (error: CancellationException) {
    throw error
} catch (error: Throwable) {
    PdfDocumentInfoState.Error(readerOpenFailureOf(error, item).takeUnless { it == ReaderOpenFailure.Unknown } ?: ReaderOpenFailure.DjvuUnreadable)
}

internal suspend fun renderStreamedPage(
    pages: StreamedBookPages,
    pageIndex: Int,
    targetLongEdgePx: Int,
): PdfPageRenderState = try {
    val safePageIndex = pageIndex.coerceIn(0, (pages.pageCount() - 1).coerceAtLeast(0))
    val aspect = pages.pageAspect(safePageIndex) ?: StreamedPageFallbackAspect
    // The long edge is the width for a wide page, the height for a tall one.
    val width = if (aspect >= 1f) targetLongEdgePx else (targetLongEdgePx * aspect).roundToInt().coerceAtLeast(1)
    val bitmap = decodePage(pages.pageImage(safePageIndex, width))
    if (bitmap == null) {
        PdfPageRenderState.Error("Unable to show this DjVu page.")
    } else if (!currentCoroutineContext().isActive) {
        bitmap.recycle()
        PdfPageRenderState.Error("Unable to show this DjVu page.")
    } else {
        PdfPageRenderState.Ready(bitmap = bitmap, pageIndex = safePageIndex)
    }
} catch (error: CancellationException) {
    throw error
} catch (error: java.io.IOException) {
    PdfPageRenderState.Error(StreamLostMessage)
} catch (error: Throwable) {
    PdfPageRenderState.Error("Unable to show this DjVu page.")
}

/** The scrolling view's pages of a DjVu book its server draws: each one asked for as wide as it is shown. */
internal class StreamedPagesScrollSource(
    private val pages: StreamedBookPages,
) : PdfScrollPageSource {
    override suspend fun pageAspect(pageIndex: Int): Float? = quietly { pages.pageAspect(pageIndex) }

    override suspend fun render(pageIndex: Int, widthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (widthPx <= 0) return@withContext null
        quietly { decodePage(pages.pageImage(pageIndex, widthPx)) }
            ?.takeIf { bitmap -> currentCoroutineContext().isActive || bitmap.recycleAndNull() != null }
    }

    override fun close() = Unit

    // A page that can't come stays an empty page box, never part of a page.
    private suspend fun <T> quietly(block: suspend () -> T): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Throwable) {
        null
    }
}

private fun decodePage(bytes: ByteArray): Bitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)

private fun Bitmap.recycleAndNull(): Bitmap? {
    recycle()
    return null
}

/** What a page of a streamed book says when its server stopped answering. */
internal const val StreamLostMessage = "Lost the connection to the server. Turn the page to try again."

// A page the server didn't measure is drawn as a portrait page.
private const val StreamedPageFallbackAspect = 0.7f
