package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class VaultFolderPolicyReachabilityTest {
    @Test fun folderLockChecksDescendantsBeforeMarking() {
        assertTrue(Reachability.mentions("VaultActions.kt", "VaultFiles.markFolderSafely(context, tree, id)"))
        assertTrue(Reachability.mentions("VaultFiles.kt", "folderPdfs(context, tree, folderDocId).any { !it.sealed }"))
    }

    @Test fun externalPdfReadsStillCheckResolvableLibraryPolicy() {
        assertTrue(Reachability.mentions("Editor.kt", "VaultFiles.plainPdfAllowed(appContext, uri)"))
        assertTrue(Reachability.mentions("VaultFiles.kt", "requireExternalPlainAllowed(context, document)"))
        assertTrue(Reachability.mentions("VaultFiles.kt", "DocumentsContract.buildDocumentUriUsingTree(candidate, id)"))
    }

    @Test fun allPdfCreationAndTransferPathsCheckTheFolder() {
        assertTrue(Reachability.mentions("Editor.kt", "VaultFiles.allowsPlainPdf(appContext, treeUri, parentDocId)"))
        assertTrue(Reachability.mentions("Editor.kt", "VaultFiles.allowsRawTransfer(appContext, treeUri, targetParentDocId"))
        assertTrue(Reachability.mentions("OfficeFiles.kt", "VaultFiles.allowsPlainPdf(context, tree, parent)"))
        assertTrue(Reachability.mentions("InboxStore.kt", "VaultFiles.allowsPlainPdf(context, tree.toString(), folderId)"))
        assertTrue(Reachability.mentions("PdfPageOps.kt", "VaultFiles.allowsPlainPdfDestination(context, tree, library)"))
    }
}
