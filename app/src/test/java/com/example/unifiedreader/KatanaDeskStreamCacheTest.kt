package com.example.unifiedreader

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class KatanaDeskStreamCacheTest {
    private val directory: File = Files.createTempDirectory("katana-desk-stream").toFile()
    private val book = ByteArray(100) { index -> index.toByte() }
    private val fetches = mutableListOf<LongRange>()

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    @Test
    fun `a read across a block edge takes both blocks, in one request`() = runBlocking {
        val reader = reader(KatanaDeskFileCache(directory, maxBytes = 1_000))

        val bytes = reader.read(offset = 10, size = 12)

        assertArrayEquals(book.copyOfRange(10, 22), bytes)
        assertEquals(listOf(0L..31L), fetches)
        assertEquals(32L, reader.fetchedBytes)
    }

    @Test
    fun `the last block is as short as the file, and a read past the end stops there`() = runBlocking {
        val cache = KatanaDeskFileCache(directory, maxBytes = 1_000)
        val reader = reader(cache)

        val bytes = reader.read(offset = 90, size = 50)

        assertArrayEquals(book.copyOfRange(90, 100), bytes)
        // Blocks 5 (80..95) and 6, which holds the last four bytes only.
        assertEquals(listOf(80L..99L), fetches)
        assertEquals(20L, cache.keptBytes())
        assertArrayEquals(ByteArray(0), reader.read(offset = 100, size = 8))
        assertEquals(1, fetches.size)
    }

    @Test
    fun `only the blocks not kept are asked for, and a block kept on the disk outlives the reader`() = runBlocking {
        val cache = KatanaDeskFileCache(directory, maxBytes = 1_000)
        reader(cache).read(offset = 0, size = 4)
        assertEquals(listOf(0L..15L), fetches)

        val again = reader(cache)
        assertArrayEquals(book.copyOfRange(0, 64), again.read(offset = 0, size = 64))
        assertEquals(listOf(0L..15L, 16L..63L), fetches)

        // A cache opened again (the app started again) still has them.
        val reopened = reader(KatanaDeskFileCache(directory, maxBytes = 1_000))
        assertArrayEquals(book.copyOfRange(5, 60), reopened.read(offset = 5, size = 55))
        assertEquals(2, fetches.size)
    }

    @Test
    fun `blocks side by side come in requests of at most the reader's run`() = runBlocking {
        val reader = reader(KatanaDeskFileCache(directory, maxBytes = 1_000), maxBlocksPerFetch = 2)

        assertArrayEquals(book, reader.read(offset = 0, size = 100))

        assertEquals(listOf(0L..31L, 32L..63L, 64L..95L, 96L..99L), fetches)
    }

    @Test
    fun `the least recently used files go first, and what is kept fits`() {
        val cache = KatanaDeskFileCache(directory, maxBytes = 48)
        cache.write("a", ByteArray(16) { 1 })
        cache.write("b", ByteArray(16) { 2 })
        cache.write("c", ByteArray(16) { 3 })
        assertArrayEquals(ByteArray(16) { 1 }, cache.read("a"))

        cache.write("d", ByteArray(16) { 4 })

        assertNull(cache.read("b"))
        assertFalse(File(directory, "b").exists())
        assertTrue(cache.contains("a") && cache.contains("c") && cache.contains("d"))
        assertEquals(48L, cache.keptBytes())
    }

    @Test
    fun `a file bigger than the whole cache isn't kept, and a file gone from the disk is a miss`() {
        val cache = KatanaDeskFileCache(directory, maxBytes = 48)
        cache.write("big", ByteArray(64))
        assertFalse(cache.contains("big"))

        cache.write("kept", ByteArray(16) { 7 })
        File(directory, "kept").delete()

        assertNull(cache.read("kept"))
        assertEquals(0L, cache.keptBytes())
    }

    @Test
    fun `a short answer is an IOException, and nothing of it is kept`() = runBlocking {
        val cache = KatanaDeskFileCache(directory, maxBytes = 1_000)
        val reader = KatanaDeskRangeReader(
            key = "desk:7:v1",
            fileLength = book.size.toLong(),
            cache = cache,
            fetch = { from, toInclusive -> book.copyOfRange(from.toInt(), toInclusive.toInt()) },
            blockSize = 16,
        )

        try {
            reader.read(offset = 0, size = 20)
            fail("A short answer was taken as the block.")
        } catch (expected: IOException) {
            // The reader says the desk didn't send it all.
        }
        assertEquals(0L, cache.keptBytes())
    }

    @Test
    fun `runs split where indexes stop being side by side, and at the longest run`() {
        assertEquals(listOf(1L..2L, 3L..3L, 5L..6L, 9L..9L), listOf(1L, 2L, 3L, 5L, 6L, 9L).runs(maxLength = 2))
        assertEquals(emptyList<LongRange>(), emptyList<Long>().runs(maxLength = 4))
    }

    private fun reader(
        cache: KatanaDeskFileCache,
        maxBlocksPerFetch: Int = 16,
    ) = KatanaDeskRangeReader(
        key = "desk:7:v1",
        fileLength = book.size.toLong(),
        cache = cache,
        fetch = { from, toInclusive ->
            fetches += from..toInclusive
            book.copyOfRange(from.toInt(), toInclusive.toInt() + 1)
        },
        blockSize = 16,
        maxBlocksPerFetch = maxBlocksPerFetch,
        // Nothing held in memory: every read here goes to the disk or the desk.
        heldBlocks = 0,
    )
}
