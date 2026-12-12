package com.example.unifiedreader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KatanaDeskWordsTest {
    private fun word(text: String, sentence: String = "It was cold.", at: Long = 10L, book: String = "7") =
        KatanaDeskWord(word = text, deskBookId = book, sentence = sentence, note = null, createdAt = at, updatedAt = at)

    @Test
    fun newWordsGoAcrossBothWays() {
        val plan = planKatanaDeskWords(here = listOf(word("frost")), desk = listOf(word("ember")), base = emptyMap())

        assertEquals(listOf("frost"), plan.send.map { it.word })
        assertEquals(listOf("ember"), plan.take.map { it.word })
        assertEquals(setOf("ember|7"), plan.base.keys)
    }

    @Test
    fun aWordTheDeskDidNotTakeIsNeverRemovedHere() {
        val first = planKatanaDeskWords(here = listOf(word("frost")), desk = emptyList(), base = emptyMap())
        val next = planKatanaDeskWords(here = listOf(word("frost")), desk = emptyList(), base = first.base)

        assertTrue(next.removeHere.isEmpty())
        assertEquals(listOf("frost"), next.send.map { it.word })
    }

    @Test
    fun theSameWordInTheSameBookIsNeverDoubled() {
        val plan = planKatanaDeskWords(here = listOf(word("Frost")), desk = listOf(word("frost")), base = emptyMap())

        assertTrue(plan.send.isEmpty() && plan.take.isEmpty())
        assertEquals(setOf("frost|7"), plan.base.keys)
    }

    @Test
    fun aWordInAnotherBookIsAnotherWord() {
        val plan = planKatanaDeskWords(here = listOf(word("frost")), desk = listOf(word("frost", book = "8")), base = emptyMap())

        assertEquals(1, plan.send.size)
        assertEquals(1, plan.take.size)
    }

    @Test
    fun aDeskWordInABookThatIsNotHereIsNeverRemovedThere() {
        // The Prince is on the PC only: its words can't be saved here, so sync after sync they're left alone
        val prince = word("Romagna", book = "40")
        val first = planKatanaDeskWords(here = emptyList(), desk = listOf(prince), base = emptyMap(), booksHere = setOf("7"))
        val next = planKatanaDeskWords(here = emptyList(), desk = listOf(prince), base = first.base, booksHere = setOf("7"))

        assertTrue(first.take.isEmpty() && first.base.isEmpty())
        assertTrue(next.removeThere.isEmpty() && next.take.isEmpty())
    }

    @Test
    fun aBaseLeftByTheOldSyncNoLongerRemovesThem() {
        // what the old sync left behind: the words in the base, never saved here
        val prince = word("Romagna", book = "40")
        val plan = planKatanaDeskWords(here = emptyList(), desk = listOf(prince), base = mapOf(prince.key to prince.look), booksHere = setOf("7"))

        assertTrue(plan.removeThere.isEmpty())
        assertTrue(plan.base.isEmpty())
    }

    @Test
    fun onceTheBookIsHereItsDeskWordsComeAcross() {
        val prince = word("Romagna", book = "40")
        val plan = planKatanaDeskWords(here = emptyList(), desk = listOf(prince), base = emptyMap(), booksHere = setOf("7", "40"))

        assertEquals(listOf("Romagna"), plan.take.map { it.word })
        assertTrue(plan.removeThere.isEmpty())
    }

    @Test
    fun aRemovalCarriesAcross() {
        val before = word("frost")
        val base = mapOf(before.key to before.look, word("ember").key to word("ember").look)

        // frost removed here, ember removed on the desk
        val plan = planKatanaDeskWords(here = listOf(word("ember")), desk = listOf(before), base = base)

        assertEquals(listOf("frost"), plan.removeThere.map { it.word })
        assertEquals(listOf("ember"), plan.removeHere.map { it.word })
        assertTrue(plan.base.isEmpty())
    }

    @Test
    fun theSideThatChangedItWins() {
        val before = word("frost")
        val base = mapOf(before.key to before.look)

        val fromDesk = planKatanaDeskWords(listOf(before), listOf(word("frost", "Changed on the PC.", at = 5L)), base)
        val fromHere = planKatanaDeskWords(listOf(word("frost", "Changed here.", at = 5L)), listOf(before.copy(updatedAt = 99L)), base)

        assertEquals("Changed on the PC.", fromDesk.take.single().sentence)
        assertEquals("Changed here.", fromHere.send.single().sentence)
    }

    @Test
    fun whenBothChangedTheNewerWins() {
        val plan = planKatanaDeskWords(
            here = listOf(word("frost", "Older.", at = 10L)),
            desk = listOf(word("frost", "Newer.", at = 20L)),
            base = mapOf(word("frost").key to word("frost").look),
        )

        assertEquals("Newer.", plan.take.single().sentence)
        assertEquals("Newer.\u0001", plan.base.getValue("frost|7"))
    }

    @Test
    fun aBaseLeftBy13RemovesNothingOnTheDesk() {
        // 1.3 put the desk's word in a book it didn't have into the base without saving it; that book is here now.
        val repressed = word("repressed", book = "18")
        val base = usableKatanaDeskWordBase(mapOf(repressed.key to repressed.look), booksLastTime = null)

        val plan = planKatanaDeskWords(here = emptyList(), desk = listOf(repressed), base = base, booksHere = setOf("18"))

        assertTrue(plan.removeThere.isEmpty())
        assertEquals(listOf("repressed"), plan.take.map { it.word })
    }

    @Test
    fun aBookJustComeInStartsWithNothingKnown() {
        val kept = word("frost")
        val newcomer = word("repressed", book = "18")
        val stored = mapOf(kept.key to kept.look, newcomer.key to newcomer.look)

        val base = usableKatanaDeskWordBase(stored, booksLastTime = setOf("7"))
        val plan = planKatanaDeskWords(here = listOf(kept), desk = listOf(kept, newcomer), base = base, booksHere = setOf("7", "18"))

        assertEquals(setOf(kept.key), base.keys)
        assertTrue(plan.removeThere.isEmpty() && plan.removeHere.isEmpty())
        assertEquals(listOf("repressed"), plan.take.map { it.word })
    }

    @Test
    fun aRemovalStillCarriesAcrossForABookBothHadLastTime() {
        val frost = word("frost")
        val base = usableKatanaDeskWordBase(mapOf(frost.key to frost.look), booksLastTime = setOf("7"))

        val plan = planKatanaDeskWords(here = emptyList(), desk = listOf(frost), base = base, booksHere = setOf("7"))

        assertEquals(listOf("frost"), plan.removeThere.map { it.word })
    }
}
