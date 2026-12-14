package com.xnotes.core.ooxml

import java.io.InputStream
import java.io.StringWriter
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
import org.commonmark.node.Image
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

/** A picture found in a Word file, named so a note can link it as `attachments/<name>`. */
class DocxImage(val name: String, val bytes: ByteArray)

/** A Word file read as Markdown, with the pictures its Markdown links to. */
class DocxContent(val markdown: String, val images: List<DocxImage>)

/** A picture to embed when writing Word: its file bytes, type (`png`, `jpeg`, `gif`) and pixel size. */
class DocxPicture(val bytes: ByteArray, val extension: String, val width: Int, val height: Int)

/** Finds the picture a Markdown image link points at, or null when it cannot be read. */
fun interface DocxImageSource {
    fun load(destination: String): DocxPicture?

    companion object { val NONE = DocxImageSource { null } }
}

/** Basic WordprocessingML interchange for text, headings, lists, tables and pictures. */
object OfficeDocx {
    private const val NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture"
    private const val WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing"
    private const val MIME_PREFIX = "application/vnd.openxmlformats-officedocument.wordprocessingml."
    private val heading = Regex("heading[ _-]?([1-6])", RegexOption.IGNORE_CASE)
    private val parser = Parser.builder().extensions(listOf(TablesExtension.create(), YamlFrontMatterExtension.create())).build()

    fun write(markdown: String, output: OutputStream, images: DocxImageSource = DocxImageSource.NONE) {
        val document = parser.parse(markdown)
        val lists = mutableListOf<ListStyle>()
        val context = WriteContext(images)
        // The body is built first: the pictures it uses decide the package's relationships and types.
        val body = StringWriter().apply { renderBlocks(document, lists, context) }
        OfficeZip(output).use { zip ->
            zip.contentTypes(mapOf(
                "word/document.xml" to MIME_PREFIX + "document.main+xml",
                "word/styles.xml" to MIME_PREFIX + "styles+xml",
                "word/numbering.xml" to MIME_PREFIX + "numbering+xml",
            ), context.media.map { it.extension }.distinct().associateWith { mediaType(it) })
            zip.relationships("_rels/.rels", listOf(Triple("rId1", "officeDocument", "word/document.xml")))
            zip.relationships("word/_rels/document.xml.rels", listOf(
                Triple("rId1", "styles", "styles.xml"), Triple("rId2", "numbering", "numbering.xml"),
            ) + context.media.map { Triple(it.id, "image", "media/${it.name}") })
            zip.part("word/document.xml") {
                append("<w:document xmlns:w=\"$NS\" xmlns:r=\"$OFFICE_REL\" xmlns:wp=\"$WP\"><w:body>")
                append(body.toString())
                append("</w:body></w:document>")
            }
            for (picture in context.media) zip.binary("word/media/${picture.name}", picture.bytes)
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

    private fun mediaType(extension: String) = when (extension) {
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        else -> "image/png"
    }

    private class Media(val id: String, val name: String, val extension: String, val bytes: ByteArray, val width: Int, val height: Int)

    /** What writing one document collects: the pictures it embeds, each once however often it is linked. */
    private class WriteContext(val source: DocxImageSource) {
        val media = mutableListOf<Media>()
        private val byDestination = mutableMapOf<String, Media?>()

        fun picture(destination: String): Media? = byDestination.getOrPut(destination) {
            val picture = source.load(destination) ?: return@getOrPut null
            val extension = when (val e = picture.extension.lowercase()) { "jpg" -> "jpeg"; "png", "jpeg", "gif" -> e; else -> "png" }
            Media("rIdImage${media.size + 1}", "image${media.size + 1}.$extension", extension, picture.bytes, picture.width, picture.height)
                .also(media::add)
        }
    }

    private data class ListStyle(val ordered: Boolean, val first: Int)
    private data class ListMarker(val id: Int, val level: Int)

    private fun Writer.renderBlocks(parent: Node, lists: MutableList<ListStyle>, ctx: WriteContext, level: Int = 0, marker: ListMarker? = null) {
        var pending = marker
        for (node in parent.children()) when (node) {
            is Paragraph -> {
                paragraph(node, ctx, pending)
                pending = null
            }
            is Heading -> paragraph(node, ctx, heading = node.level)
            is BulletList, is OrderedList -> {
                pending?.let { emptyListParagraph(it) }
                pending = null
                lists.add(ListStyle(node is OrderedList, (node as? OrderedList)?.markerStartNumber ?: 1))
                val id = lists.size
                for (item in node.children().filterIsInstance<ListItem>()) {
                    renderBlocks(item, lists, ctx, level + 1, ListMarker(id, level.coerceAtMost(8)))
                }
            }
            is TableBlock -> {
                pending?.let { emptyListParagraph(it) }
                pending = null
                writeTable(node, ctx)
            }
            is FencedCodeBlock, is IndentedCodeBlock -> {
                val text = if (node is FencedCodeBlock) node.literal else (node as IndentedCodeBlock).literal
                for (line in text.trimEnd('\n').lines()) {
                    append("<w:p>"); run(line, false, false); append("</w:p>")
                }
            }
            else -> if (node.firstChild != null) renderBlocks(node, lists, ctx, level)
        }
        pending?.let { emptyListParagraph(it) }
    }

    private fun Writer.emptyListParagraph(marker: ListMarker) {
        append("<w:p>")
        paragraphProperties(marker, null)
        append("</w:p>")
    }

    private fun Writer.paragraph(node: Node, ctx: WriteContext, marker: ListMarker? = null, heading: Int? = null) {
        append("<w:p>")
        paragraphProperties(marker, heading)
        inline(node, ctx)
        append("</w:p>")
    }

    private fun Writer.paragraphProperties(marker: ListMarker?, heading: Int?) {
        if (marker == null && heading == null) return
        append("<w:pPr>")
        if (heading != null) append("<w:pStyle w:val=\"Heading$heading\"/>")
        if (marker != null) append("<w:numPr><w:ilvl w:val=\"${marker.level}\"/><w:numId w:val=\"${marker.id}\"/></w:numPr>")
        append("</w:pPr>")
    }

    private fun Writer.inline(node: Node, ctx: WriteContext, bold: Boolean = false, italic: Boolean = false) {
        for (child in node.children()) when (child) {
            is Text -> run(child.literal, bold, italic)
            is Code -> run(child.literal, bold, italic)
            is StrongEmphasis -> inline(child, ctx, true, italic)
            is Emphasis -> inline(child, ctx, bold, true)
            is SoftLineBreak -> run(" ", bold, italic)
            is HardLineBreak -> append("<w:r><w:br/></w:r>")
            is Image -> picture(child, ctx, bold, italic)
            else -> inline(child, ctx, bold, italic)
        }
    }

    /** A linked picture becomes an inline drawing; one that cannot be read leaves its alt text behind. */
    private fun Writer.picture(node: Image, ctx: WriteContext, bold: Boolean, italic: Boolean) {
        val media = ctx.picture(node.destination)
        if (media == null) {
            inline(node, ctx, bold, italic)
            return
        }
        val width = if (media.width > 0 && media.height > 0) media.width * 9525L else 2_743_200L
        val height = if (media.width > 0 && media.height > 0) media.height * 9525L else 1_828_800L
        val fit = minOf(1.0, 5_486_400.0 / width)
        val cx = (width * fit).toLong()
        val cy = (height * fit).toLong()
        val n = ctx.media.indexOf(media) + 1
        append("<w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">")
        append("<wp:extent cx=\"$cx\" cy=\"$cy\"/><wp:docPr id=\"$n\" name=\"Picture $n\"/>")
        append("<a:graphic xmlns:a=\"$A\"><a:graphicData uri=\"$PIC\"><pic:pic xmlns:pic=\"$PIC\">")
        append("<pic:nvPicPr><pic:cNvPr id=\"$n\" name=\"${media.name}\"/><pic:cNvPicPr/></pic:nvPicPr>")
        append("<pic:blipFill><a:blip r:embed=\"${media.id}\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>")
        append("<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>")
        append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic>")
        append("</wp:inline></w:drawing></w:r>")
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

    private fun Writer.writeTable(table: TableBlock, ctx: WriteContext) {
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
                append("<w:tc>"); paragraph(cell, ctx); append("</w:tc>")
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

    /** The text of a Word file as Markdown; pictures are left out. */
    fun read(input: InputStream): String = readDocument(input, images = false).markdown

    private val imageTypes = setOf("png", "jpg", "jpeg", "gif", "bmp", "webp")

    /**
     * A Word file as Markdown. With [images], each picture becomes a `![](attachments/image-N.ext)`
     * paragraph and its bytes come back in [DocxContent.images], for the caller to store beside the note.
     */
    fun readDocument(input: InputStream, images: Boolean = true): DocxContent {
        val pack = OfficePackage(input) { images && it.substringAfterLast('.', "").lowercase() in imageTypes }
        val path = pack.relationships().values.firstOrNull { it.type == "officeDocument" }?.path ?: "word/document.xml"
        val links = pack.relationships(path)
        val parts = links.values.associate { it.type to it.path }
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
        val found = linkedMapOf<String, DocxImage>()
        fun pictures(block: Element): List<String> {
            if (!images) return emptyList()
            val ids = mutableListOf<String>()
            fun walk(e: Element) {
                if (e.name == "blip") e.attrs["embed"]?.let(ids::add)
                if (e.name == "imagedata") e.attrs["id"]?.let(ids::add)
                e.children.forEach(::walk)
            }
            walk(block)
            return ids.mapNotNull { id ->
                val link = links[id]?.takeIf { it.type == "image" } ?: return@mapNotNull null
                found[link.path]?.let { return@mapNotNull it.name }
                val bytes = pack.blob(link.path) ?: return@mapNotNull null
                val name = "image-${found.size + 1}.${link.path.substringAfterLast('.').lowercase()}"
                found[link.path] = DocxImage(name, bytes)
                name
            }
        }
        var lastList = false
        val markdown = buildString {
            for (block in document.children) when (block.name) {
                "p" -> {
                    val props = block["pPr"]
                    val style = props?.get("pStyle")?.value.orEmpty()
                    val level = headings[style] ?: heading.matchEntire(style)?.groupValues?.get(1)?.toInt()
                    val num = props?.get("numPr")
                    val id = num?.get("numId")?.value?.takeUnless { it == "0" }
                    val text = markdownRuns(block)
                    val pictureNames = pictures(block)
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
                        for (name in pictureNames) append("    ".repeat(indent + 1)).append("![](attachments/$name)\n")
                    } else {
                        if (lastList) append('\n')
                        if (text.isNotBlank() || pictureNames.isEmpty()) {
                            if (level != null) append("#".repeat(level)).append(' ')
                            append(text).append("\n\n")
                        }
                        for (name in pictureNames) append("![](attachments/$name)\n\n")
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
        return DocxContent(markdown, found.values.toList())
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
