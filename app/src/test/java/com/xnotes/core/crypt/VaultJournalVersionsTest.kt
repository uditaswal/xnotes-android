package com.xnotes.core.crypt

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultJournalVersionsTest {
    @Test fun laterEditsSurviveAnOlderProviderSave() {
        val versions = VaultJournalVersions()
        val first = versions.changed()
        val epoch = versions.baseEpoch
        val second = versions.changed()
        assertTrue(versions.saved(first))
        assertTrue(versions.canDiscard(first))
        assertFalse(versions.canDiscard(second))
        assertTrue(versions.needsRebase(epoch))
        assertFalse(versions.saved(second))
        assertTrue(versions.canDiscard(second))
    }

    @Test fun restoredRevisionRemainsUntilItsSaveSucceeds() {
        val versions = VaultJournalVersions(initialVersion = 1)
        assertFalse(versions.canDiscard(1))
        val epoch = versions.baseEpoch
        assertFalse(versions.saved(1))
        assertTrue(versions.canDiscard(1))
        assertFalse(versions.needsRebase(epoch))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectSaveForAnUnknownSnapshot() {
        VaultJournalVersions().saved(1)
    }
}
