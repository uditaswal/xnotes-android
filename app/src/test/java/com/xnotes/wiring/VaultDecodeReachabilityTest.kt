package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class VaultDecodeReachabilityTest {
    @Test fun vaultOpenAndRecoveryUseTheBoundedDecoder() {
        assertTrue(Reachability.mentions("Editor.kt", "codec.readVault(input, assets, assets, timing, current)"))
        assertTrue(Reachability.mentions("Editor.kt", "codec.readVault(input, pdf, images, isCurrent"))
        assertTrue(Reachability.mentions("VaultPdfReader.kt", "decode(it, assets, vault::isAvailable)"))
        assertTrue(Reachability.mentions("DocumentCodec.kt", "VaultDecodeZip(input, limits)"))
        assertTrue(Reachability.mentions("DocumentCodec.kt", "validateVaultXml(it, guard)"))
    }
}
