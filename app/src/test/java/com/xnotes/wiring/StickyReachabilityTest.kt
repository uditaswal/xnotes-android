package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** The sticky feature is only done when each entry point is called from production code. */
class StickyReachabilityTest {
    @Test fun edgeFlagsAreDrawnBesideThePdfPageAndTheCanvas() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.StickySurface(editor)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "com.xnotes.ui.StickySurface(canvas)"))
        Reachability.assertAllUsed("StickyFlags.kt", "StickySurface")
        Reachability.assertAllUsed("StickyCard.kt", "StickyCard")
    }

    @Test fun insertMenuAndLongPressAddAStickyOnPdfsToo() {
        assertTrue(Reachability.mentions("Toolbar.kt", "onSticky = if (editor.canAddSticky)"))
        assertTrue(Reachability.mentions("InfiniteToolbar.kt", "onSticky ="))
        assertTrue(Reachability.mentions("InsertMenu.kt", "R.string.sticky_note_add"))
        assertTrue(Reachability.mentions("CanvasMenus.kt", "host.addStickyNoteAt"))
        // Not gated on the absence of a PDF.
        assertTrue(Reachability.mentions("Editor.kt", "override val canAddSticky: Boolean get() = !readOnly && !canvasOpen && !openIsMarkdown"))
        assertTrue(Reachability.mentions("InteractionController.kt", "canAddSticky()"))
    }

    @Test fun sidePanelListsStickiesInBookmarksAndAnnotations() {
        assertTrue(Reachability.mentions("SidePanel.kt", "StickyPanelRow(sticky.item, page)"))
        assertTrue(Reachability.mentions("SidePanel.kt", "StickyPanelRow(sticky.item, sticky.page)"))
        assertTrue(Reachability.mentions("SidePanel.kt", "SidePanelTab.ANNOTATIONS,"))
        Reachability.assertAllUsed("StickyEditor.kt", "pageStickies", "openStickyFromPanel")
    }

    @Test fun exportsWriteTextAnnotations() {
        assertTrue(Reachability.mentions("Pdf.kt", "StickyPdfAnnotations.write"))
        assertTrue(Reachability.mentions("CanvasPdf.kt", "StickyPdfAnnotations.write"))
    }

    @Test fun bothCodecsKnowTheStickyTag() {
        assertTrue(Reachability.mentions("DocumentCodec.kt", "StickyItem.KIND ->"))
        assertTrue(Reachability.mentions("CanvasCodec.kt", "StickyItem.KIND ->"))
        assertTrue(Reachability.mentions("DocumentCodec.kt", "StickyCodec.write"))
        assertTrue(Reachability.mentions("CanvasCodec.kt", "StickyCodec.write"))
    }

    @Test fun widgetIsDeclaredAndOpensTheApp() {
        val manifest = listOf(java.io.File("src/main/AndroidManifest.xml"), java.io.File("app/src/main/AndroidManifest.xml"))
            .first { it.exists() }.readText()
        assertTrue(manifest.contains(".platform.StickyWidgetProvider"))
        assertTrue(manifest.contains(".platform.StickyWidgetWideProvider"))
        assertTrue(manifest.contains(".platform.StickyWidgetCaptureActivity"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "StickyWidgetProvider.link(this, intent)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "revealWidgetSticky"))
        Reachability.assertAllUsed("StickyWidgetProvider.kt", "StickyWidgetProvider")
        Reachability.assertAllUsed("StickyCard.kt", "StickyWidgetProvider")
    }
}
