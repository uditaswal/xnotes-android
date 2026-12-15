package com.xnotes.core.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoragePathTest {
    @Test fun existingNotesAndHiddenMetadataAreValid() {
        for (id in listOf("root", "root/.xnotes-vault/keys.bin", "root/a b/日本語.md", "root/a..b"))
            assertTrue(id, StoragePath.validId(id))
    }

    @Test fun idsCannotEscapeOrAliasTheNotesTree() {
        for (id in listOf("", "other/note", "root/", "root//a", "root/.", "root/a/../b", "root/../prefs", "root/a\u0000b"))
            assertFalse(id, StoragePath.validId(id))
        for (name in listOf("", ".", "..", "/abs", "../other", "a/b"))
            assertFalse(name, StoragePath.validName(name))
    }
}
