package com.example.unifiedreader

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KatanaDeskWordsBodyTest {
    @Test
    fun theBodyTellsTheDeskItsRemovalsCanBeTrusted() {
        val body = JSONObject(katanaDeskWordsBody(send = emptyList(), removed = emptyList()))

        assertEquals(2, body.getInt("protocol"))
        assertEquals(0, body.getJSONArray("words").length())
        assertEquals(0, body.getJSONArray("removed").length())
    }
}
