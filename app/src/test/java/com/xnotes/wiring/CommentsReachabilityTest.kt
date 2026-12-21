package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** Comments are only done when each entry point is called from production code. */
class CommentsReachabilityTest {
    @Test fun selectionMenusOfPdfInkAndTypedNotesOfferComment() {
        assertTrue(Reachability.mentions("CanvasMenus.kt", "editor.commentOnPdfSelection()"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "host.commentOnSelection()"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "editor.commentOnFlowSelection()"))
        assertTrue(Reachability.mentions("Editor.kt", "commentOnInkSelection()"))
    }

    @Test fun markersAndSheetsAreDrawnForNotesAndTypedNotes() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.CommentLayer(editor)"))
        assertTrue(Reachability.mentions("TypedNotePane.kt", "CommentLayer(editor)"))
    }

    @Test fun sidePanelHasACommentsTab() {
        assertTrue(Reachability.mentions("SidePanel.kt", "SidePanelTab.COMMENTS ->"))
        assertTrue(Reachability.mentions("SidePanel.kt", "SidePanelTab.COMMENTS -> PanelTab(editor, tab, XnotesIcons"))
        Reachability.assertAllUsed("CommentLayer.kt", "CommentsPanel", "CommentLayer")
    }

    /** Eight icon tabs in one 224 dp row left about 26 dp each; rows of four keep every tab tappable. */
    @Test fun sidePanelTabsWrapIntoRowsOfFour() {
        assertTrue(Reachability.mentions("SidePanel.kt", "private const val TABS_PER_ROW = 4"))
        assertTrue(Reachability.mentions("SidePanel.kt", "for (row in tabs.chunked(TABS_PER_ROW))"))
    }

    @Test fun typedDraftsReadExistingThreadsAndFollowTheNoteLock() {
        assertTrue(Reachability.mentions("CommentLayer.kt", "ready && text.isNotBlank()"))
        assertTrue(Reachability.mentions("VaultActions.kt", "sidecars.changeProtection("))
        assertTrue(Reachability.mentions("CommentSidecarStore.kt", "saveText(target, text, protect)"))
    }

    @Test fun authorNameIsSetInPreferences() {
        assertTrue(Reachability.mentions("ForkPreferenceGroups.kt", "CommentAuthorPreference("))
        assertTrue(Reachability.mentions("Preferences.kt", "comment_author"))
    }

    @Test fun exportsCodecsAndSidecarKnowComments() {
        assertTrue(Reachability.mentions("StickyPdfAnnotations.kt", "CommentPdfAnnotations.write"))
        assertTrue(Reachability.mentions("DocumentCodec.kt", "CommentThread.KIND ->"))
        assertTrue(Reachability.mentions("DocumentCodec.kt", "CommentCodec.write"))
        Reachability.assertAllUsed("CommentSidecarStore.kt", "CommentSidecarStore")
        Reachability.assertAllUsed("CommentEditor.kt", "loadSidecar", "postDraft", "replyToComment", "setCommentResolved", "deleteComment", "openComment")
    }

    /** Back or a scrim tap on a typed comment asks first instead of dropping the text. */
    @Test fun aTypedDraftIsNotDiscardedSilently() {
        assertTrue(Reachability.mentions("CommentLayer.kt", "onDismiss = leave,"))
        assertTrue(Reachability.mentions("CommentLayer.kt", "R.string.ux_comment_discard_title"))
    }
}
