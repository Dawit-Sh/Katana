package com.example.unifiedreader.feature.reader.core

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnfinishedDownloadTest {
    // Test files go in one fixed folder and stay there.
    private val folder = File(System.getProperty("java.io.tmpdir"), "katana-unfinished-test").apply { mkdirs() }

    private val zipStart = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val zipEnd = byteArrayOf(0x50, 0x4B, 0x05, 0x06) + ByteArray(18)

    @Test
    fun `the reader says which end is missing, in the words Katana Desk uses`() {
        assertEquals(
            "Vagabond v05.cbr looks like an unfinished download: its end is empty. Download it again.",
            ReaderOpenFailure.UnfinishedDownload("Vagabond v05.cbr", MissingPart.End).reason(),
        )
        assertEquals(
            "UsagiDrop-c13.cbz looks like an unfinished download: its start is empty. Download it again.",
            ReaderOpenFailure.UnfinishedDownload("UsagiDrop-c13.cbz", MissingPart.Start).reason(),
        )
        assertEquals(
            "UsagiDrop-c15.cbz looks like an unfinished download: its end is missing. Download it again.",
            ReaderOpenFailure.UnfinishedDownload("UsagiDrop-c15.cbz", MissingPart.CutShort).reason(),
        )
    }

    @Test
    fun `an unfinished download offers to download it again`() {
        val actions = readerErrorActions(
            failure = ReaderOpenFailure.UnfinishedDownload("a.cbz", MissingPart.End),
            canRetry = true,
            canDownloadAgain = true,
        )
        assertEquals(listOf(ReaderErrorAction.DownloadAgain), actions)
    }

    @Test
    fun `a file whose start or end is all zeros, or a ZIP cut short, is an unfinished download`() {
        val body = ByteArray(200_000) { index -> (index % 251 + 1).toByte() }
        val zeros = ByteArray(UNFINISHED_TAIL_BYTES)

        assertEquals(MissingPart.Start, write("start.cbz", zeros + body + zipEnd).unfinishedDownloadPart())
        assertEquals(MissingPart.End, write("end.cbr", byteArrayOf(0x52, 0x61, 0x72, 0x21) + body + zeros).unfinishedDownloadPart())
        assertEquals(MissingPart.Start, write("zeros.pdf", ByteArray(100_000)).unfinishedDownloadPart())
        assertEquals(MissingPart.CutShort, write("cut.epub", zipStart + body).unfinishedDownloadPart())
    }

    @Test
    fun `a whole file isn't, whatever zeros it has inside`() {
        val body = ByteArray(200_000) { index -> (index % 251 + 1).toByte() }
        val zeros = ByteArray(100_000)

        assertNull(write("whole.cbz", zipStart + body + zeros + body + zipEnd).unfinishedDownloadPart())
        assertNull(write("whole.pdf", "%PDF-1.7".encodeToByteArray() + zeros + body + "%%EOF".encodeToByteArray()).unfinishedDownloadPart())
        assertNull(write("small.cbz", zipStart + byteArrayOf(1, 2, 3) + zipEnd).unfinishedDownloadPart())
        assertNull(write("empty.pdf", ByteArray(0)).unfinishedDownloadPart())
        assertNull(File(folder, "not-here.pdf").unfinishedDownloadPart())
    }

    @Test
    fun `a streamed book is looked at by its first and last bytes`() = runBlocking {
        val bytes = byteArrayOf(0x25, 0x50, 0x44, 0x46) + ByteArray(300_000) { 7 } + ByteArray(UNFINISHED_TAIL_BYTES)
        val asked = mutableListOf<Pair<Long, Int>>()
        val streamed = object : StreamedBookBytes {
            override suspend fun length(): Long = bytes.size.toLong()

            override suspend fun read(offset: Long, size: Int): ByteArray {
                asked += offset to size
                return bytes.copyOfRange(offset.toInt(), offset.toInt() + size)
            }
        }

        assertEquals(MissingPart.End, streamed.unfinishedDownloadPart())
        assertEquals(
            listOf(0L to UNFINISHED_HEAD_BYTES, bytes.size.toLong() - UNFINISHED_TAIL_BYTES to UNFINISHED_TAIL_BYTES),
            asked,
        )
    }

    private fun write(name: String, bytes: ByteArray): File = File(folder, name).apply { writeBytes(bytes) }
}
