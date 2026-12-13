package com.xnotes.platform

import com.xnotes.core.model.Document
import com.xnotes.core.model.Page
import com.xnotes.core.model.PageTemplates
import com.xnotes.core.model.resolvedTemplate
import com.xnotes.core.text.PageBox
import com.xnotes.core.text.RuledSnap

/** The built-in rulings repeat from page-space zero using the template's spacing parameter. */
fun Page.flowRuling(doc: Document): RuledSnap? {
    if (pdfPage != null) return null
    val key = resolvedTemplate(doc)
    if (!PageTemplates.isBuiltIn(key)) return null
    val template = TemplateLibrary.template(doc, key) ?: return null
    val spacing = template.spacingParam ?: return null
    val value = TemplateLibrary.values(template, doc, this).numbers[spacing.name] ?: spacing.default
    val step = spacing.clamp(value) * doc.dpi / 25.4
    return step.takeIf { it.isFinite() && it > 0.0 }?.let { RuledSnap(it) }
}

fun Page.flowBox(doc: Document): PageBox = PageBox(sourceWidth, sourceHeight, flowRuling(doc))

/** Refresh the boxes when the page is loaded or its ruling changes. */
fun Page.syncTextRuling(doc: Document) {
    val boxes = items.filterIsInstance<com.xnotes.core.model.TextItem>()
    if (boxes.isEmpty()) return
    val ruling = flowRuling(doc)
    boxes.forEach { it.ruling = ruling }
}
