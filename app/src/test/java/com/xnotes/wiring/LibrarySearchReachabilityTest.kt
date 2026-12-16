package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchReachabilityTest {
    @Test fun bothEntryPointsShowTheSharedSearch() {
        Reachability.assertAllUsed("SearchHome.kt", "SearchHome", "LibrarySearch")
        assertTrue(Reachability.mentions("Backstage.kt", "BackstageView.HOME -> HomePane("))
        assertTrue(Reachability.mentions("Backstage.kt", "SearchHome(editor) { ExplorerSection("))
        assertTrue(Reachability.mentions("SidePanel.kt", "SidePanelTab.NOTES -> NoteSearchPanel(editor)"))
        assertTrue(Reachability.mentions("NoteSearchPanel.kt", "LibrarySearch(editor, query,"))
    }

    @Test fun startupSavesAndOpeningAreWired() {
        assertTrue(Reachability.mentions("EditorActivity.kt", ".selectRoot(ed.browseRoot)"))
        assertTrue(Reachability.mentions("Editor.kt", "NoteSearchIndexer.saved(appContext, uri)"))
        assertTrue(Reachability.mentions("MarkdownNoteEditor.kt", "NoteSearchIndexer.saved(appContext, uri)"))
        assertTrue(Reachability.mentions("OfficeFiles.kt", "NoteSearchIndexer.saved(context, uri.toString())"))
        Reachability.assertAllUsed("SearchHomeNavigation.kt", "revealLibraryHit")
        assertTrue(Reachability.mentions("EditorActivity.kt", "tabs.open(hit.uri, hit.name, reveal)"))
    }

    /** The foss build's handwriting hint shows only when a search finds nothing, not above every result. */
    @Test fun theHandwritingHintWaitsForAnEmptyResult() =
        assertTrue(Reachability.mentions("SearchHome.kt", "if (root != null && !indexing && hits.isEmpty() && !indexer.supportsHandwriting)"))
}
