package com.xnotes.core.sheet

import com.xnotes.core.history.Command

/** Restores every affected cell together, including its original value and format. */
class SheetReplaceCommand(private val book: SheetBook, replacement: SheetReplacement) : Command {
    private val after = replacement.cells
    private val before = after.mapValues { (index, cells) ->
        cells.keys.associateWith { book.sheets[index][it] }
    }

    override fun redo() {
        for ((index, cells) in after) for ((address, cell) in cells) book.sheets[index][address] = cell
    }

    override fun undo() {
        for ((index, cells) in before) for ((address, cell) in cells) book.sheets[index][address] = cell
    }
}
