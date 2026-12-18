package com.xnotes.core.calendar

import com.xnotes.core.history.Command
import com.xnotes.core.history.CompositeCommand
import com.xnotes.core.text.CellIndex
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.TableEditor
import com.xnotes.core.text.TextFlow
import com.xnotes.core.text.Run
import com.xnotes.core.text.CharStyle

/** Updates a daily schedule while keeping every row that contains user text. */
object DailyHoursFlow {
    private val hour = Regex("([01][0-9]|2[0-3]):00")
    private val marker = Regex("Waking hours ([0-9]{2}):00–([0-9]{2}):00")

    private data class Schedule(val table: com.xnotes.core.text.FlowTable, val marker: Int?, val rows: List<Int>)

    private fun find(flow: TextFlow): Schedule? {
        val paras = flow.paragraphs
        val heading = paras.indexOfFirst { it.headingLevel > 0 && it.plainText().equals("Schedule", true) }
        if (heading < 0) return null
        var markerAt: Int? = null
        var index = heading + 1
        while (index < paras.size && paras[index].headingLevel == 0 && paras[index].table == null) {
            if (marker.matches(paras[index].plainText())) markerAt = index
            index++
        }
        val table = paras.getOrNull(index)?.table ?: return null
        val block = CellIndex(paras).blockOf(table) ?: return null
        if (block.cols != 2 || block.rows < 2) return null
        fun cell(row: Int, col: Int): String? {
            if (!block.hasCell(row, col)) return null
            val first = block.cellFirstPara(row, col)
            val last = block.cellLastPara(row, col)
            return paras.subList(first, last + 1).joinToString("\n") { it.plainText() }
        }
        if (!cell(0, 0).orEmpty().equals("Time", true)) return null
        val hours = (1 until block.rows).map { row ->
            hour.matchEntire(cell(row, 0).orEmpty())?.groupValues?.get(1)?.toInt() ?: return null
        }
        if (hours.distinct().size != hours.size) return null
        return Schedule(table, markerAt, hours)
    }

    /** Null means the note no longer has a recognisable hourly schedule. */
    fun current(flow: TextFlow): DailyHours? {
        val schedule = find(flow) ?: return null
        val text = schedule.marker?.let { flow.paragraphs[it].plainText() }
        val match = text?.let(marker::matchEntire)
        return if (match != null) DailyHours.parse("${match.groupValues[1]},${match.groupValues[2]}")
        else DailyHours.parse("${schedule.rows.first()},${schedule.rows.last()}")
    }

    /** Changes the schedule in one undo step. Filled or unfamiliar cells are never deleted. */
    fun change(flow: TextFlow, hours: DailyHours): Command? {
        val schedule = find(flow) ?: return null
        val commands = mutableListOf<Command>()
        val edit = FlowEditor(flow)
        val label = "Waking hours ${hours.label()}"
        val at = schedule.marker
        if (at != null) {
            val p = flow.paragraphs[at]
            edit.replaceRange(FlowRange(FlowPos(at, 0), FlowPos(at, p.length)), label).first?.let(commands::add)
        } else {
            val first = CellIndex(flow.paragraphs).blockOf(schedule.table)?.first ?: return null
            commands += edit.insertParagraphs(first, listOf(Paragraph(mutableListOf(Run(label, CharStyle.DEFAULT)))))
        }
        val tables = TableEditor(flow)
        for (row in schedule.rows.size downTo 1) {
            val block = CellIndex(flow.paragraphs).blockOf(schedule.table) ?: break
            if (schedule.rows[row - 1] in hours.hours()) continue
            val first = block.cellFirstPara(row, 1)
            val last = block.cellLastPara(row, 1)
            if (flow.paragraphs.subList(first, last + 1).all { it.plainText().isBlank() }) {
                tables.deleteRow(schedule.table, row)?.first?.let(commands::add)
            }
        }
        for (h in hours.hours()) {
            val block = CellIndex(flow.paragraphs).blockOf(schedule.table) ?: break
            val existing = (1 until block.rows).map { row ->
                val p = flow.paragraphs[block.cellFirstPara(row, 0)]
                row to (hour.matchEntire(p.plainText())?.groupValues?.get(1)?.toInt() ?: -1)
            }
            if (existing.any { it.second == h }) continue
            val position = (h - hours.wake + 24) % 24
            val row = existing.firstOrNull { (_, value) -> value >= 0 && (value - hours.wake + 24) % 24 > position }?.first ?: block.rows
            val inserted = tables.insertRow(schedule.table, row) ?: break
            commands += inserted.first
            edit.insertText(inserted.second, DailyHours.hourLabel(h)).first?.let(commands::add)
        }
        // Filled rows can survive outside the previous range. Move whole rows so their
        // contents and formatting stay with their hours when the start hour changes.
        val finalBlock = CellIndex(flow.paragraphs).blockOf(schedule.table)
        val ordered = if (finalBlock == null) emptyList() else (1 until finalBlock.rows).mapNotNull { row ->
            hour.matchEntire(flow.paragraphs[finalBlock.cellFirstPara(row, 0)].plainText())
                ?.groupValues?.get(1)?.toInt()
        }.sortedBy { (it - hours.wake + 24) % 24 }
        for ((index, value) in ordered.withIndex()) {
            val block = CellIndex(flow.paragraphs).blockOf(schedule.table) ?: break
            val from = (1 until block.rows).firstOrNull { row ->
                flow.paragraphs[block.cellFirstPara(row, 0)].plainText() == DailyHours.hourLabel(value)
            } ?: continue
            if (from != index + 1) tables.moveRow(schedule.table, from, index + 1)?.let(commands::add)
        }
        return when (commands.size) {
            0 -> null
            1 -> commands.single()
            else -> CompositeCommand(commands)
        }
    }
}
