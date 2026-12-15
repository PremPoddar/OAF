package com.prempoddar.oaf.ui.viewers

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TextSpeakerTest {
    @Test fun blankTextHasNoChunks() {
        assertThat(speechChunks("")).isEmpty()
        assertThat(speechChunks(" \n\t ")).isEmpty()
    }

    @Test fun shortTextIsOneNormalizedChunk() {
        assertThat(speechChunks("  Hello\n\nworld.  ")).containsExactly("Hello world.")
    }

    @Test fun longTextPrefersSentenceBoundaries() {
        val text = "First sentence. Second sentence! Third sentence? Fourth."
        val chunks = speechChunks(text, maxChars = 34)
        assertThat(chunks).containsExactly("First sentence. Second sentence!", "Third sentence? Fourth.").inOrder()
        assertThat(chunks.all { it.length <= 34 }).isTrue()
    }

    @Test fun longTextFallsBackToWordBoundaries() {
        val text = "one two three four five six seven eight nine"
        val chunks = speechChunks(text, maxChars = 18)
        assertThat(chunks).containsExactly("one two three four", "five six seven", "eight nine").inOrder()
        assertThat(chunks.all { it.length <= 18 }).isTrue()
    }

    @Test fun unbrokenTextIsHardSplit() {
        val chunks = speechChunks("abcdefghij", maxChars = 4)
        assertThat(chunks).containsExactly("abcd", "efgh", "ij").inOrder()
        assertThat(chunks.joinToString("")).isEqualTo("abcdefghij")
    }

    @Test fun everyChunkStaysWithinTheLimit() {
        val text = (1..200).joinToString(" ") { "word$it." }
        val chunks = speechChunks(text, maxChars = 25)
        assertThat(chunks).isNotEmpty()
        assertThat(chunks.all { it.length <= 25 }).isTrue()
        assertThat(chunks.joinToString(" ")).isEqualTo(text)
    }
}
