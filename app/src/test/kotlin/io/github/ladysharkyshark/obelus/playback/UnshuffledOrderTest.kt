package io.github.ladysharkyshark.obelus.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class UnshuffledOrderTest {
    private fun unshuffle(queue: String, current: Int, original: String): String {
        val ids = queue.map { "$it" }
        return unshuffledOrder(ids, current, original.map { "$it" }).joinToString("") { ids[it] }
    }

    @Test fun restoresTheOriginalOrder() = assertEquals("abcd", unshuffle("cadb", 0, "abcd"))

    @Test fun leavesOutRemovedSongs() = assertEquals("acd", unshuffle("cad", 0, "abcd"))

    @Test fun playsAddedSongsNext() = assertEquals("abxcd", unshuffle("bxadc", 0, "abcd"))

    @Test
    fun startsWithTheCurrentSongIfItWasAdded() = assertEquals("xyabc", unshuffle("caxby", 2, "abc"))

    @Test fun keepsRepeatedSongs() = assertEquals("aab", unshuffle("aba", 2, "aab"))
}
