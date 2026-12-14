package com.xnotes.ui

import androidx.core.view.doOnLayout
import com.xnotes.core.search.NoteText
import com.xnotes.core.search.SearchHit as DocumentHit
import com.xnotes.core.search.SearchQuery
import com.xnotes.core.search.SearchTarget
import com.xnotes.core.search.SearchText
import com.xnotes.platform.SearchHit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reveals the indexed page, then the matched text when the open note has text geometry for it. */
internal suspend fun Editor.revealLibraryHit(hit: SearchHit) {
    val document = state.document
    if (shownUri?.let { isSameDocument(it, hit.uri) } != true) return
    if (hit.location.target == NoteText.Target.TITLE) return
    sidebarVisible = false
    val location = hit.location
    val page = location.page
    val needle = SearchQuery(hit.match)
    val corpus = librarySearchCorpus()
    val found = when {
        needle.isEmpty -> null
        location.target == NoteText.Target.PDF -> {
            val key = corpus.pdfPages().getOrNull(page)?.takeIf { it >= 0 }
            val text = if (key == null) null else withContext(Dispatchers.IO) { corpus.pdfText(key) }
            val matches = text?.find(needle)
            if (text != null && matches != null && matches.size >= 2) {
                DocumentHit(page, SearchTarget.Pdf, text, matches[0], matches[1])
            } else null
        }
        location.target == NoteText.Target.FLOW || location.target == NoteText.Target.BOX ||
            location.target == NoteText.Target.MARKDOWN -> corpus.typedTexts().firstNotNullOfOrNull { typed ->
            when (location.target) {
                NoteText.Target.FLOW -> if ((typed.target as? SearchTarget.Flow)?.para != location.paragraph) return@firstNotNullOfOrNull null
                NoteText.Target.BOX -> if (typed.target !is SearchTarget.Box || typed.pageOf(0) != page) return@firstNotNullOfOrNull null
                else -> Unit
            }
            val text = SearchText.of(typed.source)
            val matches = text.find(needle)
            for (i in matches.indices step 2) {
                val offset = text.sourceStart(matches[i])
                if (offset < location.start) continue
                val actualPage = typed.pageOf(offset).takeIf { it >= 0 } ?: page
                return@firstNotNullOfOrNull DocumentHit(actualPage, typed.target, text, matches[i], matches[i + 1])
            }
            null
        }
        else -> null
    }
    fun jump() {
        if (state.document !== document) return
        goToPage(found?.page ?: page)
        found?.let(::showSearchHit)
    }
    if (state.didInitialFit) jump() else view.doOnLayout { view.post { jump() } }
}
