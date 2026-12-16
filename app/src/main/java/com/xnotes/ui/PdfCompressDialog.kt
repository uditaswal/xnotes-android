package com.xnotes.ui

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.xnotes.R
import com.xnotes.core.pdf.PdfCompressMath
import com.xnotes.core.pdf.PdfCompressPreset
import com.xnotes.platform.PdfCompress
import com.xnotes.platform.PdfCompressedCopies
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.io.File
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Each run owns its input and output under the cache directory served by FileProvider. */
private fun pdfCompressDir(context: Context): File = File(context.cacheDir, "share/compress/${UUID.randomUUID()}")

private fun PdfCompressPreset.label(): Int = when (this) {
    PdfCompressPreset.EMAIL -> R.string.pdf_compress_email
    PdfCompressPreset.PRINT -> R.string.pdf_compress_print
    PdfCompressPreset.SMALLEST -> R.string.pdf_compress_smallest
}

private fun PdfCompressPreset.detail(): Int = when (this) {
    PdfCompressPreset.EMAIL -> R.string.pdf_compress_email_detail
    PdfCompressPreset.PRINT -> R.string.pdf_compress_print_detail
    PdfCompressPreset.SMALLEST -> R.string.pdf_compress_smallest_detail
}

/** The sentence for a compression that made no copy; null when the user stopped it. */
internal fun pdfCompressFailureText(context: Context, why: PdfCompress.Failure): String? = when (why) {
    PdfCompress.Failure.SIGNED -> context.getString(R.string.pdf_compress_signed)
    PdfCompress.Failure.PASSWORD -> context.getString(R.string.pdf_compress_password)
    PdfCompress.Failure.CANCELLED -> null
    PdfCompress.Failure.FAILED -> context.getString(R.string.pdf_compress_failed)
}

/** A smaller copy ready to hand on, or the reason there is none. */
internal class SmallerPdf(val file: File?, val done: PdfCompress.Done?, val message: String?)

/**
 * Make a smaller copy of a PDF for Share ▸ Smaller copy: [copySource] writes the PDF as stored,
 * the copy is made with [preset] under [pdfCompressDir], and [progress] hears thousandths (null
 * once finished). A copy no smaller than the PDF is not offered: the PDF itself is better. IO.
 */
internal suspend fun smallerPdfForShare(
    context: Context,
    stem: String,
    copySource: (OutputStream) -> Unit,
    progress: (Int?) -> Unit,
    cancelled: () -> Boolean,
    password: String? = null,
    preset: PdfCompressPreset = PdfCompressPreset.DEFAULT,
): SmallerPdf = withContext(Dispatchers.IO) {
    if (!PdfCompress.available) return@withContext SmallerPdf(null, null, context.getString(R.string.pdf_compress_unavailable))
    val dir = pdfCompressDir(context)
    if (!dir.mkdirs()) return@withContext SmallerPdf(null, null, context.getString(R.string.pdf_compress_failed))
    val source = File(dir, "source.pdf")
    val output = File(dir, PdfCompressMath.copyName(stem) { context.getString(R.string.pdf_compress_copy_name, it) })
    try {
        if (runCatching { source.outputStream().use(copySource) }.isFailure) {
            return@withContext SmallerPdf(null, null, context.getString(R.string.pdf_compress_failed))
        }
        val control = IntArray(2)
        progress(0)
        val outcome = coroutineScopeWatching(control, progress, cancelled) {
            PdfCompress.compress(source, output, password, preset, control)
        }
        if (outcome is PdfCompress.Outcome.Ok) PdfCompressedCopies.remember(context.applicationContext, output)
        when (outcome) {
            is PdfCompress.Outcome.Failed -> SmallerPdf(null, null, pdfCompressFailureText(context, outcome.why))
            is PdfCompress.Outcome.Ok -> {
                val done = outcome.done
                if (!PdfCompressMath.worthKeeping(done.before, done.after)) {
                    output.delete()
                    SmallerPdf(null, done, context.getString(R.string.pdf_compress_not_smaller))
                } else {
                    val text = context.getString(R.string.pdf_compress_shared, formatSize(done.before), formatSize(done.after))
                    SmallerPdf(output, done, text)
                }
            }
        }
    } finally {
        progress(null)
        source.delete()
        dir.delete()
    }
}

/**
 * Run the blocking [work] while a watcher copies [control]'s progress out to [progress] and
 * [cancelled] into its stop flag, every tenth of a second.
 */
private suspend fun <T> coroutineScopeWatching(
    control: IntArray, progress: (Int?) -> Unit, cancelled: () -> Boolean, work: () -> T,
): T = kotlinx.coroutines.coroutineScope {
    val watcher = launch {
        while (true) {
            if (cancelled()) control[0] = 1
            progress(control[1])
            delay(100)
        }
    }
    try {
        work()
    } finally {
        watcher.cancel()
    }
}

/** Hand [file], a PDF under `cache/share`, to another app. */
private fun sharePdfFile(context: Context, file: File, stem: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, context.getString(R.string.share_named, stem)))
}

private sealed class CompressStage {
    object Choose : CompressStage()
    object Working : CompressStage()
    class Finished(val file: File, val done: PdfCompress.Done) : CompressStage()
    class Refused(val message: String) : CompressStage()
}

/**
 * PDF tools ▸ Compress: pick a preset, see the size now and about after, make the copy, then
 * save it as a new file or share it. The open PDF is only read; the copy is always a new
 * file. A signed PDF is refused before any work, since a rewrite breaks its signature.
 */
@Composable
internal fun PdfCompressDialog(editor: Editor, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val document = remember(editor) { editor.state.document }
    val uri = remember(editor) { editor.currentUri }
    val stem = remember(editor) { editor.title }
    var password by remember(document) { mutableStateOf<String?>(null) }
    var canCopy by remember(document) { mutableStateOf<(() -> Boolean)?>(null) }
    var preset by remember { mutableStateOf(PdfCompressPreset.DEFAULT) }
    val estimates = remember { mutableStateMapOf<PdfCompressPreset, PdfCompress.Estimate?>() }
    var staged by remember { mutableStateOf<File?>(null) }
    var stage by remember { mutableStateOf<CompressStage>(CompressStage.Choose) }
    val control = remember { IntArray(2) }
    var progress by remember { mutableIntStateOf(0) }
    val dir = remember { pdfCompressDir(context) }
    // A copy handed to Share is read by the other app later, so only then is it left behind.
    var shared by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { control[0] = 1 }
    }
    // Stage the provider copy only after the editor's latest PDF changes have been saved and
    // rendered. Keep the same revision check through Save copy and Share.
    LaunchedEffect(uri) {
        if (uri == null || !PdfCompress.available) return@LaunchedEffect
        val source = File(dir, "source.pdf")
        try {
            val current = editor.preparePdfHandoff(uri, document)
            if (current == null) {
                stage = CompressStage.Refused(context.getString(R.string.pdf_handoff_save_first))
                return@LaunchedEffect
            }
            val stagedOk = withContext(Dispatchers.IO) {
                runCatching {
                    check(dir.mkdirs())
                    check(editor.freshenPdf(uri))
                    source.outputStream().use { o -> editor.copyPdfForHandoff(uri, o) }
                }.isSuccess
            }
            when {
                !current() -> stage = CompressStage.Refused(context.getString(R.string.pdf_handoff_save_first))
                !stagedOk -> stage = CompressStage.Refused(context.getString(R.string.pdf_compress_failed))
                else -> {
                    password = PdfPasswordSessions[document]?.protection?.password
                    canCopy = current
                    staged = source
                    awaitCancellation()
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                source.delete()
                // The copy of a protected PDF is plain: nothing of it stays unless it was shared.
                if (shared) dir.delete() else dir.deleteRecursively()
            }
        }
    }

    fun checkCopyReady(): Boolean {
        if (canCopy?.invoke() == true) return true
        (stage as? CompressStage.Finished)?.file?.delete()
        stage = CompressStage.Refused(context.getString(R.string.pdf_handoff_save_first))
        return false
    }

    LaunchedEffect(staged, preset) {
        val source = staged ?: return@LaunchedEffect
        val chosen = preset
        if (estimates.containsKey(chosen)) return@LaunchedEffect
        estimates[chosen] = withContext(Dispatchers.IO) { PdfCompress.estimate(source, password, chosen) }
    }

    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { target ->
        val finished = stage as? CompressStage.Finished
        if (target != null && finished != null && checkCopyReady()) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(target, "wt")?.use { o -> finished.file.inputStream().use { it.copyTo(o) } }
                        ?: error("no stream")
                }.isSuccess
            }
            editor.message = context.getString(if (ok) R.string.pdf_compress_saved else R.string.pdf_compress_failed)
            if (ok) onDismiss()
        }
    }

    val title = stringResource(R.string.pdf_compress_title)
    if (!PdfCompress.available || uri == null) {
        SheetDialog(
            title = title,
            text = stringResource(R.string.pdf_compress_unavailable),
            onDismiss = onDismiss,
            foot = { DialogButtons { DialogButton(stringResource(R.string.cancel), onClick = onDismiss) } },
        )
        return
    }
    val estimate = estimates[preset]
    val measured = estimates.containsKey(preset)
    val signed = estimates.values.any { it?.signed == true }
    when (val now = stage) {
        CompressStage.Choose -> SheetDialog(
            title = title,
            onDismiss = onDismiss,
            text = stringResource(if (signed) R.string.pdf_compress_signed else R.string.pdf_compress_help),
            foot = {
                ConfirmButtons(stringResource(R.string.pdf_compress_go), onDismiss, enabled = staged != null && measured && !signed) {
                    val source = staged ?: return@ConfirmButtons
                    if (!checkCopyReady()) return@ConfirmButtons
                    val chosen = preset
                    control[0] = 0
                    control[1] = 0
                    progress = 0
                    stage = CompressStage.Working
                    scope.launch {
                        val output = File(dir, PdfCompressMath.copyName(stem) { context.getString(R.string.pdf_compress_copy_name, it) })
                        val outcome = withContext(Dispatchers.IO) {
                            coroutineScopeWatching(control, { p -> if (p != null) progress = p }, { false }) {
                                PdfCompress.compress(source, output, password, chosen, control)
                            }.also { if (it is PdfCompress.Outcome.Ok) PdfCompressedCopies.remember(context.applicationContext, output) }
                        }
                        if (!checkCopyReady()) {
                            output.delete()
                            return@launch
                        }
                        stage = when (outcome) {
                            is PdfCompress.Outcome.Ok -> if (PdfCompressMath.worthKeeping(outcome.done.before, outcome.done.after)) {
                                CompressStage.Finished(output, outcome.done)
                            } else {
                                output.delete()
                                CompressStage.Refused(context.getString(R.string.pdf_compress_not_smaller))
                            }
                            is PdfCompress.Outcome.Failed -> {
                                val text = pdfCompressFailureText(context, outcome.why)
                                if (text == null) CompressStage.Choose else CompressStage.Refused(text)
                            }
                        }
                    }
                }
            },
        ) {
            CompressSizes(
                now = estimate?.size ?: staged?.length(),
                after = estimate?.estimate,
                measuring = staged == null || !measured,
            )
            Column(Modifier.testTag("pdf-compress-presets"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (p in PdfCompressPreset.entries) CompressPresetRow(p, p == preset) { preset = p }
            }
            CompressNote(stringResource(R.string.pdf_compress_cleanup))
        }
        CompressStage.Working -> SheetDialog(
            title = title,
            onDismiss = { control[0] = 1 },
            text = stringResource(R.string.pdf_compress_working, (progress / 10).coerceIn(0, 100)),
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            foot = { SheetButton(stringResource(R.string.cancel), Modifier.fillMaxWidth()) { control[0] = 1 } },
        )
        is CompressStage.Finished -> SheetDialog(
            title = title,
            onDismiss = onDismiss,
            text = stringResource(
                R.string.pdf_compress_result,
                formatSize(now.done.before), formatSize(now.done.after),
                PdfCompressMath.savedPercent(now.done.before, now.done.after),
            ),
            foot = {
                DialogButtons {
                    DialogButton(stringResource(R.string.pdf_compress_share), ButtonKind.CHOICE) {
                        if (checkCopyReady()) {
                            shared = true
                            runCatching { sharePdfFile(context, now.file, stem) }
                                .onFailure { editor.message = context.getString(R.string.err_share_note) }
                        }
                    }
                    DialogButton(stringResource(R.string.pdf_compress_save_copy), ButtonKind.CONFIRM) {
                        if (checkCopyReady()) saver.launch(now.file.name)
                    }
                }
                SheetButton(stringResource(R.string.cancel), Modifier.fillMaxWidth(), onClick = onDismiss)
            },
        )
        is CompressStage.Refused -> SheetDialog(
            title = title,
            onDismiss = onDismiss,
            text = now.message,
            foot = { DialogButtons { DialogButton(stringResource(R.string.cancel), onClick = onDismiss) } },
        )
    }
}

@Composable
private fun CompressSizes(now: Long?, after: Long?, measuring: Boolean) {
    val palette = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (now != null) stringResource(R.string.pdf_compress_size_now, formatSize(now)) else "",
            Modifier.weight(1f),
            color = palette.text.toComposeColor(),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
        Text(
            when {
                after != null -> stringResource(R.string.pdf_compress_size_estimate, formatSize(after))
                measuring -> stringResource(R.string.pdf_compress_size_measuring)
                else -> stringResource(R.string.pdf_compress_estimate_unavailable)
            },
            color = palette.textDim.toComposeColor(),
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun CompressPresetRow(preset: PdfCompressPreset, chosen: Boolean, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    val ink = (if (chosen) palette.selectionForeground else palette.text).toComposeColor()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape)
            .then(if (chosen) Modifier.background(palette.selectionBackground.toComposeColor()) else Modifier)
            .border(1.dp, palette.border.toComposeColor(), shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = chosen }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(preset.label()), color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(
                stringResource(preset.detail()),
                color = if (chosen) ink else palette.textDim.toComposeColor(),
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
        if (chosen) Icon(XnotesIcons.check, null, Modifier.size(18.dp), tint = ink)
    }
}

@Composable
private fun CompressNote(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 10.dp),
        color = LocalPalette.current.textDim.toComposeColor(),
        fontSize = 12.sp,
        lineHeight = 16.sp,
    )
}
