package com.xnotes.core.sheet

import org.json.JSONArray
import org.json.JSONObject

/** The portable, versioned representation of a workbook. */
object SheetJson {
    fun write(book: SheetBook): String {
        val sheets = JSONArray()
        for (sheet in book.sheets) {
            val widths = JSONArray()
            for ((column, width) in sheet.columnWidths) widths.put(JSONArray().put(column).put(width))
            val cells = JSONArray()
            for ((address, cell) in sheet.cells()) {
                val (type, value) = when (val content = cell.value) {
                    null -> "blank" to JSONObject.NULL
                    is CellValue.Text -> "text" to content.text
                    is CellValue.Number -> "number" to content.number
                    is CellValue.Bool -> "boolean" to content.boolean
                    is CellValue.Formula -> "formula" to content.expression
                    is CellValue.Error -> "error" to content.name
                }
                cells.put(JSONArray().put(address.toString()).put(type).put(value)
                    .put(cell.format.bold).put(cell.format.number.name).put(cell.format.alignment.name))
            }
            val entry = JSONObject().put("name", sheet.name).put("widths", widths).put("cells", cells)
            if (sheet.frozenRows > 0) entry.put("frozen", sheet.frozenRows)
            sheets.put(entry)
        }
        // An explicit field order also keeps the format stable across Android and JVM org.json.
        return """{"format":"xsheet","version":1,"sheets":$sheets}"""
    }

    fun read(text: String): SheetBook {
        val root = JSONObject(text.removePrefix("\uFEFF"))
        require(root.getString("format") == "xsheet" && root.getInt("version") == 1)
        val sheets = root.getJSONArray("sheets")
        return SheetBook(List(sheets.length()) { i ->
            val obj = sheets.getJSONObject(i)
            Sheet(obj.getString("name")).also { sheet ->
                sheet.frozenRows = obj.optInt("frozen", 0)
                val widths = obj.getJSONArray("widths")
                repeat(widths.length()) { index ->
                    val width = widths.getJSONArray(index)
                    sheet.setWidth(width.getInt(0), width.getDouble(1))
                }
                val cells = obj.getJSONArray("cells")
                repeat(cells.length()) { index ->
                    val entry = cells.getJSONArray(index)
                    val address = requireNotNull(CellAddress.parse(entry.getString(0)))
                    val value = when (entry.getString(1)) {
                        "blank" -> null
                        "text" -> CellValue.Text(entry.getString(2))
                        "number" -> CellValue.Number(entry.getDouble(2))
                        "boolean" -> CellValue.Bool(entry.getBoolean(2))
                        "formula" -> CellValue.Formula(entry.getString(2))
                        "error" -> CellValue.Error.valueOf(entry.getString(2))
                        else -> error("Unknown cell type")
                    }
                    val format = CellFormat(entry.getBoolean(3), CellNumberFormat.valueOf(entry.getString(4)),
                        CellAlignment.valueOf(entry.getString(5)))
                    sheet[address] = SheetCell(value, format)
                }
            }
        })
    }
}
