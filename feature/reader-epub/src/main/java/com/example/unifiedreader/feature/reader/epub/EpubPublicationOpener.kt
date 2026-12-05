package com.example.unifiedreader.feature.reader.epub

import android.content.Context
import android.net.Uri
import com.example.unifiedreader.core.ebookconvert.EbookConversionException
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.feature.reader.core.ReaderOpenFailure
import com.example.unifiedreader.feature.reader.core.StreamedBookBytes
import com.example.unifiedreader.feature.reader.core.readerOpenFailureOf
import kotlin.coroutines.cancellation.CancellationException
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.util.asset.Asset
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.format.FormatHints
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.mediatype.MediaType
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

/** The book Readium opened, still opening, or why it couldn't. */
internal sealed interface EpubPublicationState {
    data object Loading : EpubPublicationState

    data class Ready(
        val publication: Publication,
    ) : EpubPublicationState

    data class Error(
        val failure: ReaderOpenFailure,
    ) : EpubPublicationState
}

/**
 * Copies [documentUri] to the reader's own file (converting a MOBI, AZW, AZW3 or FB2 book to EPUB
 * first) and opens it with Readium. A file that can't be copied is gone; one that can't be
 * converted, or that Readium can't open, isn't a book it can read. A book its server streams
 * ([streamed]) isn't copied: Readium reads it by range.
 */
internal suspend fun openEpubPublication(
    context: Context,
    item: ReadableItem,
    documentUri: Uri,
    streamed: StreamedBookBytes? = null,
): EpubPublicationState {
    if (streamed != null) return openStreamedEpubPublication(context, item, streamed)
    val publicationFile = try {
        prepareImportedEpubFile(context = context, item = item, documentUri = documentUri)
    } catch (error: CancellationException) {
        throw error
    } catch (error: EbookConversionException) {
        return EpubPublicationState.Error(error.toReaderOpenFailure())
    } catch (error: Throwable) {
        return EpubPublicationState.Error(readerOpenFailureOf(error, item))
    }
    val readium = ReadiumOpening(context)
    val asset = readium.assetRetriever.retrieve(
        publicationFile,
        FormatHints(mediaTypes = listOf(MediaType.EPUB)),
    ).getOrNull() ?: return EpubPublicationState.Error(ReaderOpenFailure.NotReadable)
    return readium.open(asset) { ReaderOpenFailure.NotReadable }
}

/**
 * An EPUB its server sends by range: Readium reads the zip's directory from the end, then each chapter as it is
 * shown. A server that doesn't answer says so (Try again asks again); a file it sends that isn't an EPUB isn't one.
 */
private suspend fun openStreamedEpubPublication(
    context: Context,
    item: ReadableItem,
    bytes: StreamedBookBytes,
): EpubPublicationState {
    try {
        bytes.length()
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        return EpubPublicationState.Error(readerOpenFailureOf(error, item))
    }
    val resource = StreamedEpubResource(bytes)
    val failure = { resource.failure?.let { error -> readerOpenFailureOf(error, item) } ?: ReaderOpenFailure.NotReadable }
    val readium = ReadiumOpening(context)
    val asset = readium.assetRetriever.retrieve(
        resource,
        FormatHints(mediaTypes = listOf(MediaType.EPUB)),
    ).getOrNull() ?: return EpubPublicationState.Error(failure())
    return readium.open(asset, failure)
}

/** Readium's retriever and opener, as the reader opens a book with them. */
private class ReadiumOpening(context: Context) {
    private val httpClient = DefaultHttpClient()
    val assetRetriever = AssetRetriever(context.contentResolver, httpClient)
    private val parser = DefaultPublicationParser(
        context = context,
        httpClient = httpClient,
        assetRetriever = assetRetriever,
        pdfFactory = null,
    )

    suspend fun open(
        asset: Asset,
        failure: () -> ReaderOpenFailure,
    ): EpubPublicationState = PublicationOpener(publicationParser = parser).open(
        asset = asset,
        credentials = null,
        allowUserInteraction = true,
        onCreatePublication = {},
        warnings = null,
    ).fold(
        onSuccess = { publication -> EpubPublicationState.Ready(publication) },
        onFailure = { EpubPublicationState.Error(failure()) },
    )
}
