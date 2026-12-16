package com.xnotes.ui

import com.xnotes.R
import com.xnotes.core.search.SearchHit
import com.xnotes.core.search.SearchTarget
import com.xnotes.core.text.CalloutKind
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowQuote
import com.xnotes.core.text.FlowRange
import com.xnotes.core.text.FoldChevron
import com.xnotes.core.text.Folding

/*
 * Folding in the typed note: the chevron tap, a new toggle block and search unfolding.
 * The fold state itself lives in the layout (see Folding.kt) and is never saved.
 */

/** A tap on a heading's or toggle's chevron folds or opens it. */
internal fun Editor.foldTapped(chevron: FoldChevron) {
    val flow = state.document.flow
    val para = flow.paragraphs.getOrNull(chevron.para) ?: return
    val toggle = chevron.toggle
    if (toggle != null) folds.setFolded(toggle, !chevron.folded) else folds.setFolded(para, !chevron.folded)
    // A caret left inside what just folded would point at nothing, so it moves up to the fold.
    if (!chevron.folded && flowText.active) {
        val hidden = Folding.hidden(flow.paragraphs, folds)
        val sel = flowText.selection
        if (hidden != null && (hidden.getOrNull(sel.start.para) == true || hidden.getOrNull(sel.end.para) == true)) {
            flowText.setSelection(FlowRange.caret(FlowPos(chevron.para, para.length)))
        }
    }
    republishFlow(true)
    flowSelTick++
}

/** A new toggle block, which starts open on this view so what is typed into it shows. */
internal fun Editor.newToggleQuote(): FlowQuote {
    val quote = FlowQuote(CalloutKind.NOTE, toggle = true, title = appContext.getString(R.string.fold_toggle_title))
    folds.setFolded(quote, false)
    return quote
}

/** A search hit inside a fold opens it, so the match can be shown. */
internal fun Editor.unfoldForHit(hit: SearchHit) {
    val target = hit.target as? SearchTarget.Flow ?: return
    if (Folding.reveal(state.document.flow.paragraphs, folds, target.para)) republishFlow(true)
}

/**
 * A caret or an edit that lands inside a fold opens it, so nothing is typed out of sight. Backspace at the
 * start of the paragraph after a folded heading, for one, merges that line into the hidden body.
 */
internal fun Editor.revealFoldAtCaret() {
    if (!openIsMarkdown || !flowText.active) return
    val paragraphs = state.document.flow.paragraphs
    // Headings only: folding a toggle parks the caret on its own title row, which must not reopen it.
    val hidden = Folding.hidden(paragraphs, folds, toggles = false) ?: return
    val sel = flowText.selection
    var opened = false
    for (para in listOf(sel.start.para, sel.end.para)) {
        if (hidden.getOrNull(para) == true && Folding.reveal(paragraphs, folds, para)) opened = true
    }
    if (opened) republishFlow(true)
}
