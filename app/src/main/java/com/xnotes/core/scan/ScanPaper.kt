package com.xnotes.core.scan

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The sheet a scan is set on, in PDF points (72 to the inch). */
enum class ScanPaper(val shortSide: Double, val longSide: Double) {
    A4(595.0, 842.0),
    LETTER(612.0, 792.0),
}

/** Where a picture goes on its page, in points from the page's top-left corner. */
data class ScanPlacement(val pageWidth: Double, val pageHeight: Double, val left: Double, val top: Double, val width: Double, val height: Double)

/**
 * How much of the picture's detail a saved scan keeps. Smaller settings keep fewer pixels and
 * squeeze the JPEG harder, which is what makes a ten-page scan small enough to e-mail.
 */
enum class ScanQuality(val maxSide: Int, val jpeg: Int) {
    SMALL(1400, 55),
    BALANCED(1900, 72),
    HIGH(2500, 88),
}

object ScanLayout {
    private const val MARGIN = 0.0

    /**
     * The page for a picture of [imageWidth] by [imageHeight] pixels on [paper]: upright for a tall
     * picture and sideways for a wide one, with the picture as large as fits and centred. A scan
     * is a whole sheet, so there is no margin of its own around it.
     */
    fun place(imageWidth: Int, imageHeight: Int, paper: ScanPaper, margin: Double = MARGIN): ScanPlacement {
        require(imageWidth > 0 && imageHeight > 0)
        val wide = imageWidth > imageHeight
        val pageW = if (wide) paper.longSide else paper.shortSide
        val pageH = if (wide) paper.shortSide else paper.longSide
        val scale = minOf((pageW - 2 * margin) / imageWidth, (pageH - 2 * margin) / imageHeight)
        val w = imageWidth * scale
        val h = imageHeight * scale
        return ScanPlacement(pageW, pageH, (pageW - w) / 2.0, (pageH - h) / 2.0, w, h)
    }

    /** A name for a scan made at [epochMillis]: "Scan 2026-12-15 14.30" (no colon, which names cannot hold). */
    fun title(epochMillis: Long, zone: ZoneId): String =
        "Scan " + DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm").format(Instant.ofEpochMilli(epochMillis).atZone(zone))
}
