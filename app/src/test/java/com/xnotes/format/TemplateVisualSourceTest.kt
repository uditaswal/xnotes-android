package com.xnotes.format

import com.xnotes.core.template.TemplateKind
import com.xnotes.core.template.TemplateStarter
import com.xnotes.core.template.TNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateVisualSourceTest {
    @Test fun editingPaperPreservesUnknownArtworkAndPreciseSourceValues() {
        val source = """{
            "xtemplate": 1, "name": "Original", "kind": "cover",
            "future": {"number": 12345678901234567890, "text": "} , \""},
            "items": [
                {"type":"image","src":"images/cover.png","future":1.234567890123456789},
                {"type":"future-art","nested":[{"a":"b"}]}
            ]
        }"""
        val before = TemplateVisualSource.read(source)
        assertEquals(TemplateKind.COVER, before.kind)
        val next = before.copy(name = "A \"cover\" 🌿", paper = TemplateVisual.Paper.CREAM,
            pattern = TemplateVisual.Pattern.GRID, spacing = 12, tone = TemplateVisual.Tone.ACCENT)
        val edited = TemplateVisualSource.update(source, next)
        assertEquals(next, TemplateVisualSource.read(edited))
        assertTrue(edited.contains("12345678901234567890"))
        assertTrue(edited.contains("1.234567890123456789"))
        assertTrue(edited.contains("images/cover.png"))
        assertTrue(edited.contains("future-art"))
        val cleared = TemplateVisualSource.update(edited, next.copy(paper = TemplateVisual.Paper.INHERIT, pattern = TemplateVisual.Pattern.NONE))
        assertEquals(1, TemplateReader.read(cleared).root.children.size) // The reader skips the unknown node.
        assertTrue(cleared.contains("images/cover.png"))
        assertTrue(cleared.contains("future-art"))
    }

    @Test fun allPaperPatternsProduceReadableTemplates() {
        for (pattern in TemplateVisual.Pattern.entries) {
            val source = TemplateStarter.json(TemplateKind.PAGE, TemplateStarter.Pattern.BLANK)
            val visual = TemplateVisual("Planner", TemplateKind.PAGE, TemplateVisual.Paper.BLUE, pattern)
            val edited = TemplateVisualSource.update(source, visual)
            assertEquals(visual, TemplateVisualSource.read(edited))
            val nodes = TemplateReader.read(edited).root.children
            assertTrue(nodes.first() is TNode.Rectangle)
            if (pattern != TemplateVisual.Pattern.NONE) assertTrue(nodes[1] is TNode.Group)
        }
    }

    @Test fun renamingDoesNotRewriteExistingItems() {
        val items = """[ { "type": "image", "src": "x.png", "unknown": 9e37 } ]"""
        val source = """{"xtemplate":1,"name":"Old","items":$items}"""
        val edited = TemplateVisualSource.update(source, TemplateVisualSource.read(source).copy(name = "New"))
        assertTrue(edited.contains(items))
        assertEquals("New", TemplateReader.read(edited).name)
    }
}
