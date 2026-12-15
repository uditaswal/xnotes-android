package com.xnotes.wiring

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T12: Word and Excel import, and the sheet commands, can be reached by tapping from a cold start. */
class OfficeImportReachabilityTest {
    private fun manifest(): String {
        val rel = "src/main/AndroidManifest.xml"
        return listOf(File(rel), File("app/$rel")).first { it.exists() }.readText()
    }

    private fun strings(): String {
        val rel = "src/main/res/values/strings_office_import.xml"
        return listOf(File(rel), File("app/$rel")).first { it.exists() }.readText()
    }

    @Test fun homeNewMenuOffersImportFileAndHostsThePicker() {
        assertTrue(Reachability.mentions("Backstage.kt", "stringResource(R.string.import_file_menu)) { onCreateMode(CreateMode.IMPORT) }"))
        assertTrue(Reachability.mentions("Backstage.kt", "ImportFileHost("))
        assertTrue(Reachability.mentions("Backstage.kt", "picking = createMode == CreateMode.IMPORT"))
        assertTrue(Reachability.mentions("Backstage.kt", "onOpen = { callsNow.value.openFile(it) }"))
        assertTrue(Reachability.mentions("ImportFile.kt", "ActivityResultContracts.OpenMultipleDocuments()"))
        assertTrue(Reachability.mentions("ImportFile.kt", "picker.launch(ImportKind.pickerTypes)"))
        Reachability.assertAllUsed("ImportFile.kt", "ImportFileHost", "ImportFileQueue")
        Reachability.assertAllUsed("OfficeImport.kt", "OfficeImport")
        assertTrue(strings().contains("name=\"import_file_menu\""))
    }

    @Test fun theFilePickerListsTheFormatsTheBriefNames() {
        val kinds = Reachability.root().resolve("com/xnotes/core/ooxml/OfficeKinds.kt").readText()
        for (type in listOf("wordprocessingml.document", "spreadsheetml.sheet", "text/csv", "application/pdf", "text/markdown", "image/*")) {
            assertTrue(type, kinds.contains(type))
        }
    }

    @Test fun otherAppsCanOpenAndShareOfficeFilesIntoXnotes() {
        val text = manifest()
        for (type in listOf("wordprocessingml.document", "spreadsheetml.sheet", "text/csv")) {
            // One filter for Open with (VIEW) and one for Share (SEND).
            val filters = Regex("android:mimeType=\"[^\"]*" + Regex.escape(type) + "\"").findAll(text).count()
            assertTrue("$type in $filters filters", filters >= 2)
        }
        assertTrue(Reachability.mentions("EditorActivity.kt", "ImportFileQueue.offer(src)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "ImportKind.officeTypes"))
    }

    @Test fun aWordImportShowsItsBannerAndTheThreeActions() {
        assertTrue(Reachability.mentions("TypedNotePane.kt", "ImportedFileBanner(editor, onOpenDrawNote)"))
        Reachability.assertAllUsed("ImportFileBanner.kt", "ImportedFileBanner")
        for (action in listOf("imported_export_word", "imported_export_pdf", "imported_annotate_pdf")) {
            assertTrue(action, Reachability.mentions("ImportFileBanner.kt", "R.string.$action"))
        }
        assertTrue(Reachability.mentions("ImportFileBanner.kt", "editor.exportPdf("))
        assertTrue(Reachability.mentions("ImportFileBanner.kt", "exportWordText("))
        assertTrue(Reachability.mentions("ImportFileBanner.kt", "mime = \"application/pdf\""))
        assertTrue(Reachability.mentions("ImportFileBanner.kt", "onOpen(made)"))
    }

    @Test fun theSheetMenuReachesEveryEditingAndExportCommand() {
        assertTrue(Reachability.mentions("SheetScreen.kt", "SheetOptionsMenu("))
        assertTrue(Reachability.mentions("SheetScreen.kt", "SheetTabs(session.names"))
        for (call in listOf(
            "session.insertLine(index, SheetAxis.ROW", "session.deleteLine(index, SheetAxis.ROW",
            "session.insertLine(index, SheetAxis.COLUMN", "session.deleteLine(index, SheetAxis.COLUMN",
            "session.freeze(index", "session.sortColumn(index, selected.column, ascending)",
            "exportExcel.launch(", "exportPdf.launch(", "commands.annotate()",
        )) assertTrue(call, Reachability.mentions("SheetScreen.kt", call))
        for (tag in listOf("sheet-row-above", "sheet-column-delete", "sheet-freeze", "sheet-sort-ascending", "sheet-export-excel", "sheet-annotate-pdf")) {
            assertTrue(tag, Reachability.mentions("SheetMenu.kt", "\"$tag\""))
        }
        assertTrue(Reachability.mentions("EditorActivity.kt", "SheetScreen(editor, onOpenFile = { openTreeFile(it) })"))
    }

    @Test fun theFormulaBarReadsTheCellRatherThanTheDrawnGrid() {
        assertTrue(Reachability.mentions("SheetScreen.kt", "val value = session.input(index, address)"))
        assertTrue(Reachability.mentions("SheetScreen.kt", "key(selected, session.revision)"))
        assertTrue(Reachability.mentions("SheetScreen.kt", "onDismiss(closeAndSave)"))
        assertTrue(Reachability.mentions("SheetScreen.kt", "session.commitDraft(); selected = next"))
    }

    @Test fun sheetTilesShowTheirOwnIconWhileThereIsNoThumbnail() {
        assertTrue(Reachability.mentions("ExplorerTiles.kt", "kindIcon(entryKind(entry))"))
        assertTrue(Reachability.mentions("ExplorerTiles.kt", "icon: ImageVector = XnotesIcons.file"))
        assertTrue(Reachability.mentions("ExplorerTiles.kt", "Icon(icon, null, tint"))
        assertFalse(Reachability.mentions("ExplorerTiles.kt", "Icon(XnotesIcons.file, null, tint = palette.textDim"))
    }

    @Test fun theSheetFileFormatAndPdfRenderAreUsedByTheScreens() {
        Reachability.assertAllUsed("OfficeImportSheetPdf.kt", "SheetPdf")
        Reachability.assertAllUsed("SheetStructure.kt", "sortRows")
        assertTrue(Reachability.mentions("SheetSession.kt", "files.createSheetPdf("))
        assertTrue(Reachability.mentions("SheetSession.kt", "files.exportSheetPdf("))
    }
}
