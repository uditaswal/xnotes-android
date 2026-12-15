package com.xnotes.core.text

import com.xnotes.core.geometry.Rect
import com.xnotes.core.md.Embeds
import com.xnotes.core.model.Rgba
import com.xnotes.core.pal.FontSpec
import com.xnotes.core.pal.Mark
import com.xnotes.core.pal.Renderer
import com.xnotes.core.pal.TextMeasurer

/** What an embed's frame says when it has no text to show. */
enum class EmbedNotice { LOADING, MISSING, CYCLE, DEPTH, UNSUPPORTED, MORE }

/** What the host found for an embed's target. */
sealed class EmbedContent {
    /** Being read; the layout asks again when the host republishes. */
    object Loading : EmbedContent()

    /** The note, section, block or page is not there. */
    object Missing : EmbedContent()

    /** The target exists but is a kind the host cannot show inside text. */
    object Unsupported : EmbedContent()

    /**
     * The paragraphs to show, shared and never changed after they are handed over: a new read gives
     * a new [Body], and the layout tells the two apart by identity.
     */
    class Body(val paragraphs: List<Paragraph>) : EmbedContent()
}

/** Supplies what an embed shows. Called on every layout, so it answers from a cache and never blocks. */
fun interface EmbedResolver {
    fun resolve(ref: Embeds.Ref, trail: List<String>): EmbedContent
}

/**
 * One embed laid out: a softly framed block under its source line, showing the target live and
 * read-only. [coversSource] is true while the caret is elsewhere, when the frame's title takes the
 * place of the `![[...]]` text; with the caret in it the source stays visible above the preview.
 */
class EmbedFrag(
    val para: Int,
    val ref: Embeds.Ref,
    val left: Double,
    val right: Double,
    val top: Double,
    val bottom: Double,
    val coversSource: Boolean,
    val label: String,
    val labelX: Double,
    val labelBaseline: Double,
    val font: FontSpec,
    val body: FlowFrame?,
    val bodyX: Double,
    val bodyTop: Double,
    val bodyWidth: Double,
    val bodyHeight: Double,
    val notice: String?,
    val noticeBaseline: Double,
    val more: String?,
    val moreBaseline: Double,
    val accent: Rgba?,
    /** Where the text after the block starts. */
    val next: Double,
)

/**
 * Lays embeds out for a [FlowLayout]. The layout calls [place] after each paragraph; a paragraph that
 * is exactly `![[...]]` gets its target laid out in a nested pageless flow, cached by what it was
 * made from. Everything the host supplies is read here, so the layout itself stays one hook.
 */
class EmbedLayouter internal constructor(private val owner: FlowLayout, private val measurer: TextMeasurer) {
    /** Null leaves embeds as the plain text they are. */
    var resolver: EmbedResolver? = null

    /** The notes this flow sits inside, host first: what the cycle and depth guard checks against. */
    var trail: () -> List<String> = { emptyList() }

    /** True for the paragraph the caret is in, whose source shows instead of the title. */
    var revealed: (Paragraph) -> Boolean = { false }

    /** The words of a frame's notices, installed by the host so they can be translated. */
    var noticeText: (EmbedNotice) -> String = { it.name.lowercase() }

    /** False keeps embeds as text even with a resolver, for a note that is not a typed one. */
    var enabled: () -> Boolean = { true }

    val active: Boolean get() = resolver != null && enabled()

    private class Nested(
        val body: EmbedContent.Body,
        val width: Double,
        val sig: Long,
        val frame: FlowFrame,
        var pass: Int,
    )

    private val nested = HashMap<String, Nested>()
    private var pass = 0

    internal fun beginPass() {
        pass++
    }

    internal fun endPass() {
        if (nested.isNotEmpty()) nested.values.removeAll { it.pass != pass }
    }

    /**
     * The block for [para], or null when it is not an embed. [placed] are the lines laid so far on the
     * page, the paragraph's last; [y] is where its last line ended; [limit] the page's bottom, or
     * infinity for a note without pages.
     */
    internal fun place(
        flow: TextFlow,
        para: Paragraph,
        paraIndex: Int,
        placed: List<PlacedLine>?,
        rect: Rect,
        indentPx: Double,
        limit: Double,
        dpi: Int,
    ): EmbedFrag? {
        val res = resolver ?: return null
        if (placed == null || para.table != null || para.codeLang != null || para.list != ListKind.NONE ||
            para.headingLevel != 0 || para.rule
        ) return null
        val text = para.plainText()
        if (!text.startsWith("![[")) return null
        val ref = Embeds.parse(text) ?: return null
        var from = placed.size
        while (from > 0 && placed[from - 1].paraIndex == paraIndex) from--
        if (from == placed.size) return null
        val first = placed[from]
        val last = placed.last()

        val font = FontSpec(flow.defaultSizePt, flow.defaultFace)
        val m = measurer.metrics(font)
        val pad = m.height * PAD_EM
        val left = rect.left + indentPx
        val right = rect.right
        val bodyX = left + BAR + pad
        val bodyWidth = (right - bodyX - pad).coerceAtLeast(FlowLayout.MIN_LINE_WIDTH)
        val bodyTop = last.bottom + pad * 0.5

        val trail = trail()
        val cut = Embeds.cut(trail, ref.noteKey)
        val content = if (cut == null) res.resolve(ref, trail) else null
        val noticeKind = when {
            cut == Embeds.Cut.CYCLE -> EmbedNotice.CYCLE
            cut == Embeds.Cut.DEPTH -> EmbedNotice.DEPTH
            content is EmbedContent.Loading -> EmbedNotice.LOADING
            content is EmbedContent.Missing -> EmbedNotice.MISSING
            content is EmbedContent.Unsupported -> EmbedNotice.UNSUPPORTED
            content is EmbedContent.Body && content.paragraphs.isEmpty() -> EmbedNotice.MISSING
            else -> null
        }
        var body: FlowFrame? = null
        var bodyHeight = 0.0
        var clipped = false
        if (noticeKind == null && content is EmbedContent.Body) {
            val frame = nestedFrame(flow, ref, content, bodyWidth, trail, dpi)
            val natural = frame.pages.firstOrNull()?.contentRect?.h ?: 0.0
            val room = (limit - bodyTop - pad).coerceAtLeast(0.0)
            bodyHeight = minOf(natural, m.height * MAX_BODY_LINES, room)
            clipped = natural > bodyHeight + 1.0
            body = frame
        } else {
            bodyHeight = m.height
        }
        val moreText = if (clipped) noticeText(EmbedNotice.MORE) else null
        val moreHeight = if (clipped) m.height else 0.0
        val bottom = bodyTop + bodyHeight + moreHeight + pad
        val moreBaseline = bodyTop + bodyHeight + (m.ascent - m.descent) / 2.0 + m.height / 2.0

        val labelRoom = (right - left - BAR - pad * 2).coerceAtLeast(FlowLayout.MIN_LINE_WIDTH)
        return EmbedFrag(
            para = paraIndex,
            ref = ref,
            left = left,
            right = right,
            top = first.top,
            bottom = bottom,
            coversSource = !revealed(para),
            label = fit(ref.label, font, labelRoom),
            labelX = left + BAR + pad,
            labelBaseline = first.baseline,
            font = font,
            body = body,
            bodyX = bodyX,
            bodyTop = bodyTop,
            bodyWidth = bodyWidth,
            bodyHeight = bodyHeight,
            notice = noticeKind?.let { noticeText(it) },
            noticeBaseline = bodyTop + m.ascent,
            more = moreText,
            moreBaseline = moreBaseline,
            accent = owner.accentColor(),
            next = bottom + pad * 0.6,
        )
    }

    private fun fit(label: String, font: FontSpec, room: Double): String {
        val widths = measurer.advances(label, font)
        if (widths.sum() <= room) return label
        val dots = measurer.advances("…", font).sum()
        var used = dots
        var n = 0
        while (n < widths.size && used + widths[n] <= room) used += widths[n++]
        return label.take(n).trimEnd() + "…"
    }

    private fun signature(flow: TextFlow): Long {
        var h = flow.defaultFace.id.hashCode().toLong()
        h = h * 31 + flow.monoFace.id.hashCode()
        h = h * 31 + flow.defaultSizePt.toRawBits()
        h = h * 31 + (flow.defaultColor ?: owner.autoColor())?.hashCode().toString().hashCode()
        h = h * 31 + owner.accentColor().hashCode()
        return h
    }

    private fun nestedFrame(
        flow: TextFlow,
        ref: Embeds.Ref,
        content: EmbedContent.Body,
        width: Double,
        trail: List<String>,
        dpi: Int,
    ): FlowFrame {
        val sig = signature(flow)
        val key = ref.key
        nested[key]?.let {
            // A nested source can finish loading or change while the parent text stays identical.
            if (it.body === content && it.width == width && it.sig == sig && it.frame.pages.all { page -> page.embeds.isEmpty() }) {
                it.pass = pass
                return it.frame
            }
        }
        val inner = trail + ref.noteKey
        val child = FlowLayout(measurer)
        child.codeBackground = owner.codeBackground
        child.autoColor = owner.autoColor
        child.accentColor = owner.accentColor
        child.ruleColor = owner.ruleColor
        child.calloutLabel = owner.calloutLabel
        child.pageBreakLabel = owner.pageBreakLabel
        child.embeds.resolver = resolver
        child.embeds.trail = { inner }
        child.embeds.noticeText = noticeText
        val shown = TextFlow().also {
            it.paragraphs.addAll(content.paragraphs)
            it.defaultFace = flow.defaultFace
            it.monoFace = flow.monoFace
            it.defaultSizePt = flow.defaultSizePt
            it.defaultColor = flow.defaultColor
            it.snapToRuling = false
        }
        val frame = child.layoutPageless(shown, width, dpi)
        nested[key] = Nested(content, width, sig, frame, pass)
        return frame
    }

    companion object {
        /** The frame's accent bar. */
        const val BAR = 3.0

        /** Padding inside the frame, as a share of a line. */
        private const val PAD_EM = 0.55

        /** The most lines of the target shown; a longer one is cut with a note and read at its source. */
        private const val MAX_BODY_LINES = 28.0
    }
}

/** Paints an [EmbedFrag]: the frame, its title, and the target's own flow inside it. */
internal object FlowEmbedPainter {
    private const val FILL_ALPHA = 14
    private const val BAR_ALPHA = 190
    private const val DIM_ALPHA = 150

    fun paint(r: Renderer, frame: FlowFrame, e: EmbedFrag, region: Rect) {
        if (e.bottom < region.top || e.top > region.bottom) return
        val ink = frame.defaultColor
        val accent = e.accent ?: ink
        val tag = r.writesText
        if (tag) r.beginMark(Mark.Decoration)
        r.fillRect(Rect(e.left, e.top, e.right - e.left, e.bottom - e.top), ink.withAlpha(FILL_ALPHA))
        r.fillRect(Rect(e.left, e.top, EmbedLayouter.BAR, e.bottom - e.top), accent.withAlpha(BAR_ALPHA))
        if (e.coversSource) {
            // The source line underneath is not drawn; the title stands where its text was.
            r.drawTextRun(e.label, e.labelX, e.labelBaseline, e.font, accent)
        }
        e.notice?.let { r.drawTextRun(it, e.bodyX, e.noticeBaseline, e.font, ink.withAlpha(DIM_ALPHA)) }
        val body = e.body
        if (body != null && e.bodyHeight > 0.0) {
            r.save()
            r.clipRect(Rect(e.bodyX, e.bodyTop, e.bodyWidth, e.bodyHeight))
            r.translate(e.bodyX, e.bodyTop)
            FlowPainter.paintPage(r, body, 0, Rect(0.0, 0.0, e.bodyWidth, e.bodyHeight), marks = false)
            r.restore()
        }
        e.more?.let { r.drawTextRun(it, e.bodyX, e.moreBaseline, e.font, ink.withAlpha(DIM_ALPHA)) }
        if (tag) r.endMark()
    }
}
