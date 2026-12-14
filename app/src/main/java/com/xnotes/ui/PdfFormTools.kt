package com.xnotes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xnotes.R
import com.xnotes.core.model.Page
import com.xnotes.core.pdfform.FormNavigation
import com.xnotes.core.pdfform.FormProfile
import com.xnotes.platform.PdfFormBlank
import com.xnotes.platform.PdfForms
import com.xnotes.ui.icons.XnotesIcons
import com.xnotes.ui.theme.LocalPalette
import com.xnotes.ui.theme.toComposeColor

/** What PDF tools ▸ Forms shows: its list, or one of the steps it leads to. */
private enum class FormsStep { MENU, MAKE_FILLABLE, FLATTEN, CLEAR, PROFILE }

/**
 * PDF tools ▸ Forms: fill the form from its first field, make a printed page fillable, clear or
 * flatten the form, and keep the details offered while filling.
 */
@Composable
internal fun PdfFormsToolsDialog(editor: Editor, page: Page, onDismiss: () -> Unit) {
    val session = editor.pdfForms
    val index = editor.pageIndexOf(page)
    val pdfPage = page.pdfPage
    if (session == null || !PdfForms.available) {
        SheetDialog(
            title = stringResource(R.string.pdf_forms_tile),
            text = stringResource(R.string.pdf_forms_engine_missing),
            onDismiss = onDismiss,
            foot = { SheetButton(stringResource(R.string.done), onClick = onDismiss) },
        )
        return
    }
    LaunchedEffect(session) { session.prefetch() }
    var step by remember { mutableStateOf(FormsStep.MENU) }
    when (step) {
        FormsStep.MENU -> FormsMenu(session, onDismiss, onFill = {
            onDismiss()
            session.startFilling(index)
        }) { step = it }
        FormsStep.MAKE_FILLABLE -> if (pdfPage == null) {
            SheetDialog(
                title = stringResource(R.string.pdf_forms_make_fillable),
                text = stringResource(R.string.pdf_tools_source_page),
                onDismiss = onDismiss,
                foot = { SheetButton(stringResource(R.string.done), onClick = onDismiss) },
            )
        } else {
            MakeFillable(editor, session, pdfPage, index, onDismiss)
        }
        FormsStep.FLATTEN -> SheetDialog(
            title = stringResource(R.string.pdf_forms_flatten),
            text = stringResource(R.string.pdf_forms_flatten_confirm),
            onDismiss = onDismiss,
            foot = {
                ConfirmButtons(stringResource(R.string.pdf_forms_flatten), onDismiss, kind = ButtonKind.DESTROY, enabled = !session.busy) {
                    val done = editor.appContext.getString(R.string.pdf_forms_flattened)
                    session.wholeForm({ it.flatten() }) { editor.message = done }
                    onDismiss()
                }
            },
        )
        FormsStep.CLEAR -> SheetDialog(
            title = stringResource(R.string.pdf_forms_clear),
            text = stringResource(R.string.pdf_forms_clear_confirm),
            onDismiss = onDismiss,
            foot = {
                ConfirmButtons(stringResource(R.string.pdf_forms_clear), onDismiss, kind = ButtonKind.DESTROY, enabled = !session.busy) {
                    val done = editor.appContext.getString(R.string.pdf_forms_cleared)
                    session.wholeForm({ it.reset() }) { editor.message = done }
                    onDismiss()
                }
            },
        )
        FormsStep.PROFILE -> ProfileDialog(editor, session, onDismiss)
    }
}

@Composable
private fun FormsMenu(session: PdfFormSession, onDismiss: () -> Unit, onFill: () -> Unit, go: (FormsStep) -> Unit) {
    val count = FormNavigation.stops(session.fields).size
    val hasFields = session.fields.isNotEmpty()
    SheetDialog(
        title = stringResource(R.string.pdf_forms_tile),
        text = if (hasFields) null else stringResource(R.string.pdf_forms_no_fields),
        onDismiss = onDismiss,
        gap = 4.dp,
        foot = { SheetButton(stringResource(R.string.done), onClick = onDismiss) },
    ) {
        if (count > 0) {
            FormsRow(XnotesIcons.edit, stringResource(R.string.pdf_forms_fill), stringResource(R.string.pdf_forms_fill_detail, count), "pdf-forms-fill", onFill)
        }
        FormsRow(XnotesIcons.magicWand, stringResource(R.string.pdf_forms_make_fillable), stringResource(R.string.pdf_forms_make_fillable_detail), "pdf-forms-make-fillable") {
            go(FormsStep.MAKE_FILLABLE)
        }
        if (hasFields) {
            FormsRow(XnotesIcons.layers, stringResource(R.string.pdf_forms_flatten), stringResource(R.string.pdf_forms_flatten_detail), "pdf-forms-flatten") {
                go(FormsStep.FLATTEN)
            }
            FormsRow(XnotesIcons.restore, stringResource(R.string.pdf_forms_clear), stringResource(R.string.pdf_forms_clear_detail), "pdf-forms-clear") {
                go(FormsStep.CLEAR)
            }
        }
        FormsRow(XnotesIcons.bookOpen, stringResource(R.string.pdf_forms_profile), stringResource(R.string.pdf_forms_profile_detail), "pdf-forms-profile") {
            go(FormsStep.PROFILE)
        }
    }
}

/** One choice of the Forms list: an icon, what it does, and a line on why. */
@Composable
private fun FormsRow(icon: ImageVector, title: String, detail: String, tag: String, onClick: () -> Unit) {
    val palette = LocalPalette.current
    Row(
        Modifier.fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = palette.textDim.toComposeColor())
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, color = palette.text.toComposeColor(), fontSize = 15.sp)
            Text(detail, color = palette.textDim.toComposeColor(), fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

/** Finds the blanks of the page, then adds a field at each and opens the first for typing. */
@Composable
private fun MakeFillable(editor: Editor, session: PdfFormSession, pdfPage: Int, index: Int, onDismiss: () -> Unit) {
    var found by remember { mutableStateOf<List<PdfFormBlank>?>(null) }
    LaunchedEffect(session, pdfPage) { session.detect(pdfPage) { found = it } }
    val blanks = found
    SheetDialog(
        title = stringResource(R.string.pdf_forms_make_fillable),
        text = when {
            blanks == null -> stringResource(R.string.pdf_forms_detecting)
            blanks.isEmpty() -> stringResource(R.string.pdf_forms_found_none)
            else -> stringResource(R.string.pdf_forms_found, blanks.size)
        },
        onDismiss = onDismiss,
        foot = {
            if (blanks.isNullOrEmpty()) {
                SheetButton(stringResource(R.string.done), onClick = onDismiss)
            } else {
                ConfirmButtons(stringResource(R.string.pdf_forms_make_fillable), onDismiss, enabled = !session.busy) {
                    session.wholeForm({ it.addFields(pdfPage, blanks) }) { names ->
                        editor.message = editor.appContext.getString(R.string.pdf_forms_added, names.size)
                        session.startFilling(index)
                    }
                    onDismiss()
                }
            }
        },
    )
}

/** The details offered as one-tap values while filling, kept on this device. */
@Composable
private fun ProfileDialog(editor: Editor, session: PdfFormSession, onDismiss: () -> Unit) {
    LaunchedEffect(session) { session.loadProfile() }
    val start = session.profile
    var name by remember(start) { mutableStateOf(start.name) }
    var address by remember(start) { mutableStateOf(start.address) }
    var enrolment by remember(start) { mutableStateOf(start.enrolment) }
    var email by remember(start) { mutableStateOf(start.email) }
    var phone by remember(start) { mutableStateOf(start.phone) }
    SheetDialog(
        title = stringResource(R.string.pdf_forms_profile),
        onDismiss = onDismiss,
        foot = {
            ConfirmButtons(stringResource(R.string.save), onDismiss) {
                session.saveProfile(FormProfile(name, address, enrolment, email, phone))
                editor.message = editor.appContext.getString(R.string.pdf_forms_profile_saved)
                onDismiss()
            }
        },
    ) {
        DialogField(name, { name = it }, label = stringResource(R.string.pdf_forms_profile_name))
        DialogField(address, { address = it }, label = stringResource(R.string.pdf_forms_profile_address), lines = 3)
        DialogField(enrolment, { enrolment = it }, label = stringResource(R.string.pdf_forms_profile_enrolment))
        DialogField(email, { email = it }, label = stringResource(R.string.pdf_forms_profile_email))
        DialogField(phone, { phone = it }, label = stringResource(R.string.pdf_forms_profile_phone))
    }
}
