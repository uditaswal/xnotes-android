package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

class SheetFindReachabilityTest {
    @Test fun sheetMenuOpensTheDialogAndUsesTheSession() {
        assertTrue(Reachability.mentions("SheetMenu.kt", "item(R.string.sheet_find_title"))
        assertTrue(Reachability.mentions("SheetScreen.kt", "SheetFindDialog("))
        assertTrue(Reachability.mentions("SheetScreen.kt", "session.commitDraft(); finding = true"))
        assertTrue(Reachability.mentions("SheetFindDialog.kt", "session.replace("))
        assertTrue(Reachability.mentions("SheetScreen.kt", "camera = view.jump(jump.match.address)"))
        Reachability.assertAllUsed("SheetReplaceCommand.kt", "SheetReplaceCommand")
    }
}
