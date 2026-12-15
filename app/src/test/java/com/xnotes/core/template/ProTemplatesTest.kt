package com.xnotes.core.template

import com.xnotes.core.geometry.Rect
import com.xnotes.core.md.MarkdownSource
import com.xnotes.core.model.Rgba
import com.xnotes.format.TemplateReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.util.Locale

/** Every bundled template of the gallery reads, resolves its fields and draws, as typed note and as page. */
class ProTemplatesTest {

    private val assets = File("src/main/assets")
    private val now = LocalDateTime.of(2026, 12, 14, 9, 30)
    private val ink = Rgba(150, 150, 150, 128)
    private val accent = Rgba(214, 72, 72, 150)

    private fun markdown(item: TemplateCatalog.Item) = File(assets, "md_templates/${item.markdownAsset}").readText()
    private fun page(item: TemplateCatalog.Item) = File(assets, "templates/examples/${item.pageAsset}").readText()

    private fun count(n: TNode): Int = 1 + when (n) {
        is TNode.Group -> n.children.sumOf(::count)
        is TNode.Repeat -> n.children.sumOf(::count)
        else -> 0
    }

    @Test
    fun catalogNamesEveryFileAndEveryShelfHoldsTwo() {
        assertEquals(15, TemplateCatalog.items.size)
        assertEquals(TemplateCatalog.items.size, TemplateCatalog.items.map { it.id }.toSet().size)
        for (c in TemplateCategory.entries) assertTrue(c.id, TemplateCatalog.inCategory(c).size >= 2)
        val files = File(assets, "md_templates").list()!!.toSet()
        assertEquals(TemplateCatalog.items.map { it.markdownAsset }.toSet(), files)
    }

    @Test
    fun everyTypedTemplateResolvesItsFieldsAndParses() {
        for (item in TemplateCatalog.items) {
            val raw = markdown(item)
            assertEquals("${item.id} has fields nothing resolves", emptyList<String>(), TemplateFields.unresolved(raw))
            val filled = TemplateFields.fill(raw, now, Locale.ENGLISH)
            assertFalse("${item.id} keeps a field", filled.contains("{{") || filled.contains("}}"))
            val title = raw.lineSequence().first().removePrefix("# ")
            val flow = MarkdownSource(filled).flow()
            assertTrue("${item.id} parses to paragraphs", flow.paragraphs.size > 5)
            assertTrue("${item.id} keeps its title", flow.plainText().startsWith(title))
        }
    }

    @Test
    fun datedTemplatesComeOutDated() {
        val daily = TemplateFields.fill(markdown(TemplateCatalog.items.first { it.id == "daily-timetable" }), now, Locale.ENGLISH)
        assertTrue(daily.contains("*Monday, 14 December 2026*"))
        val weekly = TemplateFields.fill(markdown(TemplateCatalog.items.first { it.id == "weekly-planner" }), now, Locale.ENGLISH)
        assertTrue(weekly.contains("## Monday · 14 Dec"))
        assertTrue(weekly.contains("## Sunday · 20 Dec"))
        val habits = TemplateFields.fill(markdown(TemplateCatalog.items.first { it.id == "habit-tracker" }), now, Locale.ENGLISH)
        assertTrue(habits.contains("*December 2026*"))
        assertEquals(31, habits.lines().count { Regex("""^\| \d+ \|""").containsMatchIn(it) })
    }

    @Test
    fun everyPageTemplateReadsWithEveryNodeKept() {
        for (item in TemplateCatalog.items) {
            val text = page(item)
            val t = TemplateReader.read(text)
            assertEquals(item.pageId, t.id)
            assertEquals(TemplateKindPage, t.kind)
            assertTrue("${item.id} is tagged with its shelf", item.category.id in t.tags)
            assertFalse("${item.id} has a description", t.description.isNullOrBlank())
            // The reader drops a node whose values it cannot use, silently: counting them catches that.
            val written = Regex(""""type"\s*:\s*"(?!length|number|integer|color)""").findAll(text).count()
            assertEquals("${item.id} lost nodes in the reader", written, count(t.root) - 1)
        }
    }

    @Test
    fun everyPageTemplateDrawsOnEveryPageShapeAndEveryTopLevelPartDraws() {
        for (item in TemplateCatalog.items) {
            val t = TemplateReader.read(page(item))
            for ((w, h) in listOf(210.0 to 297.0, 297.0 to 210.0, 148.0 to 210.0, 190.5 to 338.7)) {
                val out = TemplateEval().evaluate(t, TemplatePage(w, h, Rect(0.0, 0.0, w, h), ink, accent))
                assertTrue("${item.id} at $w x $h", out.primCount > 25)
            }
            for ((k, part) in t.root.children.withIndex()) {
                // Text needs a font to turn into shapes, which a JVM test does not have.
                if (part is TNode.Text) continue
                val solo = Template(
                    t.name, t.id, t.description, t.author, t.license, t.version, t.tags, t.params,
                    TNode.Group(t.root.style, t.root.x, t.root.y, t.root.w, t.root.h, null, false, listOf(part)),
                )
                val out = TemplateEval().evaluate(solo, TemplatePage(210.0, 297.0, Rect(0.0, 0.0, 210.0, 297.0), ink, accent))
                assertTrue("${item.id} part $k draws nothing", out.primCount > 0)
            }
        }
    }

    @Test
    fun pageTemplatesStayInsideTheMargins() {
        // Nothing but the cards' own rounded outlines may touch the paper's edge.
        for (item in TemplateCatalog.items) {
            val t = TemplateReader.read(page(item))
            val out = TemplateEval().evaluate(t, TemplatePage(210.0, 297.0, Rect(0.0, 0.0, 210.0, 297.0), ink, accent))
            for (layer in out.layers) for (p in layer.prims) {
                if (p is TPrim.Stroke) {
                    val xs = p.pts.filterIndexed { i, _ -> i % 2 == 0 }
                    val ys = p.pts.filterIndexed { i, _ -> i % 2 == 1 }
                    assertTrue("${item.id} strays left or right", xs.all { it in 8.0..202.0 })
                    assertTrue("${item.id} strays up or down", ys.all { it in 6.0..291.0 })
                }
            }
        }
    }

    private companion object {
        val TemplateKindPage = TemplateKind.PAGE
    }
}
