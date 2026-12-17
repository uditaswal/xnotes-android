package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class StickyTitleReachabilityTest {
    @Test fun stickyFlagsOfferCopyAndPasteOnLongPress() {
        assertTrue(Reachability.mentions("StickyFlags.kt", "combinedClickable(role = Role.Button, onClick = onOpen, onLongClick = { menu = true })"))
        assertTrue(Reachability.mentions("StickyFlags.kt", "if (onPaste != null && com.xnotes.canvas.ItemClipboard.clip != null)"))
        assertTrue(Reachability.mentions("StickyFlags.kt", "editor.pasteItemsAt(editor.state.fromPageSpace(index, note.item.anchor))"))
        assertTrue(Reachability.mentions("StickyFlags.kt", "editor.pasteItemsAt(flag.item.anchor)"))
    }

    @Test fun bookmarksOpensFromTheToolbarAndKeepsThePanel() {
        assertTrue(Reachability.mentions("Toolbar.kt", "ToolbarItem.BOOKMARKS ->"))
        assertTrue(Reachability.mentions("Toolbar.kt", "editor.sidePanelTab = SidePanelTab.BOOKMARKS"))
        assertTrue(Reachability.mentions("Toolbar.kt", "editor.sidebarVisible = true"))
        assertTrue(Reachability.mentions("SidePanel.kt", "editor.openStickyFromPanel(sticky)"))
        assertTrue(Reachability.mentions("StickyFlags.kt", "session.rename(open.item, it, apply)"))
        assertTrue(Reachability.mentions("StickyCard.kt", "onValueChange = onTitle"))
        Reachability.assertAllUsed("StickyPanel.kt", "openStickyFromPanel")
    }
}
