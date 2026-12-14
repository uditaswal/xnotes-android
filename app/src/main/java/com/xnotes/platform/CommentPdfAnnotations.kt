package com.xnotes.platform

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.xnotes.core.geometry.Pt
import com.xnotes.core.model.CanvasItem
import com.xnotes.core.model.CommentContent
import com.xnotes.core.model.CommentMessage
import com.xnotes.core.model.CommentThread
import java.util.Calendar
import java.util.TimeZone

/** A thread read back from a PDF page: its marker corner in user space, the quote and its messages. */
internal data class PdfCommentThread(val id: String, val x: Float, val y: Float, val quote: String, val content: CommentContent)

/**
 * Writes comment threads as the /Text annotations Acrobat shows in its comment pane: the first
 * message is the annotation, each reply a /Text annotation with /IRT pointing at it and /RT /R,
 * and a resolved thread gets a review state of Completed.
 */
internal object CommentPdfAnnotations {
    private val IRT = COSName.getPDFName("IRT")
    private val RT = COSName.getPDFName("RT")
    private val STATE = COSName.getPDFName("State")
    private val STATE_MODEL = COSName.getPDFName("StateModel")
    private val QUOTE = COSName.getPDFName("XnQuote")
    private const val SIZE = 18f

    fun write(page: PDPage, items: List<CanvasItem>, toUser: (Pt) -> Pt) {
        val threads = items.filterIsInstance<CommentThread>().filter { it.content.messages.isNotEmpty() }
        if (threads.isEmpty()) return
        val crop = page.cropBox
        val size = minOf(SIZE, crop.width, crop.height)
        if (size <= 0f) return
        val annotations = page.annotations
        for (thread in threads) {
            val at = toUser(thread.anchor)
            if (!at.x.isFinite() || !at.y.isFinite()) continue
            val x = at.x.coerceIn(crop.lowerLeftX.toDouble(), (crop.upperRightX - size).toDouble().coerceAtLeast(crop.lowerLeftX.toDouble()))
            val y = (at.y - size).coerceIn(crop.lowerLeftY.toDouble(), (crop.upperRightY - size).toDouble().coerceAtLeast(crop.lowerLeftY.toDouble()))
            val rect = PDRectangle(x.toFloat(), y.toFloat(), size, size)
            val first = thread.content.messages.first()
            val root = text(page, rect, first, thread.id)
            // An indirect object, so each reply's /IRT is a reference to it and not a copy.
            root.cosObject.isDirect = false
            if (thread.quote.isNotEmpty()) root.cosObject.setString(QUOTE, thread.quote)
            annotations.add(root)
            for (reply in thread.content.messages.drop(1)) {
                val note = text(page, rect, reply, reply.id)
                note.cosObject.setItem(IRT, root.cosObject)
                note.cosObject.setName(RT, "R")
                annotations.add(note)
            }
            if (thread.resolved) {
                val state = text(page, rect, CommentMessage(first.author, thread.content.messages.last().created, "", thread.id + "-state"), thread.id + "-state")
                state.cosObject.setItem(IRT, root.cosObject)
                state.cosObject.setName(RT, "R")
                state.cosObject.setString(STATE_MODEL, "Review")
                state.cosObject.setString(STATE, "Completed")
                annotations.add(state)
            }
        }
        page.annotations = annotations
    }

    /** The threads on [page]: roots with their replies in order, and whether the review state says Completed. */
    fun read(page: PDPage): List<PdfCommentThread> {
        val all = page.annotations.filterIsInstance<PDAnnotationText>()
        val byRoot = LinkedHashMap<String, MutableList<PDAnnotationText>>()
        val roots = LinkedHashMap<String, PDAnnotationText>()
        val completed = HashSet<String>()
        for (a in all) {
            val parent = a.cosObject.getDictionaryObject(IRT) as? COSDictionary
            if (parent == null) {
                roots[a.annotationName.orEmpty()] = a
            } else {
                val key = parent.getString(COSName.NM).orEmpty()
                if (a.cosObject.getString(STATE) == "Completed") completed.add(key)
                else byRoot.getOrPut(key) { mutableListOf() }.add(a)
            }
        }
        return roots.map { (id, root) ->
            val messages = (listOf(root) + byRoot[id].orEmpty()).map { a ->
                CommentMessage(a.titlePopup.orEmpty(), a.creationDate?.timeInMillis ?: 0L, a.contents.orEmpty(), a.annotationName.orEmpty())
            }
            PdfCommentThread(id, root.rectangle.lowerLeftX, root.rectangle.upperRightY, root.cosObject.getString(QUOTE).orEmpty(), CommentContent(messages, id in completed))
        }
    }

    private fun text(page: PDPage, rect: PDRectangle, message: CommentMessage, name: String): PDAnnotationText =
        PDAnnotationText().apply {
            rectangle = rect
            setName("Comment")
            annotationName = name
            contents = message.text
            titlePopup = message.author
            creationDate = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = message.created }
            color = PDColor(floatArrayOf(0.35f, 0.55f, 0.95f), PDDeviceRGB.INSTANCE)
            setNoZoom(true)
            setNoRotate(true)
            this.page = page
        }
}
