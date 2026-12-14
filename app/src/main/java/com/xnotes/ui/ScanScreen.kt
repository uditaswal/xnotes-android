package com.xnotes.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xnotes.R
import com.xnotes.core.scan.ScanFilter
import com.xnotes.core.scan.ScanPageDraft
import com.xnotes.core.scan.ScanQuad
import com.xnotes.platform.ScanCaptureImage
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class ScanMode { EDGES, RESULT }

/**
 * The scanner: a full-screen sheet over whatever is open. Empty, it offers the camera and the
 * gallery. With pages, it shows the page being worked on (its edges to drag, or the straightened
 * result with its filter), with turn, move and remove buttons, and a strip of every page with a
 * tile to add another. [action] saves the scan ([actionLabel]); [onClose] leaves it, after the host
 * has asked about pages that would be lost.
 */
@Composable
internal fun ScanScreen(
    work: ScanWorkspace,
    title: String,
    actionLabel: String,
    onAction: () -> Unit,
    onClose: () -> Unit,
    onTake: () -> Unit,
    onPick: () -> Unit,
) {
    val palette = LocalPalette.current
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Column(
            Modifier.fillMaxSize().background(palette.bg.toComposeColor())
                .windowInsetsPadding(WindowInsets.safeDrawing).testTag("scan-screen"),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose, modifier = Modifier.testTag("scan-close")) {
                    Icon(XnotesIcons.close, stringResource(R.string.tab_close), tint = palette.textDim.toComposeColor())
                }
                Text(
                    title,
                    Modifier.weight(1f).padding(start = 4.dp),
                    color = palette.text.toComposeColor(),
                    fontWeight = FontWeight.Medium,
                    fontSize = 18.sp,
                )
                if (work.reading > 0) {
                    Text(stringResource(R.string.scan_reading), color = palette.textDim.toComposeColor(), fontSize = 13.sp)
                    Spacer(Modifier.width(12.dp))
                } else if (work.unreadable) {
                    Text(stringResource(R.string.scan_unreadable), color = palette.danger.toComposeColor(), fontSize = 13.sp)
                    Spacer(Modifier.width(12.dp))
                }
                SheetButton(
                    actionLabel,
                    Modifier.width(112.dp).testTag("scan-action"),
                    ButtonKind.CONFIRM,
                    enabled = work.draft.size > 0 && work.reading == 0,
                    onClick = onAction,
                )
            }
            val page = work.draft.page(work.selected) ?: work.draft.pages.firstOrNull()
            if (page == null) {
                ScanEmpty(onTake, onPick)
            } else {
                key(page.id) { ScanPageEditor(work, page, Modifier.weight(1f)) }
                ScanStrip(work, onTake, onPick)
            }
        }
    }
}

@Composable
private fun ScanEmpty(onTake: () -> Unit, onPick: () -> Unit) {
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(XnotesIcons.camera, null, Modifier.size(44.dp), tint = palette.textDim.toComposeColor())
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.scan_empty_hint),
            Modifier.widthIn(max = 420.dp),
            color = palette.textDim.toComposeColor(),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SheetButton(stringResource(R.string.scan_take_photo), Modifier.width(160.dp).testTag("scan-take"), ButtonKind.CONFIRM, onClick = onTake)
            SheetButton(stringResource(R.string.scan_from_gallery), Modifier.width(160.dp).testTag("scan-gallery"), onClick = onPick)
        }
    }
}

/** The page being worked on: its mode switch, the picture, and the controls for that mode. */
@Composable
private fun ScanPageEditor(work: ScanWorkspace, page: ScanPageDraft, modifier: Modifier) {
    val palette = LocalPalette.current
    var mode by remember { mutableStateOf(ScanMode.EDGES) }
    val source by produceState<ImageBitmap?>(null, page.file) {
        value = withContext(Dispatchers.Default) {
            work.preview(page.file)?.let { ScanCaptureImage.toBitmap(it).asImageBitmap() }
        }
    }
    val result by produceState<ImageBitmap?>(null, page.file, page.corners, page.filter, page.turns, mode) {
        if (mode != ScanMode.RESULT) return@produceState
        delay(80)
        value = withContext(Dispatchers.Default) {
            work.preview(page.file)?.let {
                ScanCaptureImage.toBitmap(ScanCaptureImage.render(it, page.corners, page.filter, page.turns, RESULT_SIDE)).asImageBitmap()
            }
        }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ScanChip(stringResource(R.string.scan_mode_edges), mode == ScanMode.EDGES, "scan-mode-edges") { mode = ScanMode.EDGES }
            ScanChip(stringResource(R.string.scan_mode_result), mode == ScanMode.RESULT, "scan-mode-result") { mode = ScanMode.RESULT }
            Spacer(Modifier.weight(1f))
            ScanIconButton(XnotesIcons.rotateLeft, stringResource(R.string.scan_rotate_left), "scan-rotate-left") {
                work.draft = work.draft.rotate(page.id, -1)
            }
            ScanIconButton(XnotesIcons.rotateRight, stringResource(R.string.scan_rotate_right), "scan-rotate-right") {
                work.draft = work.draft.rotate(page.id, 1)
            }
            val index = work.draft.indexOf(page.id)
            ScanIconButton(XnotesIcons.prev, stringResource(R.string.scan_move_earlier), "scan-move-earlier", enabled = index > 0) {
                work.draft = work.draft.move(page.id, index - 1)
            }
            ScanIconButton(XnotesIcons.next, stringResource(R.string.scan_move_later), "scan-move-later", enabled = index < work.draft.size - 1) {
                work.draft = work.draft.move(page.id, index + 1)
            }
            ScanIconButton(XnotesIcons.trash, stringResource(R.string.scan_delete_page), "scan-delete") {
                val gone = page
                val at = work.draft.indexOf(gone.id)
                work.draft = work.draft.remove(gone.id)
                work.forget(gone.file)
                work.selected = work.draft.pages.getOrNull(at.coerceAtMost(work.draft.size - 1))?.id
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            when (mode) {
                ScanMode.EDGES -> source?.let { image ->
                    ScanCornerEditor(image, page.corners, { work.draft = work.draft.withCorners(page.id, it) }, Modifier.fillMaxSize().testTag("scan-corners"))
                }
                ScanMode.RESULT -> (result ?: source)?.let { image ->
                    Image(image, stringResource(R.string.scan_mode_result), Modifier.fillMaxSize().testTag("scan-result"), contentScale = ContentScale.Fit)
                }
            }
        }
        when (mode) {
            ScanMode.EDGES -> Row(
                Modifier.padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.scan_corners_hint),
                    Modifier.weight(1f),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 12.sp,
                )
                ScanChip(stringResource(R.string.scan_find_edges), false, "scan-find-edges") {
                    val found = source?.let { work.found(page.file) } ?: return@ScanChip
                    work.draft = work.draft.withCorners(page.id, found)
                }
                ScanChip(stringResource(R.string.scan_whole_picture), false, "scan-whole") {
                    work.draft = work.draft.withCorners(page.id, ScanQuad.full())
                }
            }
            ScanMode.RESULT -> Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((filter, label) in filters) {
                    ScanChip(stringResource(label), page.filter == filter, "scan-filter-${filter.name.lowercase()}") {
                        work.draft = work.draft.withFilter(page.id, filter)
                    }
                }
            }
        }
    }
}

private val filters = listOf(
    ScanFilter.ORIGINAL to R.string.scan_filter_original,
    ScanFilter.COLOUR to R.string.scan_filter_colour,
    ScanFilter.GREYSCALE to R.string.scan_filter_greyscale,
    ScanFilter.DOCUMENT to R.string.scan_filter_document,
)

/** Every page as a thumbnail, the current one outlined, then a tile to add another. */
@Composable
private fun ScanStrip(work: ScanWorkspace, onTake: () -> Unit, onPick: () -> Unit) {
    val palette = LocalPalette.current
    val state = rememberLazyListState()
    val current = work.selected ?: work.draft.pages.firstOrNull()?.id
    LaunchedEffect(current, work.draft.size) {
        val at = work.draft.indexOf(current ?: return@LaunchedEffect)
        if (at >= 0) state.animateScrollToItem(at)
    }
    var adding by remember { mutableStateOf(false) }
    LazyRow(
        Modifier.fillMaxWidth().height(STRIP_HEIGHT.dp).testTag("scan-strip"),
        state = state,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(work.draft.pages, key = { it.id }) { page ->
            val thumb by produceState<ImageBitmap?>(null, page.file, page.corners, page.filter, page.turns) {
                delay(160)
                value = withContext(Dispatchers.Default) {
                    work.preview(page.file)?.let {
                        ScanCaptureImage.toBitmap(ScanCaptureImage.render(it, page.corners, page.filter, page.turns, THUMB_SIDE)).asImageBitmap()
                    }
                }
            }
            val selected = page.id == current
            val shape = MaterialTheme.shapes.small
            Box(
                Modifier.height((STRIP_HEIGHT - 16).dp).aspectRatio(0.72f).clip(shape)
                    .background(palette.panel.toComposeColor())
                    .border(if (selected) 2.dp else 1.dp, (if (selected) palette.accent else palette.border).toComposeColor(), shape)
                    .clickable(role = Role.Button) { work.selected = page.id }
                    .testTag("scan-thumb"),
                contentAlignment = Alignment.Center,
            ) {
                thumb?.let { Image(it, stringResource(R.string.scan_page_label, work.draft.indexOf(page.id) + 1), Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit) }
                Text(
                    "${work.draft.indexOf(page.id) + 1}",
                    Modifier.align(Alignment.BottomEnd).padding(4.dp),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 11.sp,
                )
            }
        }
        item {
            Box {
                val shape = MaterialTheme.shapes.small
                Box(
                    Modifier.height((STRIP_HEIGHT - 16).dp).width(64.dp).clip(shape)
                        .border(1.dp, palette.border.toComposeColor(), shape)
                        .clickable(role = Role.Button) { adding = true }
                        .testTag("scan-add"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(XnotesIcons.plus, stringResource(R.string.scan_add_page), tint = palette.textDim.toComposeColor())
                }
                DropdownMenu(expanded = adding, onDismissRequest = { adding = false }) {
                    InsertMenuRow(XnotesIcons.camera, stringResource(R.string.scan_take_photo)) { adding = false; onTake() }
                    InsertMenuRow(XnotesIcons.gallery, stringResource(R.string.scan_from_gallery)) { adding = false; onPick() }
                }
            }
        }
    }
}

@Composable
private fun ScanChip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = MaterialTheme.shapes.medium
    Box(
        Modifier.heightIn(min = 40.dp).clip(shape)
            .background((if (selected) palette.selectionBackground else palette.surface).toComposeColor())
            .border(1.dp, palette.border.toComposeColor(), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = (if (selected) palette.selectionForeground else palette.text).toComposeColor(),
            fontSize = 13.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun ScanIconButton(icon: ImageVector, description: String, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalPalette.current
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp).testTag(tag)) {
        Icon(icon, description, tint = (if (enabled) palette.textDim else palette.disabled).toComposeColor())
    }
}

private const val STRIP_HEIGHT = 104
private const val THUMB_SIDE = 220
private const val RESULT_SIDE = 1100
