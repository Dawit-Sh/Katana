package com.example.unifiedreader.feature.home

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's short lines and small rules: the book's progress, where it was read last, the badge, the axis, the shelf. */
class HomeLinesTest {
    private val names = listOf("samsung SM-A155F", "Galaxy A15")

    @Test
    fun `the book's line gives its page when the pages are known, else only the percent`() {
        assertEquals("60% · p. 120 of 200", progressLine(0.6, 120, 200))
        assertEquals("60%", progressLine(0.6, null, 200))
        assertEquals("60%", progressLine(0.6, 120, null))
        assertEquals("60%", progressLine(0.6, 0, 0))
    }

    @Test
    fun `the badge takes the first name that has a letter, else none`() {
        assertEquals("A", homeInitial("alex", "NZXT"))
        assertEquals("N", homeInitial(null, "NZXT"))
        assertEquals("N", homeInitial("", "nzxt"))
        assertEquals("X", homeInitial(" _x", null))
        assertEquals("", homeInitial(null, null))
        assertEquals("", homeInitial("", " "))
    }

    @Test
    fun `a device's name loses its maker, a name of one word stays`() {
        assertEquals("SM-A155F", shortDeviceName("samsung SM-A155F"))
        assertEquals("Pixel 8", shortDeviceName("Google Pixel 8"))
        assertEquals("Galaxy A15", shortDeviceName("Galaxy A15"))
        assertEquals("samsung", shortDeviceName("samsung"))
        assertEquals("NZXT", shortDeviceName(" NZXT "))
    }

    @Test
    fun `a book read last on this phone says this phone, by either of its names`() {
        assertEquals("this device", deviceWhere("samsung SM-A155F", names))
        assertEquals("this device", deviceWhere("SAMSUNG sm-a155f", names))
        assertEquals("this device", deviceWhere("Galaxy A15", names))
        assertEquals("this device", deviceWhere("", emptyList()))
        assertEquals("this device", deviceWhere(LocalHomeDashboard.THIS_PHONE, emptyList()))
        assertEquals("your PC", deviceWhere("pc", names))
        assertEquals("Pixel 8", deviceWhere("Google Pixel 8", names))
    }

    @Test
    fun `the device line comes with its age first, then without it`() {
        val now = 1_000_000_000L
        assertEquals(
            listOf("Last read on your PC · 14 min ago", "Last read on your PC"),
            deviceLines("pc", now - 14 * 60_000L, now, names),
        )
        assertEquals(listOf("Last read on this device"), deviceLines("samsung SM-A155F", null, now, names))
    }

    @Test
    fun `this phone goes by the desk's name and its own, never the stand-in`() {
        val model = HomeUiModel(dashboard = null, source = HomeSource.Phone, phoneName = "samsung SM-A155F", deviceModel = "Galaxy A15")
        assertEquals(names, model.thisPhoneNames)
        assertEquals(emptyList<String>(), HomeUiModel(dashboard = null, source = HomeSource.Phone).thisPhoneNames)
    }

    @Test
    fun `the devices sheet finds this phone by its pairing or its names, never a PC`() {
        fun device(id: String, name: String, isPc: Boolean = false) =
            HomeDevice(id, name, isPc, lastSeenAtEpochMillis = null, online = false)
        assertTrue(isThisPhone(device("old", "samsung SM-A155F"), "me", names))
        assertTrue(isThisPhone(device("me", "Renamed"), "me", names))
        assertFalse(isThisPhone(device("b", "Google Pixel 8"), "me", names))
        assertFalse(isThisPhone(device("me", "samsung SM-A155F", isPc = true), "me", names))
        assertFalse(isThisPhone(device("", "Galaxy A15"), "", emptyList()))
    }

    @Test
    fun `the axis centres its labels on their places and keeps them inside the bar`() {
        assertEquals(listOf(0, 85, 180), axisStarts(listOf(20, 30, 20), listOf(0f, 0.5f, 1f), 200))
        assertTrue(axisFits(listOf(0, 85, 180), listOf(20, 30, 20), 10))
        // Labels closer than the gap don't fit: the bar shows fewer of them.
        assertFalse(axisFits(listOf(0, 25), listOf(20, 30), 10))
        assertTrue(axisFits(listOf(0, 30), listOf(20, 30), 10))
        // Between the bar's rounded ends: 8 in from each side.
        assertEquals(listOf(3, 85, 187), axisStarts(listOf(10, 30, 10), listOf(0f, 0.5f, 1f), 200, inset = 8))
    }

    @Test
    fun `the sittings bar runs to 2 am, or on to the hour after the latest sitting`() {
        val utc = java.time.ZoneOffset.UTC
        fun at(hour: Int, minute: Int) = java.time.LocalDate.of(2026, 12, 6).atTime(hour, minute).toInstant(utc).toEpochMilli()
        fun sitting(from: Long, to: Long) = HomeSitting(from, to, onPc = false, bookId = "b")
        assertEquals(1200, barEndMinutes(emptyList(), utc))
        assertEquals(1200, barEndMinutes(listOf(sitting(at(9, 0), at(10, 30)), sitting(at(1, 42), at(1, 46))), utc))
        // 02:05-02:15 is past 2 am: the bar goes on to 3 am, so none is pinned at the edge.
        assertEquals(1260, barEndMinutes(listOf(sitting(at(0, 22), at(0, 24)), sitting(at(2, 14), at(2, 15))), utc))
        assertEquals(1440, barEndMinutes(listOf(sitting(at(5, 50), at(6, 20))), utc))
    }

    @Test
    fun `the axis names every four hours and the bar's end, or three hours on a narrow bar`() {
        assertEquals(listOf("6 am", "10 am", "2 pm", "6 pm", "10 pm", "2 am"), axisMarks(1200, narrow = false).map { it.first })
        assertEquals(listOf("6 am", "4 pm", "2 am"), axisMarks(1200, narrow = true).map { it.first })
        // To 3 am: 2 am would crowd the end, so it is left out.
        assertEquals(listOf("6 am", "10 am", "2 pm", "6 pm", "10 pm", "3 am"), axisMarks(1260, narrow = false).map { it.first })
        assertEquals(1f, axisMarks(1260, narrow = false).last().second)
        assertEquals("12 pm", barHour(360))
        assertEquals("12 am", barHour(1080))
    }

    @Test
    fun `light pie pieces take white words on the deep ones and dark on the pale ones, like the board`() {
        val ink = Color(0xFF111111)
        val light = homePalette(HomeColour.Lime, dark = false).pieText
        assertEquals(listOf(Color.White, Color.White, ink, ink), light)
        val dark = homePalette(HomeColour.Lime, dark = true).pieText
        assertEquals(listOf(ink, ink, Color.White, Color.White), dark)
    }

    @Test
    fun `words on the accent take whichever of ink and ground reads better`() {
        HomeColour.entries.forEach { colour ->
            listOf(true, false).forEach { dark ->
                val p = homePalette(colour, dark)
                val best = maxOf(contrastRatio(p.ink, p.accent), contrastRatio(p.bg, p.accent))
                assertEquals("$colour dark=$dark", best, contrastRatio(p.onAccent, p.accent), 0.0001f)
            }
        }
        // Light Lime's green: dark words at 7.6:1, not the near-white ground at about 2:1.
        val light = homePalette(HomeColour.Lime, dark = false)
        assertEquals(light.ink, light.onAccent)
        assertTrue(contrastRatio(light.onAccent, light.accent) >= 4.5f)
        assertEquals(homePalette(HomeColour.Lime, dark = true).bg, homePalette(HomeColour.Lime, dark = true).onAccent)
    }

    @Test
    fun `the pages shelf counts a book for every 300 pages and none for none`() {
        assertEquals(0L, booksOfPages(0))
        assertEquals(0L, booksOfPages(-5))
        assertEquals(1L, booksOfPages(1))
        assertEquals(1L, booksOfPages(449))
        assertEquals(2L, booksOfPages(450))
        assertEquals(4L, booksOfPages(1200))
        assertEquals("none yet", pagesWords(0))
        assertEquals("≈ 1 book", pagesWords(1))
        assertEquals("≈ 4 books", pagesWords(4))
    }

    @Test
    fun `the pie's folders line keeps a long folder's drive and own name, short ones whole`() {
        assertEquals("D:\\Books", shortFolders("D:\\Books"))
        assertEquals(
            "D:\\Books + C:\\…\\library",
            shortFolders("D:\\Books + C:\\Users\\Someone\\Documents\\Reading\\more books\\library"),
        )
        assertEquals("/home/…/books", shortFolders("/home/someone/Documents/books"))
        assertEquals("", shortFolders(""))
    }
}
