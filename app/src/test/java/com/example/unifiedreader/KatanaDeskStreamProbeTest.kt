package com.example.unifiedreader

import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.network.buildHttpClient
import java.io.File
import java.net.URI
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * A live look at what reading a desk book costs, through the app's own streaming classes and a running test desk:
 * a big comic opened (its page list and first page) and its first five pages, an EPUB opened and its first chapter
 * shown (Readium's reads as [com.example.unifiedreader.feature.reader.epub] wrote them down, played back), and a DjVu
 * page. Runs only when KATANA_PROBE_DESK, KATANA_PROBE_TOKEN_FILE and KATANA_PROBE_OUT are set.
 */
@RunWith(RobolectricTestRunner::class)
class KatanaDeskStreamProbeTest {
    @Test
    fun `read desk books streamed and count the bytes`() = runBlocking {
        val desk = System.getenv("KATANA_PROBE_DESK")
        val tokenFile = System.getenv("KATANA_PROBE_TOKEN_FILE")
        val out = System.getenv("KATANA_PROBE_OUT")
        assumeTrue(desk != null && tokenFile != null && out != null)
        // The real desk on this PC is never asked.
        check(URI(desk).port != REAL_DESK_PORT) { "Not the real desk." }
        val token = File(tokenFile).readText().trim()
        val http = buildHttpClient()
        val api = KatanaDeskApi(http, desk)
        val session = KatanaDeskStoredSession(displayName = "Test desk", baseUrl = desk, username = "probe", accessToken = token)
        val store = object : SourceSessionStore<KatanaDeskStoredSession> {
            override val sessionFlow = MutableStateFlow<KatanaDeskStoredSession?>(session)
            override suspend fun save(session: KatanaDeskStoredSession) {
                sessionFlow.value = session
            }
            override suspend fun clear() {
                sessionFlow.value = null
            }
        }
        // Kept beside the report, as the phone's cache would be.
        val cache = File(out, "cache-${System.currentTimeMillis()}")
        fun streams() = KatanaDeskStreams(
            sessionStore = store,
            features = { setOf(KATANA_DESK_STREAM_FEATURE, KATANA_DESK_PAGES_FEATURE) },
            createApi = { baseUrl -> KatanaDeskApi(http, baseUrl) },
            blocks = KatanaDeskFileCache(File(cache, "blocks"), 64L * 1024 * 1024),
            pages = KatanaDeskFileCache(File(cache, "pages"), 128L * 1024 * 1024),
            authority = "probe.katanadesk",
        )
        fun book(id: String, format: FormatType) = ReadableItem(
            id = "katana-desk:$id",
            sourceType = SourceType.KATANA_DESK,
            libraryId = "katana-desk",
            remoteId = id,
            title = id,
            format = format,
        )
        val report = StringBuilder()
        fun line(text: String) {
            println(text)
            report.appendLine(text)
        }

        val comicId = System.getenv("KATANA_PROBE_CBZ") ?: "26058"
        val comic = book(comicId, FormatType.CBZ)
        val comicSize = api.contentInfo(token, comicId).length
        val comicStreams = streams()
        var started = System.nanoTime()
        val pages = comicStreams.pageList(comic)
        val listMillis = millisSince(started)
        started = System.nanoTime()
        val first = comicStreams.page(comic, 0)
        line(
            "cbz $comicId: $comicSize bytes, ${pages.count} pages; opened (page list ${listMillis} ms + page 1 " +
                "${millisSince(started)} ms) with ${comicStreams.fetchedBytes} bytes (page 1 is ${first.size})",
        )
        for (index in 1 until 5) comicStreams.page(comic, index)
        line("  first 5 pages: ${comicStreams.fetchedBytes} bytes of $comicSize (${percent(comicStreams.fetchedBytes, comicSize)})")
        val again = streams()
        for (index in 0 until 5) again.page(comic, index)
        line("  the same 5 pages again (kept on the disk): ${again.fetchedBytes} bytes")

        val epubId = System.getenv("KATANA_PROBE_EPUB") ?: "26165"
        val reads = File(out, "epub-$epubId-reads.txt")
        if (reads.isFile) {
            val epubStreams = streams()
            val bytes = requireNotNull(epubStreams.bytes(requireNotNull(epubStreams.streamUri(book(epubId, FormatType.EPUB)))))
            val size = bytes.length()
            started = System.nanoTime()
            reads.readLines().filter(String::isNotBlank).forEach { read ->
                val (offset, count) = read.split(' ')
                bytes.read(offset.toLong(), count.toInt())
            }
            line(
                "epub $epubId: $size bytes; Readium's ${reads.readLines().size} reads (open + first chapter) took " +
                    "${epubStreams.fetchedBytes} bytes (${percent(epubStreams.fetchedBytes, size)}) in ${millisSince(started)} ms",
            )
        }

        val djvuId = System.getenv("KATANA_PROBE_DJVU") ?: "26441"
        val djvuStreams = streams()
        val djvuSize = api.contentInfo(token, djvuId).length
        val djvu = requireNotNull(djvuStreams.pages(requireNotNull(djvuStreams.streamUri(book(djvuId, FormatType.DJVU)))))
        started = System.nanoTime()
        val count = djvu.pageCount()
        val page = djvu.pageImage(0, widthPx = 1080)
        line(
            "djvu $djvuId: $djvuSize bytes, $count pages; page 1 drawn 1280 wide in ${millisSince(started)} ms: " +
                "${djvuStreams.fetchedBytes} bytes (${page.size})",
        )

        File(out).mkdirs()
        File(out, "app-probe.txt").writeText(report.toString())
        http.close()
    }

    private fun millisSince(started: Long) = (System.nanoTime() - started) / 1_000_000

    private fun percent(part: Long, whole: Long) = "%.2f%%".format(part * 100.0 / whole)

    private companion object {
        const val REAL_DESK_PORT = 47615
    }
}
