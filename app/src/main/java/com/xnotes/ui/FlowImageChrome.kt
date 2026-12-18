package com.xnotes.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.xnotes.R
import com.xnotes.core.geometry.Rect
import com.xnotes.core.text.FlowEditor
import com.xnotes.core.text.FlowImage
import com.xnotes.core.text.FlowPos
import com.xnotes.core.text.FlowRange
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

@Composable
internal fun FlowImageChrome(editor: Editor) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent(), editor::completeFlowImage)
    val request = editor.flowImageRequest
    LaunchedEffect(request) {
        if (request != null) picker.launch("image/*")
    }
    editor.tableChromeTick
    editor.flowSelTick
    editor.contentVersion
    val handle = editor.flowImageHandle()
    var captionFor by remember { mutableStateOf<FlowImageHandle?>(null) }
    val palette = LocalPalette.current
    if (handle != null) {
        val current by rememberUpdatedState(handle)
        val resizeLabel = stringResource(R.string.md_resize_image)
        Centered(
            handle.rect.right.toFloat(), handle.rect.bottom.toFloat(), 26.dp, 26.dp,
            Modifier.semantics { contentDescription = resizeLabel }
                .pointerInput(handle.image.id) {
                    var start: FlowImageHandle? = null
                    var dx = 0f
                    var dy = 0f
                    detectDragGestures(
                        onDragStart = { start = current; dx = 0f; dy = 0f },
                        onDragEnd = {
                            start?.let {
                                val scale = editor.viewZoom.coerceAtLeast(0.001)
                                val delta = editor.state.vectorToPageSpace(com.xnotes.core.geometry.Pt(dx / scale, dy / scale))
                                editor.updateFlowImage(it, it.displayedWidth + delta.x)
                            }
                        },
                    ) { change, amount ->
                        change.consume()
                        dx += amount.x
                        dy += amount.y
                    }
                },
            tip = resizeLabel,
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier.size(12.dp).clip(CircleShape).background(palette.accent.toComposeColor()),
            )
        }
        val captionLabel = stringResource(R.string.md_image_caption)
        Centered(
            handle.rect.right.toFloat(), handle.rect.top.toFloat(), 30.dp, 30.dp,
            Modifier.clip(CircleShape).background(palette.menuBg.toComposeColor()).clickable { captionFor = handle },
            tip = captionLabel,
        ) {
            Icon(XnotesIcons.image, captionLabel, Modifier.size(16.dp), tint = palette.text.toComposeColor())
        }
    }
    captionFor?.let { target ->
        var field by remember(target) { mutableStateOf(TextFieldValue(target.image.caption)) }
        val close = { captionFor = null }
        val save = { editor.updateFlowImage(target, caption = field.text); close() }
        SheetDialog(
            title = stringResource(R.string.md_image_caption), onDismiss = close,
            foot = { ConfirmButtons(stringResource(R.string.done), close, onConfirm = save) },
        ) {
            DialogField(field, { field = it }, autoFocus = true, onDone = save)
        }
    }
}

internal data class FlowImageHandle(
    val image: FlowImage,
    val range: FlowRange,
    val rect: Rect,
    val displayedWidth: Double,
)

internal fun Editor.canEmbedFlowImage(): Boolean = !VaultPdfOwners.contains(state.document) && flowText.active && flowText.box == null &&
    flowCaretParagraph()?.let { it.table == null && it.codeLang == null } != false

private fun Editor.flowImageHandle(): FlowImageHandle? {
    if (!flowText.active || flowText.box != null) return null
    val at = flowText.selection.end
    val frame = flowText.surface.frame ?: return null
    for (offset in listOf(at.offset, at.offset - 1)) {
        if (offset < 0) continue
        val (page, line) = frame.placedLineFor(FlowPos(at.para, offset)) ?: continue
        val seg = line.segs.firstOrNull { it.start == offset && it.imageRect != null } ?: continue
        val imageRect = seg.imageRect ?: continue
        val rect = pageRectToViewport(page, imageRect) ?: continue
        val range = FlowRange(FlowPos(at.para, offset), FlowPos(at.para, offset + 1))
        return FlowImageHandle(seg.style.image ?: continue, range, rect, imageRect.w)
    }
    return null
}

private fun Editor.updateFlowImage(
    handle: FlowImageHandle, width: Double = handle.image.width, caption: String = handle.image.caption,
) {
    if (!flowText.active || flowText.box != null) return
    val resized = width.coerceIn(FlowImage.MIN_WIDTH, FlowImage.MAX_WIDTH)
    flowText.flushBurst()
    val cmd = FlowEditor(flowText.surface.flow).setCharStyle(handle.range) { style ->
        val image = style.image
        if (image == null || image.id != handle.image.id) style
        else style.copy(image = image.copy(width = resized, caption = caption.lineSequence().joinToString(" ").trim().take(400)))
    }
    flowText.commitEdit(cmd, null)
}
