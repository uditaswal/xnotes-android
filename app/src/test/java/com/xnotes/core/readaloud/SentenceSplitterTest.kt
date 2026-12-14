package com.xnotes.core.readaloud

import org.junit.Assert.assertEquals
import org.junit.Test

class SentenceSplitterTest {
    private fun split(text: String, max: Int = SentenceSplitter.MAX_LEN) =
        SentenceSplitter.split(text, max).map { text.substring(it.start, it.end) }

    @Test fun plainSentencesSplitAtStopsQuestionsAndExclamations() {
        assertEquals(listOf("It rained.", "Did it stop?", "Yes!"), split("It rained. Did it stop? Yes!"))
    }

    @Test fun anAbbreviationDoesNotEndASentence() {
        assertEquals(listOf("Smith v. Jones was decided in 1990."), split("Smith v. Jones was decided in 1990."))
        assertEquals(listOf("See Case No. 5 for the order.", "It is final."), split("See Case No. 5 for the order. It is final."))
        assertEquals(listOf("Mr. Lee and Dr. Kim agreed."), split("Mr. Lee and Dr. Kim agreed."))
    }

    @Test fun aCitationStaysInOneSentence() {
        val text = "The rule is in Brown v. Board, 347 U.S. 483 (1954). It was followed in 9 F.3d 100 (9th Cir. 2001). Done."
        assertEquals(
            listOf(
                "The rule is in Brown v. Board, 347 U.S. 483 (1954).",
                "It was followed in 9 F.3d 100 (9th Cir. 2001).",
                "Done.",
            ),
            split(text),
        )
    }

    @Test fun initialsAndDottedFormsKeepGoing() {
        assertEquals(listOf("J. R. Smith signed it."), split("J. R. Smith signed it."))
        assertEquals(listOf("Use e.g. a pen, i.e. not a pencil."), split("Use e.g. a pen, i.e. not a pencil."))
    }

    @Test fun aStopBeforeALowerCaseWordIsNotTheEnd() {
        assertEquals(listOf("It cost approx. five dollars."), split("It cost approx. five dollars."))
        assertEquals(listOf("The sum is 3.5 units."), split("The sum is 3.5 units."))
    }

    @Test fun closingQuotesAndBracketsStayWithTheirSentence() {
        assertEquals(listOf("He said \"stop.\"", "Then he left."), split("He said \"stop.\" Then he left."))
        assertEquals(listOf("(It was late.)", "We went home."), split("(It was late.) We went home."))
    }

    @Test fun lineBreaksEndASentence() {
        assertEquals(listOf("First line", "Second line"), split("First line\nSecond line"))
    }

    @Test fun blankTextHasNoSentences() {
        assertEquals(emptyList<String>(), split("   \n  "))
        assertEquals(emptyList<String>(), split(""))
    }

    @Test fun aVeryLongSentenceIsCutAtACommaBeforeTheLimit() {
        val text = "alpha beta gamma, delta epsilon zeta eta theta iota, kappa lambda mu nu xi omicron pi rho sigma tau."
        val parts = split(text, 40)
        assertEquals(text, parts.joinToString(" "))
        for (p in parts) assert(p.length <= 40) { p }
    }

    @Test fun spansTileTheTextWithNoSpaceAtTheEnds() {
        val text = "  One.  Two two.   Three?  "
        val spans = SentenceSplitter.split(text)
        assertEquals(listOf("One.", "Two two.", "Three?"), spans.map { text.substring(it.start, it.end) })
    }
}
