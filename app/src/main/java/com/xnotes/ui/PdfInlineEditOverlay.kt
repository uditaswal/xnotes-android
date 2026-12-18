package com.xnotes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.canvas.PdfInlineEditGeometry
import com.xnotes.canvas.PdfInlineEditLayout
import com.xnotes.core.geometry.Pt
import com.xnotes.core.tools.Tool
import com.xnotes.platform.PdfInlineBlock
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The PDF's own text, edited in place on the page. Always in the editor's page pane: it hands the
 * canvas the Text tool's taps on a PDF page ([PdfInlineEditSession.tap]) and, while a paragraph is
 * open, lays the editor over it. With the Text tool put down it lets the engine go.
 */
@Composable
fun PdfInlineEditOverlay(editor: Editor) {
    val session = remember(editor) { PdfInlineEditSession(editor) }
    DisposableEffect(session) {
        editor.controller.onPdfTextTap = { pageIndex, local -> session.tap(pageIndex, local) }
        onDispose {
            editor.controller.onPdfTextTap = null
            session.dispose()
        }
    }
    val armed = (editor.tool == Tool.TEXT || editor.tool == Tool.TEXT_BOX) && editor.hasPdf && !editor.readOnly
    LaunchedEffect(session, armed) { if (!armed) session.leave() }
    LaunchedEffect(session, armed, editor.pageIndex, editor.contentVersion) {
        if (armed) session.prefetch(editor.pageIndex)
    }
    val open = session.open ?: return
    key(open) { InlineEditor(editor, session, open) }
}

/**
 * One open paragraph: the page beneath it drawn without its glyphs, a field set in its own face,
 * size, colour and line spacing exactly over it, the frame the engine will write the draft in, and
 * Done and Cancel. A tap off the field is Done, and so is Back; a drag off it moves the page.
 */
@Composable
private fun InlineEditor(editor: Editor, session: PdfInlineEditSession, o: PdfInlineOpen) {
    val density = LocalDensity.current
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()
    val block = o.block

    // Follow the page wherever the view puts it (the keyboard coming up, a drag), a frame at a time.
    var toView by remember { mutableStateOf(session.pageToView(o.page)) }
    LaunchedEffect(o) {
        while (true) {
            withFrameNanos { }
            val now = session.pageToView(o.page)
            if (now != toView) toView = now
        }
    }
    val g = remember(toView) { session.geometry(o.page, o.pdfGeometry, toView) }
    val scale = g.scale

    // The page beneath the paragraph, without its glyphs, rendered for the view's scale.
    val region = remember(o) { g.rectToDisplay(inflated(block.rect, block.size * PATCH_MARGIN)) }
    val patchScale = (scale * 100).roundToInt() / 100.0
    var patch by remember(o) { mutableStateOf<Pair<Double, androidx.compose.ui.graphics.ImageBitmap>?>(null) }
    // A patch that would not render (low memory, a page PDFium fails on) still shows the field,
    // on a plain sheet over the paragraph, rather than leaving the typing invisible.
    var patchFailed by remember(o) { mutableStateOf(false) }
    LaunchedEffect(o, patchScale) {
        val s = minOf(patchScale, MAX_PATCH_PX / max(region.w, region.h).coerceAtLeast(1.0))
        val made = session.renderPatch(o, region, s)
        if (made != null) patch = s to made.asImageBitmap() else if (patch == null) patchFailed = true
    }

    // Each keystroke laid out by the engine a frame later: the frame shows where Done puts the text.
    LaunchedEffect(o, session.value.text) {
        if (block.program != "type3") {
            withFrameNanos { }
            session.measure(o, session.value.text)
        }
    }

    // Lift the paragraph above the keyboard.
    val ime = WindowInsets.ime.getBottom(density)
    val rootHeight = LocalView.current.rootView.height
    var paneTop by remember { mutableStateOf(0f) }
    LaunchedEffect(o, ime, paneTop) {
        val bottom = g.rectToView(block.rect).bottom
        val clear = rootHeight - ime - paneTop - with(density) { KEYBOARD_GAP.toPx() }
        if (ime > 0 && bottom > clear) {
            editor.state.scrollBy(0.0, bottom - clear)
            editor.view.requestRender()
        }
    }

    val frame = (session.draft?.draftRect ?: block.rect).let { inflated(it, FRAME_PAD_PT) }
    val frameView = g.rectToView(frame)
    BackHandler { session.commit() }

    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { paneTop = it.boundsInRoot().top }
            .testTag("pdf-inline-editor"),
    ) {
        // Off the field: a tap is Done, a drag moves the page with the edit kept open.
        Box(
            Modifier.fillMaxSize().pointerInput(o) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var last = down.position
                    var moved = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        if (!moved && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                        if (moved) {
                            val d = change.position - last
                            editor.state.scrollBy(-d.x.toDouble(), -d.y.toDouble())
                            editor.view.requestRender()
                        }
                        last = change.position
                        change.consume()
                    }
                    if (!moved) session.commit()
                }
            },
        )
        Canvas(Modifier.fillMaxSize()) {
            if (patch == null && patchFailed) {
                val sheet = listOf(
                    Pt(region.left, region.top), Pt(region.right, region.top),
                    Pt(region.right, region.bottom), Pt(region.left, region.bottom),
                ).map { g.displayToView(it) }
                drawPath(
                    Path().apply {
                        moveTo(sheet[0].x.toFloat(), sheet[0].y.toFloat())
                        for (c in sheet.drop(1)) lineTo(c.x.toFloat(), c.y.toFloat())
                        close()
                    },
                    Color.White,
                )
            }
            patch?.let { (_, image) ->
                val at = g.displayToView(Pt(region.left, region.top))
                translate(at.x.toFloat(), at.y.toFloat()) {
                    rotate(g.viewTurn.toFloat(), pivot = Offset.Zero) {
                        drawImage(
                            image,
                            dstSize = IntSize((region.w * scale).roundToInt(), (region.h * scale).roundToInt()),
                        )
                    }
                }
            }
            val corners = listOf(
                g.toView(frame[0], frame[1]), g.toView(frame[2], frame[1]),
                g.toView(frame[2], frame[3]), g.toView(frame[0], frame[3]),
            )
            val outline = Path().apply {
                moveTo(corners[0].x.toFloat(), corners[0].y.toFloat())
                for (c in corners.drop(1)) lineTo(c.x.toFloat(), c.y.toFloat())
                close()
            }
            drawPath(outline, accent.copy(alpha = 0.06f))
            drawPath(outline, accent, style = Stroke(width = 1.5.dp.toPx()))
        }
        InlineField(session, o, g, visible = patch != null || patchFailed)
        InlineBar(session, o, frameView)
    }
}

/** The text field over the paragraph, its first baseline on the paragraph's, turned with its text. */
@Composable
private fun InlineField(session: PdfInlineEditSession, o: PdfInlineOpen, g: PdfInlineEditGeometry, visible: Boolean) {
    val density = LocalDensity.current
    val palette = LocalPalette.current
    val block = o.block
    val scale = g.scale
    val fontPx = (block.size * scale).toFloat()
    val pitchPx = (PdfInlineEditLayout.rowPitch(block.baselines, block.size) * scale).toFloat()
    val single = block.baselines.size <= 1
    val along = if (block.rotation == 0.0) block.rect[2] - block.rect[0] else max(block.rect[2] - block.rect[0], block.rect[3] - block.rect[1])
    val widthPx = (along * scale * WIDTH_SLACK).roundToInt().coerceAtLeast(1)
    val angle = g.textAngle(block.rotation)
    val baseline = PdfInlineEditLayout.firstBaseline(block.rect, block.baselines, block.rotation, block.size).let { g.toView(it.x, it.y) }

    var textLayout by remember(o) { mutableStateOf<TextLayoutResult?>(null) }
    val firstBaseline = textLayout?.firstBaseline ?: (fontPx * 0.8f)
    val theta = Math.toRadians(angle)
    // The field's top-left: up from the baseline by the field's own first baseline, across the turn.
    val left = baseline.x + firstBaseline * sin(theta)
    val top = baseline.y - firstBaseline * cos(theta)

    var caretPlaced by remember(o) { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(o) {
        if (block.program != "type3") {
            withFrameNanos { }
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
    }

    val color = filteredColor(block.color, session.pageFilter().pageMatrix)
    val family = o.typeface?.let { FontFamily(it) } ?: similarFamily(block.font)
    val style = TextStyle(
        color = color,
        fontFamily = family,
        fontWeight = if (o.typeface == null && block.bold) FontWeight.Bold else null,
        fontStyle = if (o.typeface == null && block.italic) FontStyle.Italic else null,
        fontSize = with(density) { fontPx.toSp() },
        lineHeight = with(density) { pitchPx.coerceAtLeast(fontPx).toSp() },
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Proportional, LineHeightStyle.Trim.None),
    )
    val selection = TextSelectionColors(handleColor = palette.accent.toComposeColor(), backgroundColor = palette.accent.toComposeColor().copy(alpha = 0.3f))
    CompositionLocalProvider(LocalTextSelectionColors provides selection) {
        Layout(content = {
            BasicTextField(
                value = session.value,
                readOnly = block.program == "type3",
                onValueChange = { session.value = it },
                textStyle = style,
                cursorBrush = SolidColor(palette.accent.toComposeColor()),
                onTextLayout = { result ->
                    textLayout = result
                    if (!caretPlaced) {
                        caretPlaced = true
                        val tap = g.toView(o.tap.x, o.tap.y)
                        val dx = tap.x - left
                        val dy = tap.y - top
                        val local = Offset((dx * cos(theta) + dy * sin(theta)).toFloat(), (-dx * sin(theta) + dy * cos(theta)).toFloat())
                        val at = result.getOffsetForPosition(local)
                        session.value = session.value.copy(selection = TextRange(at))
                    }
                },
                modifier = Modifier
                    .then(InlineNoBringIntoView)
                    .graphicsLayer(
                        rotationZ = angle.toFloat(),
                        transformOrigin = TransformOrigin(0f, 0f),
                        alpha = if (visible) 1f else 0f,
                    )
                    .focusRequester(focus)
                    .testTag("pdf-inline-field"),
            )
        }) { measurables, constraints ->
            val field = measurables[0].measure(
                if (single) Constraints(minWidth = widthPx) else Constraints(minWidth = widthPx, maxWidth = widthPx),
            )
            layout(constraints.maxWidth, constraints.maxHeight) {
                field.place(left.roundToInt(), top.roundToInt())
            }
        }
    }
}

/** Done and Cancel, with a word on anything the edit can't do as asked, above the paragraph or below it when there's no room. */
@Composable
private fun InlineBar(session: PdfInlineEditSession, o: PdfInlineOpen, frame: com.xnotes.core.geometry.Rect) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val palette = LocalPalette.current
        val gap = with(density) { 10.dp.toPx() }
        var size by remember { mutableStateOf(IntSize.Zero) }
        val above = frame.top - gap - size.height
        val y = (if (above >= 0) above else frame.bottom + gap)
            .coerceIn(0.0, (constraints.maxHeight - size.height).coerceAtLeast(0).toDouble())
        val x = (frame.centerX - size.width / 2.0)
            .coerceIn(0.0, (constraints.maxWidth - size.width).coerceAtLeast(0).toDouble())
        val notice = notice(o.block, o.typeface != null, session.draft?.overflow == true)
        Column(
            Modifier
                .widthIn(max = maxWidth)
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .onSizeChanged { size = it }
                // A press between the buttons stays on the bar rather than reaching the page as Done.
                .pointerInput(Unit) { }
                .floatingBar()
                .padding(horizontal = BAR_END),
        ) {
            if (notice != null) {
                Text(
                    stringResource(notice),
                    color = palette.textDim.toComposeColor(),
                    fontSize = 12.sp,
                    modifier = Modifier.widthIn(max = 260.dp).padding(start = 10.dp, end = 4.dp),
                )
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { session.deleteParagraph() }, enabled = !session.busy, modifier = Modifier.testTag("pdf-inline-delete")) {
                    Text(stringResource(R.string.delete))
                }
                TextButton(onClick = { session.cancel() }, enabled = !session.busy, modifier = Modifier.testTag("pdf-inline-cancel")) {
                    Text(stringResource(R.string.cancel))
                }
                TextButton(onClick = { session.commit() }, enabled = !session.busy, modifier = Modifier.testTag("pdf-inline-done")) {
                    Text(stringResource(R.string.done))
                }
            }
        }
    }
}

/** What the bar says about [block]: the scan it is written over, the page edge it runs past, or the face standing in for its own. */
private fun notice(block: PdfInlineBlock, ownFace: Boolean, overflow: Boolean): Int? = when {
    block.program == "type3" -> R.string.pdf_inline_type3
    overflow -> R.string.pdf_inline_overflow
    block.invisible -> R.string.pdf_inline_scanned
    !ownFace && block.program != "none" -> R.string.pdf_inline_similar_face
    else -> null
}

/** The system face closest to a PDF font by its name, for a paragraph whose own Android can't draw. */
private fun similarFamily(font: String): FontFamily {
    val name = font.lowercase()
    return when {
        MONO.any { it in name } -> FontFamily.Monospace
        SERIF.any { it in name } -> FontFamily.Serif
        else -> FontFamily.SansSerif
    }
}

private val MONO = listOf("courier", "mono", "consol", "menlo")
private val SERIF = listOf("times", "serif", "roman", "georgia", "garamond", "book", "cambria", "palatino", "minion", "century")

/** [rgb] (0 to 1) as the canvas shows it through the note's PDF colour filter, an Android colour [matrix] when there is one. */
private fun filteredColor(rgb: DoubleArray, matrix: FloatArray?): Color {
    val r = (rgb.getOrElse(0) { 0.0 } * 255).toFloat()
    val g = (rgb.getOrElse(1) { 0.0 } * 255).toFloat()
    val b = (rgb.getOrElse(2) { 0.0 } * 255).toFloat()
    if (matrix == null || matrix.size < 20) return Color(r / 255f, g / 255f, b / 255f)
    fun row(i: Int) = (matrix[i * 5] * r + matrix[i * 5 + 1] * g + matrix[i * 5 + 2] * b + matrix[i * 5 + 3] * 255f + matrix[i * 5 + 4]).coerceIn(0f, 255f) / 255f
    return Color(row(0), row(1), row(2))
}

private fun inflated(r: DoubleArray, by: Double): DoubleArray = doubleArrayOf(r[0] - by, r[1] - by, r[2] + by, r[3] + by)

/** How far past the paragraph's box the textless patch reaches, in sizes: ascenders, descenders and accents. */
private const val PATCH_MARGIN = 0.35

/** The largest side of the patch in pixels, so a deep zoom never asks for a huge bitmap. */
private const val MAX_PATCH_PX = 2048.0

/** How far the frame stands off the text, in points. */
private const val FRAME_PAD_PT = 2.0

/** The field is a little wider than the paragraph, so a face's rounding never wraps a row the page didn't. */
private const val WIDTH_SLACK = 1.02

/** Room kept between the paragraph and the keyboard. */
private val KEYBOARD_GAP = 24.dp

/** Swallows the field's bring-into-view requests, which would pan the whole window; the page follows the field instead. */
private object InlineNoBringIntoView : ModifierNodeElement<InlineNoBringIntoViewNode>() {
    override fun create() = InlineNoBringIntoViewNode()
    override fun update(node: InlineNoBringIntoViewNode) {}
    override fun hashCode(): Int = 1
    override fun equals(other: Any?): Boolean = other === this
}

private class InlineNoBringIntoViewNode : Modifier.Node(), BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {}
}
