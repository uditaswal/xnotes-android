package com.xnotes

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.xnotes.platform.InboxLocked
import com.xnotes.platform.InboxStore
import com.xnotes.platform.InboxChoices
import com.xnotes.platform.SharedPayload
import com.xnotes.platform.StickyWidgetProvider
import com.xnotes.settings.LiveSettings
import com.xnotes.settings.SettingsRepository
import com.xnotes.ui.ShareTargetSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Share to xnotes" from any app: a small translucent sheet over the sharing app, not a launch of
 * the editor. It saves text, links, pictures and PDFs into the notes folder (see [InboxStore]) and
 * closes; for a PDF, "Open now" then starts the editor on the saved file.
 */
class ShareReceiverActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)
    private var choices by mutableStateOf<InboxChoices?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val payload = withContext(Dispatchers.IO) {
                runCatching { SharedPayload.from(this@ShareReceiverActivity, intent) }.getOrNull()
            }
            showShare(payload)
        }
    }

    private fun showShare(payload: SharedPayload?) {
        if (payload == null || payload.isEmpty) {
            Toast.makeText(this, if (payload == null) R.string.share_in_invalid else R.string.share_in_nothing, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val store = InboxStore(this)
        val settings = LiveSettings.get(SettingsRepository(this))
        lifecycleScope.launch { choices = withContext(Dispatchers.IO) { runCatching { store.choices() }.getOrNull() } }
        setContent {
            ShareTargetSheet(settings.prefs, payload, choices, busy, error, onDismiss = ::finish) { target, comment, asPdf, open ->
                if (busy) return@ShareTargetSheet
                busy = true
                error = null
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { store.save(payload, target, comment, asPdf) } }
                    busy = false
                    result.onSuccess { saved ->
                        Toast.makeText(this@ShareReceiverActivity, getString(R.string.share_in_saved, saved.label), Toast.LENGTH_SHORT).show()
                        val file = saved.openable
                        if (open && file != null) startActivity(openIntent(file))
                        finish()
                    }.onFailure {
                        error = getString(if (it is InboxLocked) R.string.share_in_locked else R.string.share_in_failed)
                    }
                }
            }
        }
    }

    // The editor opens the file through the same one-time link the home-screen widget uses.
    private fun openIntent(uri: android.net.Uri): Intent = StickyWidgetProvider.quickSaved(this, uri)
}
