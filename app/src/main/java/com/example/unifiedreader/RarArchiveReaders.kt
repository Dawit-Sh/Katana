package com.example.unifiedreader

import com.github.junrar.Archive as JunrarArchive
import com.github.junrar.rarfile.FileHeader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import me.zhanghai.android.libarchive.Archive

/** What a RAR file's first bytes say it is. */
internal enum class RarKind {
    /** RAR 1.5 to 4.x ("Rar!" 1A 07 00). */
    Rar4,

    /** RAR 5 ("Rar!" 1A 07 01 00), its files compressed one by one. */
    Rar5,

    /** RAR 5 compressed as one stream: a file decodes only after every file before it. */
    Rar5Solid,

    /** Not a RAR at its start (a ZIP named .cbr, a self-extracting RAR, a damaged file). */
    Unknown,
}

/**
 * Reads [head], a RAR file's first bytes (64 are plenty): its signature, and for RAR 5 the main archive header's
 * solid flag. Signature (8 bytes), then the header: CRC32 (4), size, type (1 = main), flags, [extra area size],
 * [data size], archive flags (0x04 = solid), each a variable-length integer.
 */
internal fun rarKindOf(head: ByteArray): RarKind = when {
    head.startsWith(RAR4_SIGNATURE) -> RarKind.Rar4
    !head.startsWith(RAR5_SIGNATURE) -> RarKind.Unknown
    (rar5ArchiveFlags(head) ?: 0L) and RAR5_ARCHIVE_SOLID != 0L -> RarKind.Rar5Solid
    else -> RarKind.Rar5
}

/** A RAR 5 file's archive flags, from its main header; null when the headers are encrypted, cut short or elsewhere. */
private fun rar5ArchiveFlags(head: ByteArray): Long? {
    val reader = VintReader(head, RAR5_SIGNATURE.size + CRC32_BYTES)
    val headerSize = reader.next()
    val headerType = reader.next()
    val headerFlags = reader.next()
    if (headerSize == null || headerType != RAR5_MAIN_HEADER || headerFlags == null) return null
    val extraSkipped = headerFlags and RAR5_HEADER_HAS_EXTRA == 0L || reader.next() != null
    val dataSkipped = headerFlags and RAR5_HEADER_HAS_DATA == 0L || reader.next() != null
    return if (extraSkipped && dataSkipped) reader.next() else null
}

internal fun File.rarKind(): RarKind = inputStream().use { input ->
    val head = ByteArray(RAR_HEAD_BYTES)
    var read = 0
    while (read < head.size) {
        val n = input.read(head, read, head.size - read)
        if (n < 0) break
        read += n
    }
    rarKindOf(head.copyOf(read))
}

/** RAR 5's variable-length integers: 7 bits a byte, low bits first, the top bit set on every byte but the last. */
private class VintReader(private val bytes: ByteArray, private var position: Int) {
    fun next(): Long? {
        var value = 0L
        var shift = 0
        while (position < bytes.size && shift < Long.SIZE_BITS) {
            val byte = bytes[position++].toInt() and BYTE_MASK
            value = value or ((byte and VINT_VALUE_MASK).toLong() shl shift)
            if (byte and VINT_MORE_BYTES == 0) return value
            shift += VINT_VALUE_BITS
        }
        return null
    }
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
    size >= prefix.size && prefix.indices.all { index -> this[index] == prefix[index] }

/** One way of reading a RAR comic's files. */
internal interface RarArchiveReader {
    /** The archive's files (not its folders), in archive order. */
    fun entries(file: File): List<String>

    /**
     * [entryName]'s bytes; null when the archive has no such file. A solid archive's go through [solid], which
     * extracts the whole archive once and reads the file from there.
     */
    fun entryBytes(file: File, entryName: String, solid: SolidExtraction): ByteArray?
}

/** Reads [entryName] from the archive's one-time extraction; [extractAll] writes every file to the stream it's given. */
internal fun interface SolidExtraction {
    fun bytesOf(entryName: String, extractAll: (output: (entryName: String) -> OutputStream) -> Unit): ByteArray?
}

/**
 * Entry names as they are compared: junrar keeps a RAR 4 name's backslashes, libarchive turns them into slashes, and
 * imported comics keep the names they were first listed with.
 */
internal fun String.archiveEntryKey(): String = replace('\\', '/')

/**
 * libarchive (me.zhanghai.android.libarchive, libarchive 3.8.1): RAR 5, solid or not, and RAR 4 as long as it isn't
 * solid or older than RAR 2.9. It reads the file by path, seeking past the files it doesn't need ([LibArchiveFiles]).
 */
internal object LibArchiveRarReader : RarArchiveReader {
    private val files = LibArchiveFiles { archive ->
        Archive.readSupportFormatRar(archive)
        Archive.readSupportFormatRar5(archive)
    }

    override fun entries(file: File): List<String> = files.entries(file)

    override fun entryBytes(file: File, entryName: String, solid: SolidExtraction): ByteArray? {
        if (file.rarKind() == RarKind.Rar5Solid) {
            return solid.bytesOf(entryName) { output -> extractAll(file, output) }
        }
        return files.entryBytes(file, entryName)
    }

    /** Every file of the archive, in archive order, each written to the stream [output] gives for its name. */
    fun extractAll(file: File, output: (entryName: String) -> OutputStream) = files.extractAll(file, output)
}

/** junrar 7.5: RAR 1.5 to 4.x, solid or not; it can't read RAR 5. */
internal object JunrarRarReader : RarArchiveReader {
    override fun entries(file: File): List<String> = JunrarArchive(file).use { archive ->
        archive.fileHeaders.filterNot(FileHeader::isDirectory).map(::nameOf)
    }

    override fun entryBytes(file: File, entryName: String, solid: SolidExtraction): ByteArray? =
        JunrarArchive(file).use { archive ->
            val wanted = entryName.archiveEntryKey()
            val header = archive.fileHeaders.firstOrNull { header ->
                !header.isDirectory && nameOf(header).archiveEntryKey() == wanted
            } ?: return null
            // A solid file continues the stream of the files before it, through this same archive.
            if (header.isSolid) {
                return solid.bytesOf(entryName) { output ->
                    archive.fileHeaders.filterNot(FileHeader::isDirectory).forEach { fileHeader ->
                        output(nameOf(fileHeader)).use { stream -> archive.extractFile(fileHeader, stream) }
                    }
                }
            }
            ByteArrayOutputStream().use { output ->
                archive.extractFile(header, output)
                output.toByteArray()
            }
        }

    private fun nameOf(header: FileHeader): String = header.fileName?.takeIf { it.isNotBlank() }
        ?: header.fileNameString
}

private val RAR4_SIGNATURE = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)
private val RAR5_SIGNATURE = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
private const val CRC32_BYTES = 4
private const val BYTE_MASK = 0xFF
private const val VINT_VALUE_BITS = 7
private const val VINT_VALUE_MASK = 0x7F
private const val VINT_MORE_BYTES = 0x80
private const val RAR5_MAIN_HEADER = 1L
private const val RAR5_HEADER_HAS_EXTRA = 0x01L
private const val RAR5_HEADER_HAS_DATA = 0x02L
private const val RAR5_ARCHIVE_SOLID = 0x04L
private const val RAR_HEAD_BYTES = 64
