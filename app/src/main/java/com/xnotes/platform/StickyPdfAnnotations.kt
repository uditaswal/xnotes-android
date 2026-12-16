package com.xnotes.platform

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.StickyItem
import java.util.Calendar
import java.util.TimeZone

/** Writes portable PDF comments at the same anchors used by the editor's page flags. */
internal object StickyPdfAnnotations {
    fun write(page: PDPage, items: List<CanvasItem>, toUser: (Pt) -> Pt) {
        CommentPdfAnnotations.write(page, items, toUser)
        val notes = items.filterIsInstance<StickyItem>()
        if (notes.isEmpty()) return
        val crop = page.cropBox
        val size = minOf(18f, crop.width, crop.height)
        if (size <= 0f) return
        val annotations = page.annotations
        for (note in notes) {
            val at = toUser(note.anchor)
            if (!at.x.isFinite() || !at.y.isFinite()) continue
            val x = at.x.coerceIn(crop.lowerLeftX.toDouble(), (crop.upperRightX - size).toDouble().coerceAtLeast(crop.lowerLeftX.toDouble()))
            val y = (at.y - size).coerceIn(crop.lowerLeftY.toDouble(), (crop.upperRightY - size).toDouble().coerceAtLeast(crop.lowerLeftY.toDouble()))
            val content = note.content
            val paper = content.color.paper
            annotations.add(PDAnnotationText().apply {
                rectangle = PDRectangle(x.toFloat(), y.toFloat(), size, size)
                setName("Note")
                annotationName = note.id
                contents = content.text
                titlePopup = note.author
                if (content.title.isNotBlank()) cosObject.setString(COSName.getPDFName("Subj"), content.title)
                creationDate = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = note.created }
                color = PDColor(floatArrayOf(paper.r / 255f, paper.g / 255f, paper.b / 255f), PDDeviceRGB.INSTANCE)
                setNoZoom(true)
                setNoRotate(true)
                this.page = page
            })
        }
        page.annotations = annotations
    }
}
