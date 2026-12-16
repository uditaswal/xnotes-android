package com.xnotes.platform

import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract as Saf
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import com.xnotes.ui.StickyQuickCapture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A small composer launched by either size of the home-screen widget. */
class StickyWidgetCaptureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = LiveSettings.get(SettingsRepository(this))
        setContent {
            StickyQuickCapture(settings.prefs, onDismiss = ::finish) { text, complete ->
                lifecycleScope.launch {
                    val target = withContext(Dispatchers.IO) { StickyWidgetCapture.append(applicationContext, text) }
                    if (target == null) {
                        complete(false)
                    } else {
                        startActivity(StickyWidgetProvider.quickSaved(this@StickyWidgetCaptureActivity, target))
                        finish()
                    }
                }
            }
        }
    }
}

private object StickyWidgetCapture {
    private const val FILE = "Stickies.md"

    @Synchronized
    fun append(context: android.content.Context, text: String): Uri? = runCatching {
        val settings = LiveSettings.get(SettingsRepository(context))
        val root = settings.browseRoot ?: AppStorageDocumentsProvider.treeUri(context).toString()
        val tree = Uri.parse(root)
        val parent = Saf.getTreeDocumentId(tree)
        if (VaultFiles.folderIsLocked(context, root, parent)) return null
        val resolver = context.contentResolver
        val listing = Saf.buildChildDocumentsUriUsingTree(tree, parent)
        val existing = resolver.query(listing, arrayOf(Saf.Document.COLUMN_DOCUMENT_ID, Saf.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { children ->
                while (children.moveToNext()) {
                    if (children.getString(1) == FILE) return@use Saf.buildDocumentUriUsingTree(tree, children.getString(0))
                }
                null
            }
        val target = existing ?: Saf.createDocument(resolver, Saf.buildDocumentUriUsingTree(tree, parent), "text/markdown", FILE) ?: return null
        if (VaultFiles.isLocked(context, target.toString())) return null
        // Append in one write so an existing Markdown file (including its frontmatter) stays intact.
        val entry = (if (existing == null) "" else "\n\n") + text.trim() + "\n"
        val appended = runCatching {
            requireNotNull(resolver.openOutputStream(target, "wa")).use { it.write(entry.toByteArray(Charsets.UTF_8)) }
        }
        if (appended.isFailure) {
            // Some cloud providers refuse append mode: read the note whole, then write it back with the entry.
            val old = requireNotNull(resolver.openInputStream(target)).use { it.readBytes() }
            requireNotNull(resolver.openOutputStream(target, "wt")).use { it.write(old + entry.toByteArray(Charsets.UTF_8)) }
        }
        NoteSearchIndexer.saved(context, target.toString())
        target
    }.getOrNull()
}
