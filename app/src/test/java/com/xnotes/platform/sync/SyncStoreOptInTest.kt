package com.xnotes.platform.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SyncStoreOptInTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun lockedNoteSyncStartsOffAndPersistsOnlyForAnEstablishedFolder() {
        val dir = temporary.newFolder()
        val store = SyncStore(dir)
        store.load()
        assertFalse(store.syncLockedNotes)
        assertTrue(store.optOutSaved())
        store.root = "content://notes/tree/root"
        store.syncLockedNotes = true
        store.save()
        val reopened = SyncStore(dir).also { it.load() }
        assertTrue(reopened.syncLockedNotes)
        assertFalse(reopened.optOutSaved())
        reopened.clearAll()
        assertFalse(SyncStore(dir).also { it.load() }.syncLockedNotes)
    }

    @Test fun protectedRecordSurvivesReload() {
        val dir = temporary.newFolder()
        val store = SyncStore(dir)
        store.root = "content://notes/tree/root"
        store.put(com.xnotes.core.sync.SyncRecord("locked.xnote", "id", vaultProtected = true, localMd5 = "local-digest"))
        store.save()
        val record = checkNotNull(SyncStore(dir).also { it.load() }["locked.xnote"])
        assertTrue(record.vaultProtected)
        org.junit.Assert.assertEquals("local-digest", record.localMd5)
    }

    @Test fun unreadableSavedStateDoesNotConfirmOptOut() {
        val dir = temporary.newFolder()
        java.io.File(dir, "state.json").writeText("{")
        assertFalse(SyncStore(dir).optOutSaved())
    }

    @Test fun anOptInWithoutAFolderDoesNotSurviveReload() {
        val dir = temporary.newFolder()
        SyncStore(dir).also { it.syncLockedNotes = true; it.save() }
        assertFalse(SyncStore(dir).also { it.load() }.syncLockedNotes)
    }
}
