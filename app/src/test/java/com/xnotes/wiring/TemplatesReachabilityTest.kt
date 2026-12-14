package com.xnotes.wiring

import com.xnotes.core.template.TemplateCatalog
import org.junit.Assert.assertTrue
import org.junit.Test

/** The template gallery has to be what New note and an empty typed note really show. */
class TemplatesReachabilityTest {

    @Test fun newTypedNoteAndEmptyNoteBothShowTheGallery() {
        assertTrue(Reachability.mentions("NewNoteScreen.kt", "MarkdownTemplates(markdownTemplate)"))
        assertTrue(Reachability.mentions("TypedNotePane.kt", "MarkdownTemplates(MarkdownNoteTemplate.BLANK"))
        assertTrue(Reachability.mentions("MarkdownNoteUi.kt", "TemplateGallery(selected, showCaption, onSelect)"))
        Reachability.assertAllUsed("TemplatePreviewGallery.kt", "TemplateGallery")
        Reachability.assertAllUsed("TemplatePreviewThumb.kt", "TemplateSketchThumb", "rememberTemplateSketch")
    }

    @Test fun everyCatalogTemplateIsOnTheEnumTheGalleryListsAndFillsItsDates() {
        for (item in TemplateCatalog.items) {
            assertTrue(item.id, Reachability.mentions("MarkdownNoteUi.kt", "\"${item.markdownAsset}\""))
        }
        assertTrue(Reachability.mentions("Editor.kt", "readMarkdownTemplate(appContext.assets, asset)"))
        assertTrue(Reachability.mentions("TypedNoteActions.kt", "readMarkdownTemplate(appContext.assets, asset)"))
    }

    @Test fun recentlyUsedIsRecordedAtCreationAndShownByBothGalleries() {
        assertTrue(Reachability.mentions("Editor.kt", "TemplatePreviewRecents.recordTyped("))
        assertTrue(Reachability.mentions("Editor.kt", "TemplatePreviewRecents.recordPage("))
        assertTrue(Reachability.mentions("TypedNoteActions.kt", "TemplatePreviewRecents.recordTyped("))
        assertTrue(Reachability.mentions("TemplatePreviewGallery.kt", "TemplatePreviewRecents.typed(context)"))
        assertTrue(Reachability.mentions("NewNoteScreen.kt", "TemplatePreviewRecents.pages("))
    }
}
