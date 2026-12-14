package com.xnotes.core.scan

/**
 * One page of a scan being made: the picture file it came from, where the paper sits in that
 * picture ([corners], as fractions), how it is toned, and how many clockwise quarter turns it is
 * shown with after straightening.
 */
data class ScanPageDraft(
    val id: Long,
    val file: String,
    val corners: ScanQuad,
    val filter: ScanFilter = ScanFilter.COLOUR,
    val turns: Int = 0,
)

/** The pages of a scan in order, with the edits the scan screen makes. Every edit returns a new draft. */
data class ScanDraft(val pages: List<ScanPageDraft> = emptyList(), private val nextId: Long = 1) {
    val size: Int get() = pages.size

    fun page(id: Long?): ScanPageDraft? = pages.firstOrNull { it.id == id }

    fun indexOf(id: Long): Int = pages.indexOfFirst { it.id == id }

    /** A page appended after the others, toned like the last one so a batch stays uniform. */
    fun add(file: String, corners: ScanQuad): ScanDraft {
        val filter = pages.lastOrNull()?.filter ?: ScanFilter.COLOUR
        return copy(pages = pages + ScanPageDraft(nextId, file, corners, filter), nextId = nextId + 1)
    }

    fun remove(id: Long): ScanDraft = copy(pages = pages.filterNot { it.id == id })

    /** Page [id] moved so it sits at [index] (clamped) among the pages. */
    fun move(id: Long, index: Int): ScanDraft {
        val from = indexOf(id)
        if (from < 0) return this
        val list = pages.toMutableList()
        val page = list.removeAt(from)
        list.add(index.coerceIn(0, list.size), page)
        return copy(pages = list)
    }

    fun rotate(id: Long, quarterTurns: Int): ScanDraft = edit(id) { it.copy(turns = ((it.turns + quarterTurns) % 4 + 4) % 4) }

    fun withCorners(id: Long, corners: ScanQuad): ScanDraft = edit(id) { it.copy(corners = corners) }

    fun withFilter(id: Long, filter: ScanFilter): ScanDraft = edit(id) { it.copy(filter = filter) }

    /** Every page toned the same way. */
    fun withFilterAll(filter: ScanFilter): ScanDraft = copy(pages = pages.map { it.copy(filter = filter) })

    private fun edit(id: Long, change: (ScanPageDraft) -> ScanPageDraft) = copy(pages = pages.map { if (it.id == id) change(it) else it })
}
