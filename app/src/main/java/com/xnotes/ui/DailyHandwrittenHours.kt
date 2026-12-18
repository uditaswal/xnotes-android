package com.xnotes.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.xnotes.R
import com.xnotes.core.calendar.DailyTemplateHours
import com.xnotes.core.model.resolvedParams
import com.xnotes.core.model.resolvedTemplate
import com.xnotes.platform.TemplateLibrary
import com.xnotes.ui.icons.XnotesIcons

/** Edit the hours of an existing handwritten timetable across its matching pages. */
@Composable
internal fun DailyHandwrittenHours(editor: Editor) {
    editor.contentVersion
    val doc = editor.state.document
    val key = doc.style.template ?: return
    if (TemplateLibrary.template(doc, key)?.id != "xnotes.pro.daily-timetable") return
    val page = editor.currentPage?.takeIf { it.resolvedTemplate(doc) == key }
    val hours = DailyTemplateHours.read(page?.resolvedParams(doc) ?: doc.style.params.orEmpty())
    var editing by remember(doc) { mutableStateOf(false) }
    ToolbarIcon(XnotesIcons.clock, stringResource(R.string.daily_hours_title), enabled = !editor.readOnly) { editing = true }
    if (editing) DailyHoursDialog(
        stringResource(R.string.daily_hours_title), hours, { editing = false }, { next ->
            if (editor.state.document === doc && !editor.readOnly && doc.style.template == key) {
                val overrides = doc.pages.filter {
                    it.resolvedTemplate(doc) == key && DailyTemplateHours.hasOverride(it.style)
                }.associateWith { DailyTemplateHours.apply(it.style, next) }
                editor.setDocumentStyle(DailyTemplateHours.apply(doc.style, next), overrides)
            }
            editing = false
        },
    )
}
