package com.xnotes.core.sync

import com.xnotes.core.md.Embeds
import com.xnotes.core.md.MarkdownSource
import com.xnotes.core.md.NoteAppearance
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.Text
import org.commonmark.parser.Parser
import java.net.URLDecoder

/** Relative attachments referenced by a readable Markdown note. */
object MarkdownAssets {
    private val parser = Parser.builder().build()

    /** Returns paths relative to the synced root, including the note's image cover. */
    fun references(notePath: String, text: String): Set<String> {
        val source = MarkdownSource(text)
        val found = linkedSetOf<String>()
        fun add(destination: String?) {
            resolve(notePath, destination ?: return)?.let(found::add)
        }
        add(NoteAppearance.of(source).coverImage)
        fun visit(node: Node) {
            when (node) {
                is Image -> add(node.destination)
                is Link -> add(node.destination)
                is Paragraph -> {
                    // xnotes treats a plain paragraph containing ![[image]] as an embed.
                    val text = StringBuilder()
                    var part = node.firstChild
                    var plain = true
                    while (part != null) {
                        if (part is Text) text.append(part.literal) else plain = false
                        part = part.next
                    }
                    if (plain) Embeds.parse(text.toString())?.takeIf { it.kind == Embeds.Kind.IMAGE }?.let { add(it.target) }
                }
            }
            var child = node.firstChild
            while (child != null) {
                visit(child)
                child = child.next
            }
        }
        visit(parser.parse(source.body))
        return found
    }

    /** Accept relative attachment paths without traversal or encoded separators. */
    private fun resolve(notePath: String, raw: String): String? {
        val path = raw.substringBefore('#').substringBefore('?').removePrefix("./")
        if (path.startsWith('/') || ':' in path.substringBefore('/')) return null
        val parts = path.split('/').map { segment ->
            val decoded = runCatching { URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8") }.getOrNull() ?: return null
            if (decoded.isEmpty() || decoded == "." || decoded == ".." || decoded.any { it == '/' || it == '\\' || it.isISOControl() }) return null
            decoded
        }
        if (parts.dropLast(1).none { it.equals("attachments", ignoreCase = true) }) return null
        return SyncPaths.join(SyncPaths.parent(notePath), parts.joinToString("/"))
    }
}

/** The readable note facts needed to decide which shared attachments may sync. */
data class AttachmentNote(
    val path: String,
    /** Null means the note could not be read or is sealed. */
    val references: Set<String>?,
    /** False for ignored, open, or not-yet-synchronized notes. */
    val eligible: Boolean,
    /** Locked owners require an encrypted Drive copy of every shared attachment. */
    val locked: Boolean = false,
)

/** An attachment is eligible only when it is referenced by a ready note and by no blocked note. */
class AttachmentIndex(notes: Collection<AttachmentNote>, private val unreadFolders: Set<String> = emptySet()) {
    private val blockedFolders = HashSet<String>()
    private val allowed = HashMap<String, MutableSet<String>>()
    private val denied = HashSet<String>()
    private val encrypted = HashSet<String>()

    init {
        for (note in notes) {
            val parent = SyncPaths.parent(note.path)
            val refs = note.references
            if (refs == null) {
                // An unreadable note might refer to any attachment beside it.
                blockedFolders += SyncPaths.key(parent)
                continue
            }
            for (ref in refs) {
                if (!SyncPaths.within(ref, parent) || SyncPaths.key(ref) == SyncPaths.key(parent)) continue
                val relative = if (parent.isEmpty()) ref else ref.substring(parent.length + 1)
                val parts = relative.split('/')
                if (parts.any { it.isEmpty() || it.startsWith(".") } || parts.dropLast(1).none { it.equals("attachments", ignoreCase = true) }) continue
                if (note.eligible) {
                    allowed.getOrPut(SyncPaths.key(ref)) { HashSet() }.add(SyncPaths.key(note.path))
                    if (note.locked) encrypted += SyncPaths.key(ref)
                } else denied += SyncPaths.key(ref)
            }
        }
    }

    fun eligible(path: String): Boolean {
        if (!restorable(path)) return false
        return SyncPaths.key(path) !in denied && blockedFolders.none { SyncPaths.within(path, it) }
    }

    /**
     * Whether a ready note names [path]. Enough to bring back a copy this device never had, as that
     * sends nothing to Drive; never enough to upload, change or delete one.
     */
    fun restorable(path: String): Boolean {
        val parts = path.split('/')
        val index = parts.indexOfLast { it.equals("attachments", ignoreCase = true) }
        if (index < 0 || index == parts.lastIndex || parts.any { it.isEmpty() || it.startsWith(".") }) return false
        if (unreadFolders.any { SyncPaths.within(path, it) }) return false
        return SyncPaths.key(path) in allowed
    }

    /** Any locked owner makes the shared attachment require encryption on Drive. */
    fun requiresEncryption(path: String): Boolean = eligible(path) && SyncPaths.key(path) in encrypted

    /** The notes whose current, eligible references authorize [path]. */
    fun owners(path: String): Set<String> = if (eligible(path)) allowed[SyncPaths.key(path)]?.toSet().orEmpty() else emptySet()
}
