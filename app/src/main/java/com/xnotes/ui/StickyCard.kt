package com.xnotes.ui

import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.xnotes.R
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.StickyColor
import com.xnotes.core.model.StickyContent
import com.xnotes.core.model.StickyItem
import com.xnotes.platform.StickyWidgetLink
import com.xnotes.platform.StickyWidgetProvider
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.toComposeColor
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val StickyInk = Color(0xff332b27)

@Composable
internal fun stickyPreview(note: StickyItem): String =
    note.preview.ifBlank { stringResource(R.string.sticky_note_add) }

@Composable
internal fun StickyCard(
    item: StickyItem,
    content: StickyContent,
    at: IntOffset,
    focusOnOpen: Boolean,
    readOnly: Boolean,
    bookmarksOpen: Boolean,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onText: (String) -> Unit,
    onTitle: (String) -> Unit,
    onColor: (StickyColor) -> Unit,
    onMove: (Pt) -> Unit,
    onDelete: () -> Unit,
    widgetLink: StickyWidgetLink?,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val date = remember(item.created, context) { android.text.format.DateFormat.getDateFormat(context).format(Date(item.created)) }
    val author = item.author.ifBlank { stringResource(R.string.sticky_author_you) }
    val paper = content.color.paper.toComposeColor()
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    var drag by remember { mutableStateOf(Pt(0.0, 0.0)) }
    val moved = rememberUpdatedState(onMove)
    val position = remember(at, gap, drag) { StickyCardPosition(at + IntOffset(drag.x.toInt(), drag.y.toInt()), gap) }
    // Keep keyboard focus for editing while allowing the open Bookmarks panel to receive taps.
    val properties = if (bookmarksOpen) {
        PopupProperties(flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, dismissOnClickOutside = false)
    } else {
        PopupProperties(focusable = true)
    }
    Popup(position, onDismissRequest = onDismiss, properties = properties) {
        val shape = RoundedCornerShape(topStart = 14.dp, topEnd = 6.dp, bottomEnd = 14.dp, bottomStart = 14.dp)
        Box(
            Modifier.width(252.dp).testTag("sticky-card").shadow(10.dp, shape).clip(shape).background(paper),
        ) {
            Column(Modifier.padding(start = 12.dp, top = 7.dp, end = 12.dp, bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val moveLabel = stringResource(R.string.sticky_move)
                    val handle = if (readOnly) Modifier else Modifier.pointerInput(item) {
                        detectDragGestures(
                            onDragStart = { drag = Pt(0.0, 0.0) },
                            onDragCancel = { drag = Pt(0.0, 0.0) },
                            onDragEnd = { moved.value(drag); drag = Pt(0.0, 0.0) },
                        ) { change, amount ->
                            change.consume()
                            drag = Pt(drag.x + amount.x, drag.y + amount.y)
                        }
                    }
                    Row(
                        Modifier.weight(1f).then(handle).padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (!readOnly) Icon(XnotesIcons.grip, moveLabel, Modifier.size(16.dp), tint = StickyInk)
                        Text(
                            stringResource(R.string.sticky_byline, author, date),
                            color = StickyInk.copy(alpha = 0.78f), fontSize = 12.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    StickyCardAction(XnotesIcons.copy, stringResource(R.string.copy), onCopy)
                    StickyCardAction(XnotesIcons.close, stringResource(R.string.sticky_collapse), onDismiss)
                }
                BasicTextField(
                    value = content.title,
                    onValueChange = onTitle,
                    readOnly = readOnly,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("sticky-title"),
                    textStyle = TextStyle(color = StickyInk, fontSize = 17.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                    cursorBrush = SolidColor(StickyInk),
                    decorationBox = { field ->
                        Box(Modifier.padding(horizontal = 4.dp, vertical = 5.dp)) {
                            if (content.title.isEmpty() && !readOnly) {
                                Text(stringResource(R.string.sticky_title_hint), color = StickyInk.copy(alpha = 0.70f), fontSize = 17.sp)
                            }
                            field()
                        }
                    },
                )
                BasicTextField(
                    value = content.text,
                    onValueChange = onText,
                    readOnly = readOnly,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp).testTag("sticky-text").focusRequester(focus),
                    textStyle = TextStyle(color = StickyInk, fontSize = 16.sp, lineHeight = 22.sp),
                    cursorBrush = SolidColor(StickyInk),
                    maxLines = 5,
                    decorationBox = { field ->
                        Box(Modifier.padding(horizontal = 4.dp, vertical = 5.dp)) {
                            if (content.text.isEmpty() && !readOnly) {
                                Text(stringResource(R.string.sticky_text_hint), color = StickyInk.copy(alpha = 0.70f), fontSize = 16.sp)
                            }
                            field()
                        }
                    },
                )
                if (!readOnly) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    for (color in StickyColor.entries) {
                        val label = stringResource(when (color) {
                            StickyColor.YELLOW -> R.string.sticky_color_yellow
                            StickyColor.PEACH -> R.string.sticky_color_peach
                            StickyColor.PINK -> R.string.sticky_color_pink
                            StickyColor.LILAC -> R.string.sticky_color_lilac
                            StickyColor.BLUE -> R.string.sticky_color_blue
                            StickyColor.MINT -> R.string.sticky_color_mint
                        })
                        val active = color == content.color
                        Box(
                            Modifier.size(26.dp, 44.dp).semantics { contentDescription = label; selected = active }
                                .clickable(role = Role.Button) { onColor(color) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(18.dp).background(color.paper.toComposeColor(), CircleShape)
                                .border(if (active) 2.dp else 1.dp, StickyInk.copy(alpha = if (active) 0.9f else 0.4f), CircleShape))
                        }
                    }
                    if (widgetLink != null) StickyCardAction(XnotesIcons.pin, stringResource(R.string.sticky_widget_pin)) {
                        scope.launch {
                            val pinned = withContext(Dispatchers.IO) { StickyWidgetProvider.pin(context, widgetLink, item) }
                            Toast.makeText(context, if (pinned) R.string.sticky_widget_pinned else R.string.sticky_widget_pin_failed, Toast.LENGTH_SHORT).show()
                        }
                    }
                    StickyCardAction(XnotesIcons.trash, stringResource(R.string.sticky_delete), onDelete)
                }
            }
            Canvas(Modifier.align(Alignment.TopEnd).size(12.dp)) {
                drawPath(Path().apply {
                    moveTo(0f, 0f)
                    lineTo(0f, size.height)
                    lineTo(size.width, size.height)
                    close()
                }, StickyInk.copy(alpha = 0.15f))
            }
        }
        LaunchedEffect(item, focusOnOpen, readOnly) {
            if (focusOnOpen && !readOnly) {
                focus.requestFocus()
                withFrameNanos { }
                keyboard?.show()
            }
        }
    }
}

@Composable
private fun StickyCardAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, action: () -> Unit) {
    Box(
        Modifier.size(34.dp, 44.dp).clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = action),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(17.dp), tint = StickyInk)
    }
}

private class StickyCardPosition(private val offset: IntOffset, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = anchorBounds.left + offset.x
        val y = anchorBounds.top + offset.y
        val w = popupContentSize.width
        val h = popupContentSize.height
        return IntOffset(
            (if (x + gap + w <= windowSize.width) x + gap else x - gap - w).coerceIn(0, (windowSize.width - w).coerceAtLeast(0)),
            (y - h / 4).coerceIn(0, (windowSize.height - h).coerceAtLeast(0)),
        )
    }
}
