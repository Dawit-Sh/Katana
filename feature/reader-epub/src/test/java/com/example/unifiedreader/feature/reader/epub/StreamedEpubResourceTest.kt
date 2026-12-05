package com.example.unifiedreader.feature.reader.epub

import android.net.Uri
import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.feature.reader.core.ReaderOpenFailure
import com.example.unifiedreader.feature.reader.core.StreamedBookBytes
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.readium.r2.shared.util.data.ReadError
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class StreamedEpubResourceTest {
    private val context = RuntimeEnvironment.getApplication()
    private val item = ReadableItem(
        id = "katana-desk:7",
        libraryId = "katana-desk",
        sourceType = SourceType.KATANA_DESK,
        remoteId = "7",
        title = "Harbour Lights",
        format = FormatType.EPUB,
    )
    private val uri = Uri.parse("content://test.katanadesk/book/desk-1/7/epub")

    @Test
    fun `a streamed EPUB opens and shows its first chapter from a small part of the file`() = runBlocking {
        // Readium reads a zip under 5 MB whole, and a bigger one by its directory at the end and each part it needs.
        val book = streamedBook(pictureBytes = 6_000_000)
        val bytes = CountingBytes(book)

        val state = openEpubPublication(context, item, uri, streamed = bytes)

        val publication = (state as EpubPublicationState.Ready).publication
        assertEquals("Harbour Lights", publication.metadata.title)
        val firstChapter = publication.readingOrder.first()
        val chapter = requireNotNull(publication.get(firstChapter)).read().getOrNull()
        assertTrue(String(requireNotNull(chapter)).contains("The lamps came on"))
        // The picture in the middle is never asked for.
        assertTrue("read ${bytes.asked} of ${book.size}", bytes.asked < book.size / 10)
    }

    @Test
    fun `a chapter that can't come once the book is open reaches the reader as an access error`() = runBlocking {
        val bytes = CountingBytes(streamedBook(pictureBytes = 6_000_000))
        val publication = (openEpubPublication(context, item, uri, streamed = bytes) as EpubPublicationState.Ready).publication
        bytes.lost = true

        val error = requireNotNull(publication.get(publication.readingOrder[1])).read().failureOrNull()

        // What the navigator's onResourceLoadFailed gets, which turns the reader to "didn't answer".
        assertTrue("$error", error is ReadError.Access)
    }

    @Test
    fun `a desk that doesn't answer when the book opens says so`() = runBlocking {
        val state = openEpubPublication(context, item, uri, streamed = FailingBytes)

        assertEquals(EpubPublicationState.Error(ReaderOpenFailure.ServerUnreachable(SourceType.KATANA_DESK)), state)
    }

    @Test
    fun `a chapter the desk stops sending is an access error, kept for the reader`() = runBlocking {
        val resource = StreamedEpubResource(LosingBytes(streamedBook(pictureBytes = 10)))

        assertEquals(10L, resource.read(0L..9L).getOrNull()?.size?.toLong())
        assertTrue(resource.read(20L..29L).isFailure)
        assertTrue(resource.failure is IOException)
        // A range past the end, or an empty one, reads as nothing.
        assertEquals(0, resource.read(5L..4L).getOrNull()?.size)
    }

    private class CountingBytes(private val book: ByteArray) : StreamedBookBytes {
        var asked = 0L
        var lost = false

        override suspend fun length(): Long = book.size.toLong()

        override suspend fun read(offset: Long, size: Int): ByteArray {
            if (lost) throw IOException("Katana Desk stopped answering.")
            val end = minOf(book.size.toLong(), offset + size).toInt()
            asked += end - offset
            return book.copyOfRange(offset.toInt(), end)
        }
    }

    private object FailingBytes : StreamedBookBytes {
        override suspend fun length(): Long = throw IOException("Katana Desk didn't answer.")

        override suspend fun read(offset: Long, size: Int): ByteArray = throw IOException("Katana Desk didn't answer.")
    }

    // Answers the first read, then the connection is gone.
    private class LosingBytes(private val book: ByteArray) : StreamedBookBytes {
        private var reads = 0

        override suspend fun length(): Long = book.size.toLong()

        override suspend fun read(offset: Long, size: Int): ByteArray {
            if (reads++ > 0) throw IOException("Katana Desk stopped answering.")
            return book.copyOfRange(offset.toInt(), (offset + size).toInt())
        }
    }
}

/** A small EPUB with a big picture between its chapters, as a desk's book is laid out in its zip. */
private fun streamedBook(pictureBytes: Int): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        val mimetype = "application/epub+zip".toByteArray()
        zip.putNextEntry(
            ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mimetype.size.toLong()
                compressedSize = mimetype.size.toLong()
                crc = CRC32().apply { update(mimetype) }.value
            },
        )
        zip.write(mimetype)
        zip.add(
            "META-INF/container.xml",
            """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">""" +
                """<rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
        )
        zip.add(
            "OEBPS/content.opf",
            """<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">""" +
                """<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">harbour</dc:identifier>""" +
                """<dc:title>Harbour Lights</dc:title><dc:language>en</dc:language></metadata>""" +
                """<manifest><item id="c1" href="one.xhtml" media-type="application/xhtml+xml"/>""" +
                """<item id="pic" href="picture.jpg" media-type="image/jpeg"/>""" +
                """<item id="c2" href="two.xhtml" media-type="application/xhtml+xml"/></manifest>""" +
                """<spine><itemref idref="c1"/><itemref idref="c2"/></spine></package>""",
        )
        zip.add("OEBPS/one.xhtml", chapter("The lamps came on along the quay."))
        // Already compressed, as a photo is: stored as it is, so the file is as big as the picture.
        val picture = Random(3).nextBytes(pictureBytes)
        zip.putNextEntry(
            ZipEntry("OEBPS/picture.jpg").apply {
                method = ZipEntry.STORED
                size = picture.size.toLong()
                compressedSize = picture.size.toLong()
                crc = CRC32().apply { update(picture) }.value
            },
        )
        zip.write(picture)
        zip.add("OEBPS/two.xhtml", chapter("The ferry left at dawn."))
        // A picture at the back too, so the last chapter isn't in the zip's end that Readium keeps.
        val back = Random(4).nextBytes(200_000)
        zip.putNextEntry(
            ZipEntry("OEBPS/back.jpg").apply {
                method = ZipEntry.STORED
                size = back.size.toLong()
                compressedSize = back.size.toLong()
                crc = CRC32().apply { update(back) }.value
            },
        )
        zip.write(back)
    }
    return out.toByteArray()
}

private fun ZipOutputStream.add(name: String, text: String) {
    putNextEntry(ZipEntry(name))
    write(text.toByteArray())
    closeEntry()
}

private fun chapter(line: String) =
    """<?xml version="1.0"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>c</title></head><body><p>$line</p></body></html>"""
