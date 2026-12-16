package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** Tags are only done when the drawer section, the typing menu and the index all reach production code. */
class TagsReachabilityTest {
    @Test fun drawerShowsTheTagsSection() {
        Reachability.assertAllUsed("TagsPane.kt", "NavTags")
        assertTrue(Reachability.mentions("com/xnotes/ui/ExplorerTree.kt", "NavTags(editor, root, revision)"))
    }

    @Test fun renameAndNotesSheetsAreOpenedFromTheSection() {
        assertTrue(Reachability.mentions("TagsPane.kt", "TagNotesSheet("))
        assertTrue(Reachability.mentions("TagsPane.kt", "TagRenameSheet("))
        Reachability.assertAllUsed("TagsPaneRename.kt", "TagRenameSheet")
        Reachability.assertAllUsed("NoteTagRenamer.kt", "NoteTagRenamer")
    }

    @Test fun typedNotesOfferTagCompletion() {
        Reachability.assertAllUsed("TagsPaneComplete.kt", "TagMenu")
        assertTrue(Reachability.mentions("TagsPaneComplete.kt", "editor.tagQuery()"))
        assertTrue(Reachability.mentions("TagsPaneComplete.kt", "editor.pickTag(query, tag)"))
        assertTrue(Reachability.mentions("SlashMenu.kt", "TagMenu(editor)"))
    }

    @Test fun theIndexStoresTagsAndTheIndexerServesThem() {
        assertTrue(Reachability.mentions("NoteSearchIndex.kt", "CREATE TABLE tags"))
        Reachability.assertAllUsed("NoteSearchIndex.kt", "tagPairs", "tagNotes")
        Reachability.assertAllUsed("NoteSearchIndexer.kt", "tagNotes")
    }

    @Test fun markdownIndexingReadsFrontmatterTagsToo() =
        assertTrue(Reachability.mentions("NoteTextExtractor.kt", "TagParser.namesIn(source)"))

    @Test fun typedMarkdownSerializationKeepsRecognizedHashtags() {
        assertTrue(Reachability.mentions("MarkdownSource.kt", "MarkdownWriter.write(flow)"))
        assertTrue(Reachability.mentions("MarkdownWriter.kt", "TagParser.inText("))
    }
}
