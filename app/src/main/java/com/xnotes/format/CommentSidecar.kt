package com.xnotes.format

import com.xnotes.core.comments.CommentAnchoring
import com.xnotes.core.comments.TextAnchor

import com.xnotes.core.model.CommentMessage
import org.json.JSONArray
import org.json.JSONObject

/** One thread of a typed note, as kept in the sidecar file. */
data class SidecarThread(
    val id: String,
    val anchor: TextAnchor,
    val messages: List<CommentMessage>,
    val resolved: Boolean = false,
)

/**
 * The `.<name>.comments.json` file beside a Markdown note. The note's own text stays clean for
 * other editors; the threads live here, anchored by quote plus context.
 */
object CommentSidecar {
    const val VERSION = 1

    /** The sidecar's file name for a note called [noteName], such as `.Plan.md.comments.json`. */
    fun nameFor(noteName: String): String = ".$noteName.comments.json".replace("/", "_")

    /** Whether [fileName] is a sidecar made by [nameFor], so listings can tell it from the note it belongs to. */
    fun isSidecar(fileName: String): Boolean =
        fileName.length > SUFFIX.length + 1 && fileName.startsWith(".") && fileName.endsWith(SUFFIX)

    private const val SUFFIX = ".comments.json"

    fun write(threads: List<SidecarThread>): String {
        val root = JSONObject().put("version", VERSION)
        val array = JSONArray()
        for (t in threads) {
            val messages = JSONArray()
            for (m in t.messages) {
                messages.put(JSONObject().put("id", m.id).put("author", m.author).put("created", m.created).put("text", m.text))
            }
            array.put(
                JSONObject().put("id", t.id).put("resolved", t.resolved)
                    .put("quote", t.anchor.quote).put("before", t.anchor.before).put("after", t.anchor.after)
                    .put("offset", t.anchor.offset).put("messages", messages),
            )
        }
        return root.put("threads", array).toString(2)
    }

    /** The threads in [json], or none when it is unreadable. Damaged entries are skipped. */
    fun read(json: String): List<SidecarThread> = runCatching {
        val array = JSONObject(json).optJSONArray("threads") ?: return emptyList()
        (0 until array.length()).mapNotNull { i ->
            runCatching {
                val o = array.getJSONObject(i)
                val ms = o.getJSONArray("messages")
                val messages = (0 until ms.length()).map { k ->
                    val m = ms.getJSONObject(k)
                    CommentMessage(m.optString("author"), m.optLong("created"), m.optString("text"), m.optString("id").ifBlank { java.util.UUID.randomUUID().toString() })
                }
                SidecarThread(
                    o.getString("id"),
                    TextAnchor(o.optString("quote"), o.optString("before"), o.optString("after"), o.optInt("offset")),
                    messages, o.optBoolean("resolved"),
                )
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    /** Every thread re-anchored against the note's current [text]; the pair's second is false when its quote was lost. */
    fun reanchor(text: String, threads: List<SidecarThread>): List<Pair<SidecarThread, Boolean>> =
        threads.map { t ->
            val fresh = CommentAnchoring.reanchor(text, t.anchor)
            if (fresh != null) t.copy(anchor = fresh) to true else t to false
        }
}
