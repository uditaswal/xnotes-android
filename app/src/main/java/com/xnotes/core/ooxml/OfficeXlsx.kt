package com.xnotes.core.ooxml

import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.CellAlignment
import com.xnotes.core.sheet.CellFormat
import com.xnotes.core.sheet.CellNumberFormat
import com.xnotes.core.sheet.CellValue
import com.xnotes.core.sheet.Sheet
import com.xnotes.core.sheet.SheetBook
import com.xnotes.core.sheet.SheetCell
import com.xnotes.core.sheet.filledFrom
import java.io.InputStream
import java.io.OutputStream
import java.io.Writer

/** SpreadsheetML interchange for ordinary worksheets and cell contents. */
object OfficeXlsx {
    private const val NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val MIME_PREFIX = "application/vnd.openxmlformats-officedocument.spreadsheetml."
    private val invalidSheetName = Regex("""[\\/?*\[\]:]""")
    private val escaped = Regex("_[xX]([0-9a-fA-F]{4})_")
    private fun decoded(text: String) = escaped.replace(text) { it.groupValues[1].toInt(16).toChar().toString() }
    private fun encoded(text: String) = escaped.replace(text) { "_x005F_" + it.value.drop(1) }

    fun read(input: InputStream): SheetBook {
        val pack = OfficePackage(input)
        val workbook = pack.relationships().values.firstOrNull { it.type == "officeDocument" }?.path ?: "xl/workbook.xml"
        val relations = pack.relationships(workbook)
        val strings = relations.values.firstOrNull { it.type == "sharedStrings" }?.let { sharedStrings(pack, it.path) }.orEmpty()
        val styles = relations.values.firstOrNull { it.type == "styles" }?.let { styles(pack, it.path) }.orEmpty()
        val sheets = mutableListOf<Sheet>()
        var remaining = MAX_OFFICE_CELLS
        require(pack.parse(workbook, start = { tag, attrs ->
            if (tag == "sheet") {
                val link = relations[attrs.attr("id")]
                if (link?.type == "worksheet") {
                    val sheet = Sheet(requireNotNull(attrs.attr("name")))
                    readSheet(pack, link.path, sheet, strings, styles, remaining)
                    remaining -= sheet.cellCount
                    sheets.add(sheet)
                }
            }
        })) { "Workbook part is missing" }
        return SheetBook(sheets)
    }

    /** A custom format is a date when it spells a year or a day outside quoted text and colour or locale brackets. */
    private fun isDateCode(code: String): Boolean {
        val bare = code.replace(Regex("\"[^\"]*\"|\\[[^\\]]*\\]|\\\\."), "")
        return bare.any { it == 'y' || it == 'Y' || it == 'd' || it == 'D' }
    }

    private fun sharedStrings(pack: OfficePackage, path: String): List<String> = buildList {
        val text = StringBuilder()
        var phonetic = false
        pack.parse(path, start = { tag, _ ->
            if (tag == "si") text.clear()
            if (tag == "rPh") phonetic = true
        }, end = { tag, value ->
            when (tag) {
                "t" -> if (!phonetic) text.append(value)
                "si" -> { require(size < MAX_OFFICE_CELLS); add(decoded(text.toString())) }
                "rPh" -> phonetic = false
            }
        }, capture = { it == "t" })
    }

    private fun styles(pack: OfficePackage, path: String): List<CellFormat> = buildList {
        val fonts = mutableListOf<Boolean>()
        val custom = mutableMapOf<Int, CellNumberFormat>()
        var inFonts = false
        var inFormats = false
        var bold = false
        var format = CellFormat()
        pack.parse(path, start = { tag, attrs ->
            when (tag) {
                "fonts" -> inFonts = true
                "font" -> bold = false
                "b" -> bold = attrs.attr("val") !in setOf("0", "false")
                "cellXfs" -> inFormats = true
                "numFmt" -> {
                    val id = attrs.attr("numFmtId")?.toIntOrNull()
                    val code = attrs.attr("formatCode").orEmpty()
                    if (id != null) custom[id] = when {
                        isDateCode(code) -> CellNumberFormat.DATE
                        '%' in code -> CellNumberFormat.PERCENT
                        ".0" in code -> CellNumberFormat.DECIMAL
                        else -> CellNumberFormat.GENERAL
                    }
                }
                "xf" -> if (inFormats) {
                    val id = attrs.attr("numFmtId")?.toIntOrNull()
                    format = CellFormat(
                        fonts.getOrNull(attrs.attr("fontId")?.toIntOrNull() ?: 0) == true,
                        custom[id] ?: when (id) {
                            2, 4 -> CellNumberFormat.DECIMAL
                            9, 10 -> CellNumberFormat.PERCENT
                            14, 15, 16, 17, 22 -> CellNumberFormat.DATE
                            else -> CellNumberFormat.GENERAL
                        },
                    )
                }
                "alignment" -> if (inFormats) format = format.copy(alignment = when (attrs.attr("horizontal")) {
                    "left" -> CellAlignment.LEFT
                    "center" -> CellAlignment.CENTER
                    "right" -> CellAlignment.RIGHT
                    else -> CellAlignment.AUTO
                })
            }
        }, end = { tag, _ ->
            when (tag) {
                "font" -> if (inFonts) fonts.add(bold)
                "fonts" -> inFonts = false
                "xf" -> if (inFormats) add(format)
                "cellXfs" -> inFormats = false
            }
        })
    }

    private fun readSheet(
        pack: OfficePackage,
        path: String,
        sheet: Sheet,
        strings: List<String>,
        styles: List<CellFormat>,
        limit: Int,
    ) {
        var address: CellAddress? = null
        var row = -1
        var column = 0
        var seen = 0
        var type: String? = null
        var style = CellFormat()
        var formula: String? = null
        var shared: String? = null
        var value: String? = null
        var phonetic = false
        val inline = StringBuilder()
        val anchors = mutableMapOf<String, Pair<CellAddress, SheetCell>>()
        val followers = mutableListOf<Triple<CellAddress, CellFormat, String>>()
        require(pack.parse(path, start = { tag, attrs ->
            when (tag) {
                "row" -> {
                    row = attrs.attr("r")?.toIntOrNull()?.minus(1) ?: (row + 1)
                    column = 0
                }
                "col" -> {
                    val first = attrs.attr("min")?.toIntOrNull()
                    val last = attrs.attr("max")?.toIntOrNull()
                    val width = attrs.attr("width")?.toDoubleOrNull()
                    if (first != null && last != null && width != null && width.isFinite()) {
                        for (i in maxOf(1, first)..minOf(last, CellAddress.COLUMNS)) sheet.setWidth(i - 1, width * 7 + 5)
                    }
                }
                "c" -> {
                    require(++seen <= limit) { "Workbook has too many cells" }
                    val reference = attrs.attr("r")
                    address = if (reference != null) CellAddress.parse(reference)
                    else if (row in 0 until CellAddress.ROWS && column in 0 until CellAddress.COLUMNS) CellAddress(row, column)
                    else null
                    column = (address?.column ?: column) + 1
                    type = attrs.attr("t")
                    style = styles.getOrNull(attrs.attr("s")?.toIntOrNull() ?: 0) ?: CellFormat()
                    formula = null
                    shared = null
                    value = null
                    inline.clear()
                }
                "pane" -> if (attrs.attr("state")?.startsWith("frozen") == true) {
                    sheet.frozenRows = attrs.attr("ySplit")?.toDoubleOrNull()?.toInt() ?: 0
                }
                "f" -> if (attrs.attr("t") == "shared") shared = attrs.attr("si")
                "rPh" -> phonetic = true
            }
        }, end = { tag, text ->
            when (tag) {
                "f" -> formula = text
                "v" -> value = text
                "t" -> if (!phonetic) inline.append(text)
                "rPh" -> phonetic = false
                "c" -> address?.let { at ->
                    val expression = formula?.takeIf { it.isNotEmpty() }
                    val id = shared
                    if (expression == null && id != null) followers.add(Triple(at, style, id))
                    else {
                        val content = if (expression != null) CellValue.Formula(expression)
                        else when (type) {
                            "s" -> value?.toIntOrNull()?.let(strings::getOrNull)?.let { CellValue.Text(it) }
                            "inlineStr" -> CellValue.Text(decoded(inline.toString()))
                            "str", "d" -> value?.let { CellValue.Text(decoded(it)) }
                            "b" -> value?.let { CellValue.Bool(it == "1" || it == "true") }
                            "e" -> CellValue.Error.entries.firstOrNull { it.label == value } ?: CellValue.Error.VALUE
                            else -> value?.toDoubleOrNull()?.takeIf(Double::isFinite)?.let { CellValue.Number(it) }
                        }
                        val cell = SheetCell(content, style)
                        if (id != null) anchors[id] = at to cell
                        sheet[at] = cell
                    }
                }
            }
        }, capture = { it == "t" || it == "v" || it == "f" })) { "Worksheet part is missing" }
        for ((at, style, id) in followers) {
            val (from, template) = anchors[id] ?: continue
            sheet[at] = template.filledFrom(from, at).copy(format = style)
        }
    }

    fun write(book: SheetBook, output: OutputStream) {
        require(book.sheets.all { it.name.length in 1..31 && !invalidSheetName.containsMatchIn(it.name) &&
            !it.name.startsWith('\'') && !it.name.endsWith('\'') }) { "Invalid Excel worksheet name" }
        val strings = linkedMapOf<String, Int>()
        val styles = linkedMapOf(CellFormat() to 0)
        for (sheet in book.sheets) for ((_, cell) in sheet.cells()) {
            (cell.value as? CellValue.Text)?.let { strings.getOrPut(it.text) { strings.size } }
            styles.getOrPut(cell.format) { styles.size }
        }
        OfficeZip(output).use { zip ->
            val worksheets = book.sheets.indices.map { "worksheets/sheet${it + 1}.xml" }
            zip.contentTypes(buildMap {
                put("xl/workbook.xml", MIME_PREFIX + "sheet.main+xml")
                put("xl/styles.xml", MIME_PREFIX + "styles+xml")
                put("xl/sharedStrings.xml", MIME_PREFIX + "sharedStrings+xml")
                worksheets.forEach { put("xl/$it", MIME_PREFIX + "worksheet+xml") }
            })
            zip.relationships("_rels/.rels", listOf(Triple("rId1", "officeDocument", "xl/workbook.xml")))
            zip.relationships("xl/_rels/workbook.xml.rels", worksheets.mapIndexed { index, path ->
                Triple("rId${index + 1}", "worksheet", path)
            } + listOf(Triple("styles", "styles", "styles.xml"), Triple("strings", "sharedStrings", "sharedStrings.xml")))
            zip.part("xl/workbook.xml") {
                append("<workbook xmlns=\"$NS\" xmlns:r=\"$OFFICE_REL\"><sheets>")
                book.sheets.forEachIndexed { index, sheet ->
                    append("<sheet name=\""); xml(sheet.name)
                    append("\" sheetId=\"${index + 1}\" r:id=\"rId${index + 1}\"/>")
                }
                append("</sheets><calcPr fullCalcOnLoad=\"1\"/></workbook>")
            }
            zip.part("xl/sharedStrings.xml") {
                append("<sst xmlns=\"$NS\" uniqueCount=\"${strings.size}\">")
                for (text in strings.keys) {
                    append("<si><t xml:space=\"preserve\">"); xml(encoded(text)); append("</t></si>")
                }
                append("</sst>")
            }
            zip.part("xl/styles.xml") { writeStyles(styles.keys) }
            worksheets.forEachIndexed { index, path ->
                zip.part("xl/$path") { writeSheet(book.sheets[index], strings, styles) }
            }
        }
    }

    private fun Writer.writeStyles(styles: Set<CellFormat>) {
        append("<styleSheet xmlns=\"$NS\"><fonts count=\"2\"><font/><font><b/></font></fonts>")
        append("<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill>")
        append("<fill><patternFill patternType=\"gray125\"/></fill></fills>")
        append("<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>")
        append("<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>")
        append("<cellXfs count=\"${styles.size}\">")
        for (format in styles) {
            val font = if (format.bold) 1 else 0
            val number = when (format.number) {
                CellNumberFormat.GENERAL -> 0
                CellNumberFormat.DECIMAL -> 2
                CellNumberFormat.PERCENT -> 10
                CellNumberFormat.DATE -> 14
            }
            append("<xf numFmtId=\"$number\" fontId=\"$font\" fillId=\"0\" borderId=\"0\" xfId=\"0\"")
            if (font != 0) append(" applyFont=\"1\"")
            if (number != 0) append(" applyNumberFormat=\"1\"")
            if (format.alignment == CellAlignment.AUTO) append("/>")
            else append(" applyAlignment=\"1\"><alignment horizontal=\"${format.alignment.name.lowercase()}\"/></xf>")
        }
        append("</cellXfs><cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles></styleSheet>")
    }

    private fun Writer.writeSheet(sheet: Sheet, strings: Map<String, Int>, styles: Map<CellFormat, Int>) {
        append("<worksheet xmlns=\"$NS\">")
        if (sheet.frozenRows > 0) {
            val n = sheet.frozenRows
            append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"$n\" topLeftCell=\"A${n + 1}\" ")
            append("activePane=\"bottomLeft\" state=\"frozen\"/><selection pane=\"bottomLeft\"/></sheetView></sheetViews>")
        }
        val widths = sheet.columnWidths
        if (widths.isNotEmpty()) {
            append("<cols>")
            for ((column, pixels) in widths) {
                val width = ((pixels - 5) / 7).coerceAtMost(255.0)
                append("<col min=\"${column + 1}\" max=\"${column + 1}\" width=\"$width\" customWidth=\"1\"/>")
            }
            append("</cols>")
        }
        append("<sheetData>")
        var row = -1
        for ((address, cell) in sheet.cells()) {
            if (row != address.row) {
                if (row >= 0) append("</row>")
                row = address.row
                append("<row r=\"${row + 1}\">")
            }
            append("<c r=\"$address\"")
            val style = styles.getValue(cell.format)
            if (style != 0) append(" s=\"$style\"")
            when (val value = cell.value) {
                null -> append("/>")
                is CellValue.Text -> append(" t=\"s\"><v>${strings.getValue(value.text)}</v></c>")
                is CellValue.Number -> append("><v>${value.number}</v></c>")
                is CellValue.Bool -> append(" t=\"b\"><v>${if (value.boolean) 1 else 0}</v></c>")
                is CellValue.Error -> append(" t=\"e\"><v>${if (value == CellValue.Error.CYCLE) "#VALUE!" else value.label}</v></c>")
                is CellValue.Formula -> { append("><f>"); xml(value.expression); append("</f></c>") }
            }
        }
        if (row >= 0) append("</row>")
        append("</sheetData></worksheet>")
    }
}
