package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** The Files drawer, its tray entry, the colour option and the drag modifiers must be called from production code. */
class NavExplorerReachableTest {
    @Test fun editorHostsTheDrawer() =
        Reachability.assertAllUsed("ExplorerTree.kt", "EditorExplorerTree")

    @Test fun trayFilesCellIsListedAndOpensTheDrawer() {
        assertTrue(Reachability.mentions("TrayBar.kt", "TrayItem.FILES -> FilesTrayCell"))
        assertTrue(Reachability.mentions("TrayBar.kt", "tray.filesOpen"))
        assertTrue(Reachability.mentions("com/xnotes/ui/ExplorerTree.kt", "shown = tray.filesOpen"))
    }

    @Test fun trayHoldsFilesByDefault() =
        assertTrue(Reachability.mentions("TrayState.kt", "items = listOf(TrayItem.FILES)"))

    @Test fun preferencesShowTheNavigationPanelOption() =
        Reachability.assertAllUsed("ExplorerTreeAppearance.kt", "NavPanelPreference", "rememberNavPanelColors")

    @Test fun openTabsSectionIsInTheDrawer() =
        Reachability.assertAllUsed("ExplorerTreeTabs.kt", "NavOpenTabs")

    @Test fun drawerChangesRefreshTheCurrentFolderThroughRecentMoves() {
        check(Reachability.mentions("Backstage.kt", "LaunchedEffect(root, editor.treeVersion)"))
        check(Reachability.mentions("Backstage.kt", "editor.followBrowseMoves(current)"))
        check(Reachability.mentions("Backstage.kt", "editor.folderChain(root, followed)"))
        Reachability.assertAllUsed("Editor.kt", "followBrowseMoves")
    }

    @Test fun folderTreeIconIsUsed() =
        Reachability.assertAllUsed("XnotesIcons.kt", "folderTree")

    @Test fun dragModifiersAreShared() =
        Reachability.assertAllUsed("ExplorerDrag.kt", "explorerDragSpot", "explorerDragScroll", "ExplorerDragSurface")

    @Test fun homeAndEditorBothHostDragSurface() {
        assertTrue(Reachability.mentions("Backstage.kt", "ExplorerDragSurface("))
        assertTrue(Reachability.mentions("com/xnotes/ui/ExplorerTree.kt", "ExplorerDragSurface("))
    }

    /** Favourites, Tags and Open tabs must not push the folder tree off a short screen. */
    @Test fun drawerSectionsAreCappedAboveTheTree() =
        assertTrue(Reachability.mentions("com/xnotes/ui/ExplorerTree.kt", "Column(Modifier.fillMaxWidth().heightIn(max = sectionsMax).verticalScroll(rememberScrollState()))"))
}
