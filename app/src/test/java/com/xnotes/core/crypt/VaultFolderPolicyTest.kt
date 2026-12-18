package com.xnotes.core.crypt

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultFolderPolicyTest {
    @Test fun documentsMustAlreadyBeSealedInTheSameVault() {
        for (name in listOf("Report.PDF", "note.md", "sheet.xsheet")) {
            assertFalse(VaultFolderPolicy.allowsTransfer(name, false, true, false))
            assertFalse(VaultFolderPolicy.allowsTransfer(name, false, true, null))
            assertFalse(VaultFolderPolicy.allowsTransfer(name, false, false, true))
            assertTrue(VaultFolderPolicy.allowsTransfer(name, false, true, true))
        }
    }

    @Test fun foldersCannotBypassThePolicy() {
        assertFalse(VaultFolderPolicy.allowsTransfer("Folder", true, true, true))
        assertTrue(VaultFolderPolicy.allowsTransfer("image.png", false, false, null))
    }

    @Test fun onlySealedPdfsPermitMarking() {
        assertFalse(VaultFolderPolicy.allowsPdfInFolder(null))
        assertFalse(VaultFolderPolicy.allowsPdfInFolder(false))
        assertTrue(VaultFolderPolicy.allowsPdfInFolder(true))
    }
}
