package com.xnotes.core.ooxml

import java.io.InputStream
import java.io.OutputStream
import java.io.Writer
import org.commonmark.ext.front.matter.YamlFrontMatterExtension
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TableRow
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.Emphasis
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.parser.Parser

/** Basic WordprocessingML interchange for text, headings, lists and tables. */
object OfficeDocx {
    private const val NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val MIME_PREFIX = "application/vnd.openxmlformats-officedocument.wordprocessingml."
    private val heading = Regex("heading[ _-]?([1-6])", RegexOption.IGNORE_CASE)
    private val parser = Parser.builder().extensions(listOf(TablesExtension.create(), YamlFrontMatterExtension.create())).build()

    fun write(markdown: String, output: OutputStream) {
        val document = parser.parse(markdown)
        val lists = mutableListOf<ListStyle>()
        OfficeZip(output).use { zip ->
            zip.contentTypes(mapOf(
                "word/document.xml" to MIME_PREFIX + "document.main+xml",
                "word/styles.xml" to MIME_PREFIX + "styles+xml",
                "word/numbering.xml" to MIME_PREFIX + "numbering+xml",
            ))
            zip.relationships("_rels/.rels", listOf(Triple("rId1", "officeDocument", "word/document.xml")))
            zip.relationships("word/_rels/document.xml.rels", listOf(
                Triple("rId1", "styles", "styles.xml"), Triple("rId2", "numbering", "numbering.xml"),
            ))
            zip.part("word/document.xml") {
                append("<w:document xmlns:w=\"$NS\"><w:body>")
                renderBlocks(document, lists)
                append("</w:body></w:document>")
            }
            zip.part("word/numbering.xml") { writeNumbering(lists) }
            zip.part("word/styles.xml") {
                append("<w:styles xmlns:w=\"$NS\">")
                append("<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/></w:style>")
                for (level in 1..6) {
                    append("<w:style w:type=\"paragraph\" w:styleId=\"Heading$level\"><w:name w:val=\"heading $level\"/>")
                    append("<w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/>")
                    append("<w:pPr><w:keepNext/><w:outlineLvl w:val=\"${level - 1}\"/></w:pPr>")
                    append("<w:rPr><w:b/><w:sz w:val=\"${36 - level * 2}\"/></w:rPr></w:style>")
                }
                append("</w:styles>")
            }
        }
    }

    private data class ListStyle(val ordered: Boolean, val first: Int)
    private data class ListMarker(val id: Int, val level: Int)

    private fun Writer.renderBlocks(parent: Node, lists: MutableList<ListStyle>, level: Int = 0, marker: ListMarker? = null) {
        var pending = marker
        for (node in parent.children()) when (node) {
            is Paragraph -> {
                paragraph(node, pending)
                pending = null
            }
            is Heading -> paragraph(node, heading = node.level)
            is BulletList, is OrderedList -> {
                pending?.let { emptyListParagraph(it) }
                pending = null
                lists.add(ListStyle(node is OrderedList, (node as? OrderedList)?.markerStartNumber ?: 1))
                val id = lists.size
                for (item in node.children().filterIsInstance<ListItem>()) {
                    renderBlocks(item, lists, level + 1, ListMarker(id, level.coerceAtMost(8)))
                }
            }
            is TableBlock -> {
                pending?.let { emptyListParagraph(it) }
                pending = null
                writeTable(node)
            }
            is FencedCodeBlock, is IndentedCodeBlock -> {
                val text = if (node is FencedCodeBlock) node.literal else (node as IndentedCodeBlock).literal
                for (line in text.trimEnd('\n').lines()) {
                    append("<w:p>"); run(line, false, false); append("</w:p>")
                }
            }
            else -> if (node.firstChild != null) renderBlocks(node, lists, level)
        }
        pending?.let { emptyListParagraph(it) }
    }

    private fun Writer.emptyListParagraph(marker: ListMarker) {
        append("<w:p>")
        paragraphProperties(marker, null)
        append("</w:p>")
    }

    private fun Writer.paragraph(node: Node, marker: ListMarker? = null, heading: Int? = null) {
        append("<w:p>")
        paragraphProperties(marker, heading)
        inline(node)
        append("</w:p>")
    }

    private fun Writer.paragraphProperties(marker: ListMarker?, heading: Int?) {
        if (marker == null && heading == null) return
        append("<w:pPr>")
        if (heading != null) append("<w:pStyle w:val=\"Heading$heading\"/>")
        if (marker != null) append("<w:numPr><w:ilvl w:val=\"${marker.level}\"/><w:numId w:val=\"${marker.id}\"/></w:numPr>")
        append("</w:pPr>")
    }

    private fun Writer.inline(node: Node, bold: Boolean = false, italic: Boolean = false) {
        for (child in node.children()) when (child) {
            is Text -> run(child.literal, bold, italic)
            is Code -> run(child.literal, bold, italic)
            is StrongEmphasis -> inline(child, true, italic)
            is Emphasis -> inline(child, bold, true)
            is SoftLineBreak -> run(" ", bold, italic)
            is HardLineBreak -> append("<w:r><w:br/></w:r>")
            else -> inline(child, bold, italic)
        }
    }

    private fun Writer.run(text: String, bold: Boolean, italic: Boolean) {
        append("<w:r>")
        if (bold || italic) {
            append("<w:rPr>")
            if (bold) append("<w:b/>")
            if (italic) append("<w:i/>")
            append("</w:rPr>")
        }
        append("<w:t xml:space=\"preserve\">"); xml(text); append("</w:t></w:r>")
    }

    private fun Writer.writeTable(table: TableBlock) {
        val rows = table.children().flatMap { group -> group.children().filterIsInstance<TableRow>() }.toList()
        val count = rows.maxOfOrNull { it.children().count() } ?: return
        append("<w:tbl><w:tblPr><w:tblW w:w=\"0\" w:type=\"auto\"/><w:tblBorders>")
        for (side in listOf("top", "left", "bottom", "right", "insideH", "insideV")) {
            append("<w:$side w:val=\"single\" w:sz=\"4\" w:color=\"auto\"/>")
        }
        append("</w:tblBorders></w:tblPr><w:tblGrid>")
        repeat(count) { append("<w:gridCol w:w=\"${9000 / count}\"/>") }
        append("</w:tblGrid>")
        for ((index, row) in rows.withIndex()) {
            append("<w:tr>")
            if (index == 0) append("<w:trPr><w:tblHeader/></w:trPr>")
            for (cell in row.children().filterIsInstance<TableCell>()) {
                append("<w:tc>"); paragraph(cell); append("</w:tc>")
            }
            append("</w:tr>")
        }
        append("</w:tbl>")
    }

    private fun Writer.writeNumbering(lists: List<ListStyle>) {
        append("<w:numbering xmlns:w=\"$NS\">")
        for ((index, style) in lists.withIndex()) {
            val id = index + 1
            append("<w:abstractNum w:abstractNumId=\"$id\"><w:multiLevelType w:val=\"multilevel\"/>")
            for (level in 0..8) {
                val format = if (style.ordered) "decimal" else "bullet"
                val label = if (style.ordered) "%${level + 1}." else "•"
                append("<w:lvl w:ilvl=\"$level\"><w:start w:val=\"${style.first}\"/><w:numFmt w:val=\"$format\"/>")
                append("<w:lvlText w:val=\"$label\"/><w:lvlJc w:val=\"left\"/>")
                append("<w:pPr><w:ind w:left=\"${720 * (level + 1)}\" w:hanging=\"360\"/></w:pPr></w:lvl>")
            }
            append("</w:abstractNum>")
        }
        for (id in 1..lists.size) append("<w:num w:numId=\"$id\"><w:abstractNumId w:val=\"$id\"/></w:num>")
        append("</w:numbering>")
    }

    fun read(input: InputStream): String {
        val pack = OfficePackage(input)
        val path = pack.relationships().values.firstOrNull { it.type == "officeDocument" }?.path ?: "word/document.xml"
        val parts = pack.relationships(path).values.associate { it.type to it.path }
        val styles = parts["styles"]?.let { tree(pack, it) }
        val numbering = parts["numbering"]?.let { tree(pack, it) }
        val headings = styles?.children.orEmpty().mapNotNull { style ->
            val id = style.attrs["styleId"] ?: return@mapNotNull null
            val name = style["name"]?.value.orEmpty()
            val outline = style["pPr"]?.get("outlineLvl")?.value?.toIntOrNull()
            val level = heading.matchEntire(name)?.groupValues?.get(1)?.toInt()
                ?: outline?.plus(1)?.takeIf { it in 1..6 }
            level?.let { id to it }
        }.toMap()
        val abstract = numbering?.children.orEmpty().filter { it.name == "abstractNum" }.associateBy { it.attrs["abstractNumId"] }
        val numbers = numbering?.children.orEmpty().filter { it.name == "num" }.associateBy { it.attrs["numId"] }
        val document = requireNotNull(tree(pack, path)?.get("body")) { "Word document body is missing" }
        val counters = mutableMapOf<Pair<String, Int>, Int>()
        var lastList = false
        return buildString {
            for (block in document.children) when (block.name) {
                "p" -> {
                    val props = block["pPr"]
                    val style = props?.get("pStyle")?.value.orEmpty()
                    val level = headings[style] ?: heading.matchEntire(style)?.groupValues?.get(1)?.toInt()
                    val num = props?.get("numPr")
                    val id = num?.get("numId")?.value?.takeUnless { it == "0" }
                    val text = markdownRuns(block)
                    if (id != null) {
                        if (!lastList && isNotEmpty()) append('\n')
                        val indent = (num["ilvl"]?.value?.toIntOrNull() ?: 0).coerceIn(0, 8)
                        val instance = numbers[id]
                        val definition = abstract[instance?.get("abstractNumId")?.value]
                        val rule = definition?.children?.firstOrNull { it.attrs["ilvl"]?.toIntOrNull() == indent }
                        val override = instance?.children?.firstOrNull { it.name == "lvlOverride" && it.attrs["ilvl"]?.toIntOrNull() == indent }
                        val format = override?.get("lvl")?.get("numFmt")?.value ?: rule?.get("numFmt")?.value
                        val start = override?.get("startOverride")?.value ?: rule?.get("start")?.value
                        append("    ".repeat(indent))
                        if (format == null || format == "bullet" || format == "none") append("- ")
                        else {
                            val key = id to indent
                            val n = counters[key] ?: start?.toIntOrNull()?.coerceIn(0, 999_999_999) ?: 1
                            counters[key] = n + 1
                            append("$n. ")
                        }
                        append(text.replace("\n", "\n" + "    ".repeat(indent + 1))).append('\n')
                    } else {
                        if (lastList) append('\n')
                        if (level != null) append("#".repeat(level)).append(' ')
                        append(text).append("\n\n")
                    }
                    lastList = id != null
                }
                "tbl" -> {
                    if (lastList) append('\n')
                    appendTable(block)
                    lastList = false
                }
            }
        }.trimEnd()
    }

    private data class Element(
        val name: String, val attrs: Map<String, String> = emptyMap(),
        val children: MutableList<Element> = mutableListOf(), var text: String = "",
    ) {
        operator fun get(name: String) = children.firstOrNull { it.name == name }
        val value get() = attrs["val"]
    }

    private fun tree(pack: OfficePackage, path: String): Element? {
        val root = Element("")
        val stack = ArrayDeque<Element>().apply { add(root) }
        var count = 0
        if (!pack.parse(path, start = { tag, attrs ->
            require(++count <= 180_000) { "Word XML has too many elements" }
            val node = Element(tag, buildMap {
                for (index in 0 until attrs.length) put(attrs.getLocalName(index), attrs.getValue(index))
            })
            stack.last().children.add(node)
            stack.add(node)
        }, end = { _, text -> stack.removeLast().text = text }, capture = { it == "t" })) return null
        return root.children.singleOrNull()
    }

    private data class Run(val bold: Boolean, val italic: Boolean, val text: String)
    private val markdownPunctuation = Regex("""[\\`*_{}\[\]()#+.!<>|~\$=-]""")

    private fun markdownRuns(block: Element): String {
        val runs = mutableListOf<Run>()
        fun gather(element: Element) {
            when (element.name) {
                "r" -> {
                    val style = element["rPr"]
                    fun on(tag: String) = style?.get(tag)?.let { it.value !in setOf("0", "false", "off") } == true
                    val text = element.children.joinToString("") {
                        when (it.name) {
                            "t" -> it.text
                            "br", "cr" -> "\n"
                            "tab" -> " "
                            else -> ""
                        }
                    }
                    if (text.isNotEmpty()) runs.add(Run(on("b"), on("i"), text))
                }
                "hyperlink", "ins", "smartTag", "sdt", "sdtContent", "p" -> element.children.forEach(::gather)
            }
        }
        gather(block)
        fun escaped(text: String) = markdownPunctuation.replace(text) { "\\" + it.value }
        return buildString {
            var index = 0
            while (index < runs.size) {
                val run = runs[index++]
                val text = buildString {
                    append(run.text)
                    while (index < runs.size && runs[index].bold == run.bold && runs[index].italic == run.italic) {
                        append(runs[index++].text)
                    }
                }
                val mark = (if (run.bold) "**" else "") + (if (run.italic) "*" else "")
                for ((lineIndex, line) in text.lines().withIndex()) {
                    if (lineIndex != 0) append("  \n")
                    val middle = line.trim()
                    if (mark.isEmpty() || middle.isEmpty()) append(escaped(line))
                    else {
                        append(line.takeWhile(Char::isWhitespace))
                        append(mark).append(escaped(middle)).append(mark)
                        append(line.takeLastWhile(Char::isWhitespace))
                    }
                }
            }
        }
    }

    private fun StringBuilder.appendTable(table: Element) {
        val rows = table.children.filter { it.name == "tr" }.map { row ->
            row.children.filter { it.name == "tc" }.flatMap { cell ->
                val text = cell.children.filter { it.name == "p" }.joinToString(" ") { markdownRuns(it).replace('\n', ' ') }
                val span = cell["tcPr"]?.get("gridSpan")?.value?.toIntOrNull()?.coerceIn(1, 256) ?: 1
                listOf(text) + List(span - 1) { "" }
            }
        }
        val width = rows.maxOfOrNull { it.size } ?: return
        if (width == 0) return
        fun line(cells: List<String>) {
            for (index in 0 until width) append("| ").append(cells.getOrNull(index).orEmpty()).append(' ')
            append("|\n")
        }
        line(rows.first())
        line(List(width) { "---" })
        for (index in 1 until rows.size) line(rows[index])
        append('\n')
    }

    private fun Node.children(): Sequence<Node> = generateSequence(firstChild) { it.next }
}
