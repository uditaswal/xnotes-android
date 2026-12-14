package com.xnotes.platform

import com.xnotes.core.tags.TagRename
import com.xnotes.core.util.DocumentKind

/**
 * Renames a tag in every note that carries it, as one batch. Typed Markdown notes are rewritten in place;
 * other kinds (handwritten bundles, PDFs, sheets) cannot be edited this way and are reported as [Plan.skipped].
 * The batch remembers each note's earlier text, so [undo] puts every one back.
 */
internal class NoteTagRenamer(
    private val store: MarkdownNoteStore,
    private val indexer: NoteSearchIndexer,
    private val appContext: android.content.Context,
) {
    /** One note the rename will rewrite, with the text it will have and the text it has now. */
    class Change(val uri: String, val name: String, val before: String, val after: String, val count: Int)

    class Plan(val from: String, val to: String, val changes: List<Change>, val skipped: List<String>) {
        val tagCount: Int get() = changes.sumOf { it.count }
    }

    /** What renaming [from] to [to] under [tree] would change. IO; nothing is written. */
    fun plan(tree: String, from: String, to: String): Plan {
        val changes = ArrayList<Change>()
        val skipped = ArrayList<String>()
        for (hit in indexer.tagNotes(tree, from)) {
            if (DocumentKind.ofName(hit.name) != DocumentKind.MARKDOWN) { skipped.add(hit.name); continue }
            val source = store.read(hit.uri)
            if (source == null) { skipped.add(hit.name); continue }
            val result = TagRename.markdown(source.text, from, to) ?: continue
            changes.add(Change(hit.uri, hit.name, source.text, result.text, result.count))
        }
        return Plan(from, to, changes, skipped)
    }

    /** Writes [plan]. If any note fails, the ones already written are restored and false is returned. IO. */
    fun apply(plan: Plan): Boolean {
        val done = ArrayList<Change>()
        for (change in plan.changes) {
            // A note edited since the plan was made is left alone rather than overwritten.
            val now = store.read(change.uri)?.text
            if (now != change.before || !store.write(change.uri, change.after, previous = change.before)) {
                restore(done)
                return false
            }
            done.add(change)
            NoteSearchIndexer.saved(appContext, change.uri)
        }
        return true
    }

    /** Puts every note of [plan] back as it was. IO. */
    fun undo(plan: Plan): Boolean = restore(plan.changes)

    private fun restore(changes: List<Change>): Boolean {
        var all = true
        for (change in changes) {
            if (store.write(change.uri, change.before, previous = change.after)) NoteSearchIndexer.saved(appContext, change.uri) else all = false
        }
        return all
    }
}
