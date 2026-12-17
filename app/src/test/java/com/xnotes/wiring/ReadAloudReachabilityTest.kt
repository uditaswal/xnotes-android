package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** Read aloud is only done when the tool tray, the PDF tools sheet and the selection menus reach it. */
class ReadAloudReachabilityTest {
    @Test fun theToolTrayCanHoldAReadAloudCellThatStartsAndStopsIt() {
        assertTrue(Reachability.mentions("Tray.kt", "READ_ALOUD(\"read_aloud\")"))
        assertTrue(Reachability.mentions("TrayBar.kt", "TrayItem.READ_ALOUD -> if (ReadAloud.active) ReadAloud.stop() else ReadAloud.start(editor)"))
        assertTrue(Reachability.mentions("TrayBar.kt", "ReadAloud.start(editor)"))
        assertTrue(Reachability.mentions("TrayBar.kt", "TrayItem.READ_ALOUD -> XnotesIcons.speaker"))
        assertTrue(Reachability.mentions("TrayBar.kt", "TrayItem.READ_ALOUD -> R.string.read_aloud"))
    }

    @Test fun theDefaultTrayIsStillOnlyFiles() {
        assertTrue(Reachability.mentions("TrayState.kt", "items = listOf(TrayItem.FILES)"))
    }

    @Test fun thePdfToolsSheetHasAReadAloudTile() {
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.READ -> ReadAloud.start(editor)"))
        assertTrue(Reachability.mentions("PdfToolsHub.kt", "PdfTool.FORMS, PdfTool.READ)"))
    }

    @Test fun bothSelectionMenusHaveReadFromHere() {
        assertTrue(Reachability.mentions("CanvasMenus.kt", "editor.readAloudFromSelection()"))
        Reachability.assertAllUsed("ReadAloud.kt", "readAloudFromSelection")
    }

    @Test fun thePillIsComposedOnceAndTheServiceIsDeclared() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.ReadAloudPill()"))
        Reachability.assertAllUsed("ReadAloudPill.kt", "ReadAloudPill")
        Reachability.assertAllUsed("ReadAloudService.kt", "ReadAloudService")
        Reachability.assertAllUsed("ReadAloudEngine.kt", "AndroidSpeechEngine")
        val manifest = java.io.File("src/main/AndroidManifest.xml").takeIf { it.exists() } ?: java.io.File("app/src/main/AndroidManifest.xml")
        val text = manifest.readText()
        assertTrue(text.contains(".platform.ReadAloudService"))
        assertTrue(text.contains("mediaPlayback"))
        assertTrue(text.contains("FOREGROUND_SERVICE_MEDIA_PLAYBACK"))
    }

    @Test fun playbackChecksTheActiveVoiceAndStopsOnVaultLock() {
        assertTrue(Reachability.mentions("ReadAloudEngine.kt", "if (!hasOfflineVoice(engine))"))
        assertTrue(Reachability.mentions("ReadAloud.kt", "VaultSession.unlockedRoot.first"))
        assertTrue(Reachability.mentions("ReadAloudService.kt", "NotificationCompat.VISIBILITY_PRIVATE"))
    }

    @Test fun theHighlightHookIsCalledFromTheReading() {
        Reachability.assertAllUsed("Editor.kt", "showReadAloudHit")
    }

    @Test fun anOpenTypedNoteCanBeReadAloudFromTheQuickSwitcher() {
        assertTrue(Reachability.mentions("com/xnotes/ui/QuickSwitcher.kt", "if (!atHome) add(QuickItem(ACTION_READ_ALOUD, readAloud, QuickItem.Kind.ACTION))"))
        assertTrue(Reachability.mentions("com/xnotes/ui/QuickSwitcher.kt", "item.id == ACTION_READ_ALOUD -> ReadAloud.start(editor)"))
    }

    /** On a phone the PDF selection bar was wider than the screen; Read aloud and Comment fold into its ⋮ there. */
    @Test fun thePdfSelectionBarKeepsReadAloudReachableOnNarrowScreens() {
        assertTrue(Reachability.mentions("CanvasMenus.kt", "val xPx = (centerX - barWidthPx / 2f).coerceIn(margin, maxX)"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "MenuItem(stringResource(R.string.read_aloud_from_here), XnotesIcons.speaker"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "if (layout.overflow)"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "if (!layout.detailsInline)"))
    }
}
