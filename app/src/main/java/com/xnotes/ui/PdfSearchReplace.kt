package com.xnotes.ui

import com.xnotes.R
import com.xnotes.canvas.PdfInlineEditCommand
import com.xnotes.canvas.PdfRevisionFile
import com.xnotes.core.history.Command
import com.xnotes.core.model.PdfKey
import com.xnotes.core.search.PdfSearchParagraph
import com.xnotes.core.search.SearchHit
import com.xnotes.core.search.SearchQuery
import com.xnotes.core.search.SearchTarget
import com.xnotes.core.search.planPdfSearch
import com.xnotes.platform.PdfKit
import com.xnotes.platform.PdfKitException
import com.xnotes.platform.PdfKitLimits
import com.xnotes.platform.PdfSearchEdit
import com.xnotes.platform.PdfSearchReplaceReport
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext

/** An applied PDF edit. The caller adds [command] to the same history step as any note edits. */
internal data class PdfSearchApplied(val report: PdfSearchReplaceReport, val command: Command? = null)

/**
 * Replaces one PDF search hit or all hits in the note's PDF pages. Rotated and repeated note
 * pages share their source PDF page, which is edited once. The PDF is written atomically and
 * its revision is returned for the caller's history step.
 */
internal suspend fun Editor.replacePdfSearchMatches(query: SearchQuery, replacement: String, current: SearchHit? = null): PdfSearchApplied {
    val empty = PdfSearchApplied(PdfSearchReplaceReport(0, 0, emptyList()))
    if (query.isEmpty || current != null && current.target != SearchTarget.Pdf) return empty
    val doc = state.document
    if (VaultPdfOwners.contains(doc)) return empty
    val file = doc.pdfFile ?: return empty
    val stamp = PdfFileStamp.of(file)
    val keys = if (current != null) {
        listOfNotNull(doc.pages.getOrNull(current.page)?.pdfKey)
    } else {
        doc.pages.mapNotNull { it.pdfKey }.distinctBy { PdfKey.index(it) }
    }
    val corpus = librarySearchCorpus()
    val context = appContext
    if (readOnly) {
        val count = withContext(Dispatchers.IO) {
            if (current != null) 1 else keys.sumOf { corpus.pdfText(it)?.find(query)?.size?.div(2) ?: 0 }
        }
        val reasons = if (count > 0) listOf(context.getString(R.string.pdf_search_read_only)) else emptyList()
        return PdfSearchApplied(PdfSearchReplaceReport(0, count, reasons))
    }
    val prepared = withContext(Dispatchers.IO) {
        PdfKit.open(PdfKitLimits.read(file, context)).use { kit ->
            val edits = ArrayList<PdfSearchEdit>()
            var skipped = 0
            val reasons = ArrayList<String>()
            for (key in keys) {
                val page = PdfKey.index(key)
                val text = corpus.pdfText(key)
                val matches = text?.find(query) ?: IntArray(0)
                val total = matches.size / 2
                if (text == null || total == 0) {
                    if (current != null) {
                        skipped++
                        reasons += context.getString(R.string.pdf_search_changed)
                    }
                    continue
                }
                val currentFound = current == null || (matches.indices step 2).any { i ->
                    matches[i] == current.start && matches[i + 1] == current.end
                }
                if (current != null && (text.text != current.text.text || !currentFound)) {
                    skipped++
                    reasons += context.getString(R.string.pdf_search_changed)
                    continue
                }
                val blocks = try {
                    kit.inlineBlocks(page)
                } catch (e: PdfKitException) {
                    skipped += if (current == null) total else 1
                    reasons += context.getString(R.string.pdf_search_unavailable)
                    continue
                }
                if (blocks.isEmpty()) {
                    skipped += if (current == null) total else 1
                    reasons += context.getString(R.string.pdf_search_scanned)
                    continue
                }
                val plan = planPdfSearch(query, replacement, text, blocks.map { PdfSearchParagraph(it.index, it.text) }, current?.start, current?.end)
                skipped += plan.skipped
                if (plan.skipped > 0) reasons += context.getString(R.string.pdf_search_unmapped)
                // Grouped and ordinary paragraphs can share an engine index.
                for (change in plan.changes) edits += PdfSearchEdit(page, blocks[change.position], change.text, change.count)
            }
            val report = kit.searchReplace(edits)
            val nativeReasons = report.reasons.map { code ->
                context.getString(when (code) {
                    "invisible" -> R.string.pdf_search_scanned
                    "font" -> R.string.pdf_search_font
                    "changed" -> R.string.pdf_search_changed
                    "ambiguous" -> R.string.pdf_search_unmapped
                    else -> R.string.pdf_search_unavailable
                })
            }
            val combined = PdfSearchReplaceReport(report.replaced, report.skipped + skipped, (reasons + nativeReasons).distinct())
            combined to if (report.replaced > 0) kit.saveRebased() else null
        }
    }
    val (report, bytes) = prepared
    if (bytes == null) return PdfSearchApplied(report)
    if (state.document !== doc) throw PdfKitException(context.getString(R.string.pdf_search_changed))
    val operation = currentCoroutineContext()
    return handOffPdfWrite(
        write = {
            synchronized(PdfFileWrites.lock) {
                if (PdfFileStamp.of(file) != stamp) throw PdfKitException(context.getString(R.string.pdf_search_changed))
                val before = file.length()
                val swap: (File, () -> Boolean) -> Unit = { changedFile, op ->
                    PdfFileWrites.step(this@replacePdfSearchMatches, changedFile, {}, op)
                }
                val incremental = bytes.size > before && PdfFileWrites.startsTheSame(file, bytes)
                val rewrite = if (incremental) null else PdfFileWrites.rewriteStep(this@replacePdfSearchMatches, file, bytes, swap)
                val step = rewrite ?: PdfInlineEditCommand(
                    before, bytes.copyOfRange(before.toInt(), bytes.size),
                    object : PdfRevisionFile {
                        override fun cut(length: Long, expected: Long) = swap(file) { PdfFileWrites.cut(file, length, expected) }
                        override fun append(revision: ByteArray, expected: Long) = swap(file) { PdfFileWrites.append(file, revision, expected) }
                    },
                )
                if (!PdfFileWrites.replace(file, bytes)) {
                    rewrite?.discard()
                    throw PdfKitException(context.getString(R.string.pdf_search_unavailable))
                }
                SearchWrite(step, PdfFileStamp.of(file), before, rewrite)
            }
        },
        accept = { written ->
            if (state.document !== doc || doc.pdfFile != file || readOnly || PdfFileStamp.of(file) != written.stamp) {
                throw PdfKitException(context.getString(R.string.pdf_search_changed))
            }
            pdfReplaced()
            PdfSearchApplied(report, written.command)
        },
        abandon = { written ->
            val restored = withContext(Dispatchers.IO) {
                synchronized(PdfFileWrites.lock) {
                    val restored = if (PdfFileStamp.of(file) != written.stamp) {
                        false
                    } else {
                        val length = file.length()
                        written.rewrite?.restoreBefore(length) ?: PdfFileWrites.cut(file, written.before, length)
                    }
                    if (restored) written.rewrite?.discard()
                    restored
                }
            }
            if (operation.isActive && state.document.pdfFile == file) {
                pdfReplaced()
                if (!restored) message = context.getString(R.string.pdf_search_restore_failed)
            }
            if (!restored) throw PdfKitException(context.getString(R.string.pdf_search_restore_failed))
        },
    )
}

/** What was written, retained until the active document is checked on the main thread. */
private data class SearchWrite(
    val command: Command,
    val stamp: PdfFileStamp,
    val before: Long,
    val rewrite: PdfRewriteStep?,
)
