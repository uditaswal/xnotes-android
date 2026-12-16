package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** The quick switcher, favourites, icon and cover and typed contents only count if a tap path reaches them. */
class NotionTouchesReachabilityTest {

    @Test fun theQuickSwitcherIsHostedOnceAboveHomeAndTheEditor() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.QuickSwitcherHost(editor, ::openTreeFile)"))
        val file = java.io.File("src/main/java/com/xnotes/EditorActivity.kt").takeIf { it.exists() }
            ?: java.io.File("app/src/main/java/com/xnotes/EditorActivity.kt")
        // Four spaces: the screen's own level, not one of the conditional layers.
        assertTrue("host must not sit in a conditional layer", file.readText().contains("\n    com.xnotes.ui.QuickSwitcherHost("))
    }

    @Test fun ctrlOrCmdKOpensIt() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "KeyEvent.KEYCODE_K && (event.isCtrlPressed || event.isMetaPressed)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.QuickSwitcher.toggle()"))
    }

    @Test fun buttonsOpenItFromTheFilesDrawerAndFromHome() {
        assertTrue(Reachability.mentions("com/xnotes/ui/ExplorerTree.kt", "NavQuickSwitcherRow()"))
        assertTrue(Reachability.mentions("ExplorerTreeFavourites.kt", "{ QuickSwitcher.show() }"))
        assertTrue(Reachability.mentions("Backstage.kt", "Command(XnotesIcons.search, stringResource(R.string.quick_switcher), selected = false) { QuickSwitcher.show() }"))
        assertTrue(Reachability.mentions("Backstage.kt", "RailItem(XnotesIcons.search, stringResource(R.string.quick_switcher), selected = false) { QuickSwitcher.show() }"))
    }

    @Test fun theSwitcherFindsNotesByNameFromTheIndex() {
        assertTrue(Reachability.mentions("com/xnotes/ui/QuickSwitcher.kt", "indexer.names(root)"))
        assertTrue(Reachability.mentions("com/xnotes/ui/QuickSwitcher.kt", "QuickSwitcherRanker.rank("))
        Reachability.assertAllUsed("NoteSearchIndex.kt", "names")
        assertTrue(Reachability.mentions("com/xnotes/ui/QuickSwitcher.kt", "editor.createQuickTypedNote()"))
    }

    @Test fun favouritesShowAtTheTopOfTheDrawerAndCanBeToggledFromARowMenu() {
        assertTrue(Reachability.mentions("com/xnotes/ui/ExplorerTree.kt", "NavFavourites(editor, root, revision, currentUri)"))
        assertTrue(Reachability.mentions("com/xnotes/ui/ExplorerTree.kt", "FavouriteMenuItem(editor, entry)"))
        Reachability.assertAllUsed("ExplorerTreeFavourites.kt", "NavFavourites", "FavouriteMenuItem")
    }

    @Test fun iconAndCoverShowOnTheNoteAndOnTilesAndAreSetFromNoteInfo() {
        assertTrue(Reachability.mentions("TypedNotePane.kt", "NoteCoverAndIcon(editor)"))
        assertTrue(Reachability.mentions("MarkdownNoteUi.kt", "NoteAppearanceRows(editor)"))
        assertTrue(Reachability.mentions("ExplorerTiles.kt", "NoteIconMark(e)"))
        assertTrue(Reachability.mentions("com/xnotes/ui/ExplorerTree.kt", "NoteGlyph(entry,"))
        assertTrue(Reachability.mentions("Editor.kt", "icon = meta?.icon"))
        Reachability.assertAllUsed("NoteAppearanceUi.kt", "NoteCoverAndIcon", "NoteAppearanceRows", "NoteIconMark", "NoteGlyph")
    }

    @Test fun theContentsTabListsHeadingsOfATypedNote() {
        assertTrue(Reachability.mentions("SidePanel.kt", "if (editor.openIsMarkdown) { TypedNoteContents(editor); return }"))
        Reachability.assertAllUsed("TypedNoteContents.kt", "TypedNoteContents")
        Reachability.assertAllUsed("NoteOutline.kt", "NoteOutline")
    }
}
