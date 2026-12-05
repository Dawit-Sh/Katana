package com.example.unifiedreader.feature.reader.pdf

import android.content.Context
import android.net.Uri
import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.feature.reader.core.StreamedBooks

/** Draws one page of the book the page reader shows, for the page itself and the page strip. */
internal typealias PageImageRenderer = suspend (documentUri: Uri, pageIndex: Int, targetLongEdgePx: Int) -> PdfPageRenderState

/** PdfRenderer for a PDF, DjVuLibre for a DjVu book; the server's own drawing for a DjVu book it streams. */
internal fun pageImageRenderer(
    context: Context,
    item: ReadableItem,
    streamedBooks: StreamedBooks? = null,
): PageImageRenderer = { documentUri, pageIndex, targetLongEdgePx ->
    val streamedPages = streamedBooks?.pages(documentUri)
    when {
        streamedPages != null -> renderStreamedPage(streamedPages, pageIndex, targetLongEdgePx)
        item.format == FormatType.DJVU -> renderDjvuPage(context, item, documentUri, pageIndex, targetLongEdgePx)
        else -> renderPdfPage(context, documentUri, pageIndex, targetLongEdgePx, streamedBooks)
    }
}
