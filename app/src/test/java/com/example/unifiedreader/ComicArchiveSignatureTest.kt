package com.example.unifiedreader

import android.content.Context
import android.net.Uri
import com.example.unifiedreader.core.model.FormatType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a comic archive's first bytes say it is, and the codec order that follows from it. */
class ComicArchiveSignatureTest {
    @Test
    fun `each archive is told by its first bytes, whatever its name`() {
        assertEquals(FormatType.CB7, resource("7z-solid.cb7").comicArchiveFormat())
        assertEquals(FormatType.CB7, resource("7z-plain.cb7").comicArchiveFormat())
        assertEquals(FormatType.CB7, resource("7z-lzma2.cb7").comicArchiveFormat())
        assertEquals(FormatType.CB7, resource("7z-named.cbz").comicArchiveFormat())
        assertEquals(FormatType.CBT, resource("comic.cbt").comicArchiveFormat())
        assertEquals(FormatType.CBT, resource("tar-named.cbz").comicArchiveFormat())
        assertEquals(FormatType.CBR, resource("rar5.cbr").comicArchiveFormat())
        assertEquals(FormatType.CBR, resource("rar4-solid.rar").comicArchiveFormat())
    }

    @Test
    fun `the signatures themselves`() {
        assertEquals(FormatType.CBZ, comicArchiveFormatOf(bytes("50 4b 03 04 14 00 00 00")))
        assertEquals(FormatType.CBZ, comicArchiveFormatOf(bytes("50 4b 05 06 00 00 00 00")))
        assertEquals(FormatType.CBR, comicArchiveFormatOf(bytes("52 61 72 21 1a 07 00")))
        assertEquals(FormatType.CBR, comicArchiveFormatOf(bytes("52 61 72 21 1a 07 01 00")))
        assertEquals(FormatType.CB7, comicArchiveFormatOf(bytes("37 7a bc af 27 1c 00 04")))
        // GNU tar writes "ustar  \0", POSIX "ustar\0" and a version
        val gnuTar = ByteArray(512).also { "ustar  \u0000".toByteArray().copyInto(it, destinationOffset = 257) }
        assertEquals(FormatType.CBT, comicArchiveFormatOf(gnuTar))
    }

    @Test
    fun `bytes that say nothing, or too few, are no format`() {
        assertNull(comicArchiveFormatOf(ByteArray(0)))
        assertNull(comicArchiveFormatOf(ByteArray(512)))
        assertNull(comicArchiveFormatOf(bytes("50 4b")))
        assertNull(comicArchiveFormatOf(bytes("37 7a bc af 27")))
        assertNull(comicArchiveFormatOf("%PDF-1.7".toByteArray()))
        // a tar cut off before its magic
        assertNull(comicArchiveFormatOf(resource("comic.cbt").readBytes().copyOf(260)))
        assertNull(File("no-such-archive.cb7").comicArchiveFormat())
    }

    @Test
    fun `codecs line up behind the formats asked for first, each once`() {
        val zip = FakeCodec(FormatType.CBZ)
        val rar = FakeCodec(FormatType.CBR)
        val sevenZip = FakeCodec(FormatType.CB7)
        val tar = FakeCodec(FormatType.CBT)
        val codecs = listOf(zip, rar, sevenZip, tar)

        assertEquals(listOf(sevenZip, zip, rar, tar), codecs.preferring(null, FormatType.CB7, FormatType.CBZ))
        assertEquals(listOf(tar, zip, rar, sevenZip), codecs.preferring(FormatType.CBT, FormatType.CBT, null))
        assertEquals(listOf(zip, rar, sevenZip, tar), codecs.preferring(FormatType.EPUB))
    }

    private class FakeCodec(override val format: FormatType) : ComicArchiveCodec {
        override fun matchesFileName(fileName: String): Boolean = false

        override suspend fun listEntries(context: Context, uri: Uri): List<String> = emptyList()

        override suspend fun readEntryBytes(context: Context, uri: Uri, entryName: String): ByteArray? = null

        override fun toString(): String = format.name
    }

    private fun resource(name: String): File =
        File(checkNotNull(javaClass.classLoader?.getResource("comic-archives/$name")).toURI())

    private fun bytes(hex: String): ByteArray =
        hex.split(' ').map { it.toInt(16).toByte() }.toByteArray()
}
