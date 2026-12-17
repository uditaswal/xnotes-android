package com.xnotes.core.md

import com.xnotes.core.text.CalloutKind
import com.xnotes.core.text.CellIndex
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.ListKind
import com.xnotes.core.text.ParaAlign
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.text.TextFlow
import com.xnotes.core.tags.TagParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownWriterTest {
    @Test
    fun underlineAndNestedStyleRoundTripAsPortableMarkdown() {
        val source = "Plain <u>**underlined** and normal weight</u> after."
        val original = MarkdownSource(source).flow()
        val written = MarkdownWriter.write(original)
        val reopened = MarkdownSource(written).flow()
        assertTrue(written.contains("<u>**underlined** and normal weight</u>"))
        assertEquals("Plain underlined and normal weight after.", reopened.plainText().trim())
        val runs = reopened.paragraphs.first().runs
        assertTrue(runs.any { it.text == "underlined" && it.style.bold && it.style.underline })
        assertTrue(runs.any { it.text.trim() == "and normal weight" && it.style.underline && !it.style.bold })
        assertTrue(runs.none { "after." in it.text && it.style.underline })
    }

    @Test
    fun underliningAWikiLinkKeepsItsAliasAndDestinationAfterSave() {
        val link = "Folder/Note#Heading|short label"
        val source = MarkdownSource("[[$link]] and surrounding words")
        val flow = source.flow()
        val selected = FlowRange(FlowPos(0, 0), FlowPos(0, "short label".length))
        requireNotNull(FlowEditor(flow).setCharStyle(selected) { it.copy(underline = true) })
        val saved = requireNotNull(source.render(flow))
        val runs = MarkdownSource(saved).flow().paragraphs.single().runs

        assertEquals("<u>[[$link]]</u> and surrounding words\n", saved)
        val reopened = runs.single { it.style.link != null }
        assertEquals("short label", reopened.text)
        assertEquals(link, MarkdownLinks.wikiSource(reopened.style.link))
        assertTrue(reopened.style.underline)
        assertFalse(runs.last().style.underline)
    }

    @Test
    fun unmatchedUnderlineAndUnrelatedHtmlStayLiteral() {
        val flow = MarkdownSource("Text <u>unfinished and <em>literal</em>.").flow()
        assertTrue(flow.plainText().contains("<u>unfinished and <em>literal</em>"))
        assertFalse(flow.paragraphs.first().runs.any { it.style.underline })
    }

    @Test
    fun keepsTypedHashtagsInProseAndLinkLabelsAcrossReopen() {
        val input = "# Literal heading #headingtag\n\n" +
            "#r3testing\n#nested/example-tag_2\nhello from share #roundthreeproof\n" +
            "foo_bar stays escaped; `#code` and [[Note#Heading]] and [#linked](note.md#section)\n"
        val written = MarkdownWriter.write(MarkdownSource(input).flow())
        val reopened = MarkdownSource(written)

        assertTrue(written.contains("#r3testing"))
        assertTrue(written.contains("#nested/example-tag_2"))
        assertTrue(written.contains("hello from share #roundthreeproof"))
        assertTrue(written.startsWith("# Literal heading \\#headingtag\n"))
        assertTrue(written.contains("foo\\_bar stays escaped"))
        assertTrue(written.contains("`#code` and [[Note#Heading]] and [#linked](note.md#section)"))
        assertEquals(setOf("r3testing", "nested/example-tag_2", "roundthreeproof", "linked"), TagParser.namesIn(reopened))
    }

    @Test
    fun preservesLegacyEscapedHashesWhenTheBodyWasNotEdited() {
        val source = MarkdownSource("Old literal \\#legacytag\n")
        assertEquals(source.text, source.render(source.flow()))
        assertTrue(TagParser.namesIn(source).isEmpty())
    }

    @Test
    fun escapesTagsWhoseUnderscoresWouldBecomeCommonMarkEmphasis() {
        val raw = "#_tag_ and #foo/_bar_"
        val flow = TextFlow().apply { paragraphs += Paragraph(mutableListOf(Run(raw))) }
        val written = MarkdownWriter.write(flow)
        val reopened = MarkdownSource(written)

        assertTrue(written.contains("\\#\\_tag\\_"))
        assertTrue(written.contains("\\#foo/\\_bar\\_"))
        assertEquals(raw, reopened.flow().paragraphs.single().plainText())
        assertTrue(TagParser.namesIn(reopened).isEmpty())
    }

    @Test
    fun proseAndBlocksRoundTripThroughTheFlow() {
        val input = "# Overview\n\n**Bold and *nested***, *emphasis*, ~~removed~~, `a()`.\n\n" +
            "7. First\n   - Nested\n8. Second\n\n- [ ] Pending\n- [x] Done\n\n" +
            "> A quote\n\n> [!note]\n> A callout\n\n" +
            "````kotlin\nval fence = \"```\"\n\nval n = 2\n````\n\n" +
            "Inline \$x^2\$ formula\n\n\$\$\n\\frac{a}{b}\n\$\$\n\n***\n"
        val flow = MarkdownSource(input).flow()
        val output = MarkdownWriter.write(flow)
        val parsed = MarkdownSource(output).flow()
        fun structure(paragraphs: List<Paragraph>) = paragraphs.filterNot {
            it.length == 0 && it.isDefaultStyle()
        }.map { p ->
            listOf(p.plainText(), p.headingLevel, p.list, p.indent, p.checked, p.listStart, p.rule, p.codeLang,
                p.quote != null, p.quote?.kind, p.runs.flatMap { r -> r.text.map { r.style } })
        }
        assertEquals(structure(flow.paragraphs), structure(parsed.paragraphs))
        assertTrue(parsed.paragraphs.any { it.quote?.kind == CalloutKind.NOTE })
        assertTrue(parsed.paragraphs.any { it.list == ListKind.CHECK && it.checked })
        assertTrue(parsed.paragraphs.any { it.runs.any { r -> r.style.mathDisplay } })
        assertTrue(parsed.paragraphs.any { it.rule })
    }

    @Test
    fun preservesAlignedTableCellsAndRelativeDestinations() {
        val input = "| Party | Deadline |\n| :---: | ---: |\n| A \\| B | **Monday** |\n\n" +
            "![](attachments/photo.png)\n\n[File](<attachments/Case (2).pdf>)"
        val output = MarkdownWriter.write(MarkdownSource(input).flow())
        val parsed = MarkdownSource(output).flow().paragraphs
        val table = CellIndex(parsed).tables.single()
        assertEquals(2, table.rows)
        assertEquals(2, table.cols)
        assertEquals(ParaAlign.CENTER, parsed[table.cellFirstPara(0, 0)].align)
        assertEquals(ParaAlign.RIGHT, parsed[table.cellFirstPara(0, 1)].align)
        assertEquals("A | B", parsed[table.cellFirstPara(1, 0)].plainText())
        assertTrue(output.contains("![](attachments/photo.png)"))
        assertTrue(output.contains("[File](<attachments/Case (2).pdf>)"))
    }

    @Test
    fun usesLineBreaksInsideGfmCells() {
        val flow = MarkdownSource("| Heading |\n| --- |\n| First<br>Second |").flow()
        val output = MarkdownWriter.write(flow)
        assertTrue(output.contains("| First<br>Second |"))
        val parsed = MarkdownSource(output).flow().paragraphs
        val table = CellIndex(parsed).tables.single()
        val start = table.cellFirstPara(1, 0)
        val end = table.cellLastPara(1, 0)
        assertEquals(listOf("First", "Second"), parsed.subList(start, end + 1).map { it.plainText() })
    }

    @Test
    fun usesHardBreaksWithoutCreatingAnUnintendedList() {
        val flow = MarkdownSource("Line one  \nLine two").flow()
        flow.paragraphs += Paragraph(mutableListOf(Run("1. Literal text")))
        val parsed = MarkdownSource(MarkdownWriter.write(flow)).flow()
        assertEquals(listOf("Line one", "Line two", "1. Literal text"), parsed.paragraphs.map { it.plainText() })
        assertTrue(parsed.paragraphs.all { it.list == ListKind.NONE })
    }

    @Test
    fun keepsWikiTargetsAliasesAndHeadings() {
        val input = "[[Note]] · [[Note|alias]] · [[Folder/Note#Heading]]\n\n`[[Code]]`"
        val source = MarkdownSource(input)
        val output = MarkdownWriter.write(source.flow())
        val parsed = MarkdownSource(output)
        assertEquals(listOf("Note · alias · Folder/Note#Heading", "", "[[Code]]"), parsed.flow().paragraphs.map { it.plainText() })
        assertEquals(setOf("Note", "Folder/Note#Heading"), NoteIndex.targets(parsed))
        assertTrue(output.contains("[[Note|alias]]"))
        assertTrue(output.contains("[[Folder/Note#Heading]]"))
    }

    @Test
    fun preservesFrontmatterAndOriginalSourceUntilEdited() {
        val frontmatter = "\uFEFF---\r\ntitle: 'Draft' # keep\r\ntags: [matter, review]\r\n" +
            "notes: |\r\n  Line one\r\n  Line two\r\n---\r\n"
        val text = frontmatter + "A paragraph\r\non two source lines.\r\n"
        val source = MarkdownSource(text)
        val flow = source.flow()
        assertEquals(text, source.render(flow))
        flow.paragraphs += Paragraph(mutableListOf(Run("Update")))
        val edited = requireNotNull(source.render(flow))
        assertTrue(edited.startsWith(frontmatter))
        assertTrue(edited.contains("Update"))
        assertFalse(edited.contains("xnotes:"))
    }

    @Test
    fun selectivelyEditsXnotesKeysAndKeepsOtherYaml() {
        val source = MarkdownSource("---\nowner: Alice\nxnotes: # local\n  pinned: false # keep\n" +
            "  private-key: 'value'\ntags: [one, two]\n---\n\nOriginal body\n")
        val edited = source.update(mapOf("pinned" to "true", "colour" to "\"#ffc4aa99\""))
        assertNotNull(edited)
        assertEquals("---\nowner: Alice\nxnotes: # local\n  colour: \"#ffc4aa99\"\n  pinned: true # keep\n" +
            "  private-key: 'value'\ntags: [one, two]\n---\n\nOriginal body\n", edited)
        assertEquals("#ffc4aa99", MarkdownSource(requireNotNull(edited)).setting("colour"))
    }

    @Test
    fun updatesInlineXnotesWithoutChangingAdjacentYaml() {
        val source = MarkdownSource("---\n'xnotes': {pinned: false, custom: [1, \"two # three\"]} # keep\n" +
            "title: Sample\n---\nBody\n")
        val edited = requireNotNull(source.update(mapOf("pinned" to "true", "paper-style" to "\"Rule #1\"")))
        assertTrue(edited.contains("'xnotes': {pinned: true, custom: [1, \"two # three\"], paper-style: \"Rule #1\"} # keep"))
        assertTrue(edited.endsWith("title: Sample\n---\nBody\n"))
        assertEquals("Rule #1", MarkdownSource(edited).setting("paper-style"))
    }

    @Test
    fun treatsMetadataAndBodyChangesIndependently() {
        val opened = MarkdownSource("---\npin: false\n---\nBody\n")
        val metadataChanged = MarkdownSource("---\npin: true\n---\nBody\n")
        val bodyChanged = MarkdownSource("---\npin: true\n---\nOther body\n")
        assertFalse(metadataChanged.changedSince(opened))
        assertTrue(bodyChanged.changedSince(opened))
        opened.rememberSaved(bodyChanged)
        assertFalse(bodyChanged.changedSince(opened))
    }

    @Test
    fun resolvesWikiTargetsByRelativePathAndThenName() {
        val root = NoteIndex.Note("root", "Record.md")
        val folder = NoteIndex.Note("folder", "Cases/Record.md")
        val source = NoteIndex.Note("source", "Cases/Meeting.md")
        val notes = listOf(root, folder, source)
        assertEquals(folder, NoteIndex.resolve(notes, source, "Record#Overview"))
        assertEquals(root, NoteIndex.resolve(notes, source, "../Record"))
        assertEquals(source, NoteIndex.resolve(notes, source, "#Tasks"))
        assertEquals(folder, NoteIndex.resolve(notes, root, "Cases/Record"))
    }
}
