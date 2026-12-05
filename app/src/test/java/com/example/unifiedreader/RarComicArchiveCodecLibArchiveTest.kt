package com.example.unifiedreader

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.libarchive.Archive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The CBR codec reading RAR 5 through libarchive itself. libarchive is native code: on this PC these tests need a
 * Windows build of its JNI library (archive-jni.dll) in the folder KATANA_HOST_LIBARCHIVE names (app/build.gradle.kts
 * hands it to the tests); without it they are skipped. KATANA_RAR5_SAMPLE names a real RAR 5 comic for the last test.
 */
@RunWith(RobolectricTestRunner::class)
class RarComicArchiveCodecLibArchiveTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun libArchiveIsHere() {
        assumeTrue("no host build of libarchive's JNI library (KATANA_HOST_LIBARCHIVE)", hostLibArchiveLoads())
    }

    @Test
    fun `a RAR 5 comic lists its files and reads each page`() = runBlocking {
        val codec = RarComicArchiveCodec(context)
        val uri = Uri.fromFile(resource("rar5.cbr"))

        val entries = codec.listEntries(context, uri)

        assertEquals(
            setOf("Vol 1/page 1.png", "Vol 1/page 2.png", "Vol 1/page 10.png", "ComicInfo.xml"),
            entries.toSet(),
        )
        assertEquals(listOf(3 to 5, 4 to 6, 5 to 7), pageSizes(codec, uri))
        // a name kept from junrar's listing, with a backslash, still finds its page
        assertNotNull(codec.readEntryBytes(context, uri, "Vol 1\\page 2.png"))
    }

    @Test
    fun `a solid RAR 5 comic reads every page, last first, the same as the plain one`() = runBlocking {
        val codec = RarComicArchiveCodec(context)
        val solid = Uri.fromFile(resource("rar5-solid.cbr"))
        val plain = Uri.fromFile(resource("rar5.cbr"))

        val entries = codec.listEntries(context, solid)

        assertEquals(4, entries.size)
        entries.reversed().forEach { name ->
            assertArrayEquals(name, codec.readEntryBytes(context, plain, name), codec.readEntryBytes(context, solid, name))
        }
        assertEquals(listOf(3 to 5, 4 to 6, 5 to 7), pageSizes(codec, solid))
    }

    /** A real comic: every page listed, and the first, a middle and the last page read and decoded. */
    @Test
    fun `a real RAR 5 comic lists and decodes its pages`() = runBlocking {
        val sample = System.getProperty("katana.rar5.sample")?.let(::File)
        assumeTrue("no KATANA_RAR5_SAMPLE", sample?.isFile == true)
        val codec = RarComicArchiveCodec(context)
        val uri = Uri.fromFile(sample)

        val started = System.nanoTime()
        val pages = codec.listImageEntries(context, uri)
        val listMs = (System.nanoTime() - started) / 1_000_000
        assertTrue(pages.isNotEmpty())
        listOf(0, pages.size / 2, pages.lastIndex).forEach { index ->
            val readStarted = System.nanoTime()
            val bytes = checkNotNull(codec.readEntryBytes(context, uri, pages[index])) { "page ${pages[index]}" }
            val readMs = (System.nanoTime() - readStarted) / 1_000_000
            val image = checkNotNull(decode(bytes)) { "${pages[index]} doesn't decode" }
            println("page ${index + 1}/${pages.size} ${pages[index]}: ${bytes.size} bytes, ${image.width}x${image.height}, $readMs ms")
        }
        println("${sample!!.name}: ${pages.size} pages listed in $listMs ms")
    }

    private suspend fun pageSizes(
        codec: RarComicArchiveCodec,
        uri: Uri,
    ): List<Pair<Int, Int>> = codec.listImageEntries(context, uri).map { name ->
        val image = checkNotNull(decode(checkNotNull(codec.readEntryBytes(context, uri, name)))) { "$name doesn't decode" }
        image.width to image.height
    }

    /**
     * The page decoded whole by the JDK's image reader, as width and height; null when it isn't a picture. (Robolectric's
     * BitmapFactory only reads a picture's size, and its native graphics mode upsets the other tests in the same run;
     * javax.imageio isn't on an Android test's compile path, so it is called by name.)
     */
    private fun decode(bytes: ByteArray): Size? {
        val imageIo = Class.forName("javax.imageio.ImageIO")
        val image = imageIo.getMethod("read", InputStream::class.java).invoke(null, ByteArrayInputStream(bytes)) ?: return null
        val width = image.javaClass.getMethod("getWidth").invoke(image) as Int
        val height = image.javaClass.getMethod("getHeight").invoke(image) as Int
        return Size(width, height)
    }

    private data class Size(val width: Int, val height: Int)

    private fun hostLibArchiveLoads(): Boolean = try {
        Archive.versionNumber() > 0
    } catch (_: LinkageError) {
        false
    }

    private fun resource(name: String): File =
        File(checkNotNull(javaClass.classLoader?.getResource("comic-archives/$name")).toURI())
}
