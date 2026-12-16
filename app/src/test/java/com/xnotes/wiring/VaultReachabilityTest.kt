package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class VaultReachabilityTest {
    @Test fun securityAndTheUnlockScreenAreReachable() {
        assertTrue(Reachability.mentions("PreferencesPane.kt", "VaultSecuritySection(editor)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "VaultHost(editor,"))
        assertTrue(Reachability.mentions("OpenTabs.kt", "vaultNeedsUnlock(app.appContext, uri)"))
        assertTrue(Reachability.mentions("VaultDialogs.kt", "is VaultPrompt.Unlock ->"))
        assertTrue(Reachability.mentions("VaultActions.kt", "VaultPrompt.RemoveFolderLock"))
        assertTrue(Reachability.mentions("VaultDialogs.kt", "R.string.vault_remove_folder_warning"))
        assertTrue(Reachability.mentions("VaultDialogs.kt", "VaultLockScreen("))
    }

    @Test fun explorerTransfersCheckTheVaultFolderBeforeCallingTheProvider() {
        val editor = Reachability.root().walkTopDown().first { it.name == "Editor.kt" }.readText()
        val copy = editor.substringAfter("private fun copyDocumentAs(").substringBefore("fun copyEntriesInto(")
        val move = editor.substringAfter("private fun moveDocumentAs(").substringBefore("// --- autosave")
        assertTrue(copy.substringBefore("DocumentsContract.copyDocument(").contains("VaultFiles.allowsRawTransfer("))
        assertTrue(move.substringBefore("DocumentsContract.moveDocument(").contains("VaultFiles.allowsRawTransfer("))
    }

    @Test fun explorerOffersVaultActionsAndHidesProtectedPreviews() {
        Reachability.assertAllUsed("VaultActions.kt", "VaultEntryMenu", "VaultBadge")
        assertTrue(Reachability.mentions("Backstage.kt", "if (selection.isEmpty()) entryMenu = e"))
        assertTrue(Reachability.mentions("Backstage.kt", "EntryMenuFor(body, entry, true"))
        assertTrue(Reachability.mentions("ExplorerTiles.kt", "VaultEntryMenu(b.editor, e, onDismiss)"))
        assertTrue(Reachability.mentions("com/xnotes/ui/ExplorerTree.kt", "VaultEntryMenu(editor, entry)"))
        assertTrue(Reachability.mentions("ExplorerTiles.kt", "if (vaultEntryLocked(editor, entry) != false) return null"))
        assertTrue(Reachability.mentions("FilePreview.kt", "vaultEntryLocked(b.editor, e) == false"))
        assertTrue(Reachability.mentions("NoteSearchIndexer.kt", "sealed(uri) == false"))
        assertTrue(Reachability.mentions("NoteSearchIndexer.kt", "index.tagPairs(tree)"))
        assertTrue(Reachability.mentions("NoteSearchIndexer.kt", "index.tagNotes(tree, tag)"))
        assertTrue(Reachability.mentions("VaultFiles.kt", "StickyWidgetProvider.forgetPin(context, uri)"))
    }

    /** A PDF's menu points to PDF tools › Protect, and a PDF-only batch says so instead of "failed". */
    @Test fun pdfsArePointedToTheirOwnPassword() {
        assertTrue(Reachability.mentions("VaultActions.kt", "MenuItem(stringResource(R.string.ux_vault_pdf_lock_hint)"))
        assertTrue(Reachability.mentions("VaultActions.kt", "if (entries.isNotEmpty() && entries.none(::vaultCanLock))"))
    }
}
