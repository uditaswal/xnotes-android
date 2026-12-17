package com.xnotes.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.model.Rgba
import com.xnotes.core.model.Page
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SignatureLibraryDialog(editor: Editor, page: Page, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val dir = remember(context) { File(context.noBackupFilesDir, "signatures") }
    val scope = rememberCoroutineScope()
    var drawing by remember { mutableStateOf(false) }
    var ink by remember { mutableStateOf(Rgba(0, 0, 0)) }
    var busy by remember { mutableStateOf(false) }
    var revision by remember { mutableStateOf(0) }
    val files by produceState(emptyList<File>(), dir, revision) {
        value = withContext(Dispatchers.IO) {
            dir.listFiles { f -> f.extension == "png" }?.sortedByDescending { it.lastModified() }.orEmpty()
        }
    }

    if (drawing) {
        SignaturePadDialog(ink, busy, { if (!busy) drawing = false }) { strokes ->
            busy = true
            scope.launch {
                val saved = withContext(Dispatchers.IO) { runCatching { saveSignature(dir, strokes) }.isSuccess }
                busy = false
                if (saved) {
                    revision++
                    drawing = false
                } else {
                    editor.message = context.getString(R.string.pdf_signature_error)
                }
            }
        }
    } else {
        SheetDialog(
            title = stringResource(R.string.pdf_signature_library),
            onDismiss = { if (!busy) onDismiss() },
            foot = {
                ConfirmButtons(stringResource(R.string.pdf_signature_draw), onDismiss, enabled = !busy) {
                    drawing = true
                }
            },
        ) {
            PdfMarkColor(ink) { ink = it }
            for ((index, file) in files.withIndex()) {
                val preview by produceState<Bitmap?>(null, file) {
                    value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path) }
                }
                val label = stringResource(R.string.pdf_signature_entry, index + 1)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.weight(1f).height(64.dp).background(Color.White)
                            .clickable(enabled = !busy, onClickLabel = label) {
                                busy = true
                                scope.launch {
                                    val bytes = withContext(Dispatchers.IO) {
                                        runCatching { tintSignature(file.readBytes(), ink) }.getOrNull()
                                    }
                                    busy = false
                                    if (bytes != null) {
                                        editor.placeSignature(page, bytes)
                                        onDismiss()
                                    } else {
                                        editor.message = context.getString(R.string.pdf_signature_error)
                                        revision++
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        preview?.let { Image(it.asImageBitmap(), label, Modifier.padding(6.dp), colorFilter = ColorFilter.tint(ink.toComposeColor())) }
                    }
                    IconButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            val removed = withContext(Dispatchers.IO) { file.delete() }
                            if (!removed) editor.message = context.getString(R.string.pdf_signature_error)
                            busy = false
                            revision++
                        }
                    }) {
                        Icon(XnotesIcons.trash, stringResource(R.string.pdf_signature_remove), tint = LocalPalette.current.danger.toComposeColor())
                    }
                }
            }
        }
    }
}

@Composable
private fun SignaturePadDialog(ink: Rgba, busy: Boolean, onDismiss: () -> Unit, onSave: (List<List<Offset>>) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    val active = remember { mutableStateListOf<Offset>() }
    val padLabel = stringResource(R.string.pdf_signature_draw)
    SheetDialog(
        title = padLabel,
        onDismiss = onDismiss,
        foot = {
            ConfirmButtons(stringResource(R.string.pdf_signature_save), onDismiss, enabled = strokes.isNotEmpty() && !busy) {
                onSave(strokes.toList())
            }
        },
    ) {
        Canvas(
            Modifier.fillMaxWidth().aspectRatio(2.5f).clipToBounds().background(Color.White)
                .semantics { contentDescription = padLabel }
                .pointerInput(busy) {
                    if (busy) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        fun normalized(point: Offset) = Offset(
                            (point.x / size.width).coerceIn(0f, 1f),
                            (point.y / size.height).coerceIn(0f, 1f),
                        )
                        down.consume()
                        active.clear()
                        active.add(normalized(down.position))
                        try {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (change.isConsumed) break
                                val point = normalized(change.position)
                                if (point != active.last()) active.add(point)
                                change.consume()
                                if (!change.pressed) {
                                    strokes.add(active.toList())
                                    break
                                }
                            }
                        } finally {
                            active.clear()
                        }
                    }
                },
        ) {
            fun display(point: Offset) = Offset(point.x * size.width, point.y * size.height)
            for (stroke in strokes + listOf(active)) {
                if (stroke.size == 1) drawCircle(ink.toComposeColor(), size.height * 0.01f, display(stroke[0]))
                for (i in 1 until stroke.size) {
                    drawLine(ink.toComposeColor(), display(stroke[i - 1]), display(stroke[i]), size.height * 0.02f, StrokeCap.Round)
                }
            }
        }
        Text(
            stringResource(R.string.pdf_signature_clear),
            color = LocalPalette.current.accent.toComposeColor(),
            modifier = Modifier.clickable(enabled = !busy) { strokes.clear() }.padding(12.dp),
        )
    }
}

/** Crop the transparent PNG to the pen marks, then publish it into the library. */
private fun saveSignature(dir: File, strokes: List<List<Offset>>) {
    val points = strokes.map { stroke -> stroke.map { Offset(it.x * 900, it.y * 360) } }
    val all = points.flatten()
    val left = all.minOf { it.x } - 8f
    val top = all.minOf { it.y } - 8f
    val width = kotlin.math.ceil(all.maxOf { it.x } - left + 8f).toInt()
    val height = kotlin.math.ceil(all.maxOf { it.y } - top + 8f).toInt()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        strokeWidth = 7f
        strokeCap = Paint.Cap.ROUND
    }
    try {
        val canvas = android.graphics.Canvas(bitmap)
        canvas.translate(-left, -top)
        for (stroke in points) {
            if (stroke.size == 1) canvas.drawCircle(stroke[0].x, stroke[0].y, paint.strokeWidth / 2, paint)
            for (i in 1 until stroke.size) {
                val a = stroke[i - 1]
                val b = stroke[i]
                canvas.drawLine(a.x, a.y, b.x, b.y, paint)
            }
        }
        dir.mkdirs()
        val temp = File.createTempFile("signature-", ".tmp", dir)
        try {
            temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            check(temp.renameTo(File(dir, "${UUID.randomUUID()}.png")))
        } finally {
            temp.delete()
        }
    } finally {
        bitmap.recycle()
    }
}

/** Recolour the original alpha mask without changing its dimensions or stroke edges. */
internal fun tintSignature(bytes: ByteArray, ink: Rgba): ByteArray? {
    val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    return try {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = android.graphics.PorterDuffColorFilter(ink.copy(a = 255).toArgb(), android.graphics.PorterDuff.Mode.SRC_IN)
        }
        AndroidCanvas(result).drawBitmap(source, 0f, 0f, paint)
        java.io.ByteArrayOutputStream().use { out ->
            if (!result.compress(Bitmap.CompressFormat.PNG, 100, out)) null else out.toByteArray()
        }
    } finally {
        source.recycle()
        result.recycle()
    }
}
