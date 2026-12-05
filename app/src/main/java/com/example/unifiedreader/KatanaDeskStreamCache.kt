package com.example.unifiedreader

import com.example.unifiedreader.feature.reader.core.StreamedBookBytes
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Files kept in [directory] up to [maxBytes] all told, the least recently used going first: the blocks of books read
 * by range and the pages of books read a page at a time. A file is written whole under a temporary name, then renamed,
 * so a break never leaves half of one; one gone from the disk (Android clears caches) is simply not kept any more.
 */
internal class KatanaDeskFileCache(
    private val directory: File,
    private val maxBytes: Long,
) {
    private val lock = Any()
    private val sizes = LinkedHashMap<String, Long>(16, 0.75f, true)
    private var totalBytes = 0L
    private var loaded = false

    /** The file kept as [name], or null. */
    fun read(name: String): ByteArray? {
        val file = File(directory, name)
        synchronized(lock) {
            load()
            if (sizes[name] == null) return null
        }
        val bytes = try {
            file.readBytes()
        } catch (_: IOException) {
            null
        }
        synchronized(lock) {
            if (bytes == null || bytes.size.toLong() != sizes[name]) {
                sizes.remove(name)?.let { size -> totalBytes -= size }
                return null
            }
        }
        // The file's time keeps its place in line after the app starts again.
        file.setLastModified(System.currentTimeMillis())
        return bytes
    }

    /** Keeps [bytes] as [name], letting the least recently used files go until all of them fit. */
    fun write(name: String, bytes: ByteArray) {
        if (bytes.size > maxBytes) return
        val file = File(directory, name)
        val temporary = File(directory, "$name$TEMPORARY_SUFFIX")
        try {
            directory.mkdirs()
            temporary.writeBytes(bytes)
            if (!temporary.renameTo(file)) {
                file.delete()
                if (!temporary.renameTo(file)) throw IOException("Couldn't keep $name.")
            }
        } catch (_: IOException) {
            temporary.delete()
            return
        }
        val evicted = mutableListOf<String>()
        synchronized(lock) {
            load()
            sizes.remove(name)?.let { size -> totalBytes -= size }
            sizes[name] = bytes.size.toLong()
            totalBytes += bytes.size
            // By entry: a look-up in an access-ordered map moves it, under the iterator's feet.
            val entries = sizes.entries.iterator()
            while (totalBytes > maxBytes && entries.hasNext()) {
                val eldest = entries.next()
                if (eldest.key == name) continue
                totalBytes -= eldest.value
                entries.remove()
                evicted += eldest.key
            }
        }
        evicted.forEach { eldest -> File(directory, eldest).delete() }
    }

    /** What is kept now, in bytes. */
    fun keptBytes(): Long = synchronized(lock) {
        load()
        totalBytes
    }

    /** Whether [name] is kept. */
    fun contains(name: String): Boolean = synchronized(lock) {
        load()
        sizes.containsKey(name)
    }

    // The files already on the disk, oldest first, the first time the cache is used.
    private fun load() {
        if (loaded) return
        loaded = true
        directory.listFiles().orEmpty()
            .filter { file -> file.isFile }
            .onEach { file -> if (file.name.endsWith(TEMPORARY_SUFFIX)) file.delete() }
            .filterNot { file -> file.name.endsWith(TEMPORARY_SUFFIX) }
            .sortedBy(File::lastModified)
            .forEach { file ->
                sizes[file.name] = file.length()
                totalBytes += file.length()
            }
    }

    private companion object {
        const val TEMPORARY_SUFFIX = ".part"
    }
}

/** Bytes [from] to [toInclusive] of a book as the server sends them: all of them, or an IOException. */
internal fun interface KatanaDeskRangeFetch {
    suspend fun fetch(from: Long, toInclusive: Long): ByteArray
}

/**
 * One book's bytes ([fileLength] of them) read by range through [cache], in blocks of [blockSize]: a read asks the server
 * only for the blocks not kept yet, the ones side by side in one request (at most [maxBlocksPerFetch]), and the last
 * block is as short as the file's end makes it. The few blocks read last stay in memory too, since a reader asks for
 * a few kilobytes at a time. One read at a time, so two never fetch the same block.
 */
internal class KatanaDeskRangeReader(
    private val key: String,
    val fileLength: Long,
    private val cache: KatanaDeskFileCache,
    private val fetch: KatanaDeskRangeFetch,
    private val blockSize: Int = KATANA_DESK_STREAM_BLOCK_SIZE,
    private val maxBlocksPerFetch: Int = MAX_BLOCKS_PER_FETCH,
    private val heldBlocks: Int = HELD_BLOCKS,
) : StreamedBookBytes {
    private val mutex = Mutex()
    private val keyName = katanaDeskCacheName(key)
    private val held = object : LinkedHashMap<Long, ByteArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>): Boolean = size > heldBlocks
    }

    /** Bytes fetched from the server so far. */
    @Volatile
    var fetchedBytes: Long = 0L
        private set

    override suspend fun length(): Long = fileLength

    override suspend fun read(offset: Long, size: Int): ByteArray {
        require(offset >= 0 && size >= 0) { "A read starts at 0 or after and has a size." }
        val end = minOf(fileLength, offset + size)
        if (offset >= end) return ByteArray(0)
        val first = offset / blockSize
        val last = (end - 1) / blockSize
        val result = ByteArray((end - offset).toInt())
        mutex.withLock {
            val blocks = blocks(first..last)
            for (index in first..last) {
                val block = blocks.getValue(index)
                val blockStart = index * blockSize
                val from = maxOf(offset, blockStart)
                val to = minOf(end, blockStart + block.size)
                System.arraycopy(block, (from - blockStart).toInt(), result, (from - offset).toInt(), (to - from).toInt())
            }
        }
        return result
    }

    private suspend fun blocks(indexes: LongRange): Map<Long, ByteArray> {
        val found = HashMap<Long, ByteArray>()
        val missing = mutableListOf<Long>()
        for (index in indexes) {
            val block = held[index] ?: withContext(Dispatchers.IO) { cache.read(blockName(index)) }
                ?.takeIf { it.size == blockLength(index) }
            if (block != null) {
                found[index] = block
                held[index] = block
            } else {
                missing += index
            }
        }
        for (run in missing.runs(maxBlocksPerFetch)) {
            val from = run.first * blockSize
            val toInclusive = minOf(fileLength, (run.last + 1) * blockSize) - 1
            val bytes = fetch.fetch(from, toInclusive)
            if (bytes.size.toLong() != toInclusive - from + 1) {
                throw IOException("Katana Desk sent ${bytes.size} bytes of ${toInclusive - from + 1}.")
            }
            fetchedBytes += bytes.size
            for (index in run) {
                val start = ((index - run.first) * blockSize).toInt()
                val block = bytes.copyOfRange(start, start + blockLength(index))
                found[index] = block
                held[index] = block
                withContext(Dispatchers.IO) { cache.write(blockName(index), block) }
            }
        }
        return found
    }

    private fun blockLength(index: Long): Int = (minOf(fileLength, (index + 1) * blockSize) - index * blockSize).toInt()

    private fun blockName(index: Long): String = "$keyName-$blockSize-$index"

    private companion object {
        /** 4 MB a request at most: a big picture comes in a few, and a slow network still answers each in time. */
        const val MAX_BLOCKS_PER_FETCH = 16

        /** 2 MB of the last blocks read stay in memory. */
        const val HELD_BLOCKS = 8
    }
}

/** The runs of indexes side by side in [this] (sorted), none longer than [maxLength]. */
internal fun List<Long>.runs(maxLength: Int): List<LongRange> {
    val runs = mutableListOf<LongRange>()
    var start = -1L
    var previous = -1L
    for (index in this) {
        if (start >= 0 && index == previous + 1 && index - start < maxLength) {
            previous = index
            continue
        }
        if (start >= 0) runs += start..previous
        start = index
        previous = index
    }
    if (start >= 0) runs += start..previous
    return runs
}

/** A file name for [key] (a book and its version): short, and the same each time. */
internal fun katanaDeskCacheName(key: String): String =
    MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { byte -> "%02x".format(byte) }.take(20)

/** The block a streamed book is read in: 256 KB. */
internal const val KATANA_DESK_STREAM_BLOCK_SIZE = 256 * 1024
