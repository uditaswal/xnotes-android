package com.xnotes.core.text

import com.xnotes.core.geometry.Rect
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Which headings and toggle blocks are folded on this device. It is view state: nothing
 * here is written to the note, so folding never disturbs a synced file. Paragraphs and
 * quotes are held by identity, so the state follows them through edits.
 */
class FoldState {
    private val headings: MutableSet<Paragraph> = Collections.newSetFromMap(IdentityHashMap())
    private val flipped: MutableSet<FlowQuote> = Collections.newSetFromMap(IdentityHashMap())

    /** True when nothing is folded and no toggle departs from the state the file gave it. */
    val isClear: Boolean get() = headings.isEmpty() && flipped.isEmpty()

    fun isFolded(heading: Paragraph): Boolean = heading in headings

    /** A toggle block starts as its file said (`-` folded) until the reader flips it on this device. */
    fun isFolded(toggle: FlowQuote): Boolean = toggle.startsFolded != (toggle in flipped)

    fun setFolded(heading: Paragraph, folded: Boolean) {
        if (folded) headings += heading else headings -= heading
    }

    fun setFolded(toggle: FlowQuote, folded: Boolean) {
        if (isFolded(toggle) != folded) {
            if (toggle in flipped) flipped -= toggle else flipped += toggle
        }
    }

    /** Opens everything, as a fresh view of the note would not. */
    fun clear() {
        headings.clear()
        flipped.clear()
    }

    /** Forgets headings that are no longer in [paragraphs], so a deleted heading does not linger. */
    fun prune(paragraphs: List<Paragraph>) {
        if (headings.isEmpty()) return
        val live = Collections.newSetFromMap(IdentityHashMap<Paragraph, Boolean>())
        live.addAll(paragraphs)
        headings.retainAll(live)
    }
}

/** A fold chevron laid out on a page: what it folds, where it stands and what a tap on it covers. */
class FoldChevron(
    /** The heading paragraph, or the first paragraph of the toggle block. */
    val para: Int,
    /** The toggle block this folds, or null for a heading. */
    val toggle: FlowQuote?,
    val folded: Boolean,
    /** The chevron's own square. */
    val box: Rect,
    /** What a tap folds from: the chevron, or for a toggle the whole title row. */
    val hit: Rect,
)

/**
 * Fold ranges and the paragraphs a fold hides. A heading folds everything up to the next
 * heading of the same or a higher level; a toggle block, which is a callout written
 * `> [!note]- Title`, folds all of its paragraphs under its title row.
 */
object Folding {

    /** The paragraphs a fold of the heading at [index] hides, or null when it is not a heading or has no body. */
    fun headingRange(paragraphs: List<Paragraph>, index: Int): IntRange? {
        val head = paragraphs.getOrNull(index) ?: return null
        val level = head.headingLevel
        if (level <= 0 || head.table != null) return null
        var end = index
        while (end + 1 < paragraphs.size) {
            val next = paragraphs[end + 1]
            if (next.headingLevel in 1..level) break
            end++
        }
        return if (end > index) (index + 1)..end else null
    }

    /** Whether the paragraph at [index] is a heading that has something to fold. */
    fun foldable(paragraphs: List<Paragraph>, index: Int): Boolean = headingRange(paragraphs, index) != null

    /**
     * Which paragraphs are hidden under [state], or null when none are. Without [toggles] only
     * folded headings count, which tells a toggle hidden by its heading from one folded itself.
     */
    fun hidden(paragraphs: List<Paragraph>, state: FoldState, toggles: Boolean = true): BooleanArray? {
        if (state.isClear && (!toggles || paragraphs.none { p -> p.quote.let { it != null && it.toggle && it.startsFolded } })) return null
        var out: BooleanArray? = null
        fun hide(i: Int) {
            val a = out ?: BooleanArray(paragraphs.size).also { out = it }
            a[i] = true
        }
        for ((i, p) in paragraphs.withIndex()) {
            if (p.headingLevel > 0 && state.isFolded(p)) {
                headingRange(paragraphs, i)?.forEach(::hide)
            }
            val q = p.quote
            if (toggles && q != null && q.toggle && state.isFolded(q)) hide(i)
        }
        return out
    }

    /**
     * Opens whatever hides the paragraph at [index], for a search hit or a caret that landed
     * there. Returns true when something was opened.
     */
    fun reveal(paragraphs: List<Paragraph>, state: FoldState, index: Int): Boolean {
        var changed = false
        val here = paragraphs.getOrNull(index) ?: return false
        val q = here.quote
        if (q != null && q.toggle && state.isFolded(q)) {
            state.setFolded(q, false)
            changed = true
        }
        // Walk back through the headings above: any folded one whose range reaches here is opened.
        for (i in index - 1 downTo 0) {
            val p = paragraphs[i]
            if (p.headingLevel > 0 && state.isFolded(p)) {
                val range = headingRange(paragraphs, i)
                if (range != null && index in range) {
                    state.setFolded(p, false)
                    changed = true
                }
            }
        }
        return changed
    }
}
