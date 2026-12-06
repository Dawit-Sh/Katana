package com.example.unifiedreader

import com.example.unifiedreader.core.model.moveReplacing
import com.example.unifiedreader.core.model.runSuspendCatching
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.unifiedreader.core.model.FormatType
import com.example.unifiedreader.core.model.sha256Hex
import com.example.unifiedreader.feature.reader.core.MissingPart
import com.example.unifiedreader.feature.reader.core.unfinishedDownloadPart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.ZipFile
import kotlin.concurrent.withLock

internal interface ComicArchiveCodec {
    val format: FormatType

    fun matchesFileName(fileName: String): Boolean

    suspend fun listEntries(
        context: Context,
        uri: Uri,
    ): List<String>

    suspend fun readEntryBytes(
        context: Context,
        uri: Uri,
        entryName: String,
    ): ByteArray?

    suspend fun listImageEntries(
        context: Context,
        uri: Uri,
    ): List<String> = listEntries(
        context = context,
        uri = uri,
    ).filter(String::isImageEntryName).sortedWith(NaturalPageOrderComparator)

    suspend fun decodePageImage(
        context: Context,
        uri: Uri,
        entryName: String,
    ): ImageBitmap? = readEntryBytes(
        context = context,
        uri = uri,
        entryName = entryName,
    )?.let { bytes ->
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }
}

internal object ZipComicArchiveCodec : ComicArchiveCodec {
    override val format: FormatType = FormatType.CBZ

    override fun matchesFileName(fileName: String): Boolean = fileName.endsWith(".cbz", ignoreCase = true)

    override suspend fun listEntries(
        context: Context,
        uri: Uri,
    ): List<String> = runSuspendCatching {
        withContext(Dispatchers.IO) {
            val archiveFile = context.ensureReadableArchiveFile(
                uri = uri,
                cacheDirectoryName = ZIP_ARCHIVE_CACHE_DIRECTORY,
                suffix = if (matchesFileName(uri.toString())) "cbz" else "archive",
            )
            // An unfinished download whose start never came still has its directory (at the end): its files are
            // listed, but none of them can be read. It has no pages, and the reader says why.
            if (archiveFile.unfinishedDownloadPart() == MissingPart.Start) return@withContext emptyList()
            ZipFile(archiveFile).use { zipFile ->
                buildList {
                    val entries = zipFile.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (!entry.isDirectory) {
                            add(entry.name)
                        }
                    }
                }
            }
        }
    }.getOrDefault(emptyList())

    override suspend fun readEntryBytes(
        context: Context,
        uri: Uri,
        entryName: String,
    ): ByteArray? = runSuspendCatching {
        withContext(Dispatchers.IO) {
            val archiveFile = context.ensureReadableArchiveFile(
                uri = uri,
                cacheDirectoryName = ZIP_ARCHIVE_CACHE_DIRECTORY,
                suffix = if (matchesFileName(uri.toString())) "cbz" else "archive",
            )
            ZipFile(archiveFile).use { zipFile ->
                val entry = zipFile.getEntry(entryName)
                    ?.takeUnless { it.isDirectory }
                    ?: return@withContext null
                zipFile.getInputStream(entry).use { input ->
                    input.readBytes()
                }
            }
        }
    }.getOrNull()

    fun clearLocalArchiveCache(
        context: Context,
    ) {
        context.clearArchiveCache(ZIP_ARCHIVE_CACHE_DIRECTORY)
    }
}

/**
 * CBR: a RAR archive, read by [readersFor] its kind. libarchive reads RAR 5 (junrar can't); junrar stays first for
 * RAR 4, which it reads in full where libarchive can't (solid archives, RAR 1.5/2.0). When the first reader fails,
 * the other tries. A solid archive's files are extracted once and read from there ([solidArchiveEntryBytes]).
 */
internal class RarComicArchiveCodec(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val libArchive: RarArchiveReader = LibArchiveRarReader,
) : ComicArchiveCodec {
    override val format: FormatType = FormatType.CBR

    override fun matchesFileName(fileName: String): Boolean = fileName.endsWith(".cbr", ignoreCase = true)

    override suspend fun listEntries(
        context: Context,
        uri: Uri,
    ): List<String> = runSuspendCatching {
        withContext(ioDispatcher) {
            val archiveFile = ensureLocalArchiveFile(uri)
            firstThatReads(readersFor(archiveFile.rarKind())) { reader -> reader.entries(archiveFile) }
        }
    }.getOrDefault(emptyList())

    override suspend fun readEntryBytes(
        context: Context,
        uri: Uri,
        entryName: String,
    ): ByteArray? = runSuspendCatching {
        withContext(ioDispatcher) {
            val archiveFile = ensureLocalArchiveFile(uri)
            firstThatReads(readersFor(archiveFile.rarKind())) { reader ->
                reader.entryBytes(archiveFile, entryName) { name, extractAll ->
                    solidArchiveEntryBytes(
                        extractionDirectory = solidExtractionDirectory(archiveFile, reader),
                        entryName = name,
                        extractAll = extractAll,
                    )
                } ?: throw NoSuchElementException("No $entryName in the archive.")
            }
        }
    }.getOrNull()

    private fun readersFor(kind: RarKind): List<RarArchiveReader> = when (kind) {
        RarKind.Rar5, RarKind.Rar5Solid -> listOf(libArchive, JunrarRarReader)
        RarKind.Rar4, RarKind.Unknown -> listOf(JunrarRarReader, libArchive)
    }

    private suspend fun ensureLocalArchiveFile(
        uri: Uri,
    ): File = context.ensureReadableArchiveFile(
        uri = uri,
        cacheDirectoryName = RAR_ARCHIVE_CACHE_DIRECTORY,
        suffix = if (matchesFileName(uri.toString())) "cbr" else "archive",
    )

    // Keyed by the archive file, its size and modification time (a replaced file re-extracts), and the reader.
    private fun solidExtractionDirectory(
        archiveFile: File,
        reader: RarArchiveReader,
    ): File = File(
        File(context.cacheDir, RAR_SOLID_EXTRACTION_CACHE_DIRECTORY),
        "${archiveFile.absolutePath}:${archiveFile.length()}:${archiveFile.lastModified()}:${reader.javaClass.simpleName}"
            .sha256Hex(),
    )

    companion object {
        fun clearLocalArchiveCache(
            context: Context,
        ) {
            context.clearArchiveCache(RAR_ARCHIVE_CACHE_DIRECTORY)
            context.clearArchiveCache(RAR_SOLID_EXTRACTION_CACHE_DIRECTORY)
        }
    }
}

/**
 * CB7 (a 7-Zip archive) or CBT (a tar archive), read through libarchive, the [format] alone (a tar named .cb7 is the
 * CBT codec's, which [comicArchiveFormatOf] finds first). 7-Zip packs its files as one stream unless told not to
 * (solid), so a page decodes only after every file before it, and the archive's headers (packed themselves, at its
 * end) don't say cheaply whether it is: a CB7's first page read extracts the whole archive once, in order, and every
 * page comes from there ([solidArchiveEntryBytes]). A tar file keeps its files as they are, so a CBT's pages are read
 * where they lie.
 */
internal class LibArchiveComicArchiveCodec(
    private val context: Context,
    override val format: FormatType,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ComicArchiveCodec {
    init {
        require(format == FormatType.CB7 || format == FormatType.CBT) { "libarchive reads CB7 and CBT here, not $format." }
    }

    private val files: LibArchiveFiles = if (format == FormatType.CB7) SevenZipFiles else TarFiles

    // .cb7 and .7z, .cbt and .tar
    private val fileNameEndings = if (format == FormatType.CB7) listOf(".cb7", ".7z") else listOf(".cbt", ".tar")

    override fun matchesFileName(fileName: String): Boolean =
        fileNameEndings.any { ending -> fileName.endsWith(ending, ignoreCase = true) }

    override suspend fun listEntries(
        context: Context,
        uri: Uri,
    ): List<String> = runSuspendCatching {
        withContext(ioDispatcher) {
            files.entries(ensureLocalArchiveFile(uri))
        }
    }.getOrDefault(emptyList())

    override suspend fun readEntryBytes(
        context: Context,
        uri: Uri,
        entryName: String,
    ): ByteArray? = runSuspendCatching {
        withContext(ioDispatcher) {
            val archiveFile = ensureLocalArchiveFile(uri)
            if (format == FormatType.CB7) {
                solidArchiveEntryBytes(
                    extractionDirectory = solidExtractionDirectory(archiveFile),
                    entryName = entryName,
                    extractAll = { output -> files.extractAll(archiveFile, output) },
                )
            } else {
                files.entryBytes(archiveFile, entryName)
            }
        }
    }.getOrNull()

    // A content Uri's archive is copied here first (libarchive reads by path); both codecs share the copy.
    private suspend fun ensureLocalArchiveFile(
        uri: Uri,
    ): File = context.ensureReadableArchiveFile(
        uri = uri,
        cacheDirectoryName = LIBARCHIVE_ARCHIVE_CACHE_DIRECTORY,
        suffix = if (matchesFileName(uri.toString())) format.name.lowercase() else "archive",
    )

    // Keyed by the archive file, its size and modification time: a replaced file extracts again.
    private fun solidExtractionDirectory(
        archiveFile: File,
    ): File = File(
        File(context.cacheDir, SEVEN_ZIP_EXTRACTION_CACHE_DIRECTORY),
        "${archiveFile.absolutePath}:${archiveFile.length()}:${archiveFile.lastModified()}".sha256Hex(),
    )

    companion object {
        fun clearLocalArchiveCache(
            context: Context,
        ) {
            context.clearArchiveCache(LIBARCHIVE_ARCHIVE_CACHE_DIRECTORY)
            context.clearArchiveCache(SEVEN_ZIP_EXTRACTION_CACHE_DIRECTORY)
        }
    }
}

/**
 * [read] with each of [readers] in turn until one gives an answer. A reader that throws (an archive it can't read,
 * or libarchive's native library missing on this device) hands over to the next; when none can, the first one's
 * error is thrown.
 */
internal fun <T> firstThatReads(
    readers: List<RarArchiveReader>,
    read: (RarArchiveReader) -> T,
): T {
    var firstError: Throwable? = null
    for (reader in readers) {
        try {
            return read(reader)
        } catch (error: CancellationException) {
            throw error
        } catch (@Suppress("TooGenericExceptionCaught") error: Throwable) {
            // junrar's and libarchive's own errors, I/O errors, and UnsatisfiedLinkError for a missing native library
            if (firstError == null) firstError = error
        }
    }
    throw checkNotNull(firstError) { "No RAR reader." }
}

/**
 * Solid RAR and 7-Zip archives compress their files as one stream, so a file decodes only after every file
 * before it, through the same open archive; extracting one page from a freshly opened one fails its
 * CRC check (junrar), or decodes every file before it on each read (libarchive). The first read of a
 * solid file extracts the whole archive once, in order, into [extractionDirectory] ([extractAll]
 * hands each file's name and gets the stream to write it to); later reads, in any order, come from
 * there, by the name as [archiveEntryKey] compares it. Only the most recent extractions are kept.
 */
internal fun solidArchiveEntryBytes(
    extractionDirectory: File,
    entryName: String,
    extractAll: (output: (entryName: String) -> java.io.OutputStream) -> Unit,
): ByteArray? {
    val cacheRoot = extractionDirectory.parentFile ?: return null
    return archiveCacheLockFor(cacheRoot).withLock {
        val completeMarker = File(extractionDirectory, SOLID_EXTRACTION_COMPLETE_MARKER)
        if (!completeMarker.exists()) {
            extractionDirectory.deleteRecursively()
            extractionDirectory.mkdirs()
            extractAll { name -> File(extractionDirectory, name.archiveEntryKey().sha256Hex()).outputStream().buffered() }
            completeMarker.createNewFile()
            cacheRoot.listFiles { file -> file.isDirectory && file != extractionDirectory }
                ?.sortedByDescending(File::lastModified)
                ?.drop(KEPT_SOLID_EXTRACTIONS - 1)
                ?.forEach(File::deleteRecursively)
        }
        extractionDirectory.setLastModified(System.currentTimeMillis())
        File(extractionDirectory, entryName.archiveEntryKey().sha256Hex()).takeIf(File::isFile)?.readBytes()
    }
}

private val archiveCacheLocks = ConcurrentHashMap<String, ReentrantLock>()

private suspend fun Context.ensureReadableArchiveFile(
    uri: Uri,
    cacheDirectoryName: String,
    suffix: String,
): File = withContext(Dispatchers.IO) {
    uri.directFileOrNull()?.let { file -> return@withContext file }
    val cacheDirectory = File(cacheDir, cacheDirectoryName).apply {
        mkdirs()
    }
    val localFile = File(
        cacheDirectory,
        "${uri.archiveCacheKey()}.$suffix",
    )
    val signatureFile = File(cacheDirectory, "${localFile.name}.sig")
    val currentSignature = contentResolver.queryArchiveSignature(uri)
    if (!shouldRefreshArchiveCache(
            localFile = localFile,
            signatureFile = signatureFile,
            currentSignature = currentSignature,
            nowEpochMillis = System.currentTimeMillis(),
        )
    ) {
        return@withContext localFile
    }

    archiveCacheLockFor(cacheDirectory).withLock {
        val lockedCurrentSignature = contentResolver.queryArchiveSignature(uri)
        if (!shouldRefreshArchiveCache(
                localFile = localFile,
                signatureFile = signatureFile,
                currentSignature = lockedCurrentSignature,
                nowEpochMillis = System.currentTimeMillis(),
            )
        ) {
            return@withLock localFile
        }

        refreshArchiveCacheFile(
            uri = uri,
            localFile = localFile,
            signatureFile = signatureFile,
            currentSignature = lockedCurrentSignature,
        )
        localFile
    }
}

private fun Context.clearArchiveCache(
    cacheDirectoryName: String,
) {
    val cacheDirectory = File(cacheDir, cacheDirectoryName)
    archiveCacheLockFor(cacheDirectory).withLock {
        cacheDirectory.deleteRecursively()
    }
}

private fun archiveCacheLockFor(
    cacheDirectory: File,
): ReentrantLock = archiveCacheLocks.computeIfAbsent(cacheDirectory.absolutePath) {
    ReentrantLock()
}

private fun shouldRefreshArchiveCache(
    localFile: File,
    signatureFile: File,
    currentSignature: String,
    nowEpochMillis: Long,
): Boolean {
    val cachedSignature = signatureFile.takeIf(File::exists)
        ?.let { file -> runCatching { file.readText() }.getOrNull() }
    return shouldRefreshArchiveCache(
        localFileExists = localFile.exists(),
        localFileLength = localFile.length(),
        currentSignature = currentSignature,
        cachedSignature = cachedSignature,
        localFileLastModified = localFile.lastModified(),
        nowEpochMillis = nowEpochMillis,
    )
}

private fun Context.refreshArchiveCacheFile(
    uri: Uri,
    localFile: File,
    signatureFile: File,
    currentSignature: String,
) {
    val cacheDirectory = localFile.parentFile ?: return
    var tempFile: File? = null
    try {
        val refreshedFile = File.createTempFile("${localFile.name}.", ".tmp", cacheDirectory)
        tempFile = refreshedFile
        val refreshed = contentResolver.openInputStream(uri)?.use { input ->
            refreshedFile.outputStream().use { output ->
                input.copyTo(output)
            }
            refreshedFile.length() > 0L
        } ?: false
        if (!refreshed) {
            return
        }
        refreshedFile.moveReplacing(localFile)
        runCatching {
            signatureFile.writeTextAtomically(currentSignature)
        }
    } catch (exception: Exception) {
        if (exception is CancellationException) throw exception
        if (localFile.hasReadableContent()) return
        throw exception
    } finally {
        tempFile?.delete()
    }
}

private fun Uri.directFileOrNull(): File? {
    if (scheme != "file") return null
    return path
        ?.let(::File)
        ?.takeIf(File::isFile)
}

private fun Uri.archiveCacheKey(): String = toString().sha256Hex()

private fun File.hasReadableContent(): Boolean = exists() && length() > 0L

private fun File.writeTextAtomically(
    text: String,
) {
    val targetDirectory = parentFile ?: return writeText(text)
    targetDirectory.mkdirs()
    val tempFile = File.createTempFile("$name.", ".tmp", targetDirectory)
    try {
        tempFile.writeText(text)
        tempFile.moveReplacing(this)
    } finally {
        tempFile.delete()
    }
}

private fun shouldRefreshArchiveCache(
    localFileExists: Boolean,
    localFileLength: Long,
    currentSignature: String,
    cachedSignature: String?,
    localFileLastModified: Long,
    nowEpochMillis: Long,
): Boolean {
    val unknownSignatureExpired = currentSignature == UNKNOWN_ARCHIVE_SIGNATURE &&
        (!localFileExists || nowEpochMillis - localFileLastModified >= UNKNOWN_SIGNATURE_CACHE_TTL_MS)
    return !localFileExists ||
        localFileLength == 0L ||
        unknownSignatureExpired ||
        currentSignature != cachedSignature
}

private const val UNKNOWN_SIGNATURE_CACHE_TTL_MS = 60_000L
private const val ZIP_ARCHIVE_CACHE_DIRECTORY = "comic-zip-archives"
private const val RAR_ARCHIVE_CACHE_DIRECTORY = "comic-archives"
private const val RAR_SOLID_EXTRACTION_CACHE_DIRECTORY = "comic-archives-solid"
private const val LIBARCHIVE_ARCHIVE_CACHE_DIRECTORY = "comic-libarchive-archives"
private const val SEVEN_ZIP_EXTRACTION_CACHE_DIRECTORY = "comic-archives-7z"
private const val SOLID_EXTRACTION_COMPLETE_MARKER = ".complete"
private const val KEPT_SOLID_EXTRACTIONS = 2

@VisibleForTesting(otherwise = VisibleForTesting.NONE)
internal object ComicArchiveCodecsTestAccess {
    fun zipArchiveCacheDirectory(
        context: Context,
    ): File = File(context.cacheDir, ZIP_ARCHIVE_CACHE_DIRECTORY)

    fun shouldRefreshArchiveCache(
        localFileExists: Boolean,
        localFileLength: Long,
        currentSignature: String,
        cachedSignature: String?,
        localFileLastModified: Long,
        nowEpochMillis: Long,
    ): Boolean = com.example.unifiedreader.shouldRefreshArchiveCache(
        localFileExists = localFileExists,
        localFileLength = localFileLength,
        currentSignature = currentSignature,
        cachedSignature = cachedSignature,
        localFileLastModified = localFileLastModified,
        nowEpochMillis = nowEpochMillis,
    )
}
