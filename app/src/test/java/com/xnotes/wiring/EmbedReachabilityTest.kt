package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** Embeds are only done when typing `![[` ends in a drawn block and the helpers around it are called. */
class EmbedReachabilityTest {
    @Test fun theFlowLayoutAsksTheEmbedLayouterAndThePainterDrawsIt() {
        assertTrue(Reachability.mentions("FlowLayout.kt", "embeds.place("))
        assertTrue(Reachability.mentions("FlowPainter.kt", "FlowEmbedPainter.paint("))
        assertTrue(Reachability.mentions("FlowFrame.kt", "val embeds: List<EmbedFrag>"))
    }

    @Test fun theEditorInstallsTheResolverOnItsLiveLayout() {
        assertTrue(Reachability.mentions("Editor.kt", "embeds.install(flowLayout)"))
        assertTrue(Reachability.mentions("Editor.kt", "embeds.stale()"))
    }

    @Test fun mediaUsesRelativeFilesAndDropsResultsFromThePreviousNote() {
        assertTrue(Reachability.mentions("EmbedSource.kt", "markdownNotes.relativeUri(origin, file"))
        assertTrue(Reachability.mentions("EmbedSource.kt", "generation != request"))
    }

    @Test fun theChromeIsComposedWithTheSlashMenuAndOpensTheSourceBeside() {
        assertTrue(Reachability.mentions("SlashMenu.kt", "EmbedChrome(editor)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "editor.embeds.openBeside"))
        Reachability.assertAllUsed("EmbedChrome.kt", "EmbedChrome")
        Reachability.assertAllUsed("EmbedSource.kt", "EmbedHost")
    }

    @Test fun theMarkdownFileKeepsTheObsidianSyntax() {
        assertTrue(Reachability.mentions("MarkdownParser.kt", "private fun embed("))
        assertTrue(Reachability.mentions("MarkdownWriter.kt", "Embeds.raw("))
    }

    @Test fun exportsWriteEmbedsOutAsText() {
        assertTrue(Reachability.mentions("Editor.kt", "embeds.expandFlow("))
        assertTrue(Reachability.mentions("ImportFileBanner.kt", "embeds.expandForExport("))
    }
}
