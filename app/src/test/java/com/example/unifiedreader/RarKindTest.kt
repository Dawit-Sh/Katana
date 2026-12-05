package com.example.unifiedreader

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class RarKindTest {
    // The first 24 bytes of "Vagabond v05.cbr" (a RAR 5 comic of 191 PNG pages, not solid).
    private val vagabondHead = bytes(
        "52 61 72 21 1a 07 01 00 47 88 bc 25 10 01 05 0c 00 0b 01 01 ea 81 f6 a3",
    )

    @Test
    fun `a RAR 5 comic is RAR 5, and says when it is solid`() {
        assertEquals(RarKind.Rar5, rarKindOf(vagabondHead))
        // the same main header with the archive's solid flag (0x04) set
        assertEquals(RarKind.Rar5Solid, rarKindOf(vagabondHead.copyOf().also { it[16] = 0x04 }))
        assertEquals(RarKind.Rar5, resource("rar5.cbr").rarKind())
        assertEquals(RarKind.Rar5Solid, resource("rar5-solid.cbr").rarKind())
    }

    @Test
    fun `a RAR 4 comic is RAR 4, and anything else isn't a RAR`() {
        assertEquals(RarKind.Rar4, resource("rar4-solid.rar").rarKind())
        assertEquals(RarKind.Unknown, rarKindOf(bytes("50 4b 03 04 14 00 00 00")))
        assertEquals(RarKind.Unknown, rarKindOf(ByteArray(64)))
        assertEquals(RarKind.Unknown, rarKindOf(ByteArray(0)))
    }

    @Test
    fun `a RAR 5 head cut short or with encrypted headers is plain RAR 5`() {
        assertEquals(RarKind.Rar5, rarKindOf(vagabondHead.copyOf(14)))
        // header type 4: the archive's headers are encrypted, so the main header can't be read
        assertEquals(RarKind.Rar5, rarKindOf(bytes("52 61 72 21 1a 07 01 00 00 00 00 00 21 04 00 00")))
    }

    private fun resource(name: String): File =
        File(checkNotNull(javaClass.classLoader?.getResource("comic-archives/$name")).toURI())

    private fun bytes(hex: String): ByteArray =
        hex.split(' ').map { it.toInt(16).toByte() }.toByteArray()
}
