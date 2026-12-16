package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** Keeps thread actions in rows that leave room for their localized labels. */
class CommentThreadActionsLayoutTest {
    @Test fun destructiveAndStateActionsShareARowAndCloseHasItsOwnRow() {
        assertTrue(Reachability.mentions("CommentLayer.kt", "if (!editor.readOnly) {\n                DialogButtons {\n                    DialogButton(stringResource(R.string.comment_delete)"))
        assertTrue(Reachability.mentions("CommentLayer.kt", "editor.setCommentResolved(row.id, !row.resolved)\n                    }\n                }\n            }\n            DialogButtons {\n                DialogButton(stringResource(R.string.comment_close)"))
    }
}
