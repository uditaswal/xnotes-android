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

    @Test fun lockedNoteSyncHasASeparateOptIn() {
        assertTrue(Reachability.mentions("PreferencePages.kt", "R.string.sync_locked_notes"))
        assertTrue(Reachability.mentions("PreferencePages.kt", "SyncEngine.setSyncLockedNotes(it)"))
        assertTrue(Reachability.mentions("SyncStore.kt", "syncLockedNotes = false"))
    }

    @Test fun incomingLockedMarkdownProtectsLocalCommentsBeforeReplacement() {
        assertTrue(Reachability.mentions("SafFolder.kt", "tree.needsCommentSealing(path, from)"))
        assertTrue(Reachability.mentions("SafFolder.kt", "replaceProtectingComments(uri)"))
        assertTrue(Reachability.mentions("Editor.kt", "CommentSidecarStore(appContext, markdownNotes).changeProtection"))
        assertTrue(Reachability.mentions("LocalTree.kt", "VaultFiles.isSealed(resolver, docUri(sidecar.id))"))
    }

    @Test fun syncMovesCarryAttachmentsBehindARecoveryBarrier() {
        assertTrue(Reachability.mentions("SafFolder.kt", "tree.stageMoveAssets(from, to, references)"))
        assertTrue(Reachability.mentions("SafFolder.kt", "assets?.commit()"))
        assertTrue(Reachability.mentions("SafFolder.kt", "assets?.rollback()"))
        assertTrue(Reachability.mentions("LocalTree.kt", "interruptedMoves += path"))
        assertTrue(Reachability.mentions("Syncer.kt", "throw InterruptedAttachmentMove(scan.interruptedMoves.first())"))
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
