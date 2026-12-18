package com.xnotes.ui

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.core.crypt.VaultDraftApplicability
import com.xnotes.core.crypt.VaultPdfDraft
import com.xnotes.core.crypt.VaultPdfRecoveryPolicy
import com.xnotes.core.crypt.VaultTransactionChoice
import com.xnotes.core.crypt.VaultTransactionRecord
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultPdfRecovery
import com.xnotes.platform.VaultPdfEditorSnapshot
import com.xnotes.platform.VaultPdfTransactions
import com.xnotes.platform.VaultSession
import com.xnotes.ui.icons.XnotesIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun VaultPdfRecoveryMenu(editor: Editor, entry: BrowseEntry, onDismiss: () -> Unit) {
    val root = editor.browseRoot ?: return
    if (VaultFiles.treeOf(Uri.parse(entry.documentUri)) != root) return
    val context = LocalContext.current.applicationContext
    val available by produceState(false, root, entry.documentUri) {
        value = withContext(Dispatchers.IO) {
            VaultFiles.isLocked(context, entry.documentUri) ||
                runCatching { VaultPdfTransactions.pending(context, entry.documentUri).isNotEmpty() }.getOrDefault(true) ||
                VaultFiles.hasKeyFile(context, root)
        }
    }
    if (!available) return
    val unlocked by VaultSession.unlockedRoot.collectAsState()
    MenuItem(stringResource(R.string.vault_pdf_recover), XnotesIcons.lock, onClick = {
        onDismiss()
        val open = { editor.vaultPrompt = VaultPrompt.RecoverPdf(root, entry.documentUri, entry.name) }
        if (unlocked == root) open()
        else editor.vaultPrompt = VaultPrompt.Unlock(entry.documentUri, entry.name, open)
    })
}

private sealed class PdfRecoveryAction {
    class Transaction(val record: VaultTransactionRecord, val choice: VaultTransactionChoice) : PdfRecoveryAction()
    class Finish(val record: VaultTransactionRecord) : PdfRecoveryAction()
    class Draft(val draft: VaultPdfDraft) : PdfRecoveryAction()
    class Discard(val draft: VaultPdfDraft) : PdfRecoveryAction()
    class Editor(val snapshot: VaultPdfEditorSnapshot) : PdfRecoveryAction()
    class DiscardEditor(val snapshot: VaultPdfEditorSnapshot) : PdfRecoveryAction()
}

/** Recovery is opened from the PDF's explorer menu, even if a failed write damaged its header. */
@Composable
internal fun VaultPdfRecoveryDialog(editor: Editor, prompt: VaultPrompt.RecoverPdf, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val unlocked by VaultSession.unlockedRoot.collectAsState()
    val generation by VaultSession.sessionGeneration.collectAsState()
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf<VaultPdfRecovery.Snapshot?>(null) }
    var action by remember { mutableStateOf<PdfRecoveryAction?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(prompt, unlocked, generation, refresh) {
        if (unlocked != prompt.root) {
            onClose()
            return@LaunchedEffect
        }
        snapshot = null
        val loaded = withContext(Dispatchers.IO) {
            runCatching { VaultPdfRecovery.load(context, prompt.root, prompt.uri) }
        }
        loaded.onSuccess { snapshot = it }.onFailure { message = R.string.vault_pdf_recover_failed }
    }
    val close = { if (!busy) onClose() }
    val selected = action
    val data = snapshot
    fun execute() {
        val current = data?.current
        if (selected == null || current == null && selected !is PdfRecoveryAction.Discard &&
            selected !is PdfRecoveryAction.DiscardEditor) return
        if (selected is PdfRecoveryAction.Editor) {
            onClose()
            editor.recoverVaultEditor(selected.snapshot, generation, prompt.name)
            return
        }
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    when (selected) {
                        is PdfRecoveryAction.Transaction -> {
                            VaultPdfRecovery.recover(prompt.root, context, selected.record, selected.choice, requireNotNull(current))
                            R.string.vault_pdf_recover_done
                        }
                        is PdfRecoveryAction.Finish -> {
                            check(VaultPdfRecovery.finish(prompt.root, context, selected.record))
                            R.string.vault_pdf_recover_done
                        }
                        is PdfRecoveryAction.Draft ->
                            if (VaultPdfRecovery.applyDraft(context, selected.draft)) R.string.vault_pdf_recover_done
                            else R.string.vault_pdf_recover_retained
                        is PdfRecoveryAction.Discard -> {
                            VaultPdfRecovery.discard(context, selected.draft)
                            R.string.vault_pdf_recover_done
                        }
                        is PdfRecoveryAction.DiscardEditor -> {
                            com.xnotes.platform.VaultPdfEditorJournal.discard(context, selected.snapshot, generation)
                            R.string.vault_pdf_recover_done
                        }
                        is PdfRecoveryAction.Editor -> error("Editor recovery must run on the main thread.")
                    }
                }
            }
            busy = false
            action = null
            message = result.getOrElse { R.string.vault_pdf_recover_failed }
            refresh++
        }
    }
    if (unlocked != prompt.root) return
    if (selected != null) {
        val warning = when (selected) {
            is PdfRecoveryAction.Discard, is PdfRecoveryAction.DiscardEditor -> R.string.vault_pdf_recover_discard_warning
            is PdfRecoveryAction.Editor -> R.string.vault_pdf_editor_restore_warning
            is PdfRecoveryAction.Finish -> R.string.vault_pdf_recover_finish_warning
            is PdfRecoveryAction.Transaction -> {
                val format = if (selected.choice == VaultTransactionChoice.ORIGINAL)
                    selected.record.originalFormat else selected.record.replacementFormat
                if (format == com.xnotes.core.crypt.VaultDocumentFormat.PLAIN)
                    R.string.vault_pdf_recover_plain_warning else R.string.vault_pdf_recover_write_warning
            }
            is PdfRecoveryAction.Draft -> R.string.vault_pdf_recover_write_warning
        }
        SheetDialog(
            title = stringResource(R.string.vault_pdf_recover_confirm),
            text = stringResource(warning), onDismiss = close, properties = secureVaultDialog,
            foot = {
                ConfirmButtons(stringResource(R.string.vault_pdf_recover_confirm), { if (!busy) action = null }, enabled = !busy) { execute() }
            },
        )
        return
    }
    SheetDialog(
        title = stringResource(R.string.vault_pdf_recover),
        text = message?.let { stringResource(it) } ?: stringResource(R.string.vault_pdf_recover_intro),
        onDismiss = close, properties = secureVaultDialog,
        foot = {
            DialogButtons {
                DialogButton(stringResource(R.string.cancel), enabled = !busy, onClick = close)
                DialogButton(stringResource(R.string.vault_pdf_recover_refresh), enabled = !busy, onClick = {
                    message = null
                    refresh++
                })
            }
        },
    ) {
        if (data == null) {
            if (message == null) androidx.compose.material3.Text(stringResource(R.string.vault_pdf_recover_loading))
        } else {
            if (data.current == null) androidx.compose.material3.Text(stringResource(R.string.vault_pdf_recover_access))
            if (data.unreadableDrafts)
                androidx.compose.material3.Text(stringResource(R.string.vault_pdf_recover_unreadable))
            if (data.transactions.isEmpty() && data.drafts.isEmpty() && data.editorSnapshots.isEmpty() && !data.unreadableDrafts)
                androidx.compose.material3.Text(stringResource(R.string.vault_pdf_recover_empty))
            data.transactions.forEach { record ->
                androidx.compose.material3.Text(stringResource(R.string.vault_pdf_recover_transaction))
                if (VaultPdfRecoveryPolicy.canFinish(record, data.current)) {
                    DialogButtons {
                        DialogButton(stringResource(R.string.vault_pdf_recover_finish), enabled = !busy) {
                            action = PdfRecoveryAction.Finish(record)
                        }
                    }
                }
                DialogButtons {
                    DialogButton(stringResource(R.string.vault_pdf_recover_original), enabled = !busy && data.current != null) {
                        action = PdfRecoveryAction.Transaction(record, VaultTransactionChoice.ORIGINAL)
                    }
                    DialogButton(stringResource(R.string.vault_pdf_recover_replacement), enabled = !busy && data.current != null) {
                        action = PdfRecoveryAction.Transaction(record, VaultTransactionChoice.REPLACEMENT)
                    }
                }
            }
            data.editorSnapshots.forEach { snapshot ->
                val state = VaultPdfRecoveryPolicy.draft(snapshot.source.base, data.current)
                androidx.compose.material3.Text(stringResource(R.string.vault_pdf_editor_revision, snapshot.revision))
                if (state == VaultDraftApplicability.CONFLICT)
                    androidx.compose.material3.Text(stringResource(R.string.vault_pdf_recover_conflict))
                DialogButtons {
                    DialogButton(
                        stringResource(R.string.vault_pdf_editor_restore),
                        enabled = !busy && state == VaultDraftApplicability.AVAILABLE && data.transactions.isEmpty(),
                    ) { action = PdfRecoveryAction.Editor(snapshot) }
                    DialogButton(stringResource(R.string.vault_pdf_recover_discard), enabled = !busy) {
                        action = PdfRecoveryAction.DiscardEditor(snapshot)
                    }
                }
            }
            data.drafts.forEach { draft ->
                val state = VaultPdfRecoveryPolicy.draft(draft.source.base, data.current)
                androidx.compose.material3.Text(stringResource(R.string.vault_pdf_recover_draft, draft.revision))
                if (state == VaultDraftApplicability.CONFLICT)
                    androidx.compose.material3.Text(stringResource(R.string.vault_pdf_recover_conflict))
                DialogButtons {
                    DialogButton(
                        stringResource(R.string.vault_pdf_recover_apply),
                        enabled = !busy && state == VaultDraftApplicability.AVAILABLE && data.transactions.isEmpty(),
                    ) { action = PdfRecoveryAction.Draft(draft) }
                    DialogButton(stringResource(R.string.vault_pdf_recover_discard), enabled = !busy) {
                        action = PdfRecoveryAction.Discard(draft)
                    }
                }
            }
        }
    }
}
