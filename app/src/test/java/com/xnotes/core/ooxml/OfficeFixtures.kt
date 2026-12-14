package com.xnotes.core.ooxml

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * The Word and Excel fixtures of `tools/make-fixtures.py` (the files the device tests import),
 * built in memory so the JVM tests read exactly what the phone will read.
 */
object OfficeFixtures {
    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val S = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val RELS = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val TYPES = "http://schemas.openxmlformats.org/package/2006/content-types"

    /** A 1x1 transparent PNG. */
    val png: ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
        0x89.toByte(), 0x00, 0x00, 0x00, 0x0D, 0x49, 0x44, 0x41, 0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00,
        0x00, 0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(), 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44,
        0xAE.toByte(), 0x42, 0x60, 0x82.toByte(),
    )

    private fun zip(files: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun text(value: String) = value.toByteArray()

    private fun p(vararg runs: String) = "<w:p>${runs.joinToString("")}</w:p>"
    private fun r(value: String, bold: Boolean = false) =
        "<w:r>${if (bold) "<w:rPr><w:b/></w:rPr>" else ""}<w:t xml:space=\"preserve\">$value</w:t></w:r>"

    private fun docx(body: String, extra: Map<String, ByteArray> = emptyMap(), rels: String = ""): ByteArray = zip(buildMap {
        put("[Content_Types].xml", text("""<?xml version="1.0"?><Types xmlns="$TYPES"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Default Extension="png" ContentType="image/png"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>"""))
        put("_rels/.rels", text("""<?xml version="1.0"?><Relationships xmlns="$RELS"><Relationship Id="rId1" Type="$OFFICE/officeDocument" Target="word/document.xml"/></Relationships>"""))
        put("word/document.xml", text("""<?xml version="1.0"?><w:document xmlns:w="$W" xmlns:r="$OFFICE" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"><w:body>$body</w:body></w:document>"""))
        if (rels.isNotEmpty()) put("word/_rels/document.xml.rels", text("""<?xml version="1.0"?><Relationships xmlns="$RELS">$rels</Relationships>"""))
        putAll(extra)
    })

    private val tableXml = "<w:tbl><w:tr><w:tc>${p(r("Item"))}</w:tc><w:tc>${p(r("Fee"))}</w:tc></w:tr>" +
        "<w:tr><w:tc>${p(r("Filing"))}</w:tc><w:tc>${p(r("500"))}</w:tc></w:tr></w:tbl>"

    /** `sample.docx`: a heading, a bold run, and a two-by-two table. */
    fun sampleDocx(): ByteArray = docx(
        "<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr>${r("Engagement letter")}</w:p>" +
            p(r("Bold", bold = true), r(" and plain text.")) + tableXml,
    )

    /** The sample with a picture between the paragraph and the table. */
    fun docxWithImage(): ByteArray = docx(
        "<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr>${r("Exhibit")}</w:p>" +
            "<w:p><w:r><w:drawing><wp:inline><a:graphic><a:graphicData><pic:pic><pic:blipFill><a:blip r:embed=\"rId7\"/></pic:blipFill></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>" +
            tableXml,
        extra = mapOf("word/media/logo.png" to png),
        rels = """<Relationship Id="rId7" Type="$OFFICE/image" Target="media/logo.png"/>""",
    )

    private fun xlsx(sheets: List<Pair<String, String>>, styles: String? = null): ByteArray = zip(buildMap {
        put("[Content_Types].xml", text("""<?xml version="1.0"?><Types xmlns="$TYPES"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/></Types>"""))
        put("_rels/.rels", text("""<?xml version="1.0"?><Relationships xmlns="$RELS"><Relationship Id="rId1" Type="$OFFICE/officeDocument" Target="xl/workbook.xml"/></Relationships>"""))
        put("xl/workbook.xml", text("""<?xml version="1.0"?><workbook xmlns="$S" xmlns:r="$OFFICE"><sheets>${sheets.mapIndexed { i, (name, _) -> "<sheet name=\"$name\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }.joinToString("")}</sheets></workbook>"""))
        val links = sheets.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"$OFFICE/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>" } +
            if (styles != null) "<Relationship Id=\"rIdStyles\" Type=\"$OFFICE/styles\" Target=\"styles.xml\"/>" else ""
        put("xl/_rels/workbook.xml.rels", text("""<?xml version="1.0"?><Relationships xmlns="$RELS">$links</Relationships>"""))
        if (styles != null) put("xl/styles.xml", text("""<?xml version="1.0"?>$styles"""))
        sheets.forEachIndexed { i, (_, xml) -> put("xl/worksheets/sheet${i + 1}.xml", text("""<?xml version="1.0"?><worksheet xmlns="$S">$xml</worksheet>""")) }
    })

    /** `sample.xlsx`: one sheet, "Fees", holding 6, 5 and the formula A1*B1+1 (cached as 31). */
    fun sampleXlsx(): ByteArray = xlsx(listOf(
        "Fees" to """<sheetData><row r="1"><c r="A1"><v>6</v></c><c r="B1"><v>5</v></c><c r="C1"><f>A1*B1+1</f><v>31</v></c></row></sheetData>""",
    ))

    /** Two sheets, a frozen first row, column widths, and a percentage and a date style. */
    fun workbook(): ByteArray = xlsx(
        listOf(
            "Fees" to """<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews><cols><col min="1" max="1" width="20" customWidth="1"/></cols><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Item</t></is></c><c r="B1" t="inlineStr"><is><t>Rate</t></is></c></row><row r="2"><c r="A2" t="inlineStr"><is><t>Filing</t></is></c><c r="B2" s="1"><v>0.25</v></c><c r="C2" s="2"><v>45000</v></c></row></sheetData>""",
            "Notes" to """<sheetData><row r="1"><c r="A1"><f>SUM(Fees!B2:B2)</f></c></row></sheetData>""",
        ),
        styles = """<styleSheet xmlns="$S"><fonts count="1"><font/></fonts><cellXfs count="3"><xf numFmtId="0" fontId="0"/><xf numFmtId="9" fontId="0"/><xf numFmtId="14" fontId="0"/></cellXfs></styleSheet>""",
    )
}
