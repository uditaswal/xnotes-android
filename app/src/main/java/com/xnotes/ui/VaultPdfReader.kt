package com.xnotes.ui

import android.content.Context
import com.xnotes.core.model.Document
import com.xnotes.core.model.PageSize
import com.xnotes.format.XnotesPdf
import com.xnotes.platform.PdfImporter
import com.xnotes.platform.PdfOpenError
import com.xnotes.platform.VaultPdfEditorSnapshot
import com.xnotes.platform.VaultPdfDocument
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.channels.Channels

/**
 * Decodes an authenticated PDF into its private workspace. The returned document owns the
 * vault handle through [VaultPdfOwners]. This reader is reserved for the dedicated editor
 * opening path, after its save and recovery policies are available.
 */
internal object VaultPdfReader {
    /**
     * Opening in the editor requires encrypted drafts, a private full-write path, and
     * revocation recovery. Keep this closed until all three are installed.
     */
    fun editorReady(): Boolean = false

    /** Restores a selected editor bundle into a retained private workspace. */
    fun restore(
        context: Context,
        snapshot: VaultPdfEditorSnapshot,
        generation: Long,
        decode: (InputStream, File, File) -> Document,
    ): Document {
        val (document, vault, pendingRedaction) = VaultPdfDocument.restore(context, snapshot, generation) { input, pdf, images ->
            decode(input, pdf, images)
        }
        var transferred = false
        try {
            vault.retainSource().use { source ->
                check(document.pdfFile?.let(source::owns) == true) { "The PDF source is outside its workspace." }
            }
            check(vault.isAvailable())
            document.path = snapshot.source.uri
            if (pendingRedaction) document.pdfRedaction = com.xnotes.core.model.PdfRedaction()
            VaultPdfOwners.attach(document, vault)
            transferred = true
            return document
        } finally {
            if (!transferred) vault.close()
        }
    }

    /** Reads only from the authenticated source. [decode] must extract into the supplied directory. */
    fun read(
        context: Context,
        uri: String,
        dpi: Int = PageSize.DEFAULT_DPI,
        decode: (InputStream, File, () -> Boolean) -> Document,
        prepareNew: (Document, File) -> Document = { document, _ -> document },
    ): Document {
        val vault = VaultPdfDocument.open(context, uri)
        var transferred = false
        try {
            val document = vault.retainSource().use { source ->
                val file = source.source
                val assets = source.assets
                FileInputStream(file).use { pdf ->
                    when (val inspection = XnotesPdf.inspect(pdf.channel)) {
                        is XnotesPdf.Inspection.Ours -> {
                            val embedded = XnotesPdf.embedded(pdf.channel, inspection)
                                ?: throw IOException("The embedded note is unreadable.")
                            Channels.newInputStream(embedded).use { decode(it, assets, vault::isAvailable) }
                        }
                        is XnotesPdf.Inspection.Appended, is XnotesPdf.Inspection.Torn ->
                            throw IOException("The PDF needs conflict recovery.")
                        XnotesPdf.Inspection.Unreadable -> throw IOException("The PDF is unreadable.")
                        XnotesPdf.Inspection.Plain -> {
                            val renderer = vault.openRenderer(file)
                            try {
                                if (renderer.pageCount == 0) {
                                    if (renderer.openError == PdfOpenError.PASSWORD) {
                                        throw IOException("The inner PDF requires a private password session.")
                                    }
                                    throw IOException("The PDF is unreadable.")
                                }
                                prepareNew(PdfImporter.import(renderer, dpi), assets)
                            } finally {
                                renderer.close()
                            }
                        }
                    }.also { decoded ->
                        check(decoded.pdfFile?.let(source::owns) != false) { "The PDF source is outside its workspace." }
                    }
                }
            }
            document.path = uri
            check(vault.isAvailable()) { "The vault is locked." }
            VaultPdfOwners.attach(document, vault)
            transferred = true
            return document
        } finally {
            if (!transferred) vault.close()
        }
    }
}
