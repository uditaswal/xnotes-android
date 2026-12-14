package com.xnotes.core.tags

/**
 * A tag and everything under it. [notes] are the notes that carry this very tag, [all] those that carry it or
 * any tag nested below it, so `#court` counts the notes tagged `#court/high` too.
 */
class TagNode(val segment: String, val path: String) {
    val notes: MutableSet<String> = LinkedHashSet()
    val all: MutableSet<String> = LinkedHashSet()
    internal val kids: MutableMap<String, TagNode> = java.util.TreeMap(String.CASE_INSENSITIVE_ORDER)
    val children: List<TagNode> get() = kids.values.sortedWith(compareByDescending<TagNode> { it.all.size }.thenBy { it.segment })
    val count: Int get() = all.size
}

/** One line of the drawer's tag list. */
data class TagRow(val node: TagNode, val depth: Int, val expanded: Boolean)

/** Builds the tag tree from (tag, note) pairs, and lists it for display. */
object TagTree {
    fun build(pairs: List<Pair<String, String>>): List<TagNode> {
        val roots = java.util.TreeMap<String, TagNode>(String.CASE_INSENSITIVE_ORDER)
        for ((tag, note) in pairs) {
            val parts = tag.split('/').filter(String::isNotEmpty)
            if (parts.isEmpty()) continue
            var level: MutableMap<String, TagNode> = roots
            var path = ""
            for ((i, part) in parts.withIndex()) {
                path = if (i == 0) part else "$path/$part"
                val node = level.getOrPut(part) { TagNode(part, path) }
                node.all.add(note)
                if (i == parts.lastIndex) node.notes.add(note)
                level = node.kids
            }
        }
        return roots.values.sortedWith(compareByDescending<TagNode> { it.all.size }.thenBy { it.segment })
    }

    /** The rows to draw: [roots], and the children of every node whose path is in [expanded]. */
    fun rows(roots: List<TagNode>, expanded: Set<String>): List<TagRow> = buildList {
        fun visit(node: TagNode, depth: Int) {
            val open = node.path in expanded && node.kids.isNotEmpty()
            add(TagRow(node, depth, open))
            if (open) node.children.forEach { visit(it, depth + 1) }
        }
        roots.forEach { visit(it, 0) }
    }

    /** Whether [tag] is [of] itself or nested under it. */
    fun isWithin(tag: String, of: String): Boolean = tag == of || tag.startsWith("$of/")
}
