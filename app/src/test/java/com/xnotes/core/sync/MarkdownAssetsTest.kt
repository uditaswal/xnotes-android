package com.xnotes.core.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownAssetsTest {
    @Test fun findsImagesLinksReferencesAndCoverBesideTheNote() {
        val text = """
            ---
            xnotes:
              cover: attachments/cover.png
            ---
            ![photo](attachments/a%20b.png)
            [audio][sound]

            [sound]: attachments/voice+memo.m4a
        """.trimIndent()
        assertEquals(
            setOf("notes/attachments/cover.png", "notes/attachments/a b.png", "notes/attachments/voice+memo.m4a"),
            MarkdownAssets.references("notes/Plan.md", text),
        )
    }

    @Test fun findsImageEmbedsButNotCodeExamples() {
        val text = """
            ![[attachments/image.png|300]]

            ```
            ![[attachments/example.png]]
            ```
        """.trimIndent()
        assertEquals(setOf("Work/attachments/image.png"), MarkdownAssets.references("Work/Note.md", text))
    }

    @Test fun rejectsTraversalRemoteUrlsAndCodeExamples() {
        val text = """
            ![](attachments/%2e%2e/private.png)
            ![](attachments/a%2fb.png)
            ![](https://example.com/attachments/photo.png)
            `![x](attachments/code.png)`
            ![](../attachments/other.png)
        """.trimIndent()
        assertEquals(emptySet<String>(), MarkdownAssets.references("Plan.md", text))
    }

    @Test fun sharedAttachmentWaitsIfAnIgnoredOrUnreadyNoteAlsoReferencesIt() {
        val path = "Work/attachments/a.png"
        val index = AttachmentIndex(listOf(
            AttachmentNote("Work/allowed.md", setOf(path), true),
            AttachmentNote("Work/ignored.md", setOf(path), false),
        ))
        assertEquals(false, index.eligible(path))
    }

    @Test fun unreadableNoteBlocksAttachmentsOnlyInItsOwnFolder() {
        val index = AttachmentIndex(listOf(
            AttachmentNote("Work/locked.md", null, false),
            AttachmentNote("Work/plain.md", setOf("Work/attachments/a.png"), true),
            AttachmentNote("Home/plain.md", setOf("Home/attachments/b.png"), true),
        ))
        assertEquals(false, index.eligible("Work/attachments/a.png"))
        assertEquals(true, index.eligible("Home/attachments/b.png"))
        assertEquals(false, index.eligible("Home/attachments/unreferenced.png"))
    }

    @Test fun attachmentMustBeBelowItsOwnersAttachmentFolder() {
        val index = AttachmentIndex(listOf(AttachmentNote("Work/plan.md", setOf("Other/attachments/a.png"), true)))
        assertEquals(false, index.eligible("Other/attachments/a.png"))
    }

    @Test fun nestedAttachmentsRemainBlockedByUnreadableOwner() {
        val path = "Work/attachments/nested/attachments/a.png"
        val index = AttachmentIndex(listOf(
            AttachmentNote("Work/plain.md", setOf(path), true),
            AttachmentNote("Work/locked.md", null, false),
        ))
        assertEquals(false, index.eligible(path))
    }

    @Test fun eligibleAttachmentReportsAllOwners() {
        val path = "Work/attachments/a.png"
        val index = AttachmentIndex(listOf(
            AttachmentNote("Work/One.md", setOf(path), true),
            AttachmentNote("Work/Two.md", setOf(path), true),
        ))
        assertEquals(setOf("work/one.md", "work/two.md"), index.owners(path))
    }

    @Test fun aLockedOwnerRequiresEncryptionEvenWhenTheFileIsShared() {
        val path = "Work/attachments/a.png"
        val index = AttachmentIndex(listOf(
            AttachmentNote("Work/plain.md", setOf(path), true),
            AttachmentNote("Work/locked.md", setOf(path), true, locked = true),
        ))
        assertEquals(true, index.eligible(path))
        assertEquals(true, index.requiresEncryption(path))
    }

    @Test fun ignoredLockedOwnerDoesNotAuthorizeAnAttachment() {
        val path = "Work/attachments/a.png"
        val index = AttachmentIndex(listOf(AttachmentNote("Work/locked.md", setOf(path), false, locked = true)))
        assertEquals(false, index.eligible(path))
        assertEquals(false, index.requiresEncryption(path))
    }

    @Test fun nestedRelativeAttachmentsAreOwnedAndBlockedByUnreadableAncestors() {
        val path = "Work/Sub/attachments/photo.png"
        val refs = MarkdownAssets.references("Work/Note.md", "![photo](Sub/attachments/photo.png)")
        assertEquals(setOf(path), refs)
        val index = AttachmentIndex(listOf(
            AttachmentNote("Work/Note.md", refs, true),
            AttachmentNote("Work/Unreadable.md", null, false),
        ))
        assertEquals(false, index.eligible(path))
    }

    @Test fun ignoredParentNoteBlocksSharedNestedAttachment() {
        val path = "Work/Sub/attachments/photo.png"
        val index = AttachmentIndex(listOf(
            AttachmentNote("Work/Note.md", setOf(path), false),
            AttachmentNote("Work/Sub/Other.md", setOf(path), true),
        ))
        assertEquals(false, index.eligible(path))
    }

    @Test fun anUnreadableNeighbourStopsUploadsButNotTheRestoreOfAMissingCopy() {
        val index = AttachmentIndex(
            listOf(
                AttachmentNote("Notes/A.md", setOf("Notes/attachments/a.png"), eligible = true),
                AttachmentNote("Notes/B.md", null, eligible = false),
            ),
        )
        assertFalse(index.eligible("Notes/attachments/a.png"))
        assertTrue(index.restorable("Notes/attachments/a.png"))
        assertFalse(index.restorable("Notes/attachments/unreferenced.png"))
    }
}
