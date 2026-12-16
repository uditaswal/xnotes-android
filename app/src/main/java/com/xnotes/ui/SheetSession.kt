package com.xnotes.ui

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.core.history.Command
import com.xnotes.core.history.History
import com.xnotes.core.search.SearchQuery
import com.xnotes.core.sheet.SheetFind
import com.xnotes.core.sheet.SheetMatch
import com.xnotes.core.sheet.SheetReplacement
import com.xnotes.core.sheet.SheetReplaceCommand
import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.CellFormat
import com.xnotes.core.sheet.CellNumberFormat
import com.xnotes.core.sheet.CellValue
import com.xnotes.core.sheet.Sheet
import com.xnotes.core.sheet.SheetBook
import com.xnotes.core.sheet.SheetAxis
import com.xnotes.core.sheet.SheetCell
import com.xnotes.core.sheet.delete
import com.xnotes.core.sheet.insert
import com.xnotes.core.sheet.sortRows
import com.xnotes.core.sheet.filledFrom
import com.xnotes.platform.OfficeFiles
import com.xnotes.platform.OfficeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class SheetDisplayCell(val content: SheetCell, val result: CellValue?)

/** Keeps workbook changes, evaluation and file writes serialized outside the composition. */
internal class SheetSession(
    private val files: OfficeFiles,
    private val uri: Uri,
    private val book: SheetBook,
    private val sealed: Boolean,
) {
    val names = book.sheets.map { it.name }
    private val mutex = Mutex()
    private val history = History(limit = 100)

    var widths by mutableStateOf(book.sheets.map { it.columnWidths })
        private set
    /** How many rows each sheet keeps pinned at the top. */
    var frozen by mutableStateOf(book.sheets.map { it.frozenRows })
        private set
    var revision by mutableStateOf(0)
        private set
    var savedRevision by mutableStateOf(0)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    suspend fun display(index: Int, rows: IntRange, columns: IntRange, selected: CellAddress): Map<CellAddress, SheetDisplayCell> =
        mutex.withLock {
            withContext(Dispatchers.Default) {
                val context = currentCoroutineContext()
                val sheet = book.sheets[index]
                buildMap {
                    if (!rows.isEmpty() && !columns.isEmpty()) {
                        val first = CellAddress(rows.first, columns.first)
                        val last = CellAddress(rows.last, columns.last)
                        for ((address, cell) in sheet.cells(first, last)) {
                            context.ensureActive()
                            put(address, SheetDisplayCell(cell, book.formulas.value(index, address)))
                        }
                    }
                    if (selected !in this) sheet[selected]?.let {
                        put(selected, SheetDisplayCell(it, book.formulas.value(index, selected)))
                    }
                }
            }
        }

    /** The text that rebuilds the cell: its value, or its formula with the equals sign. Empty for a blank cell. */
    suspend fun input(index: Int, address: CellAddress): String =
        mutex.withLock { book.sheets[index][address]?.inputText().orEmpty() }

    private class Draft(val index: Int, val address: CellAddress, val text: String)
    private var pending: Draft? = null

    fun draft(index: Int, address: CellAddress, text: String) {
        pending = Draft(index, address, text)
    }

    fun editing(index: Int, address: CellAddress): Boolean =
        pending?.let { it.index == index && it.address == address } == true

    /** The keyboard Done action is optional. Navigation and exports must also keep the typed value. */
    suspend fun commitDraft() {
        val current = pending ?: return
        entry(current.index, current.address, current.text)
        if (pending === current) pending = null
    }

    private suspend fun entry(index: Int, address: CellAddress, input: String) = edit(index) { sheet ->
        val old = sheet[address]
        if (old?.inputText().orEmpty() == input) return@edit null
        val value = CellValue.input(input)
        val base = old?.format ?: CellFormat()
        // A date formula reads as a date without the user having to ask for it.
        val format = if (value is CellValue.Formula && base.number == CellNumberFormat.GENERAL &&
            value.expression.trimStart().startsWith("TODAY(", ignoreCase = true)) base.copy(number = CellNumberFormat.DATE) else base
        cellChange(sheet, mapOf(address to SheetCell(value, format)))
    }

    /** Inserts a row or column before [at] (or, with [after], after it). */
    suspend fun insertLine(index: Int, axis: SheetAxis, at: Int, after: Boolean = false) =
        whole { insert(index, axis, if (after) at + 1 else at); true }

    suspend fun deleteLine(index: Int, axis: SheetAxis, at: Int) = whole { delete(index, axis, at); true }

    suspend fun sortColumn(index: Int, column: Int, ascending: Boolean) = whole { sortRows(index, column, ascending) }

    suspend fun freeze(index: Int, rows: Int) = edit(index, refreshWidths = true) { sheet ->
        val old = sheet.frozenRows
        val next = rows.coerceIn(0, Sheet.MAX_FROZEN_ROWS)
        if (old == next) null else object : Command {
            override fun redo() { sheet.frozenRows = next }
            override fun undo() { sheet.frozenRows = old }
        }
    }

    suspend fun format(index: Int, address: CellAddress, change: (CellFormat) -> CellFormat) = edit(index) { sheet ->
        val current = sheet[address] ?: SheetCell(null)
        cellChange(sheet, mapOf(address to current.copy(format = change(current.format))))
    }

    suspend fun fill(index: Int, source: CellAddress, target: CellAddress) = edit(index) { sheet ->
        if (source == target) return@edit null
        val rows = minOf(source.row, target.row)..maxOf(source.row, target.row)
        val columns = minOf(source.column, target.column)..maxOf(source.column, target.column)
        require(rows.count().toLong() * columns.count() <= 20_000) { "Fill selection is too large" }
        val original = sheet[source]
        val after = buildMap {
            for (row in rows) for (column in columns) {
                val at = CellAddress(row, column)
                if (at != source) put(at, original?.filledFrom(source, at))
            }
        }
        cellChange(sheet, after)
    }

    suspend fun resize(index: Int, column: Int, width: Double) = edit(index, refreshWidths = true) { sheet ->
        val old = sheet.width(column)
        val next = width.coerceIn(Sheet.MIN_WIDTH, Sheet.MAX_WIDTH)
        if (old == next) null else object : Command {
            override fun redo() = sheet.setWidth(column, next)
            override fun undo() = sheet.setWidth(column, old)
        }
    }

    /** A change that moves rows or columns: undone by putting every sheet's contents back as they were. */
    private suspend fun whole(change: SheetBook.() -> Boolean) {
        mutex.withLock {
            val changed = withContext(NonCancellable + Dispatchers.Default) {
                val before = book.state()
                if (!book.change()) return@withContext false
                val after = book.state()
                history.push(object : Command {
                    override fun redo() = book.restore(after)
                    override fun undo() = book.restore(before)
                })
                true
            }
            if (changed) update(refreshWidths = true)
        }
    }

    suspend fun undo() = historyChange(undo = true)
    suspend fun redo() = historyChange(undo = false)

    private suspend fun edit(index: Int, refreshWidths: Boolean = false, command: (Sheet) -> Command?) {
        mutex.withLock {
            val changed = withContext(NonCancellable + Dispatchers.Default) {
                val edit = command(book.sheets[index]) ?: return@withContext false
                edit.redo()
                history.push(edit)
                true
            }
            if (changed) update(refreshWidths)
        }
    }

    private suspend fun historyChange(undo: Boolean) {
        mutex.withLock {
            if (undo && !history.canUndo || !undo && !history.canRedo) return@withLock
            withContext(NonCancellable + Dispatchers.Default) { if (undo) history.undo() else history.redo() }
            update(refreshWidths = true)
        }
    }

    private fun update(refreshWidths: Boolean) {
        if (refreshWidths) {
            widths = book.sheets.map { it.columnWidths }
            frozen = book.sheets.map { it.frozenRows }
        }
        canUndo = history.canUndo
        canRedo = history.canRedo
        revision++
    }

    private fun cellChange(sheet: Sheet, next: Map<CellAddress, SheetCell?>): Command? {
        val after = next.filter { (address, value) -> sheet[address] != value }
        if (after.isEmpty()) return null
        val before = after.keys.associateWith { sheet[it] }
        return object : Command {
            override fun redo() = apply(after)
            override fun undo() = apply(before)
            private fun apply(changes: Map<CellAddress, SheetCell?>) {
                for ((address, value) in changes) sheet[address] = value
            }
        }
    }

    suspend fun save() {
        mutex.withLock {
            if (savedRevision != revision) {
                withContext(NonCancellable + Dispatchers.IO) { files.saveSheet(uri, book, sealed) }
                savedRevision = revision
            }
        }
    }

    /** Searches the saved cell inputs, including formulas for reporting. */
    suspend fun find(query: SearchQuery, sheet: Int?): List<SheetMatch> =
        mutex.withLock { withContext(Dispatchers.Default) {
            val context = currentCoroutineContext()
            SheetFind.matches(book, query, sheet) { context.ensureActive() }
        } }

    /** Applies all selected occurrences as one history entry across the workbook. */
    suspend fun replace(query: SearchQuery, sheet: Int?, replacement: String, only: SheetMatch?): SheetReplacement {
        commitDraft()
        return mutex.withLock {
            val result = withContext(NonCancellable + Dispatchers.Default) {
                val plan = SheetFind.replacement(book, query, sheet, replacement, only)
                if (plan.cells.isNotEmpty()) {
                    val command = SheetReplaceCommand(book, plan)
                    command.redo()
                    history.push(command)
                }
                plan
            }
            if (result.cells.isNotEmpty()) update(refreshWidths = false)
            result
        }
    }

    /** Writes every sheet as a PDF grid to [destination], a file the user chose. */
    suspend fun exportPdf(destination: Uri) {
        require(destination != uri)
        mutex.withLock { withContext(Dispatchers.IO) { files.exportSheetPdf(destination, book) } }
    }

    /** Draws the workbook as a PDF named [name] beside the sheet; the new file's uri. */
    suspend fun createPdf(tree: String, parent: String, name: String): Uri =
        mutex.withLock { withContext(Dispatchers.IO) { files.createSheetPdf(tree, parent, name, book) } }

    suspend fun export(destination: Uri, index: Int, format: OfficeFormat) {
        require(destination != uri)
        mutex.withLock { withContext(Dispatchers.IO) { files.exportSheet(destination, book, index, format) } }
    }
}
