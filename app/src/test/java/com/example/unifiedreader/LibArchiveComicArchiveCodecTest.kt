package com.example.unifiedreader

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.sha256Hex
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.libarchive.Archive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The CB7 and CBT codecs reading 7-Zip and tar comics through libarchive. Like [RarComicArchiveCodecLibArchiveTest],
 * these need a host build of libarchive's JNI library (KATANA_HOST_LIBARCHIVE) and are skipped without it. The host
 * build on this PC has no LZMA, so the 7-Zip fixtures it reads use COPY (7z-plain.cb7: one folder a file, the way
 * 7-Zip packs without solid; 7z-solid.cb7: one folder, its files one stream, the way 7-Zip packs by default); the
 * LZMA2 one, which is what 7-Zip really writes, runs only where libarchive has LZMA (the phone's has).
 *
 * Every fixture holds "Vol 1/page 10.png" (5x7), "Vol 1/page 1.png" (3x5), "ComicInfo.xml" and "Vol 1/page 2.png"
 * (4x6), in that archive order.
 */
@RunWith(RobolectricTestRunner::class)
class LibArchiveComicArchiveCodecTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val sevenZip = LibArchiveComicArchiveCodec(context, FormatType.CB7)
    private val tar = LibArchiveComicArchiveCodec(context, FormatType.CBT)

    @Before
    fun libArchiveIsHere() {
        assumeTrue("no host build of libarchive's JNI library (KATANA_HOST_LIBARCHIVE)", hostLibArchiveLoads())
    }

    @Test
    fun `a 7-Zip comic lists its files and reads its pages in page order`() = runBlocking {
        val uri = Uri.fromFile(resource("7z-plain.cb7"))

        assertEquals(ARCHIVE_ORDER, sevenZip.listEntries(context, uri))
        assertEquals(PAGE_ORDER, sevenZip.listImageEntries(context, uri))
        assertEquals(PAGE_SIZES, pageSizes(sevenZip, uri))
        assertTrue(String(checkNotNull(sevenZip.readEntryBytes(context, uri, "ComicInfo.xml"))).contains("Fixture"))
    }

    @Test
    fun `a solid 7-Zip comic reads every page, last first, the same as the plain one and the tar`() = runBlocking {
        val solid = Uri.fromFile(resource("7z-solid.cb7"))
        val plain = Uri.fromFile(resource("7z-plain.cb7"))
        val tarUri = Uri.fromFile(resource("comic.cbt"))

        val entries = sevenZip.listEntries(context, solid)

        assertEquals(ARCHIVE_ORDER, entries)
        entries.reversed().forEach { name ->
            val bytes = sevenZip.readEntryBytes(context, solid, name)
            assertArrayEquals(name, sevenZip.readEntryBytes(context, plain, name), bytes)
            assertArrayEquals(name, tar.readEntryBytes(context, tarUri, name), bytes)
        }
        assertEquals(PAGE_SIZES, pageSizes(sevenZip, solid))
    }

    @Test
    fun `a 7-Zip comic is extracted once, and every later page comes from there`() = runBlocking {
        // A copy of its own, so this test's extraction is the only one keyed to it.
        val archive = resource("7z-solid.cb7").copyTo(File(context.cacheDir, "extract-once.cb7"), overwrite = true)
        val uri = Uri.fromFile(archive)
        val extraction = extractionDirectoryOf(archive)
        assertFalse(extraction.exists())

        val lastPage = sevenZip.readEntryBytes(context, uri, "Vol 1/page 10.png")

        assertNotNull(lastPage)
        assertTrue(File(extraction, ".complete").isFile)
        // Every file is there after one read, the ones before and after the page asked for.
        ARCHIVE_ORDER.forEach { name -> assertTrue(name, File(extraction, name.sha256Hex()).isFile) }
        // Change the extracted first page: the next read hands back the change, so it didn't open the archive again.
        val marked = byteArrayOf(1, 2, 3)
        File(extraction, "Vol 1/page 1.png".sha256Hex()).writeBytes(marked)
        assertArrayEquals(marked, sevenZip.readEntryBytes(context, uri, "Vol 1/page 1.png"))
        // and a name listed with a backslash finds its file too
        assertArrayEquals(marked, sevenZip.readEntryBytes(context, uri, "Vol 1\\page 1.png"))
    }

    @Test
    fun `a tar comic reads its pages where they lie, with nothing extracted`() = runBlocking {
        val archive = resource("comic.cbt")
        val uri = Uri.fromFile(archive)

        assertEquals(ARCHIVE_ORDER, tar.listEntries(context, uri))
        assertEquals(PAGE_ORDER, tar.listImageEntries(context, uri))
        assertEquals(PAGE_SIZES, pageSizes(tar, uri))
        assertFalse(extractionDirectoryOf(archive).exists())
    }

    @Test
    fun `a page the archive doesn't have is null`() = runBlocking {
        assertNull(sevenZip.readEntryBytes(context, Uri.fromFile(resource("7z-plain.cb7")), "Vol 1/page 99.png"))
        assertNull(sevenZip.readEntryBytes(context, Uri.fromFile(resource("7z-solid.cb7")), "Vol 1/page 99.png"))
        assertNull(tar.readEntryBytes(context, Uri.fromFile(resource("comic.cbt")), "Vol 1/page 99.png"))
    }

    @Test
    fun `each codec takes its own names, and an archive it can't read lists nothing`() = runBlocking {
        assertTrue(sevenZip.matchesFileName("Saga v01.CB7"))
        assertTrue(sevenZip.matchesFileName("Saga v01.7z"))
        assertFalse(sevenZip.matchesFileName("Saga v01.cbz"))
        assertTrue(tar.matchesFileName("Saga v01.cbt"))
        assertTrue(tar.matchesFileName("Saga v01.TAR"))
        assertFalse(tar.matchesFileName("Saga v01.cb7"))

        // a tar to the 7-Zip codec, a 7-Zip archive to the tar codec
        assertEquals(emptyList<String>(), sevenZip.listEntries(context, Uri.fromFile(resource("comic.cbt"))))
        assertEquals(emptyList<String>(), tar.listEntries(context, Uri.fromFile(resource("7z-plain.cb7"))))
    }

    /** What 7-Zip writes by default: LZMA2, solid, its headers packed too. Only where libarchive has LZMA. */
    @Test
    fun `an LZMA2 7-Zip comic reads its pages`() = runBlocking {
        assumeTrue("this libarchive build has no LZMA", Archive.liblzmaVersion() != null)
        val uri = Uri.fromFile(resource("7z-lzma2.cb7"))

        assertEquals(ARCHIVE_ORDER, sevenZip.listEntries(context, uri))
        assertEquals(PAGE_SIZES, pageSizes(sevenZip, uri))
    }

    private fun extractionDirectoryOf(archive: File): File = File(
        File(context.cacheDir, "comic-archives-7z"),
        "${archive.absolutePath}:${archive.length()}:${archive.lastModified()}".sha256Hex(),
    )

    private suspend fun pageSizes(
        codec: ComicArchiveCodec,
        uri: Uri,
    ): List<Pair<Int, Int>> = codec.listImageEntries(context, uri).map { name ->
        checkNotNull(decode(checkNotNull(codec.readEntryBytes(context, uri, name)) { name })) { "$name doesn't decode" }
    }

    /** The page decoded whole by the JDK's image reader (see [RarComicArchiveCodecLibArchiveTest]), as width to height. */
    private fun decode(bytes: ByteArray): Pair<Int, Int>? {
        val imageIo = Class.forName("javax.imageio.ImageIO")
        val image = imageIo.getMethod("read", InputStream::class.java).invoke(null, ByteArrayInputStream(bytes)) ?: return null
        val width = image.javaClass.getMethod("getWidth").invoke(image) as Int
        val height = image.javaClass.getMethod("getHeight").invoke(image) as Int
        return width to height
    }

    private fun hostLibArchiveLoads(): Boolean = try {
        Archive.versionNumber() > 0
    } catch (_: LinkageError) {
        false
    }

    private fun resource(name: String): File =
        File(checkNotNull(javaClass.classLoader?.getResource("comic-archives/$name")).toURI())

    private companion object {
        val ARCHIVE_ORDER = listOf("Vol 1/page 10.png", "Vol 1/page 1.png", "ComicInfo.xml", "Vol 1/page 2.png")
        val PAGE_ORDER = listOf("Vol 1/page 1.png", "Vol 1/page 2.png", "Vol 1/page 10.png")
        val PAGE_SIZES = listOf(3 to 5, 4 to 6, 5 to 7)
    }
}
