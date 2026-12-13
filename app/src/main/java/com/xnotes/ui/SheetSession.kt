package com.xnotes.ui

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xnotes.core.history.Command
import com.xnotes.core.history.History
import com.xnotes.core.sheet.CellAddress
import com.xnotes.core.sheet.CellFormat
import com.xnotes.core.sheet.CellValue
import com.xnotes.core.sheet.Sheet
import com.xnotes.core.sheet.SheetBook
import com.xnotes.core.sheet.SheetCell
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

    suspend fun entry(index: Int, address: CellAddress, input: String) = edit(index) { sheet ->
        val old = sheet[address]
        if (old?.inputText().orEmpty() == input) return@edit null
        cellChange(sheet, mapOf(address to SheetCell(CellValue.input(input), old?.format ?: CellFormat())))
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
        if (refreshWidths) widths = book.sheets.map { it.columnWidths }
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

    suspend fun export(destination: Uri, index: Int, format: OfficeFormat) {
        require(destination != uri)
        mutex.withLock { withContext(Dispatchers.IO) { files.exportSheet(destination, book, index, format) } }
    }
}
