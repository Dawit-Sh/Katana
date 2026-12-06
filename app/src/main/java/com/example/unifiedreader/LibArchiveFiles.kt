package com.example.unifiedreader

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry

/**
 * An archive's files, read through libarchive (me.zhanghai.android.libarchive, libarchive 3.8.1) by the archive's path,
 * with the formats [supportFormats] turns on in each archive it opens.
 */
internal class LibArchiveFiles(
    private val supportFormats: (archive: Long) -> Unit,
) {
    /** The archive's files (not its folders), in archive order. */
    fun entries(file: File): List<String> = buildList {
        forEachFile(file) { name -> add(name); true }
    }

    /**
     * [entryName]'s bytes, read where it lies (libarchive passes over the files before it); null when the archive has
     * no such file.
     */
    fun entryBytes(file: File, entryName: String): ByteArray? {
        val wanted = entryName.archiveEntryKey()
        var bytes: ByteArray? = null
        forEachFile(file) { name ->
            if (name.archiveEntryKey() == wanted) {
                bytes = readEntry(this)
                false
            } else {
                true
            }
        }
        return bytes
    }

    /** Every file of the archive, in archive order, each written to the stream [output] gives for its name. */
    fun extractAll(file: File, output: (entryName: String) -> OutputStream) {
        forEachFile(file) { name ->
            output(name).use { stream -> copyEntry(this, stream) }
            true
        }
    }

    /** Opens [file] and hands each file's name to [visit] (its data unread) until it says stop or the files end. */
    private inline fun forEachFile(
        file: File,
        visit: OpenEntry.(name: String) -> Boolean,
    ) {
        val archive = Archive.readNew()
        try {
            supportFormats(archive)
            Archive.readOpenFileName(archive, file.path.toByteArray(Charsets.UTF_8), OPEN_BLOCK_BYTES)
            var going = true
            while (going) {
                val entry = Archive.readNextHeader(archive)
                going = entry != 0L && (fileNameOf(entry)?.let { name -> OpenEntry(archive, entry).visit(name) } ?: true)
            }
        } finally {
            try {
                Archive.readFree(archive)
            } catch (_: Exception) {
                // freeing never fails in practice; it mustn't hide the error that got here
            }
        }
    }

    /** [entry]'s path in the archive; null for a folder, or a file with no name. */
    private fun fileNameOf(entry: Long): String? {
        if (ArchiveEntry.filetype(entry) == ArchiveEntry.AE_IFDIR) return null
        val name = ArchiveEntry.pathnameUtf8(entry) ?: ArchiveEntry.pathname(entry)?.toString(Charsets.UTF_8)
        return name?.takeUnless { path -> path.endsWith('/') }
    }

    /** The file [entry] of the open [archive], whose data can be read once. */
    private class OpenEntry(val archive: Long, val entry: Long)

    private fun readEntry(open: OpenEntry): ByteArray {
        if (!ArchiveEntry.sizeIsSet(open.entry)) {
            return ByteArrayOutputStream().also { output -> copyEntry(open, output) }.toByteArray()
        }
        val size = ArchiveEntry.size(open.entry)
        require(size in 0..MAX_ENTRY_BYTES) { "A $size-byte file is too big for a page." }
        val bytes = ByteArray(size.toInt())
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining()) {
            val before = buffer.position()
            Archive.readData(open.archive, buffer)
            if (buffer.position() == before) break
        }
        check(!buffer.hasRemaining()) { "The archive ended ${buffer.remaining()} bytes into a $size-byte file." }
        // Reading on to the file's end is what has libarchive check it (its CRC, or BLAKE2 for RAR 5).
        val past = ByteBuffer.allocate(1)
        Archive.readData(open.archive, past)
        check(past.position() == 0) { "A file holds more than its $size bytes." }
        return bytes
    }

    private fun copyEntry(open: OpenEntry, output: OutputStream) {
        val chunk = ByteArray(COPY_BUFFER_BYTES)
        val buffer = ByteBuffer.wrap(chunk)
        while (true) {
            buffer.clear()
            Archive.readData(open.archive, buffer)
            val read = buffer.position()
            if (read == 0) return
            output.write(chunk, 0, read)
        }
    }
}

/** 7-Zip archives (CB7), whatever coders they use (LZMA, LZMA2, PPMd, BCJ...), solid or not. */
internal val SevenZipFiles = LibArchiveFiles { archive -> Archive.readSupportFormat7zip(archive) }

/** tar archives (CBT): ustar, pax, GNU and the old v7 ones. */
internal val TarFiles = LibArchiveFiles { archive -> Archive.readSupportFormatTar(archive) }

private const val OPEN_BLOCK_BYTES = 128L * 1024L
private const val COPY_BUFFER_BYTES = 64 * 1024
private const val MAX_ENTRY_BYTES = Int.MAX_VALUE - 8L
