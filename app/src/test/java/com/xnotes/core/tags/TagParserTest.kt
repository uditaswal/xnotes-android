package com.xnotes.core.tags

import com.xnotes.core.md.MarkdownSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TagParserTest {
    private fun tags(text: String) = TagParser.inText(text).map { it.name }

    @Test fun findsPlainAndNestedTags() {
        assertEquals(listOf("client-a", "court/high"), tags("Call #client-a about #court/high today."))
    }

    @Test fun skipsIndentedCodeBlocks() {
        assertEquals(listOf("real"), tags("Intro #real\n\n    #include <stdio.h>\n\tx = 1 #define\n"))
    }

    @Test fun indentedListContinuationsStillHoldTags() {
        assertEquals(listOf("a", "b"), tags("- item #a\n\n    more about #b\n"))
    }

    @Test fun anIndentedLineInsideAParagraphIsNotCode() {
        assertEquals(listOf("x", "y"), tags("first line #x\n    still the paragraph #y\n"))
    }

    @Test fun tagsAreLowerCasedAndComposed() {
        assertEquals(listOf("caf\u00e9"), tags("see #Cafe\u0301 now"))
    }

    @Test fun handlesUnicodeTags() {
        assertEquals(listOf("заметки", "案件/重要", "résumé"), tags("#Заметки и #案件/重要 и #résumé"))
    }

    @Test fun rejectsHashInsideAddresses() {
        assertTrue(tags("see https://example.com/page#top and www.x.org/#frag and <https://a.b/#c>").isEmpty())
    }

    @Test fun rejectsLinkTargetsAndWikiLinkHeadings() {
        assertTrue(tags("[text](note.md#section) and [[Note#Heading]] and [[#local]]").isEmpty())
    }

    @Test fun keepsTagsInLinkText() {
        assertEquals(listOf("a"), tags("[about #a](note.md#section)"))
    }

    @Test fun rejectsFencedAndInlineCode() {
        val text = "```\n#in-fence\n```\nreal #outside and `#inline` and ``#two ticks``\n~~~\n#tilde\n~~~\n"
        assertEquals(listOf("outside"), tags(text))
    }

    @Test fun aFenceClosesOnlyOnItsOwnMarker() {
        assertEquals(listOf("after"), tags("````\n```\n#still-code\n````\n#after"))
    }

    @Test fun oneLineTripleBackticksAreInlineCode() {
        assertEquals(listOf("yes"), tags("```#no``` #yes"))
    }

    @Test fun rejectsHeadings() {
        assertTrue(tags("# Title #tag\n## Another #more\n###### Six").isEmpty())
        assertEquals(listOf("tag"), tags("#tag\n#### \n"))
    }

    @Test fun rejectsNumbersAndWordsGluedToHash() {
        assertTrue(tags("issue #1, #2024 and C# and a#b and 100%#").isEmpty())
        assertEquals(listOf("2024/q1"), tags("#2024/q1"))
    }

    @Test fun trimsTrailingPunctuationAndSlashes() {
        assertEquals(listOf("a-b", "x"), tags("#a-b, then #x/ and #-"))
    }

    @Test fun anEmptyNestedPartEndsTheTag() {
        assertEquals(listOf("a"), tags("#a//b"))
    }

    @Test fun tagsMayFollowBracketsAndQuotes() {
        assertEquals(listOf("a", "b", "c"), tags("(#a) \"#b\" [#c]"))
    }

    @Test fun skipsHtmlTags() {
        assertEquals(listOf("x"), tags("<span style=\"color:#fff\">hi</span> #x"))
    }

    @Test fun rangesCoverTheNameWithoutTheHash() {
        val text = "ab #tag cd"
        val span = TagParser.inText(text).single()
        assertEquals("tag", text.substring(span.range.first, span.range.last + 1))
    }

    @Test fun readsFrontmatterTagsInEveryForm() {
        fun names(front: String) = TagParser.inMarkdown(MarkdownSource("---\n$front\n---\nbody")).map { it.name }
        assertEquals(listOf("a", "b"), names("tags: a, b"))
        assertEquals(listOf("a", "court/high"), names("tags: [a, \"court/high\"]"))
        assertEquals(listOf("a", "b"), names("tags:\n  - a\n  - '#b'"))
        assertEquals(listOf("a", "b"), names("tags: #a #b"))
        assertEquals(listOf("only"), names("title: x\ntag: only\nother: [z]"))
        assertTrue(names("title: x\ntags:\nauthor: y").isEmpty())
    }

    @Test fun frontmatterOffsetsPointAtTheName() {
        val text = "---\ntags: [alpha, beta]\n---\nx #gamma"
        val spans = TagParser.inMarkdown(MarkdownSource(text))
        assertEquals(listOf("alpha", "beta", "gamma"), spans.map { it.name })
        assertEquals(listOf("alpha", "beta", "gamma"), spans.map { text.substring(it.range.first, it.range.last + 1) })
        assertTrue(spans[0].frontmatter && !spans[2].frontmatter)
    }

    @Test fun aByteOrderMarkDoesNotShiftOffsets() {
        val text = "﻿---\ntags: [alpha]\n---\n#beta"
        val spans = TagParser.inMarkdown(MarkdownSource(text))
        assertEquals(listOf("alpha", "beta"), spans.map { text.substring(it.range.first, it.range.last + 1) })
    }

    @Test fun normalizeAcceptsTagsAndRejectsJunk() {
        assertEquals("a/b", TagParser.normalize(" #A/B "))
        assertNull(TagParser.normalize(""))
        assertNull(TagParser.normalize("has space"))
        assertNull(TagParser.normalize("123"))
        assertNull(TagParser.normalize("a//b"))
        assertNull(TagParser.normalize("a/"))
    }
}
