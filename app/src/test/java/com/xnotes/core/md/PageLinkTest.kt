package com.xnotes.core.md

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageLinkTest {
    @Test fun readsAPageAddress() {
        val ref = PageLink.parse("scan.pdf#page=12")!!
        assertEquals("scan.pdf", ref.target)
        assertEquals(12, ref.page)
        assertEquals(11, ref.pageIndex)
        assertNull(ref.mark)
    }

    @Test fun readsAMarkAndDropsTheAlias() {
        val ref = PageLink.parse("My Case.pdf#page=3&mark=ab-12|p. 3")!!
        assertEquals("My Case.pdf", ref.target)
        assertEquals(3, ref.page)
        assertEquals("ab-12", ref.mark)
    }

    @Test fun rejectsAddressesThatAreNotPageLinks() {
        assertNull(PageLink.parse("Note"))
        assertNull(PageLink.parse("Note#Heading"))
        assertNull(PageLink.parse("#page=3"))
        assertNull(PageLink.parse("scan.pdf#page=0"))
        assertNull(PageLink.parse("scan.pdf#page=x"))
        assertNull(PageLink.parse("scan.pdf#page="))
    }

    @Test fun ignoresAMarkWithOddCharacters() {
        assertNull(PageLink.parse("a.pdf#page=2&mark=a b")!!.mark)
    }

    @Test fun writesWhatItReads() {
        val link = PageLink.link("a.pdf", 4, "m1", "p. 4")
        assertEquals("[[a.pdf#page=4&mark=m1|p. 4]]", link)
        assertEquals(PageLink.Ref("a.pdf", 4, "m1"), PageLink.parse(link.removeSurrounding("[[", "]]")))
    }

    @Test fun embedsStillReadAPageWithAMark() {
        assertEquals(3, Embeds.parseTarget("scan.pdf#page=3")!!.page)
        assertEquals(3, Embeds.parseTarget("scan.pdf#page=3&mark=x")!!.page)
    }
}
