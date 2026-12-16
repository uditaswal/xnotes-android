package com.xnotes.core.handwriting

import com.xnotes.core.history.ReplacePageItems
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.Page
import com.xnotes.core.model.Stroke

/** Page-local ink and source identities captured before handwriting recognition suspends. */
internal class HandwritingSelection(
    private val page: Page,
    private val strokes: List<Stroke>,
) {
    val ink = strokes.map { stroke ->
        InkStroke(List(stroke.sampleCount) { i ->
            InkPoint(stroke.xAt(i), stroke.yAt(i), stroke.tAt(i).toLong())
        })
    }
    val bounds = strokes.map { it.bounds() }.reduce { first, second -> first.union(second) }

    /** The same ink must still be selected at the same positions before it can be replaced. */
    fun matches(currentPage: Page, current: List<Stroke>): Boolean {
        if (page !== currentPage || current.size != strokes.size) return false
        val remaining = current.toSet()
        val onPage = page.items.toSet()
        return strokes.indices.all { index ->
            val stroke = strokes[index]
            val points = ink[index].points
            stroke in remaining && stroke in onPage && stroke.sampleCount == points.size &&
                points.indices.all { i ->
                    val point = points[i]
                    stroke.xAt(i) == point.x && stroke.yAt(i) == point.y && stroke.tAt(i).toLong() == point.t
                }
        }
    }

    /** Put the result at the first replaced stroke and keep the other items in their original order. */
    fun replaceWith(item: CanvasItem): ReplacePageItems {
        val before = page.items.toList()
        val captured = strokes.toSet()
        val first = before.indexOfFirst { it in captured }
        val after = buildList {
            for ((index, old) in before.withIndex()) {
                if (index == first) add(item)
                if (old !in captured) add(old)
            }
        }
        return ReplacePageItems(page, before, after)
    }
}
