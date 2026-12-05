package com.example.unifiedreader.feature.reader.epub

import android.net.Uri
import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.feature.reader.core.StreamedBookBytes
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * A live look at what opening a desk EPUB costs: Readium opens a book on a running test desk through 256 KB blocks
 * (as the app's range reader asks for them) and shows its first chapter; the bytes fetched are written down with
 * every read Readium made, which the app's probe plays back through its own reader. Runs only when
 * KATANA_PROBE_DESK, KATANA_PROBE_TOKEN_FILE and KATANA_PROBE_OUT are set.
 */
@RunWith(RobolectricTestRunner::class)
class StreamedEpubProbeTest {
    @Test
    fun `open a desk EPUB and show its first chapter`() = runBlocking {
        val desk = System.getenv("KATANA_PROBE_DESK")
        val tokenFile = System.getenv("KATANA_PROBE_TOKEN_FILE")
        val out = System.getenv("KATANA_PROBE_OUT")
        assumeTrue(desk != null && tokenFile != null && out != null)
        // The real desk on this PC is never asked.
        check(URI(desk).port != REAL_DESK_PORT) { "Not the real desk." }
        val bookId = System.getenv("KATANA_PROBE_EPUB") ?: "26165"
        val bytes = HttpBlocks("$desk/api/v1/books/$bookId/content", File(tokenFile).readText().trim())
        val item = ReadableItem(
            id = "katana-desk:$bookId",
            libraryId = "katana-desk",
            sourceType = SourceType.KATANA_DESK,
            remoteId = bookId,
            title = "Probe",
            format = FormatType.EPUB,
        )

        val opened = System.nanoTime()
        val state = openEpubPublication(
            RuntimeEnvironment.getApplication(),
            item,
            Uri.parse("content://probe/book/desk/$bookId/epub"),
            streamed = bytes,
        )
        val publication = (state as EpubPublicationState.Ready).publication
        val openMillis = (System.nanoTime() - opened) / 1_000_000
        val afterOpen = bytes.fetched
        // The first part of the reading order with a chapter's worth of words (the ones before are a cover, a title).
        var shown = ""
        for (link in publication.readingOrder) {
            val text = requireNotNull(publication.get(link)).read().getOrNull() ?: continue
            shown = "${link.href} (${text.size} bytes)"
            if (text.size >= CHAPTER_BYTES) break
        }
        val report = buildString {
            appendLine("epub $bookId \"${publication.metadata.title}\": ${bytes.length()} bytes")
            appendLine("  opened in $openMillis ms with $afterOpen bytes in ${bytes.requests} requests")
            appendLine("  first chapter $shown: ${bytes.fetched} bytes in all, ${bytes.requests} requests")
        }
        print(report)
        File(out).mkdirs()
        File(out, "epub-$bookId.txt").writeText(report)
        File(out, "epub-$bookId-reads.txt").writeText(bytes.reads.joinToString("\n"))
    }

    /** The book by HTTP range in 256 KB blocks, each fetched once, as the app's range reader does. */
    private class HttpBlocks(private val url: String, private val token: String) : StreamedBookBytes {
        private val blocks = HashMap<Long, ByteArray>()
        private var size: Long? = null
        var fetched = 0L
        var requests = 0
        val reads = mutableListOf<String>()

        override suspend fun length(): Long = size ?: connect("HEAD").run {
            requests++
            getHeaderField("Content-Length").toLong().also { size = it; disconnect() }
        }

        override suspend fun read(offset: Long, size: Int): ByteArray {
            reads += "$offset $size"
            val end = minOf(length(), offset + size)
            val out = ByteArray((end - offset).coerceAtLeast(0).toInt())
            var at = offset
            while (at < end) {
                val index = at / BLOCK
                val block = blocks.getOrPut(index) { fetch(index) }
                val inBlock = (at - index * BLOCK).toInt()
                val count = minOf(block.size - inBlock, (end - at).toInt())
                System.arraycopy(block, inBlock, out, (at - offset).toInt(), count)
                at += count
            }
            return out
        }

        private suspend fun fetch(index: Long): ByteArray {
            val from = index * BLOCK
            val to = minOf(length(), from + BLOCK) - 1
            return connect("GET") { setRequestProperty("Range", "bytes=$from-$to") }.run {
                requests++
                check(responseCode == 206) { "No range ($responseCode)." }
                inputStream.use { it.readBytes() }.also { bytes ->
                    check(bytes.size.toLong() == to - from + 1)
                    fetched += bytes.size
                    disconnect()
                }
            }
        }

        private fun connect(method: String, more: HttpURLConnection.() -> Unit = {}) =
            (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = method
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("X-Katana-Stream", "1")
                setRequestProperty("Accept-Encoding", "identity")
                more()
            }
    }

    private companion object {
        const val REAL_DESK_PORT = 47615
        const val BLOCK = 256L * 1024
        const val CHAPTER_BYTES = 5_000
    }
}
