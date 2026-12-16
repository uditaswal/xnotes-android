package com.xnotes.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract as Saf
import android.webkit.MimeTypeMap
import com.xnotes.core.md.HandwritingText
import com.xnotes.core.md.MarkdownLinks
import com.xnotes.core.md.MarkdownSource
import com.xnotes.core.md.MarkdownWriter
import com.xnotes.core.md.NoteIndex
import com.xnotes.core.model.Document
import com.xnotes.core.model.ImageItem
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Stroke
import com.xnotes.core.model.TextItem
import com.xnotes.core.text.FlowImage
import com.xnotes.core.text.Paragraph
import com.xnotes.core.text.Run
import com.xnotes.core.util.DocumentKind
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.math.ceil

/** Reads and writes Markdown and its sibling assets through the granted document tree. */
internal class MarkdownNoteStore(private val context: Context, private val imageDir: File) {
    private val resolver = context.contentResolver
    private val imageCodec = AndroidImageCodec()
    private val metadata = android.util.LruCache<String, MarkdownMetadata>(512)

    data class MarkdownMetadata(val colour: Rgba? = null, val pinned: Boolean = false, val icon: String? = null)

    internal data class Entry(val uri: Uri, val id: String, val name: String, val folder: Boolean, val modified: Long, val bytes: Long)

    fun read(uri: String, limit: Int = MAX_NOTE_BYTES, unlock: Boolean = false): MarkdownSource? = runCatching {
        val document = Uri.parse(uri)
        val sealed = VaultFiles.isLocked(context, uri)
        val vault = if (sealed) {
            if (!unlock) return null
            VaultSession.get(VaultFiles.treeOf(document)) ?: return null
        } else null
        val text = resolver.openInputStream(document)?.use { raw ->
            val input = if (vault != null) vault.unlockingStream(raw) else raw
            input.use readUse@{ stream ->
                // Decoded by what the bytes say, so a Latin-1 or UTF-16 note is not saved back with replacement characters.
                val bytes = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    if (bytes.size().toLong() + count > limit.toLong() * 4) return@readUse null
                    bytes.write(buffer, 0, count)
                }
                com.xnotes.core.util.TextDecoding.decode(bytes.toByteArray()).takeIf { it.length <= limit }
            }
        } ?: return@runCatching null
        MarkdownSource(text)
    }.getOrNull()

    fun metadata(uri: String, modified: Long, bytes: Long): MarkdownMetadata {
        val key = "$uri@$modified:$bytes"
        if (modified > 0) metadata.get(key)?.let { return it }
        val source = readHeader(uri)
        val result = MarkdownMetadata(
            Rgba.fromHex(source?.setting("colour")), source?.setting("pinned") == "true",
            com.xnotes.core.md.NoteAppearance.cleanIcon(source?.setting(com.xnotes.core.md.NoteAppearance.ICON_KEY)),
        )
        if (modified > 0) metadata.put(key, result)
        return result
    }

    private fun readHeader(uri: String): MarkdownSource? = runCatching {
        resolver.openInputStream(Uri.parse(uri))?.bufferedReader()?.use { reader ->
            val header = StringBuilder()
            var start = 0
            repeat(MAX_HEADER_CHARS) {
                val char = reader.read()
                if (char >= 0) header.append(char.toChar())
                if (char == '\n'.code || char < 0) {
                    val line = header.substring(start).trimEnd()
                    if (start == 0 && line.removePrefix("\uFEFF") != "---") return@use null
                    if (start > 0 && (line == "---" || line == "...")) return@use MarkdownSource(header.toString())
                    if (char < 0) return@use null
                    start = header.length
                }
            }
            null
        }
    }.getOrNull()

    fun write(uri: String, text: String, previous: String): Boolean =
        VaultFiles.withFolderPolicy { writeChecked(uri, text, previous) }

    private fun writeChecked(uri: String, text: String, previous: String): Boolean {
        if (VaultFiles.isSealed(resolver, uri) != false) return false
        if (text.length > MAX_NOTE_BYTES || read(uri)?.text != previous) return false
        val target = Uri.parse(uri)
        val bytes = text.toByteArray(Charsets.UTF_8)
        var opened = false
        return runCatching {
            val output = resolver.openOutputStream(target, "wt") ?: return false
            opened = true
            output.use { it.write(bytes) }
            true
        }.getOrElse {
            if (opened) runCatching {
                resolver.openOutputStream(target, "wt")?.use { it.write(previous.toByteArray(Charsets.UTF_8)) }
            }
            false
        }
    }

    fun update(uri: String, key: String, value: String): Boolean {
        val source = read(uri) ?: return false
        val changed = source.update(mapOf(key to value)) ?: return false
        return changed == source.text || write(uri, changed, previous = source.text).also { if (it) metadata.evictAll() }
    }

    fun treeOf(uri: Uri): Uri? = runCatching {
        Saf.buildTreeDocumentUri(requireNotNull(uri.authority), Saf.getTreeDocumentId(uri))
    }.getOrNull()

    fun parentId(uri: String, fallbackTree: Uri? = null): String? = runCatching {
        val document = Uri.parse(uri)
        val tree = treeOf(document) ?: fallbackTree ?: return@runCatching null
        val id = Saf.getDocumentId(document)
        val root = Saf.getTreeDocumentId(tree)
        val guessed = id.substringBeforeLast('/', "").ifEmpty { root }
        if (children(tree, guessed).any { it.id == id }) return@runCatching guessed
        var found: String? = null
        walk(tree) { parent, _, entry ->
            if (entry.id == id) found = parent
            found == null
        }
        found
    }.getOrNull()

    fun relativeUri(noteUri: String, destination: String, ignoreCase: Boolean = false): Uri? = runCatching {
        val target = Uri.parse(destination)
        if (target.scheme != null || target.authority != null || destination.startsWith('/')) return@runCatching null
        val segments = target.pathSegments
        if (segments.isEmpty() || segments.any { it == ".." || it == "." || '/' in it || '\\' in it }) return@runCatching null
        val tree = treeOf(Uri.parse(noteUri)) ?: return@runCatching null
        var folder = parentId(noteUri) ?: return@runCatching null
        for ((i, part) in segments.withIndex()) {
            val last = i == segments.lastIndex
            val entries = children(tree, folder)
            val entry = entries.firstOrNull { it.name == part && it.folder != last }
                ?: entries.singleOrNull { ignoreCase && it.name.equals(part, true) && it.folder != last }
                ?: return@runCatching null
            if (last) return@runCatching entry.uri
            folder = entry.id
        }
        null
    }.getOrNull()

    /** Resolves image runs before their paragraphs enter the editor. */
    fun loadFlowImages(noteUri: String, paragraphs: List<Paragraph>) {
        val images = mutableMapOf<String, FlowImage?>()
        val marker = FlowImage.CHARACTER
        for (paragraph in paragraphs) {
            val runs = paragraph.runs.listIterator()
            while (runs.hasNext()) {
                val run = runs.next()
                val path = MarkdownLinks.imageDestination(run.style.link) ?: continue
                if (run.style.image != null || !run.text.startsWith(marker)) continue
                if (path !in images && images.size < MAX_FLOW_IMAGES) {
                    images[path] = relativeUri(noteUri, path)?.let { uri ->
                        readFlowImage(imageDir, imageCodec, ::copyLimited) { resolver.openInputStream(uri) }
                    }
                }
                val image = images[path] ?: continue
                runs.remove()
                for (alt in run.text.removePrefix(marker.toString()).split(marker)) {
                    runs.add(Run(marker.toString(), run.style.copy(image = image.copy(caption = alt))))
                }
            }
        }
    }

    /** Stages an image for the renderer and saves its portable copy beside the note. */
    fun attachFlowImage(noteUri: String, open: () -> InputStream?): Pair<FlowImage, String>? {
        val image = readFlowImage(imageDir, imageCodec, ::copyLimited, open) ?: return null
        val path = runCatching {
            val file = image.source.file
            val mime = imageMime(file) ?: return@runCatching null
            attach(noteUri, "image.${extension(mime, "png")}", mime) { output ->
                file.inputStream().use { copyLimited(it, output) }
            }
        }.getOrNull()
        if (path != null) return image to path
        image.source.file.delete()
        return null
    }

    fun imageMime(file: File): String? = BitmapFactory.Options().apply {
        inJustDecodeBounds = true
        BitmapFactory.decodeFile(file.path, this)
    }.outMimeType

    fun attach(noteUri: String, name: String, mime: String, write: (OutputStream) -> Unit): String? = runCatching {
        val tree = treeOf(Uri.parse(noteUri)) ?: return@runCatching null
        val parent = parentId(noteUri) ?: return@runCatching null
        attachments(tree, parent).add(name, mime, write)
    }.getOrNull()

    fun discardAttachment(noteUri: String, path: String) {
        relativeUri(noteUri, path)?.let { file -> runCatching { Saf.deleteDocument(resolver, file) } }
    }

    /** Copies the assets first, and rolls them back if creation of the Markdown file fails. */
    fun export(tree: Uri, parent: String, document: Document, handwriting: HandwritingText?, create: (String) -> String?): String? {
        val assets = attachments(tree, parent)
        return try {
            val markdown = buildString {
                append(MarkdownWriter.write(document.flow))
                for ((index, page) in document.pages.withIndex()) {
                    for (item in page.items.sortedWith(compareBy({ it.bounds().top }, { it.bounds().left }))) when (item) {
                        is TextItem -> append("\n").append(MarkdownWriter.write(item.flow))
                        is ImageItem -> {
                            val file = item.image.file
                            val mime = imageMime(file) ?: "application/octet-stream"
                            val name = "image-${index + 1}.${extension(mime, "img")}"
                            val path = assets.add(name, mime) { output ->
                                file.inputStream().use { copyLimited(it, output) }
                            }
                            append("\n").append(MarkdownWriter.link("", path, image = true)).append('\n')
                        }
                    }
                    val ink = page.items.filterIsInstance<Stroke>()
                    if (ink.isEmpty()) continue
                    val recognized = runCatching { handwriting?.recognize(ink) }.getOrNull()?.takeIf { it.isNotBlank() }
                    if (recognized != null) {
                        val flow = com.xnotes.core.text.TextFlow()
                        recognized.lines().forEach { flow.paragraphs += com.xnotes.core.text.Paragraph(mutableListOf(com.xnotes.core.text.Run(it))) }
                        append("\n").append(MarkdownWriter.write(flow))
                    } else {
                        val path = assets.add("handwriting-${index + 1}.png", "image/png") { output ->
                            renderInk(ink, output)
                        }
                        append("\n").append(MarkdownWriter.link("handwriting", path, image = true)).append('\n')
                    }
                }
            }
            create(markdown).also { if (it == null) assets.discard() }
        } catch (_: Exception) {
            assets.discard()
            null
        } catch (_: OutOfMemoryError) {
            assets.discard()
            null
        }
    }

    private fun renderInk(ink: List<Stroke>, output: OutputStream) {
        val bounds = ink.map { it.paintBounds() }.reduce { a, b -> a.union(b) }
        val width = bounds.w.coerceAtLeast(1.0) + 8.0
        val height = bounds.h.coerceAtLeast(1.0) + 8.0
        val scale = minOf(2.0, 2048.0 / width, 2048.0 / height)
        val surface = AndroidRasterSurface.create(ceil(scale * width).toInt(), ceil(scale * height).toInt())
        try {
            surface.fill(Rgba(255, 255, 255))
            val renderer = surface.renderer()
            renderer.scale(scale, scale)
            renderer.translate(4.0 - bounds.left, 4.0 - bounds.top)
            ink.forEach { it.paint(renderer) }
            check(surface.bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        } finally {
            surface.bitmap.recycle()
        }
    }

    private fun attachments(tree: Uri, parent: String) = Attachments(tree, parent)

    private inner class Attachments(private val tree: Uri, private val parent: String) {
        private val created = mutableListOf<Uri>()
        private val folder by lazy {
            synchronized(attachmentFolders) {
                children(tree, parent).firstOrNull { it.folder && it.name == "attachments" }?.uri
                    ?: requireNotNull(Saf.createDocument(resolver, Saf.buildDocumentUriUsingTree(tree, parent), Saf.Document.MIME_TYPE_DIR, "attachments"))
            }
        }

        fun add(name: String, mime: String, write: (OutputStream) -> Unit): String {
            val stem = name.substringBeforeLast('.', name).replace(Regex("[^a-zA-Z0-9_-]"), "-").take(64).ifBlank { "attachment" }
            val ext = name.substringAfterLast('.', "").takeIf { it.matches(Regex("[A-Za-z0-9]{1,10}")) }
                ?: extension(mime, "bin")
            val file = requireNotNull(Saf.createDocument(resolver, folder, mime, "$stem-${UUID.randomUUID()}.$ext"))
            created += file
            try {
                requireNotNull(resolver.openOutputStream(file, "wt")).use(write)
                val actual = displayName(file) ?: error("Attachment has no name")
                return "attachments/${Uri.encode(actual)}"
            } catch (e: Throwable) {
                runCatching { Saf.deleteDocument(resolver, file) }
                throw e
            }
        }

        fun discard() = created.forEach { runCatching { Saf.deleteDocument(resolver, it) } }
    }

    fun displayName(uri: Uri): String? = resolver.query(uri, arrayOf(Saf.Document.COLUMN_DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }

    fun copyLimited(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(65536)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return
            total += count
            check(total <= MAX_ASSET_BYTES) { "Attachment is too large" }
            output.write(buffer, 0, count)
        }
    }

    fun children(tree: Uri, parent: String): List<Entry> = buildList {
        visitChildren(tree, parent) { add(it); size < MAX_SCAN_ROWS }
    }

    private fun visitChildren(tree: Uri, parent: String, visit: (Entry) -> Boolean): Boolean {
        val uri = Saf.buildChildDocumentsUriUsingTree(tree, parent)
        return resolver.query(uri, COLUMNS, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                val folder = cursor.getString(2) == Saf.Document.MIME_TYPE_DIR
                val entry = Entry(Saf.buildDocumentUriUsingTree(tree, id), id, name, folder, cursor.getLong(3), cursor.getLong(4))
                if (!visit(entry)) return@use false
            }
            true
        } ?: true
    }

    private fun walk(tree: Uri, visit: (String, String, Entry) -> Boolean) {
        val seen = HashSet<String>()
        var remaining = MAX_SCAN_ROWS
        fun folder(id: String, path: String, depth: Int): Boolean {
            if (depth >= 32 || !seen.add(id)) return true
            return visitChildren(tree, id) { entry ->
                if (--remaining < 0) return@visitChildren false
                val filePath = if (path.isEmpty()) entry.name else "$path/${entry.name}"
                if (entry.name.startsWith('.')) true
                else visit(id, filePath, entry) && (!entry.folder || folder(entry.id, filePath, depth + 1))
            }
        }
        folder(Saf.getTreeDocumentId(tree), "", 0)
    }

    fun pinned(tree: Uri): List<Pair<String, Entry>> = runCatching {
        buildList {
            walk(tree) { parent, _, entry ->
                if (!entry.folder && DocumentKind.ofName(entry.name) == DocumentKind.MARKDOWN &&
                    metadata(entry.uri.toString(), entry.modified, entry.bytes).pinned) add(parent to entry)
                size < MAX_NOTES
            }
        }
    }.getOrDefault(emptyList())

    class Library internal constructor(
        private val notes: Map<String, NoteIndex.Note>,
        private val links: Map<String, Set<String>>,
    ) {
        private val resolver = NoteIndex.Resolver(notes.values)

        fun resolve(uri: String, target: String): NoteIndex.Note? =
            origin(uri)?.let { resolver.resolve(it, target) }

        fun backlinks(uri: String): List<NoteIndex.Note> {
            val destination = origin(uri) ?: return emptyList()
            return links.asSequence().mapNotNull { (key, targets) ->
                val origin = notes[key] ?: return@mapNotNull null
                origin.takeIf {
                    origin != destination && targets.any { resolver.resolve(origin, it) == destination }
                }
            }.sortedBy { it.path.lowercase() }.toList()
        }

        private fun origin(uri: String) = notes[PdfExports.keyOf(uri)]
    }

    /** Reuses link targets for unchanged files and holds only a bounded library in memory. */
    fun index(tree: Uri, active: () -> Boolean): Library = synchronized(indexLock) {
        val dir = File(context.cacheDir, "markdown-index").apply { mkdirs() }
        // Keep the cache for the current library only.
        val store = JsonStore(File(dir, "links.json"))
        val old = store.read().takeIf { it.optString("root") == tree.toString() }?.optJSONObject("notes")
        val updated = JSONObject()
        val notes = linkedMapOf<String, NoteIndex.Note>()
        val links = linkedMapOf<String, Set<String>>()
        var remaining = MAX_INDEX_LINKS
        runCatching {
            walk(tree) { _, path, entry ->
                if (!active()) return@walk false
                if (!entry.folder && DocumentKind.ofName(entry.name) == DocumentKind.MARKDOWN) {
                    val uri = entry.uri.toString()
                    val key = PdfExports.keyOf(uri)
                    notes[key] = NoteIndex.Note(uri, path)
                    val saved = old?.optJSONObject(key)?.takeIf {
                        entry.modified > 0 && it.optLong("modified") == entry.modified && it.optLong("size") == entry.bytes
                    }?.optJSONArray("links")
                    val targets = when {
                        remaining == 0 || entry.bytes > MAX_INDEX_NOTE_CHARS -> emptySet()
                        saved != null -> (0 until minOf(saved.length(), remaining)).map { saved.getString(it) }.toSet()
                        else -> read(uri, MAX_INDEX_NOTE_CHARS)?.let(NoteIndex::targets).orEmpty().take(remaining).toSet()
                    }
                    remaining -= targets.size
                    if (targets.isNotEmpty()) links[key] = targets
                    if (remaining > 0) updated.put(key, JSONObject().put("modified", entry.modified)
                        .put("size", entry.bytes).put("links", JSONArray(targets.toList())))
                }
                notes.size < MAX_NOTES
            }
        }
        if (active()) store.write(JSONObject().put("root", tree.toString()).put("notes", updated))
        Library(notes, links)
    }

    companion object {
        const val MIME = "text/markdown"
        private const val MAX_FLOW_IMAGES = 128
        private const val MAX_NOTE_BYTES = 2 * 1024 * 1024
        private const val MAX_HEADER_CHARS = 64 * 1024
        private const val MAX_ASSET_BYTES = 48L * 1024 * 1024
        private const val MAX_SCAN_ROWS = 16_384
        private const val MAX_NOTES = 4096
        private const val MAX_INDEX_NOTE_CHARS = 256 * 1024
        private const val MAX_INDEX_LINKS = 16_384
        private val attachmentFolders = Any()
        private val indexLock = Any()
        private val COLUMNS = arrayOf(
            Saf.Document.COLUMN_DOCUMENT_ID, Saf.Document.COLUMN_DISPLAY_NAME, Saf.Document.COLUMN_MIME_TYPE,
            Saf.Document.COLUMN_LAST_MODIFIED, Saf.Document.COLUMN_SIZE,
        )

        fun extension(mime: String, fallback: String): String =
            MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: fallback
    }
}
