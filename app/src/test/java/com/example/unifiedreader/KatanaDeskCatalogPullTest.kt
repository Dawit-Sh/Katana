package com.example.unifiedreader

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.unifiedreader.core.database.UnifiedReaderDatabase
import com.example.unifiedreader.core.database.entity.LibraryEntity
import com.example.unifiedreader.core.database.entity.ReadableItemEntity
import com.example.unifiedreader.core.database.entity.RemoteCatalogSyncGroupEntity
import com.example.unifiedreader.core.database.entity.toDomain
import com.example.unifiedreader.core.database.entity.toEntity
import com.example.unifiedreader.core.model.LocatorType
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.network.buildHttpClient
import com.example.unifiedreader.feature.reader.core.ReaderProgressSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KatanaDeskCatalogPullTest {
    private lateinit var server: MockWebServer
    private val http = buildHttpClient()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
        http.close()
    }

    @Test
    fun `the whole library comes page by page, kept from the first page's cursor, and written once`() = runBlocking {
        server.enqueue(answer(page(cursor = 100, total = 3, next = 2, books = listOf(book(1), book(2)))))
        server.enqueue(answer(page(cursor = 150, total = 3, next = null, books = listOf(book(3, library = "Comics", format = "cbz")))))
        val stale = requireNotNull(deskBook(99).toReadableItem())
        val writer = RecordingDeskWriter(listOf(stale.toEntity(updatedAtEpochMillis = 1L)))

        val result = KatanaDeskCatalogPull(writer, progressStore = null, nowEpochMillis = { 5L }).full(api(), "t0k")

        assertEquals(100L, result.cursor)
        assertEquals(1, writer.replaceCalls)
        assertEquals(0, writer.deltaCalls)
        assertEquals(listOf("katana_desk:item:1", "katana_desk:item:2", "katana_desk:item:3"), writer.items.map { it.id })
        assertEquals(listOf("katana_desk:library:Books", "katana_desk:library:Comics"), writer.libraries.map { it.id })
        assertEquals(setOf("katana_desk:item:99"), result.removedItemIds)
        assertEquals(2, result.libraryCount)
        val first = server.takeRequest()
        assertEquals("/katana-sync/v1/library?since=0&after=0&limit=2000", first.path)
        assertEquals("Bearer t0k", first.getHeader("Authorization"))
        assertEquals("/katana-sync/v1/library?since=0&after=2&limit=2000", server.takeRequest().path)
    }

    @Test
    fun `a look at what changed writes the changed books and takes the gone ones away`() = runBlocking {
        val writer = RecordingDeskWriter(
            listOf(deskBook(1), deskBook(2), deskBook(3, library = "Comics", format = "cbz"), deskBook(4), deskBook(5))
                .map { book -> requireNotNull(book.toReadableItem()).toEntity(updatedAtEpochMillis = 1L) },
        )
        server.enqueue(
            answer(
                page(
                    cursor = 300,
                    total = 3,
                    next = null,
                    gone = listOf(2),
                    books = listOf(
                        book(1),
                        book(3, library = "Comics", format = "cbz", title = "Saga 003 (fixed)"),
                        """{"id":4,"gone":true}""",
                        book(5, format = "docx"),
                    ),
                ),
            ),
        )

        val result = KatanaDeskCatalogPull(writer, progressStore = null, storedItems = writer::itemsByIds)
            .delta(api(), "t0k", since = 100L)

        assertEquals("/katana-sync/v1/library?since=100&after=0&limit=2000", server.takeRequest().path)
        assertEquals(300L, result.cursor)
        assertEquals(1, writer.deltaCalls)
        val delta = writer.lastDelta!!
        // book 1 came back unchanged (its place moved): no row written for it
        assertEquals(listOf("katana_desk:item:3"), delta.upsertItems.map { it.id })
        assertEquals("Saga 003 (fixed)", delta.upsertItems.single().title)
        assertEquals(setOf("katana_desk:item:2", "katana_desk:item:4", "katana_desk:item:5"), delta.removeItemIds)
        // every library goes with a delta (the writer replaces the list), the stored ones too
        assertEquals(listOf("katana_desk:library:Books", "katana_desk:library:Comics"), delta.libraries.map { it.id })
        assertTrue(result.hasCatalogChanges)
    }

    @Test
    fun `a place that moved on the PC writes no row, only the place`() = runBlocking {
        val item = requireNotNull(deskBook(1).toReadableItem())
        val writer = RecordingDeskWriter(listOf(item.toEntity(updatedAtEpochMillis = 1L)))
        val sessions = FakeReaderSessionStore(
            initialProgress = mapOf(
                item.id to ReaderProgressSnapshot(item.id, LocatorType.PERCENT, percent = 0.10, updatedAtEpochMillis = 1_000L),
            ),
        )
        val store = ReaderSessionProgressStoreAdapter(sessions)
        server.enqueue(answer(page(cursor = 400, total = 1, next = null, books = listOf(book(1, percentage = 62.0, lastReadAt = 2_000L)))))

        val result = KatanaDeskCatalogPull(writer, progressStore = store, storedItems = writer::itemsByIds)
            .delta(api(), "t0k", since = 300L)

        assertEquals(0, writer.deltaCalls)
        assertFalse(result.hasCatalogChanges)
        assertEquals(0.62, store.getProgress(item)!!.percent!!, 1e-9)
    }

    @Test
    fun `nothing changed, nothing is written`() = runBlocking {
        val writer = RecordingDeskWriter(emptyList())
        server.enqueue(answer(page(cursor = 500, total = 0, next = null, books = emptyList())))

        val result = KatanaDeskCatalogPull(writer, progressStore = null).delta(api(), "t0k", since = 400L)

        assertEquals(500L, result.cursor)
        assertEquals(0, writer.deltaCalls)
        assertFalse(result.hasCatalogChanges)
    }

    @Test
    fun `a forgotten device is told to pair again`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"status":401}"""))

        val failure = runCatching { KatanaDeskCatalogPull(RecordingDeskWriter(emptyList()), null).full(api(), "old") }
            .exceptionOrNull()

        assertTrue(failure is KatanaDeskRefused)
    }

    /**
     * The whole library of a big desk (25,000 books) into Room the way the app writes it: every page first, then one
     * transaction. Prints how long it took; the row the PC moves next is then a small write.
     */
    @Test
    fun `a desk of 25,000 books is written in one go`() = runBlocking {
        val total = 25_000
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = requireNotNull(request.requestUrl)
                val since = url.queryParameter("since")!!.toLong()
                val after = url.queryParameter("after")!!.toInt()
                if (since > 0) {
                    return answer(page(cursor = 2_000, total = total, next = null, books = listOf(book(7, title = "Renamed"))))
                }
                val ids = (after + 1..minOf(after + KATANA_DESK_LIBRARY_PAGE_SIZE, total)).toList()
                val next = ids.last().takeIf { it < total }?.toLong()
                return answer(
                    page(
                        cursor = 1_000,
                        total = total,
                        next = next,
                        books = ids.map { id ->
                            book(
                                id,
                                library = if (id % 5 == 0) "Comics" else "Books",
                                format = if (id % 5 == 0) "cbz" else "epub",
                                folder = "Shelf ${id % 40}/Part ${id % 7}",
                            )
                        },
                    ),
                )
            }
        }
        val database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), UnifiedReaderDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val repository = RoomRemoteCatalogRepository(
                remoteCatalogDao = database.remoteCatalogDao(),
                ioDispatcher = Dispatchers.IO,
                scope = scope,
            )
            val pull = KatanaDeskCatalogPull(repository, progressStore = null, storedItems = repository::getItemsByIds)

            val fullStarted = System.nanoTime()
            val full = pull.full(api(), "t0k")
            val fullMillis = (System.nanoTime() - fullStarted) / 1_000_000
            val deltaStarted = System.nanoTime()
            val delta = pull.delta(api(), "t0k", since = full.cursor)
            val deltaMillis = (System.nanoTime() - deltaStarted) / 1_000_000
            println("KATANA_DESK_25K full=${fullMillis}ms delta=${deltaMillis}ms")

            assertEquals(total, full.entries.size)
            assertEquals(total, repository.getItemsForSourceType(SourceType.KATANA_DESK).size)
            assertEquals("Renamed", repository.getItemById("katana_desk:item:7")?.title)
            assertTrue(delta.hasCatalogChanges)
            assertNull(full.removedItemIds.firstOrNull())
            // generous: a slow CI box, Robolectric's SQLite; the phone's figure is in the report
            assertTrue("25k write took $fullMillis ms", fullMillis < 120_000)
        } finally {
            scope.cancel()
            database.close()
        }
    }

    private fun api() = KatanaDeskApi(http, server.url("/").toString())

    private fun answer(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)

    private fun page(cursor: Long, total: Int, next: Long?, books: List<String>, gone: List<Int> = emptyList()): String =
        """{"cursor":$cursor,"total":$total,"next":${next ?: "null"},"gone":$gone,"books":[${books.joinToString(",")}]}"""

    private fun book(
        id: Int,
        library: String = "Books",
        format: String = "epub",
        title: String = "Book $id",
        folder: String = "",
        percentage: Double? = null,
        lastReadAt: Long? = null,
    ): String {
        val bookType = if (format == "cbz") "CBX" else format.uppercase()
        return """{"id":$id,"title":"$title","author":"Author ${id % 300}","format":"$format","bookType":"$bookType",
            "size":${id * 1_024L + 2_048L},"folder":"$folder","library":"$library","addedAt":${1_790_000_000_000L + id},
            "updatedAt":1794000000000,"cover":true,"coverV":0,"percentage":${percentage ?: "null"},"readStatus":null,
            "finishedAt":null,"lastReadAt":${lastReadAt ?: "null"},"md5":null}"""
    }

    private fun deskBook(id: Int, library: String = "Books", format: String = "epub"): KatanaDeskLibraryBook =
        parseKatanaDeskLibraryPage(page(cursor = 1, total = 1, next = null, books = listOf(book(id, library, format))))
            .books.single()
}

/** A writer that keeps the source's rows in memory and counts how they were written. */
private class RecordingDeskWriter(initial: List<ReadableItemEntity>) : RemoteCatalogWriter {
    var items: List<ReadableItemEntity> = initial
    var libraries: List<LibraryEntity> = emptyList()
    var replaceCalls = 0
    var deltaCalls = 0
    var lastDelta: RemoteCatalogDelta? = null

    suspend fun itemsByIds(itemIds: List<String>): List<ReadableItem> =
        items.filter { item -> item.id in itemIds }.map(ReadableItemEntity::toDomain)

    override suspend fun getItemsForSourceType(sourceType: SourceType): List<ReadableItem> =
        items.filter { item -> item.sourceType == sourceType.name }.map(ReadableItemEntity::toDomain)

    override suspend fun replaceSourceCatalog(
        sourceType: SourceType,
        libraries: List<LibraryEntity>,
        items: List<ReadableItemEntity>,
        syncGroups: List<RemoteCatalogSyncGroupEntity>,
    ) {
        replaceCalls++
        this.items = items
        this.libraries = libraries
    }

    override suspend fun applySourceCatalogDelta(delta: RemoteCatalogDelta) {
        deltaCalls++
        lastDelta = delta
        val byId = items.filterNot { item -> item.id in delta.removeItemIds }.associateBy(ReadableItemEntity::id).toMutableMap()
        delta.upsertItems.forEach { item -> byId[item.id] = item }
        items = byId.values.toList()
        libraries = delta.libraries
    }
}
