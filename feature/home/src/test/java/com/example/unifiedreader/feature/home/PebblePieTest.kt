package com.example.unifiedreader.feature.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.random.Random

class PebblePieTest {
    // The board's own pebbleGeom, run in node on these eased shares (scratchpad/pebjs/peb.js, 5 Dec): where its cuts
    // land and each piece's area and centroid. The port has to land on the same numbers.
    @Test
    fun `the port lands where the board's script does`() {
        val shares = PebblePie.easedAreas(listOf(72.1, 17.1, 9.5, 1.3))
        assertEquals(0.5908039531754944, shares[0], 1e-12)
        val cut = pebbleGeom(shares)
        assertEquals(217.80251328140804, cut.aA, 1e-6)
        assertEquals(307.49921795724634, cut.aC, 1e-6)
        assertEquals(58.81870787233687, cut.hC, 1e-6)
        val areas = doubleArrayOf(17536.496642086873, 5751.874710594954, 3030.2143137554804, 2544.035088382175)
        val centroids = listOf(
            126.69451779787201 to 121.9116391382777,
            30.74598066715347 to 111.53890833892217,
            62.01361728515664 to 35.52268459418181,
            132.64408360132776 to 24.63164756412569,
        )
        cut.pieces.forEachIndexed { i, piece ->
            assertEquals("area $i", areas[i], piece.area, 1e-6)
            assertEquals("centroid x $i", centroids[i].first, piece.centroid.x, 1e-6)
            assertEquals("centroid y $i", centroids[i].second, piece.centroid.y, 1e-6)
        }
    }

    @Test
    fun `the plain retry lands where the board's does too`() {
        val shares = PebblePie.easedAreas(listOf(25.0, 25.0, 25.0, 25.0))
        val cut = pebbleGeom(shares, calibration = DoubleArray(3), base = PebbleReference.copy(capL = null))
        assertEquals(248.48910930267826, cut.aA, 1e-6)
        assertEquals(348.9914013186383, cut.aC, 1e-6)
        assertEquals(-24.74123775447339, cut.hC, 1e-6)
        val areas = doubleArrayOf(7128.799517096251, 7203.4758600858395, 7154.509755113054, 6790.505136534557)
        cut.pieces.forEachIndexed { i, piece -> assertEquals("area $i", areas[i], piece.area, 1e-6) }
    }

    @Test
    fun `the board's own pie draws as the pebble`() {
        val layout = layoutOf(72.1, 17.1, 9.5, 1.3)
        assertEquals(PebbleMode.Pebble, layout.mode)
        assertSound(layout)
    }

    @Test
    fun `even shares leave a piece empty in the pebble, so the plain one takes over`() {
        // The board's script, run on four equal shares, cuts the third piece away entirely (area 0).
        assertEquals(0.0, pebbleGeom(PebblePie.easedAreas(List(4) { 25.0 })).pieces[2].area, 1e-9)
        val layout = layoutOf(25.0, 25.0, 25.0, 25.0)
        assertEquals(PebbleMode.PebblePlain, layout.mode)
        assertSound(layout)
    }

    @Test
    fun `a pie one kind fills stays sound`() {
        assertSound(layoutOf(95.0, 3.0, 1.5, 0.5))
    }

    @Test
    fun `one to three kinds are rounded wedges`() {
        listOf(listOf(100.0), listOf(80.0, 20.0), listOf(50.0, 50.0), listOf(60.0, 30.0, 10.0), listOf(98.0, 1.0, 1.0)).forEach { shares ->
            val layout = layoutOf(*shares.toDoubleArray())
            assertEquals(shares.toString(), PebbleMode.Wedges, layout.mode)
            assertEquals(shares.size, layout.pieces.size)
            assertSound(layout)
        }
    }

    @Test
    fun `wedges stand in when both pebbles fail`() {
        // Every share set the pebble can't cut must still come out as a sound pie: these are the wedges' own checks.
        listOf(doubleArrayOf(0.25, 0.25, 0.25, 0.25), doubleArrayOf(0.7, 0.1, 0.1, 0.1), doubleArrayOf(0.4, 0.3, 0.2, 0.1)).forEach { areas ->
            val shapes = PebblePie.wedges(areas)
            assertTrue(areas.toList().toString(), PebblePie.isSound(shapes))
        }
    }

    @Test
    fun `no two pieces come closer than the gap, for many share sets`() {
        val random = Random(20261205)
        val sets = mutableListOf(
            listOf(72.1, 17.1, 9.5, 1.3),
            listOf(25.0, 25.0, 25.0, 25.0),
            listOf(95.0, 3.0, 1.5, 0.5),
            listOf(40.0, 30.0, 20.0, 10.0),
            listOf(99.7, 0.1, 0.1, 0.1),
            listOf(34.0, 33.0, 33.0, 0.001),
        )
        repeat(120) {
            val n = 1 + random.nextInt(7)
            sets += List(n) { random.nextDouble().let { v -> v * v * v * 1000 + 0.01 } }
        }
        val modes = mutableMapOf<PebbleMode, Int>()
        sets.forEach { values ->
            val layout = layoutOf(*values.toDoubleArray())
            modes[layout.mode] = (modes[layout.mode] ?: 0) + 1
            assertSound(layout, values.toString())
        }
        // The pebble draws most of them; the fallbacks are there for the rest.
        assertTrue(modes.toString(), (modes[PebbleMode.Pebble] ?: 0) > 0)
    }

    @Test
    fun `kinds fold into the top three and Other, biggest first, with their real shares`() {
        val slices = PebblePie.slices(
            listOf(
                HomeFormatShare("PDF", 306, 690_000_000),
                HomeFormatShare("CBZ", 206, 48_230_000_000),
                HomeFormatShare("EPUB", 24873, 6_350_000_000),
                HomeFormatShare("CBR", 35, 11_470_000_000),
                HomeFormatShare("DjVu", 7, 190_000_000),
                HomeFormatShare("MOBI", 1, 1_000_000),
                HomeFormatShare("TXT", 3, 0),
            ),
        )
        assertEquals(listOf("CBZ", "CBR", "EPUB", "Other"), slices.map(PebbleSlice::name))
        assertEquals(72.0, slices[0].share * 100, 0.5)
        assertEquals(1.3, slices[3].share * 100, 0.1)
        assertEquals("314 others: PDF 306, DjVu 7, MOBI 1", slices[3].detail)
        assertEquals(1.0, slices.sumOf(PebbleSlice::share), 1e-9)
    }

    @Test
    fun `eased areas keep the smallest piece visible`() {
        val areas = PebblePie.easedAreas(listOf(0.95, 0.03, 0.015, 0.005))
        assertEquals(1.0, areas.sum(), 1e-12)
        assertTrue(areas.drop(1).all { it > 0.09 })
    }

    private fun layoutOf(vararg values: Double): PebblePieLayout {
        val total = values.sum()
        val slices = values.mapIndexed { i, v -> PebbleSlice("K$i", v / total, v.toLong(), 1, "") }.sortedByDescending { it.share }
        return requireNotNull(PebblePie.layout(slices))
    }

    private fun assertSound(layout: PebblePieLayout, what: String = layout.mode.name) {
        val shapes = layout.pieces.map(PebblePiece::shape)
        val disk = PI * PEBBLE_RADIUS * PEBBLE_RADIUS
        shapes.forEach { shape ->
            assertTrue("$what: a piece is empty", shape.outline.size >= 3 && shape.area > disk * 0.01)
            assertTrue("$what: a piece leaves the disk", shape.outline.all { (it - PebbleCentre).length <= PEBBLE_RADIUS + 1e-6 })
        }
        for (i in shapes.indices) {
            for (j in i + 1 until shapes.size) {
                val gap = PebblePie.closest(shapes[i].outline, shapes[j].outline)
                assertTrue("$what: pieces $i and $j are $gap apart", gap >= PEBBLE_GAP - 0.05)
                assertTrue("$what: piece $i is inside $j", !PebblePie.inside(shapes[i].outline[0], shapes[j].outline))
                assertTrue("$what: piece $j is inside $i", !PebblePie.inside(shapes[j].outline[0], shapes[i].outline))
            }
        }
        shapes.zipWithNext().forEach { (a, b) -> assertTrue("$what: areas out of order", a.area >= b.area - disk * 0.01) }
    }
}
