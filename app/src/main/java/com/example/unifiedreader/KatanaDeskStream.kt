package com.example.unifiedreader

import android.net.Uri
import android.util.Log
import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.feature.reader.core.StreamedBookBytes
import com.example.unifiedreader.feature.reader.core.StreamedBookPages
import com.example.unifiedreader.feature.reader.core.StreamedBooks
import com.example.unifiedreader.feature.reader.core.serverAnswer
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** What the desk said of a book's file: its [length], and its [version] (the ETag) when it gave one. */
internal data class KatanaDeskContentInfo(
    val length: Long,
    val version: String?,
)

/** A page's size as the desk measured it. */
internal data class KatanaDeskPageSize(
    val width: Int,
    val height: Int,
)

/** A book the desk serves a page at a time: a comic's archive or a DjVu book ([kind]), its page [count] and sizes. */
internal data class KatanaDeskPages(
    val kind: String,
    val count: Int,
    val sizes: List<KatanaDeskPageSize?>,
)

internal fun parseKatanaDeskPages(body: String): KatanaDeskPages {
    val json = JSONObject(body)
    require(json.has("count")) { "Katana Desk's pages answer has no count." }
    val sizes = json.optJSONArray("sizes") ?: JSONArray()
    return KatanaDeskPages(
        kind = json.optString("kind", ""),
        count = json.getInt("count").coerceAtLeast(0),
        sizes = (0 until sizes.length()).map { index ->
            val size = sizes.optJSONArray(index) ?: return@map null
            val width = size.optInt(0, 0)
            val height = size.optInt(1, 0)
            if (width > 0 && height > 0) KatanaDeskPageSize(width, height) else null
        },
    )
}

/** How a desk book opens without being downloaded first: by range (EPUB, PDF), or a page at a time (comics, DjVu). */
internal enum class KatanaDeskStreamKind { Bytes, Pages }

/** How a desk book of this format streams from a desk serving [features]; null when it is downloaded to open. */
internal fun FormatType.katanaDeskStreamKind(features: Set<String>): KatanaDeskStreamKind? = when (this) {
    FormatType.EPUB, FormatType.PDF -> KatanaDeskStreamKind.Bytes.takeIf { KATANA_DESK_STREAM_FEATURE in features }
    FormatType.CBZ, FormatType.CBR, FormatType.CB7, FormatType.CBT, FormatType.DJVU -> KatanaDeskStreamKind.Pages.takeIf { KATANA_DESK_PAGES_FEATURE in features }
    // MOBI, AZW, AZW3 and FB2 become EPUBs here first, from the whole file.
    FormatType.MOBI, FormatType.AZW, FormatType.AZW3, FormatType.FB2 -> null
}

/**
 * The desk's books read as they are shown: an EPUB or a PDF by range (through blocks kept on the disk, [blocks]), a
 * comic or a DjVu book a page at a time (pages kept on the disk too, [pages]). The readers find a book by its
 * `content://<authority>/book/<desk>/<book>/<format>` Uri, which [KatanaDeskStreamProvider] also opens for the PDF
 * reader. Every request tries the address that answered last, then the other one, and once more a moment later, so a
 * phone that walks out of the house goes on over Tailscale; one that still fails is an IOException the reader shows.
 */
class KatanaDeskStreams internal constructor(
    private val sessionStore: SourceSessionStore<KatanaDeskStoredSession>,
    private val features: () -> Set<String>,
    private val createApi: (String) -> KatanaDeskApi,
    private val blocks: KatanaDeskFileCache,
    private val pages: KatanaDeskFileCache,
    private val authority: String,
    private val retryDelayMillis: Long = RETRY_DELAY_MILLIS,
) : StreamedBooks {
    private val readersLock = Any()
    private val readers = object : LinkedHashMap<String, BookBytes>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BookBytes>): Boolean = size > OPEN_BOOKS
    }
    private val pageLists = ConcurrentHashMap<String, KatanaDeskPages>()
    private val failures = ConcurrentHashMap<String, AtomicInteger>()

    // the desk's own words for a book's last failed read ("Drive D: isn't connected…"), gone once a read works
    private val problems = ConcurrentHashMap<String, String>()

    /** Bytes of books and pages fetched from the desk so far (the probe's measure). */
    private val fetched = java.util.concurrent.atomic.AtomicLong()

    val fetchedBytes: Long
        get() = fetched.get()

    /** Whether [item] opens without being downloaded first. */
    fun canStream(item: ReadableItem): Boolean =
        item.sourceType == SourceType.KATANA_DESK && item.remoteId != null && sessionStore.sessionFlow.value != null &&
            item.format.katanaDeskStreamKind(features()) != null

    /** The Uri an EPUB, PDF or DjVu reader opens [item] by; null for a book that doesn't stream (or a comic). */
    fun streamUri(item: ReadableItem): Uri? {
        if (!canStream(item) || item.format in KatanaDeskComicFormats) return null
        val session = sessionStore.sessionFlow.value ?: return null
        return Uri.Builder()
            .scheme("content")
            .authority(authority)
            .appendPath(BOOK_PATH)
            .appendPath(session.username.ifBlank { DESK_WITHOUT_ID })
            .appendPath(item.remoteId)
            .appendPath(item.format.name.lowercase())
            .apply { item.remoteFileSizeKb?.let { size -> appendQueryParameter(VERSION_PARAMETER, size.toString()) } }
            .build()
    }

    override fun isStreamed(documentUri: Uri): Boolean = documentUri.authority == authority

    override fun bytes(documentUri: Uri): StreamedBookBytes? {
        val book = bookOf(documentUri) ?: return null
        if (book.format != FormatType.EPUB && book.format != FormatType.PDF) return null
        return synchronized(readersLock) { readers.getOrPut(documentUri.toString()) { BookBytes(book) } }
    }

    override fun pages(documentUri: Uri): StreamedBookPages? {
        val book = bookOf(documentUri)?.takeIf { it.format == FormatType.DJVU } ?: return null
        return object : StreamedBookPages {
            override suspend fun pageCount(): Int = counted(book.key) { pageList(book).count }

            override suspend fun pageAspect(pageIndex: Int): Float? = counted(book.key) {
                pageList(book).sizes.getOrNull(pageIndex)?.let { size -> size.width.toFloat() / size.height }
            }

            override suspend fun pageImage(pageIndex: Int, widthPx: Int): ByteArray =
                counted(book.key) { page(book, pageIndex, djvuPageWidth(widthPx)) }
        }
    }

    override fun readFailures(documentUri: Uri): Int = bookOf(documentUri)?.let { book -> failures[book.key]?.get() } ?: 0

    override fun lastProblem(documentUri: Uri): String? = bookOf(documentUri)?.let { book -> problems[book.key] }

    /** [item]'s pages, as the desk lists them (asked once, then kept while the app runs). */
    internal suspend fun pageList(item: ReadableItem): KatanaDeskPages = pageList(requireNotNull(bookOf(item)) { "Not a Katana Desk book." })

    /** Page [pageIndex] of [item] as the desk sends it, kept on the disk. */
    internal suspend fun page(item: ReadableItem, pageIndex: Int): ByteArray =
        page(requireNotNull(bookOf(item)) { "Not a Katana Desk book." }, pageIndex, width = null)

    /** Whether page [pageIndex] of [item] is kept on the disk. */
    internal fun hasPage(item: ReadableItem, pageIndex: Int): Boolean =
        bookOf(item)?.let { book -> pages.contains(pageName(book, pageIndex, width = null)) } ?: false

    /** The book behind [documentUri], opened for reading by range (its length asked of the desk once). */
    internal suspend fun openBytes(documentUri: Uri): KatanaDeskRangeReader =
        (bytes(documentUri) as? BookBytes ?: throw java.io.FileNotFoundException("No Katana Desk book at $documentUri.")).reader()

    /** Notes a failed read of the book behind [documentUri] (the PDF reader's reads come through the provider). */
    internal fun recordFailure(documentUri: Uri) {
        bookOf(documentUri)?.let { book -> failures.getOrPut(book.key) { AtomicInteger() }.incrementAndGet() }
    }

    private suspend fun pageList(book: StreamedDeskBook): KatanaDeskPages =
        pageLists[book.key] ?: request { api, session -> api.pages(session.accessToken, book.bookId) }
            .also { list -> pageLists[book.key] = list }

    private suspend fun page(book: StreamedDeskBook, pageIndex: Int, width: Int?): ByteArray {
        val name = pageName(book, pageIndex, width)
        withContext(Dispatchers.IO) { pages.read(name) }?.let { return it }
        val bytes = request { api, session -> api.page(session.accessToken, book.bookId, pageIndex, width) }
        fetched.addAndGet(bytes.size.toLong())
        withContext(Dispatchers.IO) { pages.write(name, bytes) }
        return bytes
    }

    private fun pageName(book: StreamedDeskBook, pageIndex: Int, width: Int?): String =
        "${katanaDeskCacheName(book.key)}-p$pageIndex-w${width ?: 0}"

    private suspend fun open(book: StreamedDeskBook): KatanaDeskRangeReader {
        val info = request { api, session -> api.contentInfo(session.accessToken, book.bookId) }
        return KatanaDeskRangeReader(
            key = "${book.key}:${info.version ?: info.length}",
            fileLength = info.length,
            cache = blocks,
            fetch = { from, toInclusive ->
                request { api, session -> api.contentRange(session.accessToken, book.bookId, from, toInclusive) }
                    .also { bytes -> fetched.addAndGet(bytes.size.toLong()) }
            },
        )
    }

    // The address that answered last, then the other; a moment later both once more (Wi-Fi changing hands).
    private suspend fun <T> request(block: suspend (KatanaDeskApi, KatanaDeskStoredSession) -> T): T {
        var lastFailure: Throwable? = null
        repeat(ATTEMPTS) { attempt ->
            if (attempt > 0) delay(retryDelayMillis)
            val session = sessionStore.sessionFlow.value ?: throw IOException("Katana Desk isn't paired any more.")
            try {
                return runWithStoredSessionAddressFailover(
                    sessionStore = sessionStore,
                    session = session,
                    createApi = createApi,
                    block = block,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (!error.isRemoteServerAddressRetryableFailure()) throw error
                lastFailure = error
            }
        }
        throw lastFailure ?: IOException("Katana Desk didn't answer.")
    }

    private suspend fun <T> counted(key: String, block: suspend () -> T): T = try {
        block().also { problems.remove(key) }
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        failures.getOrPut(key) { AtomicInteger() }.incrementAndGet()
        error.serverAnswer()?.message?.takeIf { it.isNotBlank() }?.let { problems[key] = it }
        Log.w(LOG_TAG, "A streamed read of $key failed.", error)
        throw error
    }

    private fun bookOf(documentUri: Uri): StreamedDeskBook? {
        if (documentUri.authority != authority) return null
        val segments = documentUri.pathSegments
        if (segments.size != 4 || segments[0] != BOOK_PATH) return null
        val format = FormatType.entries.firstOrNull { it.name.equals(segments[3], ignoreCase = true) } ?: return null
        return StreamedDeskBook(deskId = segments[1], bookId = segments[2], format = format, version = documentUri.getQueryParameter(VERSION_PARAMETER))
    }

    private fun bookOf(item: ReadableItem): StreamedDeskBook? {
        if (item.sourceType != SourceType.KATANA_DESK) return null
        val bookId = item.remoteId ?: return null
        val deskId = sessionStore.sessionFlow.value?.username?.ifBlank { DESK_WITHOUT_ID } ?: DESK_WITHOUT_ID
        return StreamedDeskBook(deskId = deskId, bookId = bookId, format = item.format, version = item.remoteFileSizeKb?.toString())
    }

    /** One EPUB or PDF read by range: its length is asked of the desk the first time it is needed. */
    private inner class BookBytes(private val book: StreamedDeskBook) : StreamedBookBytes {
        private val opening = Mutex()

        @Volatile
        private var opened: KatanaDeskRangeReader? = null

        suspend fun reader(): KatanaDeskRangeReader =
            opened ?: opening.withLock { opened ?: counted(book.key) { open(book) }.also { opened = it } }

        override suspend fun length(): Long = reader().length()

        override suspend fun read(offset: Long, size: Int): ByteArray {
            val reader = reader()
            return counted(book.key) { reader.read(offset, size) }
        }
    }

    private companion object {
        const val LOG_TAG = "KatanaDeskStream"
        const val BOOK_PATH = "book"
        const val VERSION_PARAMETER = "v"
        const val DESK_WITHOUT_ID = "desk"
        const val ATTEMPTS = 2
        const val RETRY_DELAY_MILLIS = 1_500L

        /** Books open by range at once: the one being read and the few before it. */
        const val OPEN_BOOKS = 4
    }
}

/** A desk book as a stream Uri names it; [key] is the same for the same file on the same desk. */
private data class StreamedDeskBook(
    val deskId: String,
    val bookId: String,
    val format: FormatType,
    val version: String?,
) {
    val key: String = "$deskId:$bookId:${version.orEmpty()}"
}

/** The width a DjVu page is asked for: the reader's, rounded up a step so the pages kept serve close sizes too. */
internal fun djvuPageWidth(widthPx: Int): Int {
    val step = KATANA_DESK_DJVU_WIDTH_STEP
    return (((widthPx.coerceAtLeast(1) + step - 1) / step) * step).coerceAtMost(KATANA_DESK_DJVU_MAX_WIDTH)
}

private val KatanaDeskComicFormats = setOf(FormatType.CBZ, FormatType.CBR, FormatType.CB7, FormatType.CBT)

/** What a desk serves when it serves books by range (hello's `features`). */
internal const val KATANA_DESK_STREAM_FEATURE = "stream"

/** What a desk serves when it serves books a page at a time (hello's `features`). */
internal const val KATANA_DESK_PAGES_FEATURE = "pages"

/** Sent with every streaming read, so the desk doesn't show it as the phone syncing. */
internal const val KATANA_DESK_STREAM_HEADER = "X-Katana-Stream"

/** Where a desk book's whole file is, by range (Grimmory-shaped). */
internal const val KATANA_DESK_CONTENT_PATH_PREFIX = "/api/v1/books/"

/** Where a desk book's pages are listed and sent. */
internal const val KATANA_DESK_PAGES_PATH_PREFIX = "/katana-sync/v1/books/"

private const val KATANA_DESK_DJVU_WIDTH_STEP = 256
private const val KATANA_DESK_DJVU_MAX_WIDTH = 2560
