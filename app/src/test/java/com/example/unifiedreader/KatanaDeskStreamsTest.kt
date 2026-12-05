package com.example.unifiedreader

import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.network.buildHttpClient
import com.example.unifiedreader.feature.reader.comics.ComicPagePrefetchWindow
import com.example.unifiedreader.feature.reader.comics.ComicPagesUnavailableKind
import com.example.unifiedreader.feature.reader.core.ReaderOpenFailure
import com.example.unifiedreader.feature.reader.core.reason
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Collections
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KatanaDeskStreamsTest {
    private val bookBytes = Random(11).nextBytes(KATANA_DESK_STREAM_BLOCK_SIZE * 3 + 1_000)
    private val pageBytes = List(12) { index -> Random(index).nextBytes(2_000 + index) }
    private val requests: MutableList<RecordedRequest> = Collections.synchronizedList(mutableListOf())
    private lateinit var server: MockWebServer
    private lateinit var cacheDir: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before
    fun startDesk() {
        cacheDir = Files.createTempDirectory("katana-desk-streams").toFile()
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                val path = request.path.orEmpty()
                return when {
                    request.getHeader("Authorization") != "Bearer token-1" -> MockResponse().setResponseCode(401)
                    path == "/api/v1/books/7/content" && request.method == "HEAD" ->
                        MockResponse().setHeader("Content-Length", bookBytes.size).setHeader("ETag", "\"v1\"")
                    path == "/api/v1/books/7/content" -> ranged(request.getHeader("Range"))
                    path == "/katana-sync/v1/books/9/pages" || path == "/katana-sync/v1/books/12/pages" ->
                        MockResponse().setBody("""{"kind":"comic","count":12,"sizes":[[800,1200],[1600,1200]],"outline":[]}""")
                    path.startsWith("/katana-sync/v1/books/9/pages/") || path.startsWith("/katana-sync/v1/books/12/pages/") -> {
                        val index = path.substringAfterLast('/').substringBefore('?').toInt()
                        MockResponse().setHeader("Content-Type", "image/jpeg").setBody(Buffer().write(pageBytes[index]))
                    }
                    // the desk's own words for a comic it can't open (pages.rs maps the error through why_unreadable)
                    path == "/katana-sync/v1/books/13/pages" -> MockResponse().setResponseCode(404)
                        .setBody(org.json.JSONObject(mapOf("status" to 404, "message" to UNFINISHED_WORDS)).toString())
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After
    fun stopDesk() {
        scope.cancel()
        server.shutdown()
        cacheDir.deleteRecursively()
    }

    private fun ranged(range: String?): MockResponse {
        val (from, to) = requireNotNull(range).removePrefix("bytes=").split('-').map(String::toLong)
        val last = minOf(to, bookBytes.size - 1L)
        return MockResponse()
            .setResponseCode(206)
            .setHeader("Content-Range", "bytes $from-$last/${bookBytes.size}")
            .setBody(Buffer().write(bookBytes.copyOfRange(from.toInt(), last.toInt() + 1)))
    }

    private val address get() = "http://127.0.0.1:${server.port}"

    private fun pagesAsked(): Set<Int> =
        synchronized(requests) { requests.mapNotNull { it.path?.substringAfter("/pages/", "")?.toIntOrNull() }.toSet() }

    private fun session(baseUrl: String = address, backupBaseUrl: String? = null) = KatanaDeskStoredSession(
        displayName = "PC",
        baseUrl = baseUrl,
        backupBaseUrl = backupBaseUrl,
        username = "desk-1",
        accessToken = "token-1",
    )

    private fun streams(
        store: FakeDeskSessions = FakeDeskSessions(session()),
        features: Set<String> = setOf(KATANA_DESK_STREAM_FEATURE, KATANA_DESK_PAGES_FEATURE),
    ): KatanaDeskStreams {
        val http = buildHttpClient(connectTimeoutMillis = 2_000, socketTimeoutMillis = 5_000)
        return KatanaDeskStreams(
            sessionStore = store,
            features = { features },
            createApi = { baseUrl -> KatanaDeskApi(http, baseUrl) },
            blocks = KatanaDeskFileCache(File(cacheDir, "blocks"), maxBytes = 64L * 1024 * 1024),
            pages = KatanaDeskFileCache(File(cacheDir, "pages"), maxBytes = 64L * 1024 * 1024),
            authority = "test.katanadesk",
            retryDelayMillis = 10,
        )
    }

    private fun book(remoteId: String, format: FormatType) = ReadableItem(
        id = "katana-desk:$remoteId",
        sourceType = SourceType.KATANA_DESK,
        libraryId = "katana-desk",
        remoteId = remoteId,
        remoteFileSizeKb = 900,
        title = "Book $remoteId",
        format = format,
    )

    @Test
    fun `an EPUB is read by range after one HEAD, and only the blocks it touches come`() = runBlocking {
        val streams = streams()
        val uri = requireNotNull(streams.streamUri(book("7", FormatType.EPUB)))
        val bytes = requireNotNull(streams.bytes(uri))

        assertEquals(bookBytes.size.toLong(), bytes.length())
        // The zip's directory is at the end: the last block, which is short.
        val tail = bytes.read(bookBytes.size - 200L, 200)
        assertArrayEquals(bookBytes.copyOfRange(bookBytes.size - 200, bookBytes.size), tail)
        val start = bytes.read(10, 100)
        assertArrayEquals(bookBytes.copyOfRange(10, 110), start)
        assertArrayEquals(start, bytes.read(10, 100))

        assertEquals(listOf("HEAD", "GET", "GET"), requests.map { it.method })
        assertEquals("bytes=${KATANA_DESK_STREAM_BLOCK_SIZE * 3}-${bookBytes.size - 1}", requests[1].getHeader("Range"))
        assertEquals("bytes=0-${KATANA_DESK_STREAM_BLOCK_SIZE - 1}", requests[2].getHeader("Range"))
        assertTrue(requests.all { it.getHeader(KATANA_DESK_STREAM_HEADER) == "1" })
        assertEquals(1_000L + KATANA_DESK_STREAM_BLOCK_SIZE, streams.fetchedBytes)
        assertEquals(0, streams.readFailures(uri))
    }

    @Test
    fun `a desk that stops answering at its main address is read at its backup address`() = runBlocking {
        val gone = MockWebServer().apply { start() }
        val goneAddress = "http://127.0.0.1:${gone.port}"
        gone.shutdown()
        val store = FakeDeskSessions(session(baseUrl = goneAddress, backupBaseUrl = address))
        val streams = streams(store)
        val bytes = requireNotNull(streams.bytes(requireNotNull(streams.streamUri(book("7", FormatType.EPUB)))))

        assertArrayEquals(bookBytes.copyOfRange(0, 64), bytes.read(0, 64))
        assertEquals(address, store.sessionFlow.value?.activeBaseUrl)
    }

    @Test
    fun `a read the desk can't answer at either address is an IOException, counted for the reader`() = runBlocking {
        val streams = streams()
        val uri = requireNotNull(streams.streamUri(book("7", FormatType.PDF)))
        val bytes = requireNotNull(streams.bytes(uri))
        assertEquals(bookBytes.size.toLong(), bytes.length())
        server.shutdown()

        try {
            bytes.read(0, 64)
            fail("A read the desk never answered was taken.")
        } catch (expected: IOException) {
            // The reader shows the desk not answering.
        }
        assertEquals(1, streams.readFailures(uri))
    }

    @Test
    fun `a page comes from the desk once, then from the disk, also after the app starts again`() = runBlocking {
        val comic = book("9", FormatType.CBZ)
        val first = streams()
        assertEquals(12, first.pageList(comic).count)
        assertArrayEquals(pageBytes[3], first.page(comic, 3))
        assertArrayEquals(pageBytes[3], first.page(comic, 3))
        assertTrue(first.hasPage(comic, 3))
        assertEquals(pageBytes[3].size.toLong(), first.fetchedBytes)

        val again = streams()
        assertArrayEquals(pageBytes[3], again.page(comic, 3))
        assertEquals(0L, again.fetchedBytes)
        assertEquals(listOf("/katana-sync/v1/books/9/pages", "/katana-sync/v1/books/9/pages/3"), requests.map { it.path })
        assertTrue(requests.all { it.getHeader(KATANA_DESK_STREAM_HEADER) == "1" })
    }

    @Test
    fun `a DjVu page is drawn about as wide as it is shown, in steps`() = runBlocking {
        val streams = streams()
        val uri = requireNotNull(streams.streamUri(book("12", FormatType.DJVU)))
        val pages = requireNotNull(streams.pages(uri))

        assertEquals(12, pages.pageCount())
        assertEquals(800f / 1200f, requireNotNull(pages.pageAspect(0)), 0.001f)
        assertNull(pages.pageAspect(5))
        assertArrayEquals(pageBytes[1], pages.pageImage(1, widthPx = 700))
        assertEquals("/katana-sync/v1/books/12/pages/1?w=768", requests.last().path)
        assertEquals(256, djvuPageWidth(1))
        assertEquals(2_560, djvuPageWidth(9_000))
    }

    @Test
    fun `which books open without a download first`() {
        val streams = streams()
        assertNotNull(streams.streamUri(book("7", FormatType.EPUB)))
        assertEquals(
            "content://test.katanadesk/book/desk-1/7/pdf?v=900",
            streams.streamUri(book("7", FormatType.PDF)).toString(),
        )
        assertNotNull(streams.streamUri(book("12", FormatType.DJVU)))
        // Comics are read a page at a time by their page source, with no Uri.
        assertTrue(streams.canStream(book("9", FormatType.CBZ)) && streams.canStream(book("9", FormatType.CBR)))
        assertNull(streams.streamUri(book("9", FormatType.CBZ)))
        // MOBI and the like become an EPUB from the whole file.
        assertFalse(streams.canStream(book("4", FormatType.MOBI)))
        assertFalse(streams.canStream(book("7", FormatType.EPUB).copy(sourceType = SourceType.GRIMMORY)))
        // A desk that doesn't stream: download first.
        val older = streams(features = setOf(KATANA_DESK_PAGES_FEATURE))
        assertFalse(older.canStream(book("7", FormatType.EPUB)))
        assertTrue(older.canStream(book("9", FormatType.CBZ)))
        val unpaired = streams(FakeDeskSessions(null))
        assertFalse(unpaired.canStream(book("7", FormatType.EPUB)))
    }

    @Test
    fun `a comic lists its pages from the desk, then brings four pages ahead and one behind`() = runBlocking {
        val store = FakeDeskSessions(session())
        val source = KatanaDeskPageSource(streams = streams(store), sessionStore = store, scope = scope)
        val comic = book("9", FormatType.CBZ)

        val listed = source.observePages(comic).toList()
        assertEquals(listOf(0, 12), listed.map { it.size })
        assertEquals(800 to 1200, source.loadPageMetadata(comic, listed.last()[0])?.let { it.width to it.height })

        // The reader asks for four ahead and four behind; a desk comic's pages are megabytes, so one behind.
        source.prefetchAround(comic, settledPageIndex = 5, pageCount = 12, window = ComicPagePrefetchWindow())
        val deadline = System.currentTimeMillis() + 5_000
        while (pagesAsked().size < 5 && System.currentTimeMillis() < deadline) Thread.sleep(20)
        Thread.sleep(200)
        assertEquals(setOf(4, 6, 7, 8, 9), pagesAsked())
        assertEquals(5, requests.count { it.path.orEmpty().contains("/pages/") })
        assertTrue(source.loadPageMetadata(comic, listed.last()[4]) != null)
    }

    @Test
    fun `the prefetch window keeps the reader's ahead up to four, and one behind`() {
        assertEquals(ComicPagePrefetchWindow(4, 1), katanaDeskPrefetchWindow(ComicPagePrefetchWindow(8, 4)))
        assertEquals(ComicPagePrefetchWindow(2, 1), katanaDeskPrefetchWindow(ComicPagePrefetchWindow(2, 1)))
        assertEquals(ComicPagePrefetchWindow(0, 0), katanaDeskPrefetchWindow(ComicPagePrefetchWindow(0, 0)))
    }

    @Test
    fun `a comic whose desk doesn't answer says so, and asks again on a new look`() = runBlocking {
        val gone = MockWebServer().apply { start() }
        val goneAddress = "http://127.0.0.1:${gone.port}"
        gone.shutdown()
        val store = FakeDeskSessions(session(baseUrl = goneAddress))
        val source = KatanaDeskPageSource(streams = streams(store), sessionStore = store, scope = scope)
        val comic = book("9", FormatType.CBZ)

        assertEquals(listOf(0), source.observePages(comic).toList().map { it.size })
        assertEquals(ComicPagesUnavailableKind.Unreachable, source.pagesUnavailableDiagnostic(comic).kind)

        store.sessionFlow.value = session()
        Thread.sleep(1_100)
        assertEquals(listOf(0, 12), source.observePages(comic).toList().map { it.size })
    }

    @Test
    fun `a comic the desk can't open shows the desk's own words, not that it didn't answer`() = runBlocking {
        val store = FakeDeskSessions(session())
        val source = KatanaDeskPageSource(streams = streams(store), sessionStore = store, scope = scope)
        val comic = book("13", FormatType.CBZ)

        assertEquals(listOf(0), source.observePages(comic).toList().map { it.size })
        val diagnostic = source.pagesUnavailableDiagnostic(comic)

        assertEquals(ComicPagesUnavailableKind.Unavailable, diagnostic.kind)
        assertEquals(ReaderOpenFailure.ServerSaid(SourceType.KATANA_DESK, UNFINISHED_WORDS), diagnostic.failure)
        assertEquals("Katana Desk says: $UNFINISHED_WORDS", diagnostic.failure?.reason())
    }
}

private const val UNFINISHED_WORDS =
    "UsagiDrop-c13.cbz looks like an unfinished download: its start is empty. Download it again."

/** The desk's session as the app keeps it, in memory. */
private class FakeDeskSessions(initial: KatanaDeskStoredSession?) : SourceSessionStore<KatanaDeskStoredSession> {
    override val sessionFlow: MutableStateFlow<KatanaDeskStoredSession?> = MutableStateFlow(initial)

    override suspend fun save(session: KatanaDeskStoredSession) {
        sessionFlow.value = session
    }

    override suspend fun clear() {
        sessionFlow.value = null
    }
}
