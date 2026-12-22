package io.github.ladysharkyshark.obelus.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MoveTogetherTest {
    private fun move(after: String, moving: String, dragged: Char) =
        moveTogether("abcdefg".toList(), after.toList(), moving.toSet(), dragged).joinToString("")

    @Test
    fun movesOne() {
        assertEquals("acdbefg", move("acdbefg", "b", 'b'))
        assertEquals("gabcdef", move("gabcdef", "g", 'g'))
    }

    @Test
    fun gathersTheOthersInTheirOrder() {
        // f was dragged to just after a.
        assertEquals("abdfceg", move("afbcdeg", "bdf", 'f'))
        // b was dragged to the end.
        assertEquals("acegbdf", move("acdefgb", "bdf", 'b'))
    }

    @Test
    fun movesEverything() {
        assertEquals("abcdefg", move("bcadefg", "abcdefg", 'a'))
    }
}
