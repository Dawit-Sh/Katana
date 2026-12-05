package com.example.unifiedreader

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Which reader the CBR codec asks first, and what happens when it can't read the archive. libarchive is a fake here. */
@RunWith(RobolectricTestRunner::class)
class RarComicArchiveCodecRoutingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `a RAR 5 comic goes to libarchive`() = runBlocking {
        val libArchive = FakeLibArchive(entries = listOf("Vol 1/page 1.png"), bytes = byteArrayOf(1, 2, 3))
        val codec = RarComicArchiveCodec(context, libArchive = libArchive)
        val uri = Uri.fromFile(resource("rar5.cbr"))

        assertEquals(listOf("Vol 1/page 1.png"), codec.listEntries(context, uri))
        assertEquals(listOf(1, 2, 3), codec.readEntryBytes(context, uri, "Vol 1/page 1.png")?.map(Byte::toInt))
        assertEquals(2, libArchive.calls)
    }

    @Test
    fun `a RAR 4 comic goes to junrar, which reads it whole`() = runBlocking {
        val libArchive = FakeLibArchive(entries = listOf("never.png"), bytes = byteArrayOf())
        val codec = RarComicArchiveCodec(context, libArchive = libArchive)

        val entries = codec.listEntries(context, Uri.fromFile(resource("rar4-solid.rar")))

        assertTrue(entries.size >= 2)
        assertEquals(0, libArchive.calls)
    }

    @Test
    fun `when junrar can't read a RAR 4 page, libarchive tries`() = runBlocking {
        val libArchive = FakeLibArchive(entries = emptyList(), bytes = byteArrayOf(7))
        val codec = RarComicArchiveCodec(context, libArchive = libArchive)

        // junrar finds no such file in the archive, so libarchive is asked
        assertEquals(listOf(7), codec.readEntryBytes(context, Uri.fromFile(resource("rar4-solid.rar")), "other.png")?.map(Byte::toInt))
        assertEquals(1, libArchive.calls)
    }

    @Test
    fun `a RAR 5 comic without libarchive reads nothing, and doesn't crash`() = runBlocking {
        val missing = object : RarArchiveReader {
            override fun entries(file: File): List<String> = throw UnsatisfiedLinkError("no archive-jni")

            override fun entryBytes(file: File, entryName: String, solid: SolidExtraction): ByteArray? =
                throw UnsatisfiedLinkError("no archive-jni")
        }
        val codec = RarComicArchiveCodec(context, libArchive = missing)
        val uri = Uri.fromFile(resource("rar5.cbr"))

        assertEquals(emptyList<String>(), codec.listEntries(context, uri))
        assertNull(codec.readEntryBytes(context, uri, "Vol 1/page 1.png"))
    }

    @Test
    fun `names compare with either slash`() {
        assertEquals("Vol 1/page 1.png", "Vol 1\\page 1.png".archiveEntryKey())
    }

    private class FakeLibArchive(
        private val entries: List<String>,
        private val bytes: ByteArray,
    ) : RarArchiveReader {
        var calls = 0

        override fun entries(file: File): List<String> {
            calls++
            return entries
        }

        override fun entryBytes(file: File, entryName: String, solid: SolidExtraction): ByteArray? {
            calls++
            return bytes
        }
    }

    private fun resource(name: String): File =
        File(checkNotNull(javaClass.classLoader?.getResource("comic-archives/$name")).toURI())
}
