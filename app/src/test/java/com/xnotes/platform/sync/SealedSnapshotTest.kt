package com.xnotes.platform.sync

import com.xnotes.core.crypt.Bip39
import com.xnotes.core.crypt.Vault
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SealedSnapshotTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun recognizesSealedCopiesAndRejectsPlainOrShortFiles() {
        val words = Bip39(File("src/main/res/raw/bip39_english.txt").readLines())
        val vault = Vault.create("test".toCharArray(), words, 1_000).vault
        val file = temporary.newFile()
        file.writeBytes(vault.lock("note".toByteArray()))
        assertTrue(isSealedSnapshot(file))
        file.writeText("ordinary note")
        assertFalse(isSealedSnapshot(file))
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertFalse(isSealedSnapshot(file))
    }
}
