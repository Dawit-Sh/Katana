package com.example.unifiedreader

import android.content.Context
import android.net.Uri
import com.example.unifiedreader.core.common.AppDispatchers
import com.example.unifiedreader.core.common.ApplicationScope
import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.isComicReaderFormat
import com.example.unifiedreader.core.model.libraryDisplayLabel
import com.example.unifiedreader.core.model.runSuspendCatching
import com.example.unifiedreader.feature.downloads.downloadDataSourceFor
import com.example.unifiedreader.feature.downloads.RemoteItemDownloadDataSource
import com.example.unifiedreader.feature.reader.comics.ComicPagesUnavailableDiagnostic
import com.example.unifiedreader.feature.reader.comics.ComicPagesUnavailableKind
import com.example.unifiedreader.feature.reader.comics.ComicPageSpec
import com.example.unifiedreader.feature.reader.comics.PersistentComicPagePreviewStore
import com.example.unifiedreader.feature.reader.core.MissingPart
import com.example.unifiedreader.feature.reader.core.ReaderOpenFailure
import com.example.unifiedreader.feature.reader.core.ReaderWorkCoordinator
import com.example.unifiedreader.feature.reader.core.unfinishedDownloadPart
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.jvm.JvmSuppressWildcards

class DownloadedRemoteComicPageSource @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val remoteDownloadDataSources: List<@JvmSuppressWildcards RemoteItemDownloadDataSource>,
    private val archiveEntryCache: DownloadedRemoteComicArchiveEntryCache,
    cacheInvalidationDispatcher: DownloadedRemoteComicCacheInvalidationDispatcher,
    previewStore: PersistentComicPagePreviewStore? = null,
    readerWorkCoordinator: ReaderWorkCoordinator = ReaderWorkCoordinator(),
    @ApplicationScope applicationScope: CoroutineScope,
    private val appDispatchers: AppDispatchers = AppDispatchers(),
) : ArchiveComicPageSource(
    context = context,
    comicArchiveCodecs = defaultComicArchiveCodecs(context),
    scope = applicationScope + appDispatchers.io,
    previewStore = previewStore,
    readerWorkCoordinator = readerWorkCoordinator,
    archiveLabel = "downloaded",
) {
    private val entryCacheCoordinator = DownloadedRemoteComicEntryCacheCoordinator(archiveEntryCache)
    private val archiveDiagnosticsByItemId = ConcurrentHashMap<String, DownloadedComicArchiveDiagnostic>()
    private val archiveFormatByItemId = ConcurrentHashMap<String, FormatType>()

    init {
        cacheInvalidationDispatcher.register(::invalidateItemCaches)
    }

    fun hasStoredDocument(
        item: ReadableItem,
    ): Boolean = storedDocumentUriFor(item) != null && item.format.isComicReaderFormat()

    override fun getPages(
        item: ReadableItem,
    ): List<ComicPageSpec> {
        if (!hasStoredDocument(item)) return emptyList()
        val cachedEntryNames = archiveEntryCache.get(item.id).orEmpty()
        return if (cachedEntryNames.isNotEmpty()) {
            cachedEntryNames.toComicPageSpecs(item)
        } else {
            List(item.pageCount?.coerceAtLeast(0) ?: 0) { index ->
                ComicPageSpec(
                    id = index.toString(),
                    pageIndex = index,
                    contentDescription = "${item.libraryDisplayLabel()} page ${index + 1}",
                )
            }
        }
    }

    override fun pagesUnavailableDiagnostic(
        item: ReadableItem,
    ): ComicPagesUnavailableDiagnostic {
        val unsupportedFormatMessage = if (!item.format.isComicReaderFormat()) {
            "Downloaded comic reader supports CBZ, CBR, CB7 and CBT only."
        } else {
            null
        }
        val dataSource = remoteDownloadDataSources.downloadDataSourceFor(item)
        val storedUri = dataSource?.storedDocumentUri(item)
        val cachedEntryNames = archiveEntryCache.get(item.id)
        val archiveDiagnostic = archiveDiagnosticsByItemId[item.id]
        val (title, kind) = when {
            unsupportedFormatMessage != null -> "Unsupported downloaded comic format" to ComicPagesUnavailableKind.Unsupported
            dataSource == null -> "No download data source for this comic" to ComicPagesUnavailableKind.NotConnected
            storedUri == null -> "Downloaded comic file was not found" to ComicPagesUnavailableKind.FileGone
            archiveDiagnostic?.allEntryCount == 0 -> "Downloaded comic archive has no entries" to ComicPagesUnavailableKind.NoPages
            cachedEntryNames != null && cachedEntryNames.isEmpty() ->
                "Downloaded comic archive has no readable pages" to ComicPagesUnavailableKind.NoPages
            item.pageCount == null -> "Downloaded comic pages are still being inspected" to ComicPagesUnavailableKind.Loading
            else -> "Downloaded comic pages are not ready" to ComicPagesUnavailableKind.Loading
        }
        val detail = buildString {
            append("itemId=${item.id}, source=${item.sourceType}, format=${item.format}")
            append(", remoteId=${item.remoteId.orEmpty()}, remoteFileId=${item.remoteFileId.orEmpty()}")
            append(", pageCount=${item.pageCount ?: "unknown"}")
            append(", storedUri=${storedUri?.toString().orEmpty()}")
            append(", cachedEntries=${cachedEntryNames?.size?.toString() ?: "not loaded"}")
            archiveDiagnostic?.let { diagnostic ->
                append(", fileBytes=${diagnostic.fileBytes ?: "unknown"}")
                append(", firstBytes=${diagnostic.firstBytesHex.orEmpty()}")
                append(", archiveEntries=${diagnostic.allEntryCount}")
                append(", imageEntries=${diagnostic.imageEntryCount}")
                if (diagnostic.firstEntryNames.isNotEmpty()) {
                    append(", firstEntries=${diagnostic.firstEntryNames.joinToString(separator = " / ")}")
                }
                diagnostic.missingPart?.let { part -> append(", unfinishedDownload=${part.name}") }
            }
            unsupportedFormatMessage?.let { message ->
                append(", reason=$message")
            }
        }
        return ComicPagesUnavailableDiagnostic(
            title = title,
            detail = detail,
            kind = kind,
            // a download that never finished: the reader names it (its title: the file is kept under Katana's name)
            failure = archiveDiagnostic?.missingPart
                ?.takeIf { kind == ComicPagesUnavailableKind.NoPages }
                ?.let { part -> ReaderOpenFailure.UnfinishedDownload(item.title, part) },
        )
    }

    override fun observePages(
        item: ReadableItem,
    ): Flow<List<ComicPageSpec>> = flow {
        val initialPages = getPages(item)
        emit(initialPages)
        val resolvedPages = resolvedArchivePagesFor(item) ?: return@flow
        if (resolvedPages != initialPages) {
            emit(resolvedPages)
        }
    }.flowOn(appDispatchers.io)

    override fun observePagesUnavailableDiagnostic(
        item: ReadableItem,
    ): Flow<ComicPagesUnavailableDiagnostic> = flow {
        emit(pagesUnavailableDiagnostic(item))
        inspectArchiveForDiagnostics(item)
        archiveEntryNamesFor(item)
        emit(pagesUnavailableDiagnostic(item))
    }.flowOn(appDispatchers.io)

    override suspend fun recordFor(item: ReadableItem): LocalDocumentRecord? {
        val entryNames = archiveEntryNamesFor(item) ?: return null
        return localRecordForCachedEntries(item = item, entryNames = entryNames)
    }

    override fun knownRecordFor(item: ReadableItem): LocalDocumentRecord? {
        if (!hasStoredDocument(item)) return null
        val entryNames = archiveEntryCache.get(item.id).orEmpty()
        return localRecordForCachedEntries(item = item, entryNames = entryNames)
    }

    /** Pages are numbered in the archive's page order, which the record keeps. */
    override fun entryNameFor(record: LocalDocumentRecord, page: ComicPageSpec): String? =
        record.pageEntryNames.getOrNull(page.pageIndex)

    private suspend fun resolvedArchivePagesFor(
        item: ReadableItem,
    ): List<ComicPageSpec>? = archiveEntryNamesFor(item)
        ?.toComicPageSpecs(item)

    private suspend fun archiveEntryNamesFor(
        item: ReadableItem,
    ): List<String>? {
        val uri = storedDocumentUriFor(item) ?: return null
        return entryCacheCoordinator.entryNamesFor(item.id) {
            val resolvedArchive = resolveArchiveCodecAndEntries(item = item, uri = uri)
                ?: return@entryNamesFor emptyList()
            archiveFormatByItemId[item.id] = resolvedArchive.codec.format
            resolvedArchive.imageEntries
        }
    }

    private suspend fun inspectArchiveForDiagnostics(
        item: ReadableItem,
    ) {
        val uri = storedDocumentUriFor(item) ?: return
        val firstBytes = readFirstBytes(uri, byteCount = 12)
        val resolvedArchive = resolveArchiveCodecAndEntries(item = item, uri = uri) ?: return
        archiveFormatByItemId[item.id] = resolvedArchive.codec.format
        archiveDiagnosticsByItemId[item.id] = DownloadedComicArchiveDiagnostic(
            fileBytes = uri.fileLengthOrNull(),
            firstBytesHex = firstBytes?.toHexString(),
            allEntryCount = resolvedArchive.allEntries.size,
            imageEntryCount = resolvedArchive.imageEntries.size,
            firstEntryNames = resolvedArchive.allEntries.take(5),
            missingPart = if (resolvedArchive.imageEntries.isEmpty()) {
                withContext(appDispatchers.io) { context.unfinishedDownloadPart(uri) }
            } else {
                null
            },
        )
    }

    private suspend fun resolveArchiveCodecAndEntries(
        item: ReadableItem,
        uri: Uri,
    ): ResolvedComicArchive? {
        val codecs = prioritizedCodecs(item, uri)
        var firstResolvedArchive: ResolvedComicArchive? = null
        codecs.forEach { codec ->
            val allEntries = codec.listEntries(
                context = context,
                uri = uri,
            )
            val imageEntries = allEntries.filter(String::isImageEntryName).sortedWith(NaturalPageOrderComparator)
            val resolvedArchive = ResolvedComicArchive(
                codec = codec,
                allEntries = allEntries,
                imageEntries = imageEntries,
            )
            if (firstResolvedArchive == null) {
                firstResolvedArchive = resolvedArchive
            }
            if (imageEntries.isNotEmpty()) {
                return resolvedArchive
            }
        }
        return firstResolvedArchive
    }

    /**
     * The format this file was read as before, then the one its first bytes say (a Kavita "Archive" comic is labelled
     * CBZ whether it is a ZIP, a RAR, a 7-Zip or a tar file), then the label, then the rest.
     */
    private suspend fun prioritizedCodecs(
        item: ReadableItem,
        uri: Uri,
    ): List<ComicArchiveCodec> {
        val signatureFormat = withContext(appDispatchers.io) { context.comicArchiveFormatAt(uri) }
        return comicArchiveCodecs.preferring(archiveFormatByItemId[item.id], signatureFormat, item.format)
    }

    private suspend fun readFirstBytes(
        uri: Uri,
        byteCount: Int,
    ): ByteArray? = withContext(appDispatchers.io) {
        runSuspendCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(byteCount)
                val bytesRead = input.read(buffer)
                if (bytesRead <= 0) {
                    ByteArray(0)
                } else {
                    buffer.copyOf(bytesRead)
                }
            }
        }.getOrNull()
    }

    private fun Uri.fileLengthOrNull(): Long? {
        if (scheme != "file") return null
        return path?.let(::File)?.takeIf(File::isFile)?.length()
    }

    private fun localRecordForCachedEntries(
        item: ReadableItem,
        entryNames: List<String>,
    ): LocalDocumentRecord? {
        val uri = storedDocumentUriFor(item) ?: return null
        if (entryNames.isEmpty()) return null
        return LocalDocumentRecord(
            id = item.id,
            uri = uri.toString(),
            displayName = item.title,
            title = item.title,
            format = archiveFormatByItemId[item.id] ?: item.format,
            pageCount = entryNames.size,
            pageEntryNames = entryNames,
            coverUri = item.coverUrl,
            author = item.bookMetadata?.author,
            series = item.comicMetadata?.series,
            issueTitle = item.comicMetadata?.issueTitle,
            volume = item.comicMetadata?.volume,
            issueNumber = item.comicMetadata?.issueNumber,
            addedAtEpochMillis = item.addedAtEpochMillis ?: System.currentTimeMillis(),
        )
    }

    private fun storedDocumentUriFor(
        item: ReadableItem,
    ): Uri? = remoteDownloadDataSources.downloadDataSourceFor(item)
        ?.storedDocumentUri(item)

    private fun invalidateItemCaches(
        itemId: String,
    ) {
        entryCacheCoordinator.invalidate(itemId)
        archiveDiagnosticsByItemId.remove(itemId)
        archiveFormatByItemId.remove(itemId)
        clearItem(itemId)
        ZipComicArchiveCodec.clearLocalArchiveCache(context)
        RarComicArchiveCodec.clearLocalArchiveCache(context)
        LibArchiveComicArchiveCodec.clearLocalArchiveCache(context)
    }
}

private data class ResolvedComicArchive(
    val codec: ComicArchiveCodec,
    val allEntries: List<String>,
    val imageEntries: List<String>,
)

private data class DownloadedComicArchiveDiagnostic(
    val fileBytes: Long?,
    val firstBytesHex: String?,
    val allEntryCount: Int,
    val imageEntryCount: Int,
    val firstEntryNames: List<String>,
    // asked only when no pages were found: what an unfinished download left out, if that's what it is
    val missingPart: MissingPart? = null,
)

private fun ByteArray.toHexString(): String = joinToString(separator = " ") { byte ->
    (byte.toInt() and 0xFF).toString(radix = 16).padStart(2, '0')
}

private fun List<String>.toComicPageSpecs(
    item: ReadableItem,
): List<ComicPageSpec> = mapIndexed { index, entryName ->
    ComicPageSpec(
        id = entryName,
        pageIndex = index,
        contentDescription = "${item.libraryDisplayLabel()} page ${index + 1}",
    )
}
