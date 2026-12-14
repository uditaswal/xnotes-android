package com.xnotes.core.sheet

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.pow

/** Evaluates on demand and invalidates cached dependants when a referenced cell changes. */
class SheetFormulas internal constructor(private val sheets: List<Sheet>) {
    private data class Key(val sheet: Int, val address: CellAddress)
    private data class Area(val sheet: Int, val first: CellAddress, val last: CellAddress) {
        operator fun contains(key: Key) = sheet == key.sheet &&
            key.address.row in first.row..last.row && key.address.column in first.column..last.column
    }
    private class Dependencies {
        val cells = mutableSetOf<Key>()
        val ranges = mutableSetOf<Area>()
    }
    private data class Cached(val value: CellValue, val dependencies: Dependencies)
    private class TooDeep : RuntimeException()

    private val names = sheets.mapIndexed { index, sheet -> sheet.name.lowercase() to index }.toMap()
    private val cache = mutableMapOf<Key, Cached>()
    private val dependants = mutableMapOf<Key, MutableSet<Key>>()
    private val rangeDependants = mutableMapOf<Int, MutableMap<Key, Set<Area>>>()
    private val active = mutableSetOf<Key>()

    init {
        sheets.forEachIndexed { index, sheet ->
            sheet.onValueChange = { invalidate(Key(index, it)) }
            sheet.onStructureChange = ::invalidateAll
        }
    }

    /** Forgets every cached result; rows or columns moved, so no dependency is trustworthy. */
    private fun invalidateAll() {
        cache.clear()
        dependants.clear()
        rangeDependants.clear()
    }

    fun value(sheet: Int, address: CellAddress): CellValue? {
        if (cache.size >= 24_000) {
            cache.clear()
            dependants.clear()
            rangeDependants.clear()
        }
        return try {
            evaluate(Key(sheet, address))
        } catch (_: TooDeep) {
            CellValue.Error.NUM
        }
    }

    private fun invalidate(changed: Key) {
        val pending = ArrayDeque<Key>()
        val visited = mutableSetOf<Key>()
        pending.add(changed)
        while (pending.isNotEmpty()) {
            val key = pending.removeFirst()
            if (!visited.add(key)) continue
            dependants[key]?.let(pending::addAll)
            rangeDependants[key.sheet]?.forEach { (owner, ranges) ->
                if (ranges.any { key in it }) pending.add(owner)
            }
            val old = cache.remove(key)?.dependencies ?: continue
            for (dependency in old.cells) {
                dependants[dependency]?.let {
                    it.remove(key)
                    if (it.isEmpty()) dependants.remove(dependency)
                }
            }
            for (sheet in old.ranges.map { it.sheet }.distinct()) rangeDependants[sheet]?.remove(key)
        }
    }

    private fun evaluate(key: Key): CellValue? {
        val source = sheets[key.sheet][key.address]?.value
        if (source !is CellValue.Formula) return source
        cache[key]?.let { return it.value }
        if (key in active) return CellValue.Error.CYCLE
        if (active.size >= 192) throw TooDeep()
        active.add(key)
        val dependencies = Dependencies()
        val value = try {
            scalar(SheetFormulaParser.parse(source.expression), key.sheet, dependencies) ?: ZERO
        } finally {
            active.remove(key)
        }
        cache[key] = Cached(value, dependencies)
        for (target in dependencies.cells) dependants.getOrPut(target) { mutableSetOf() }.add(key)
        for ((sheet, ranges) in dependencies.ranges.groupBy { it.sheet }) {
            rangeDependants.getOrPut(sheet) { mutableMapOf() }[key] = ranges.toSet()
        }
        return value
    }

    private fun sheet(name: String?, fallback: Int) = if (name == null) fallback else names[name.lowercase()]

    private fun scalar(expr: SheetExpression, sheet: Int, deps: Dependencies): CellValue? = when (expr) {
        is SheetExpression.Literal -> expr.value
        is SheetExpression.Ref -> {
            val target = sheet(expr.sheet, sheet)
            if (target == null) CellValue.Error.REF
            else {
                val key = Key(target, expr.address)
                deps.cells.add(key)
                evaluate(key)
            }
        }
        is SheetExpression.Range -> CellValue.Error.VALUE
        is SheetExpression.Unary -> {
            val value = scalar(expr.value, sheet, deps)
            if (value is CellValue.Error) value
            else numeric(value)?.let { number(if (expr.op == "-") -it else it) } ?: CellValue.Error.VALUE
        }
        is SheetExpression.Binary -> binary(expr.op, scalar(expr.left, sheet, deps), scalar(expr.right, sheet, deps))
        is SheetExpression.Call -> call(expr, sheet, deps)
    }

    private fun values(expr: SheetExpression, sheet: Int, deps: Dependencies): Sequence<CellValue?> {
        if (expr !is SheetExpression.Range) return sequenceOf(scalar(expr, sheet, deps))
        val a = expr.first.address
        val b = expr.last.address
        val target = sheet(expr.first.sheet, sheet)
        if (target == null || sheet(expr.last.sheet, target) != target) return sequenceOf(CellValue.Error.REF)
        val first = CellAddress(minOf(a.row, b.row), minOf(a.column, b.column))
        val last = CellAddress(maxOf(a.row, b.row), maxOf(a.column, b.column))
        deps.ranges.add(Area(target, first, last))
        return sheets[target].cells(first, last).map { (address, _) -> evaluate(Key(target, address)) }
    }

    private fun binary(op: String, left: CellValue?, right: CellValue?): CellValue {
        if (left is CellValue.Error) return left
        if (right is CellValue.Error) return right
        val a = numeric(left)
        val b = numeric(right)
        if (op in comparisons) {
            val order = if (a != null && b != null) a.compareTo(b)
            else left?.display().orEmpty().compareTo(right?.display().orEmpty(), ignoreCase = true)
            return CellValue.Bool(when (op) {
                "=", "==" -> order == 0
                "<>", "!=" -> order != 0
                "<" -> order < 0
                ">" -> order > 0
                "<=" -> order <= 0
                else -> order >= 0
            })
        }
        if (a == null || b == null) return CellValue.Error.VALUE
        if (op == "/" && b == 0.0) return CellValue.Error.DIV_ZERO
        return number(when (op) {
            "+" -> a + b
            "-" -> a - b
            "*" -> a * b
            "/" -> a / b
            else -> a.pow(b)
        })
    }

    private fun call(expr: SheetExpression.Call, sheet: Int, deps: Dependencies): CellValue? {
        val args = expr.args
        fun arg(index: Int) = scalar(args[index], sheet, deps)
        when (expr.name) {
            "TODAY" -> {
                if (args.isNotEmpty()) return CellValue.Error.VALUE
                return number(SheetFormatting.serial(java.time.LocalDate.now()))
            }
            "IF" -> {
                if (args.size !in 2..3) return CellValue.Error.VALUE
                val condition = arg(0)
                if (condition is CellValue.Error) return condition
                val test = numeric(condition) ?: return CellValue.Error.VALUE
                return if (test != 0.0) arg(1) else if (args.size == 3) arg(2) else CellValue.Bool(false)
            }
            "ROUND", "ABS" -> {
                if (args.size != (if (expr.name == "ABS") 1 else 2)) return CellValue.Error.VALUE
                val value = arg(0)
                if (value is CellValue.Error) return value
                val n = numeric(value) ?: return CellValue.Error.VALUE
                if (expr.name == "ABS") return number(abs(n))
                val digits = arg(1)
                if (digits is CellValue.Error) return digits
                val scale = numeric(digits) ?: return CellValue.Error.VALUE
                if (scale !in -308.0..308.0) return CellValue.Error.NUM
                return number(BigDecimal.valueOf(n).setScale(scale.toInt(), RoundingMode.HALF_UP).toDouble())
            }
            "SUM", "AVERAGE", "MIN", "MAX", "COUNT", "CONCAT" -> {
                val text = StringBuilder()
                var count = 0
                var sum = 0.0
                var min = Double.POSITIVE_INFINITY
                var max = Double.NEGATIVE_INFINITY
                for (arg in args) for (value in values(arg, sheet, deps)) {
                    if (value is CellValue.Error) return value
                    if (expr.name == "CONCAT") {
                        text.append(value?.display().orEmpty())
                        if (text.length > 32_767) return CellValue.Error.VALUE
                        continue
                    }
                    val numeric = if (arg is SheetExpression.Range || arg is SheetExpression.Ref) {
                        (value as? CellValue.Number)?.number
                    } else value?.let(::numeric)
                    if (numeric == null) continue
                    count++
                    sum += numeric
                    min = minOf(min, numeric)
                    max = maxOf(max, numeric)
                }
                return when (expr.name) {
                    "AVERAGE" -> if (count == 0) CellValue.Error.DIV_ZERO else number(sum / count)
                    "MIN" -> if (count == 0) ZERO else number(min)
                    "MAX" -> if (count == 0) ZERO else number(max)
                    "COUNT" -> number(count.toDouble())
                    "CONCAT" -> CellValue.Text(text.toString())
                    else -> number(sum)
                }
            }
            else -> return CellValue.Error.NAME
        }
    }

    private fun numeric(value: CellValue?): Double? = when (value) {
        null -> 0.0
        is CellValue.Number -> value.number
        is CellValue.Bool -> if (value.boolean) 1.0 else 0.0
        is CellValue.Text -> value.text.toDoubleOrNull()?.takeIf(Double::isFinite)
        else -> null
    }

    private fun number(value: Double): CellValue =
        if (value.isFinite()) CellValue.Number(if (value == 0.0) 0.0 else value) else CellValue.Error.NUM

    private companion object {
        val ZERO = CellValue.Number(0.0)
        val comparisons = setOf("=", "==", "<>", "!=", "<", ">", "<=", ">=")
    }
}
