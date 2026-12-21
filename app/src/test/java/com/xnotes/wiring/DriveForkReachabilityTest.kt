package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** Ensures upstream sync reaches the fork's sheet and vault protections. */
class DriveForkReachabilityTest {
    @Test fun activeSheetsStayHeldUntilThePendingSaveFinishes() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "SheetScreen(editor"))
        assertTrue(Reachability.mentions("SheetScreen.kt", "SavingFiles.begin(uri.toString())"))
        assertTrue(Reachability.mentions("SheetScreen.kt", "session.commitDraft(); session.save()"))
        assertTrue(Reachability.mentions("SheetScreen.kt", "SavingFiles.end(uri.toString())"))
        assertTrue(Reachability.mentions("SyncEngine.kt", "SavingFiles.isSaving(uri)"))
    }

    @Test fun cloudOnlyItemsDoNotEnterLocalDragAndDrop() {
        assertTrue(Reachability.mentions("ExplorerTiles.kt", "if (e.cloud) this else explorerDragSpot("))
    }

    @Test fun incomingDocumentsConsultVaultProtection() {
        assertTrue(Reachability.mentions("SafFolder.kt", "tree.mayWriteDocument(path, from)"))
        assertTrue(Reachability.mentions("SafFolder.kt", "tree.mayWriteDocument(path, to)"))
        assertTrue(Reachability.mentions("LocalTree.kt", "IncomingDocumentPolicy.allows("))
        assertTrue(Reachability.mentions("LocalTree.kt", "VaultFiles.FOLDER_MARKER"))
        assertTrue(Reachability.mentions("SafFolder.kt", "tree.mayMoveDocument(from, to)"))
        assertTrue(Reachability.mentions("LocalTree.kt", "VaultFiles.allowsRawTransfer("))
        assertTrue(Reachability.mentions("Editor.kt", "VaultFiles.isSealed(appContext.contentResolver, uri) != false"))
    }
}
