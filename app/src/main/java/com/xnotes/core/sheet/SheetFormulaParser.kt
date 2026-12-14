package com.xnotes.core.sheet

internal sealed interface SheetExpression {
    data class Literal(val value: CellValue) : SheetExpression
    data class Ref(val sheet: String?, val address: CellAddress) : SheetExpression
    data class Range(val first: Ref, val last: Ref) : SheetExpression
    data class Unary(val op: String, val value: SheetExpression) : SheetExpression
    data class Binary(val op: String, val left: SheetExpression, val right: SheetExpression) : SheetExpression
    data class Call(val name: String, val args: List<SheetExpression>) : SheetExpression
}

internal object SheetFormulaParser {
    private val tokens = Regex(
        """\s+|"(?:[^"]|"")*"|'(?:[^']|'')*'|#[A-Za-z0-9/]+[!?]|(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]+)?|[A-Za-z_$][A-Za-z0-9_.$]*|<=|>=|<>|!=|==|[+\-*/^(),:!=<>]"""
    )
    private val precedence = mapOf(
        "=" to 1, "<>" to 1, "!=" to 1, "==" to 1, "<" to 1, ">" to 1, "<=" to 1, ">=" to 1,
        "+" to 2, "-" to 2, "*" to 3, "/" to 3, "^" to 4,
    )

    private fun tokenize(source: String) = sequence {
        var offset = 0
        while (offset < source.length) {
            val token = tokens.matchAt(source, offset)?.value ?: error("Invalid formula token")
            offset += token.length
            if (token.isNotBlank()) yield(token)
        }
    }

    fun parse(source: String): SheetExpression = try {
        // Limit expression size as well as nesting so a flat chain cannot overflow evaluation.
        val parts = tokenize(source).take(257).toList()
        require(parts.size <= 256)
        Parser(parts).read()
    } catch (_: IllegalArgumentException) {
        SheetExpression.Literal(CellValue.Error.VALUE)
    } catch (_: IllegalStateException) {
        SheetExpression.Literal(CellValue.Error.VALUE)
    }

    /** Move relative references while preserving quoted strings, names and absolute coordinates. */
    fun translate(source: String, rows: Int, columns: Int): String {
        val matches = tokens.findAll(source).filter { it.value.isNotBlank() }.toList()
        var end = 0
        return buildString {
            for ((index, match) in matches.withIndex()) {
                val next = matches.getOrNull(index + 1)?.value
                if (next == "(" || next == "!") continue
                val address = CellAddress.parse(match.value) ?: continue
                val absoluteColumn = match.value.startsWith('$')
                val absoluteRow = '$' in match.value.drop(1)
                val row = address.row + if (absoluteRow) 0 else rows
                val column = address.column + if (absoluteColumn) 0 else columns
                append(source, end, match.range.first)
                if (row !in 0 until CellAddress.ROWS || column !in 0 until CellAddress.COLUMNS) append("#REF!")
                else {
                    if (absoluteColumn) append('$')
                    append(CellAddress.columnName(column))
                    if (absoluteRow) append('$')
                    append(row + 1)
                }
                end = match.range.last + 1
            }
            append(source, end, source.length)
        }
    }

    /**
     * Rewrites the references in [source], a formula on the sheet called [home], after rows
     * ([rows]) or columns were inserted ([delta] above zero) at index [at] or deleted
     * (negative [delta], that many starting at [at]) on the sheet called [target]. References to
     * deleted cells become `#REF!`; ranges shrink or grow; other sheets' references are untouched.
     */
    fun shift(source: String, home: String, target: String, rows: Boolean, at: Int, delta: Int): String {
        val matches = tokens.findAll(source).filter { it.value.isNotBlank() }.toList()
        fun unquote(token: String) = if (token.startsWith('\'')) token.drop(1).dropLast(1).replace("''", "'") else token
        fun sheetAt(index: Int) = if (index >= 2 && matches[index - 1].value == "!") unquote(matches[index - 2].value) else home
        fun lineOf(a: CellAddress) = if (rows) a.row else a.column
        val limit = if (rows) CellAddress.ROWS else CellAddress.COLUMNS
        fun one(n: Int): Int? = when {
            delta > 0 -> if (n >= at) (n + delta).takeIf { it < limit } else n
            n < at -> n
            n < at - delta -> null
            else -> n + delta
        }
        fun text(token: String, a: CellAddress, line: Int): String {
            val absoluteColumn = token.startsWith('$')
            val absoluteRow = '$' in token.drop(1)
            val row = if (rows) line else a.row
            val column = if (rows) a.column else line
            return (if (absoluteColumn) "$" else "") + CellAddress.columnName(column) + (if (absoluteRow) "$" else "") + (row + 1)
        }
        fun address(index: Int): CellAddress? {
            val next = matches.getOrNull(index + 1)?.value
            return if (next == "(" || next == "!") null else CellAddress.parse(matches[index].value)
        }
        return buildString {
            var end = 0
            var i = 0
            while (i < matches.size) {
                val first = address(i)
                if (first == null) { i++; continue }
                val second = if (matches.getOrNull(i + 1)?.value == ":") matches.getOrNull(i + 2)?.let { CellAddress.parse(it.value) } else null
                val last = if (second != null) i + 2 else i
                if (!sheetAt(i).equals(target, ignoreCase = true)) { i = last + 1; continue }
                val replacement = if (second == null) {
                    one(lineOf(first))?.let { text(matches[i].value, first, it) } ?: "#REF!"
                } else {
                    val a = lineOf(first)
                    val b = lineOf(second)
                    val lo = minOf(a, b)
                    val hi = maxOf(a, b)
                    val range = if (delta > 0) one(lo)?.let { l -> (one(hi) ?: (limit - 1)).let { h -> l..h } }
                    else when {
                        hi < at -> lo..hi
                        lo >= at - delta -> (lo + delta)..(hi + delta)
                        else -> {
                            val newLo = if (lo < at) lo else at
                            val newHi = if (hi >= at - delta) hi + delta else at - 1
                            if (newLo <= newHi) newLo..newHi else null
                        }
                    }
                    range?.let { r ->
                        // Keep the ends in the order the formula had them.
                        val (x, y) = if (a <= b) r.first to r.last else r.last to r.first
                        text(matches[i].value, first, x) + ":" + text(matches[last].value, second, y)
                    } ?: "#REF!"
                }
                append(source, end, matches[i].range.first)
                append(replacement)
                end = matches[last].range.last + 1
                i = last + 1
            }
            append(source, end, source.length)
        }
    }

    private class Parser(private val tokens: List<String>) {
        private var index = 0
        private fun peek() = tokens.getOrNull(index)
        private fun take(): String = tokens.getOrNull(index++) ?: error("Missing expression")
        private fun accept(token: String): Boolean {
            if (peek() != token) return false
            index++
            return true
        }

        fun read(): SheetExpression = expression().also { require(peek() == null) }

        private fun expression(minimum: Int = 1): SheetExpression {
            var left = primary()
            while (true) {
                val op = peek() ?: break
                val level = precedence[op] ?: break
                if (level < minimum) break
                take()
                val right = expression(if (op == "^") level else level + 1)
                left = SheetExpression.Binary(op, left, right)
            }
            return left
        }

        private fun primary(): SheetExpression {
            val token = take()
            if (token == "+" || token == "-") return SheetExpression.Unary(token, expression(4))
            if (token == "(") return expression().also { require(accept(")")) }
            if (token.startsWith('"')) return SheetExpression.Literal(CellValue.Text(token.drop(1).dropLast(1).replace("\"\"", "\"")))
            CellValue.Error.entries.firstOrNull { it.label.equals(token, true) }?.let { return SheetExpression.Literal(it) }
            if (accept("(")) {
                val args = mutableListOf<SheetExpression>()
                if (!accept(")")) {
                    do { args.add(expression()) } while (accept(","))
                    require(accept(")"))
                }
                return SheetExpression.Call(token.uppercase(), args)
            }
            val qualified = peek() == "!"
            if (!qualified && peek() != ":") {
                token.toDoubleOrNull()?.let {
                    return SheetExpression.Literal(if (it.isFinite()) CellValue.Number(it) else CellValue.Error.NUM)
                }
                if (token.equals("true", true) || token.equals("false", true)) {
                    return SheetExpression.Literal(CellValue.Bool(token.equals("true", true)))
                }
            }
            val first = reference(token)
            if (!accept(":")) return first ?: SheetExpression.Literal(
                if (qualified || token.lastOrNull()?.isDigit() == true) CellValue.Error.REF else CellValue.Error.NAME
            )
            val last = reference(take())
            return if (first != null && last != null) SheetExpression.Range(first, last)
            else SheetExpression.Literal(CellValue.Error.REF)
        }

        private fun reference(token: String): SheetExpression.Ref? {
            if (!accept("!")) return CellAddress.parse(token)?.let { SheetExpression.Ref(null, it) }
            val name = if (token.startsWith('\'')) token.drop(1).dropLast(1).replace("''", "'") else token
            return CellAddress.parse(take())?.let { SheetExpression.Ref(name, it) }
        }
    }
}

/** Copies a cell as drag-fill would, moving only relative formula references. */
fun SheetCell.filledFrom(source: CellAddress, target: CellAddress): SheetCell {
    val formula = value as? CellValue.Formula ?: return this
    return copy(value = CellValue.Formula(SheetFormulaParser.translate(
        formula.expression, target.row - source.row, target.column - source.column,
    )))
}
