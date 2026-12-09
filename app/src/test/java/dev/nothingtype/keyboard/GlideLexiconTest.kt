package dev.nothingtype.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlideLexiconTest {
    private val keys = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").flatMapIndexed { row, letters ->
        letters.mapIndexed { column, char -> char to GlidePoint(column + row / 3f, row.toFloat()) }
    }.toMap()

    @Test fun shapeSelectsWordAndAcceptsRepeatedLetters() {
        val lexicon = GlideLexicon(listOf("hero", "halo", "hello", "helos", "world"))
        val points = "helo".map(keys::getValue)
        assertEquals("hello", lexicon.decode(points, keys).first())
    }

    @Test fun accentedWordsCanUseTheirBaseKeys() {
        val lexicon = GlideLexicon(listOf("café", "cape", "case"))
        val points = "cafe".map(keys::getValue)
        assertEquals("café", lexicon.decode(points, keys).first())
    }

    @Test fun shortOrUnrelatedTracesAreIgnored() {
        val lexicon = GlideLexicon(listOf("hello"))
        assertTrue(lexicon.decode(listOf(keys.getValue('h')), keys).isEmpty())
        assertTrue(lexicon.decode("qwx".map(keys::getValue), keys).isEmpty())
    }
}
