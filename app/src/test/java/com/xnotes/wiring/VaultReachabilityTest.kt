package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class VaultReachabilityTest {
    @Test fun securityAndTheUnlockScreenAreReachable() {
        assertTrue(Reachability.mentions("PreferencesPane.kt", "VaultSecuritySection(editor)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "VaultHost(editor,"))
        assertTrue(Reachability.mentions("OpenTabs.kt", "vaultNeedsUnlock(app.appContext, uri)"))
        assertTrue(Reachability.mentions("VaultDialogs.kt", "is VaultPrompt.Unlock ->"))
        assertTrue(Reachability.mentions("VaultDialogs.kt", "VaultLockScreen("))
    }

    @Test fun explorerOffersVaultActionsAndHidesProtectedPreviews() {
        Reachability.assertAllUsed("VaultActions.kt", "VaultEntryMenu", "VaultBadge")
        assertTrue(Reachability.mentions("Backstage.kt", "if (selection.isEmpty()) entryMenu = e"))
        assertTrue(Reachability.mentions("Backstage.kt", "EntryMenuFor(body, entry, true"))
        assertTrue(Reachability.mentions("ExplorerTiles.kt", "VaultEntryMenu(b.editor, e, onDismiss)"))
        assertTrue(Reachability.mentions("ExplorerTree.kt", "VaultEntryMenu(editor, entry)"))
        assertTrue(Reachability.mentions("ExplorerTiles.kt", "if (vaultEntryLocked(editor, entry) != false) return null"))
        assertTrue(Reachability.mentions("FilePreview.kt", "vaultEntryLocked(b.editor, e) == false"))
        assertTrue(Reachability.mentions("NoteSearchIndexer.kt", "sealed(uri) == false"))
        assertTrue(Reachability.mentions("NoteSearchIndexer.kt", "index.tagPairs(tree)"))
        assertTrue(Reachability.mentions("NoteSearchIndexer.kt", "index.tagNotes(tree, tag)"))
        assertTrue(Reachability.mentions("VaultFiles.kt", "StickyWidgetProvider.forgetPin(context, uri)"))
    }
}
