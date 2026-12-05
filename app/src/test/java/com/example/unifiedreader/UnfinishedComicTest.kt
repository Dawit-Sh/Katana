package com.example.unifiedreader

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.unifiedreader.feature.reader.core.MissingPart
import com.example.unifiedreader.feature.reader.core.ReaderOpenFailure
import com.example.unifiedreader.feature.reader.core.reason
import com.example.unifiedreader.feature.reader.core.unfinishedDownloadPart
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A CBZ whose download never finished: no pages, and the reader says why. */
@RunWith(RobolectricTestRunner::class)
class UnfinishedComicTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    // Test files go in one fixed folder and stay there.
    private val folder = File(System.getProperty("java.io.tmpdir"), "katana-unfinished-comic-test").apply { mkdirs() }

    @Test
    fun `a CBZ whose start never came has no pages, though its directory lists them`() = runBlocking {
        val whole = comicZip()
        val unfinished = whole.copyOf().also { bytes -> bytes.fill(0, 0, 64 * 1024) }
        val wholeFile = write("whole.cbz", whole)
        val unfinishedFile = write("start-empty.cbz", unfinished)

        assertEquals(3, ZipComicArchiveCodec.listImageEntries(context, Uri.fromFile(wholeFile)).size)
        assertEquals(null, wholeFile.unfinishedDownloadPart())

        assertEquals(emptyList<String>(), ZipComicArchiveCodec.listEntries(context, Uri.fromFile(unfinishedFile)))
        assertEquals(MissingPart.Start, unfinishedFile.unfinishedDownloadPart())
    }

    @Test
    fun `an import refused for an unfinished download says so, instead of listing formats`() {
        val words = "a.cbz looks like an unfinished download: its end is empty. Download it again."
        val toast = AppToasts.unreadableFile(words)

        assertEquals(words, toast.text)
        assertEquals(null, toast.supportingText)
        assertTrue(toast.isError)
        assertEquals("That file isn't a book Katana can open", AppToasts.unreadableFile().text)
    }

    /** A real unfinished download (KATANA_UNFINISHED_SAMPLE, a copy of one): no pages, and the reader's words. */
    @Test
    fun `a real unfinished CBZ has no pages and says why`() = runBlocking {
        val sample = System.getProperty("katana.unfinished.sample")?.let(::File)
        assumeTrue("no KATANA_UNFINISHED_SAMPLE", sample?.isFile == true)
        val part = checkNotNull(sample!!.unfinishedDownloadPart()) { "${sample.name} looks whole" }

        assertEquals(emptyList<String>(), ZipComicArchiveCodec.listImageEntries(context, Uri.fromFile(sample)))
        val words = ReaderOpenFailure.UnfinishedDownload(sample.name, part).reason()
        assertEquals("${sample.name} looks like an unfinished download: ${part.words}. Download it again.", words)
        println(words)
    }

    /** Three stored pages of 40 KB each, so the first 64 KB are page data and the directory is past them. */
    private fun comicZip(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            repeat(3) { index ->
                val data = ByteArray(40 * 1024) { offset -> ((offset * 31 + index) % 253 + 1).toByte() }
                val entry = ZipEntry("page ${index + 1}.jpg").apply {
                    method = ZipEntry.STORED
                    size = data.size.toLong()
                    crc = CRC32().apply { update(data) }.value
                }
                zip.putNextEntry(entry)
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun write(name: String, bytes: ByteArray): File = File(folder, name).apply { writeBytes(bytes) }
}
