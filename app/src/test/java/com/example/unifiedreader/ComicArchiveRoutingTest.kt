package com.example.unifiedreader

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.ReadableItem
import com.example.unifiedreader.core.model.SourceType
import com.example.unifiedreader.core.model.remoteItemId
import com.example.unifiedreader.core.model.remoteLibraryId
import com.example.unifiedreader.feature.downloads.RemoteItemDownloadDataSource
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import me.zhanghai.android.libarchive.Archive
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Comics go to the codec their bytes call for, not their name or label: a Kavita "Archive" download is labelled CBZ
 * and saved as .cbz whether it is a ZIP, a RAR, a 7-Zip or a tar file; a file picked on the phone can be misnamed too.
 * The fixtures are the ones [LibArchiveComicArchiveCodecTest] describes; they need the host libarchive the same way.
 */
@RunWith(RobolectricTestRunner::class)
class ComicArchiveRoutingTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun libArchiveIsHere() {
        assumeTrue("no host build of libarchive's JNI library (KATANA_HOST_LIBARCHIVE)", hostLibArchiveLoads())
    }

    @Test
    fun `a downloaded Kavita comic labelled CBZ that is really 7-Zip opens as CB7`() = runBlocking {
        assertDownloadOpensAs("7z-named.cbz", FormatType.CB7)
    }

    @Test
    fun `a downloaded Kavita comic labelled CBZ that is really tar opens as CBT`() = runBlocking {
        assertDownloadOpensAs("tar-named.cbz", FormatType.CBT)
    }

    @Test
    fun `a downloaded Kavita comic labelled CBZ that is really RAR 5 opens as CBR`() = runBlocking {
        assertDownloadOpensAs("rar5.cbr", FormatType.CBR)
    }

    @Test
    fun `a downloaded Kavita comic labelled CB7 opens as CB7`() = runBlocking {
        assertDownloadOpensAs("7z-plain.cb7", FormatType.CB7, label = FormatType.CB7, savedAs = "cb7")
    }

    @Test
    fun `a 7-Zip comic picked on the phone imports as CB7, its pages in order and its ComicInfo read`() = runBlocking {
        assertImportsAs("7z-plain.cb7", FormatType.CB7, title = "Saga 01")
    }

    @Test
    fun `a tar comic picked on the phone imports as CBT`() = runBlocking {
        assertImportsAs("comic.cbt", FormatType.CBT, title = "Saga 01")
    }

    @Test
    fun `a 7-Zip comic named cbz imports as CB7`() = runBlocking {
        assertImportsAs("7z-named.cbz", FormatType.CB7, title = "Saga 01")
    }

    @Test
    fun `a tar comic named cbz imports as CBT`() = runBlocking {
        assertImportsAs("tar-named.cbz", FormatType.CBT, title = "Saga 01")
    }

    /**
     * [fixture]'s bytes saved as a Kavita download named .[savedAs] and labelled [label]: its pages come in page
     * order, its record says [format], and each page reads, and decodes, through the codec that record's format picks
     * (the one the reader's page loader takes: [LocalComicPageLoader] looks it up the same way).
     */
    private suspend fun assertDownloadOpensAs(
        fixture: String,
        format: FormatType,
        label: FormatType = FormatType.CBZ,
        savedAs: String = "cbz",
    ) {
        val item = ReadableItem(
            id = SourceType.KAVITA.remoteItemId("chapter-$fixture"),
            sourceType = SourceType.KAVITA,
            libraryId = SourceType.KAVITA.remoteLibraryId("library"),
            remoteId = "chapter-$fixture",
            title = "Downloaded Comic",
            format = label,
            pageCount = 3,
        )
        val download = resource(fixture).copyTo(
            File(context.cacheDir, "routing-${fixture.substringBefore('.')}.$savedAs"),
            overwrite = true,
        )
        val pageSource = DownloadedRemoteComicPageSource(
            context = context,
            remoteDownloadDataSources = listOf(StoredKavitaDownload(item.id, download)),
            archiveEntryCache = DownloadedRemoteComicArchiveEntryCache(),
            cacheInvalidationDispatcher = DownloadedRemoteComicCacheInvalidationDispatcher(),
            applicationScope = TestScope(),
        )

        val pages = pageSource.observePages(item).toList().last()

        assertEquals(PAGE_ORDER, pages.map { page -> page.id })
        val record = checkNotNull(pageSource.recordFor(item))
        assertEquals(format, record.format)
        val codec = pageSource.comicArchiveCodecs.first { codec -> codec.format == record.format }
        val sizes = pages.map { page ->
            val entryName = checkNotNull(pageSource.entryNameFor(record, page))
            val bytes = checkNotNull(codec.readEntryBytes(context, Uri.parse(record.uri), entryName)) { "$entryName didn't read" }
            checkNotNull(decode(bytes)) { "$entryName doesn't decode" }
        }
        assertEquals(listOf(3 to 5, 4 to 6, 5 to 7), sizes)
    }

    /** [fixture] imported the way the phone's file picker hands it over: format, pages, ComicInfo and title. */
    private suspend fun assertImportsAs(
        fixture: String,
        format: FormatType,
        title: String,
    ) {
        val picked = resource(fixture).copyTo(
            File(context.cacheDir, "$title.${fixture.substringAfterLast('.')}"),
            overwrite = true,
        )
        val probe = LocalDocumentImportProbe(context, defaultComicArchiveCodecs(context))

        val record = checkNotNull(probe.probe(Uri.fromFile(picked))) { "$fixture didn't import" }

        assertEquals(format, record.format)
        assertEquals(PAGE_ORDER, record.pageEntryNames)
        assertEquals(3, record.pageCount)
        assertEquals("Fixture", record.series)
        // Robolectric has no display name for a file Uri, so the name is its last segment: on Windows, the whole path.
        assertEquals(title, record.title.substringAfterLast('\\').substringAfterLast('/'))
    }

    /** The page decoded whole by the JDK's image reader (see [RarComicArchiveCodecLibArchiveTest]), as width to height. */
    private fun decode(bytes: ByteArray): Pair<Int, Int>? {
        val imageIo = Class.forName("javax.imageio.ImageIO")
        val image = imageIo.getMethod("read", InputStream::class.java).invoke(null, ByteArrayInputStream(bytes)) ?: return null
        val width = image.javaClass.getMethod("getWidth").invoke(image) as Int
        val height = image.javaClass.getMethod("getHeight").invoke(image) as Int
        return width to height
    }

    private class StoredKavitaDownload(
        private val storedItemId: String,
        private val file: File,
    ) : RemoteItemDownloadDataSource {
        override val sourceType: SourceType = SourceType.KAVITA

        override fun supports(item: ReadableItem): Boolean = item.sourceType == sourceType

        // Not Uri.fromFile: on a Windows host it keeps the path's backslashes, and the page loader's
        // Uri.parse(record.uri) then reads "C:" as the host. A file:///C:/... Uri reads back the same everywhere.
        override fun storedDocumentUri(item: ReadableItem): Uri? = Uri.Builder()
            .scheme("file")
            .authority("")
            .path(file.absolutePath.replace('\\', '/').let { path -> if (path.startsWith('/')) path else "/$path" })
            .build()
            .takeIf { item.id == storedItemId && file.isFile }

        override suspend fun downloadToLocalStorage(item: ReadableItem): Uri? = storedDocumentUri(item)

        override suspend fun storedDocumentItemIds(items: List<ReadableItem>): Set<String> =
            items.filter { item -> item.id == storedItemId && file.isFile }.mapTo(mutableSetOf(), ReadableItem::id)

        override suspend fun deleteStoredDocument(item: ReadableItem): Boolean = false
    }

    private fun hostLibArchiveLoads(): Boolean = try {
        Archive.versionNumber() > 0
    } catch (_: LinkageError) {
        false
    }

    private fun resource(name: String): File =
        File(checkNotNull(javaClass.classLoader?.getResource("comic-archives/$name")).toURI())

    private companion object {
        val PAGE_ORDER = listOf("Vol 1/page 1.png", "Vol 1/page 2.png", "Vol 1/page 10.png")
    }
}
