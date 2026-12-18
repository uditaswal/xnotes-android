package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class VaultPdfSaveReachabilityTest {
    @Test fun editorUsesPrivateCheckpointForVaultSnapshots() {
        assertTrue(Reachability.mentions("Editor.kt", "writeVaultPdf(vault, snapshot, title)"))
        assertTrue(Reachability.mentions("Editor.kt", "vault.checkpoint { output.inputStream() }"))
        assertTrue(Reachability.mentions("Editor.kt", "vault.commitCheckpoint(draft) { output.inputStream() }"))
        assertTrue(Reachability.mentions("Editor.kt", "temp = work, vault = vault"))
        assertTrue(Reachability.mentions("Editor.kt", "src?.closeAndWait()"))
        assertTrue(Reachability.mentions("Editor.kt", "invokeOnCompletion { vault?.close() }"))
    }
}
