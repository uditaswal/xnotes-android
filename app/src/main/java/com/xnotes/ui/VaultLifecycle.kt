package com.xnotes.ui

import android.content.Context
import android.net.Uri
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.xnotes.platform.VaultFiles
import com.xnotes.platform.VaultSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class VaultVisibleDocuments(val checked: List<String>, val protected: List<String>)

@Composable
internal fun rememberVaultProtectedDocuments(editor: Editor, visible: List<String>): VaultVisibleDocuments {
    val context = LocalContext.current
    val state by produceState(VaultVisibleDocuments(emptyList(), emptyList()), visible, editor.treeVersion) {
        val protected = withContext(Dispatchers.IO) { visible.filter { VaultFiles.isLocked(context, it) } }
        value = VaultVisibleDocuments(visible, protected)
    }
    return state
}

@Composable
internal fun VaultNoteLifecycle(root: String?, protected: String?, visible: List<String>, checked: Boolean, sensitive: Boolean = false) {
    val activity = LocalContext.current.vaultActivity()
    val previous = remember { VaultVisibleNote(root, null) }
    LaunchedEffect(root, protected, visible, checked) {
        if (previous.root != root) VaultSession.lock()
        else if (checked && previous.protected != null && previous.protected !in visible && protected == null) {
            VaultSession.leavingNote()
        }
        previous.root = root
        if (checked) previous.protected = protected
    }
    // [sensitive] is known before a decrypted note is drawn; [protected] only after its file is read.
    DisposableEffect(activity, protected != null || sensitive) {
        val window = activity?.window
        val secure = protected != null || sensitive
        if (secure) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (secure) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private class VaultVisibleNote(var root: String?, var protected: String?)

internal suspend fun vaultNeedsUnlock(context: Context, uri: String): Boolean {
    val tree = VaultFiles.treeOf(Uri.parse(uri))
    return VaultSession.get(tree) == null && withContext(Dispatchers.IO) { VaultFiles.isLocked(context, uri) }
}
