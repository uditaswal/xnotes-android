package com.xnotes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.pdfform.FormFieldKind
import com.xnotes.core.pdfform.FormSuggestions
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Each editor's form session, for PDF tools ▸ Forms to reach the one the overlay runs. */
private val formSessions = WeakHashMap<Editor, PdfFormSession>()

/** The form session of this editor's page pane; null until the pane is shown. */
internal val Editor.pdfForms: PdfFormSession? get() = formSessions[this]

/**
 * Filling a PDF's form in place. Always in the editor's page pane: it hands the canvas a tap on a
 * field ([PdfFormSession.tap]), reads the form of each PDF note opened, and while a field is open
 * lays its editor over it with the field before and after it above the keyboard.
 */
@Composable
fun PdfFormOverlay(editor: Editor) {
    val session = remember(editor) { PdfFormSession(editor) }
    DisposableEffect(session) {
        formSessions[editor] = session
        editor.controller.onPdfFormTap = { pageIndex, local -> session.tap(pageIndex, local) }
        onDispose {
            editor.controller.onPdfFormTap = null
            formSessions.remove(editor)
            session.dispose()
        }
    }
    val document = editor.state.document
    val active = editor.hasPdf && !editor.readOnly
    LaunchedEffect(session, active, document, editor.contentVersion) {
        if (active) session.prefetch() else session.release()
    }
    // Say once per PDF that it has a form, so a tap on a field is not a surprise.
    var told by remember(document) { mutableStateOf(false) }
    val hasForm = session.fields.any { it.fillable }
    LaunchedEffect(document, hasForm) {
        if (hasForm && !told) {
            told = true
            editor.message = editor.appContext.getString(R.string.pdf_forms_has_form)
        }
    }
    val open = session.open ?: return
    key(open) { FieldEditor(editor, session, open) }
}

/** One open field: its editor over the page and the bar above the keyboard. A tap off it is Done, a drag moves the page. */
@Composable
private fun FieldEditor(editor: Editor, session: PdfFormSession, o: PdfFormOpen) {
    val density = LocalDensity.current
    val palette = LocalPalette.current
    val accent = palette.accent.toComposeColor()
    val field = o.field
    var showPassword by remember(o, session.busy) { mutableStateOf(false) }
    val widget = o.stop.widget

    var toView by remember { mutableStateOf(session.pageToView(o.page)) }
    LaunchedEffect(o) {
        while (true) {
            withFrameNanos { }
            val now = session.pageToView(o.page)
            if (now != toView) toView = now
        }
    }
    val g = remember(toView) { session.geometry(o.page, o.pdfGeometry, toView) }
    val box = g.rectToView(widget.rect)

    // Lift the field above the keyboard and the bar.
    val ime = WindowInsets.ime.getBottom(density)
    val rootHeight = LocalView.current.rootView.height
    var paneTop by remember { mutableStateOf(0f) }
    LaunchedEffect(o, ime, paneTop) {
        val bottom = g.rectToView(widget.rect).bottom
        val clear = rootHeight - ime - paneTop - with(density) { KEYBOARD_GAP.toPx() }
        if (ime > 0 && bottom > clear) {
            editor.state.scrollBy(0.0, bottom - clear)
            editor.view.requestRender()
        }
    }
    BackHandler { session.commit() }

    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { paneTop = it.boundsInRoot().top }
            .testTag("pdf-form-editor"),
    ) {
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
        val shape = RoundedCornerShape(3.dp)
        val frame = Modifier
            .offset { IntOffset(box.left.roundToInt(), box.top.roundToInt()) }
            .size(with(density) { box.w.toFloat().toDp() }, with(density) { box.h.toFloat().toDp() })
            .background(Color.White, shape)
            .border(1.5.dp, accent, shape)
        if (field.kind.typed || (field.kind == FormFieldKind.COMBO && field.editable)) {
            TypedField(session, o, frame, g.scale, box.h, showPassword)
        } else {
            Box(frame.testTag("pdf-form-choice-box"), contentAlignment = Alignment.CenterStart) {
                Text(
                    field.display,
                    color = Color(0xFF1A1A1A),
                    fontSize = with(density) { (min(box.h * 0.6, 12 * g.scale)).toFloat().toSp() },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
        Box(Modifier.fillMaxSize().imePadding().navigationBarsPadding(), contentAlignment = Alignment.BottomCenter) {
            FormBar(session, o, showPassword) { showPassword = !showPassword }
        }
    }
}

/** The text field over a text, date or editable combo field, in the field's own size and alignment. */
@Composable
private fun TypedField(session: PdfFormSession, o: PdfFormOpen, frame: Modifier, scale: Double, heightPx: Double, showPassword: Boolean) {
    val density = LocalDensity.current
    val palette = LocalPalette.current
    val field = o.field
    val sizePx = if (field.fontSize > 0) field.fontSize * scale else min(heightPx * AUTO_SIZE, AUTO_MAX_PT * scale)
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(o) {
        withFrameNanos { }
        runCatching { focus.requestFocus() }
        keyboard?.show()
    }
    val hasNext = session.canStep(forward = true)
    val style = TextStyle(
        color = Color(0xFF1A1A1A),
        fontSize = with(density) { max(sizePx, 1.0).toFloat().toSp() },
        textAlign = when (field.quadding) {
            1 -> TextAlign.Center
            2 -> TextAlign.End
            else -> TextAlign.Start
        },
    )
    Box(frame, contentAlignment = if (field.multiline) Alignment.TopStart else Alignment.CenterStart) {
        BasicTextField(
            value = session.value,
            onValueChange = { v ->
                val limit = field.maxLen
                session.value = if (limit != null && v.text.length > limit) v.copy(text = v.text.take(limit)) else v
            },
            enabled = !session.busy,
            textStyle = style,
            singleLine = !field.multiline,
            cursorBrush = SolidColor(palette.accent.toComposeColor()),
            visualTransformation = if (field.password && (!showPassword || session.busy)) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                autoCorrectEnabled = if (field.password) false else null,
                keyboardType = when {
                    field.password -> KeyboardType.Password
                    field.kind == FormFieldKind.DATE -> KeyboardType.Text
                    field.comb && field.maxLen != null && field.maxLen <= 12 -> KeyboardType.Ascii
                    else -> KeyboardType.Text
                },
                imeAction = if (field.multiline) ImeAction.Default else if (hasNext) ImeAction.Next else ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onNext = { session.step(forward = true) }, onDone = { session.commit() }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 3.dp).focusRequester(focus).testTag("pdf-form-field"),
        )
    }
}

/**
 * Above the keyboard: the field's name, the one before and after it, Done, and below them the
 * saved details that fit it, one tap each. A choice field lists its options here.
 */
@Composable
private fun FormBar(session: PdfFormSession, o: PdfFormOpen, showPassword: Boolean, togglePassword: () -> Unit) {
    val palette = LocalPalette.current
    val field = o.field
    val suggestions = remember(o, session.profile) { FormSuggestions.of(field, session.profile) }
    Column(
        Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            .widthIn(max = 560.dp).fillMaxWidth()
            // A press on the bar stays on it rather than reaching the page as Done.
            .pointerInput(Unit) { }
            .floatingBar()
            .testTag("pdf-form-bar"),
    ) {
        if (session.busy) Row(
            Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(stringResource(R.string.pdf_forms_saving), color = palette.textDim.toComposeColor(), fontSize = 13.sp)
        }
        if (field.kind == FormFieldKind.COMBO || field.kind == FormFieldKind.LIST) ChoiceList(session, o)
        if (suggestions.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (s in suggestions) SuggestionChip(s) { session.suggest(s) }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = BAR_END), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { session.step(forward = false) }, enabled = !session.busy && session.canStep(forward = false), modifier = Modifier.testTag("pdf-form-prev")) {
                Icon(XnotesIcons.prev, stringResource(R.string.pdf_forms_previous))
            }
            IconButton(onClick = { session.step(forward = true) }, enabled = !session.busy && session.canStep(forward = true), modifier = Modifier.testTag("pdf-form-next")) {
                Icon(XnotesIcons.next, stringResource(R.string.pdf_forms_next))
            }
            Text(
                field.label + if (field.required) " *" else "",
                Modifier.weight(1f).padding(horizontal = 6.dp),
                color = palette.textDim.toComposeColor(),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (field.password) IconButton(onClick = togglePassword, enabled = !session.busy) {
                Icon(
                    if (showPassword) XnotesIcons.eyeOff else XnotesIcons.eye,
                    stringResource(if (showPassword) R.string.pdf_password_hide else R.string.pdf_password_show),
                )
            }
            TextButton(onClick = { session.cancel() }, enabled = !session.busy) { Text(stringResource(R.string.cancel)) }
            TextButton(onClick = { session.commit() }, enabled = !session.busy, modifier = Modifier.testTag("pdf-form-done")) {
                Text(stringResource(R.string.done))
            }
        }
    }
}

@Composable
private fun SuggestionChip(text: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(50)
    Text(
        text,
        Modifier.clip(shape)
            .border(1.dp, palette.border.toComposeColor(), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .widthIn(max = 240.dp)
            .testTag("pdf-form-suggestion"),
        color = palette.text.toComposeColor(),
        fontSize = 13.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A combo or list box's options: a tap picks one; a multi-select list toggles them and Apply writes them. */
@Composable
private fun ChoiceList(session: PdfFormSession, o: PdfFormOpen) {
    val palette = LocalPalette.current
    val field = o.field
    var picked by remember(o) { mutableStateOf(field.value.toSet()) }
    Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(top = 6.dp)) {
        for ((export, shown) in field.options) {
            val on = export in picked
            Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 6.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (on) palette.selectionBackground.toComposeColor().copy(alpha = 0.18f) else Color.Transparent)
                    .clickable(enabled = !session.busy) {
                        if (field.multiSelect) {
                            picked = if (on) picked - export else picked + export
                        } else {
                            session.choose(listOf(export))
                        }
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("pdf-form-option"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(shown.ifEmpty { export }, Modifier.weight(1f), color = palette.text.toComposeColor(), fontSize = 15.sp)
                if (on) Icon(XnotesIcons.check, null, Modifier.size(18.dp), tint = palette.accent.toComposeColor())
                else Spacer(Modifier.width(18.dp))
            }
        }
        if (field.multiSelect) {
            TextButton(
                onClick = { session.choose(field.options.map { it.first }.filter { it in picked }) },
                enabled = !session.busy,
                modifier = Modifier.align(Alignment.End).padding(end = 6.dp),
            ) { Text(stringResource(R.string.pdf_forms_apply)) }
        }
    }
}

/** An auto-sized field's text as a share of its height, and the largest it gets, in points. */
private const val AUTO_SIZE = 0.62
private const val AUTO_MAX_PT = 12.0

/** Room kept between the field and the keyboard, with the bar above it. */
private val KEYBOARD_GAP = 120.dp
