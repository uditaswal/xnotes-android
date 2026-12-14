package com.xnotes.wiring

import org.junit.Test

/** Round 1's features must stay connected to the UI. Round 2 tasks add their own entries below. */
class ExistingFeaturesReachableTest {
    @Test fun pdfPageDialogsAreCalled() =
        Reachability.assertAllUsed("PdfPagesStamps.kt", "PdfPagesStampDialog")

    @Test fun exhibitDialogIsCalled() =
        Reachability.assertAllUsed("PdfPagesExhibits.kt", "PdfPagesExhibitDialog")

    @Test fun signatureLibraryIsCalled() =
        Reachability.assertAllUsed("SignatureLibrary.kt", "SignatureLibraryDialog")

    @Test fun vaultHostIsComposed() =
        Reachability.assertAllUsed("VaultDialogs.kt", "VaultHost")
}
