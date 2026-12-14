package com.xnotes.core.pdf

/**
 * How small Compress PDF makes a copy. [id] is the name the Rust optimizer
 * (`rust/xnotes-pdfkit/src/optimize.rs`) reads; [dpi] is what pictures are brought down to.
 */
enum class PdfCompressPreset(val id: String, val dpi: Int) {
    EMAIL("email", 150),
    PRINT("print", 300),
    SMALLEST("smallest", 100),
    ;

    companion object {
        /** What the dialog starts on: small enough to send, still sharp on a screen. */
        val DEFAULT = EMAIL

        fun of(id: String?): PdfCompressPreset = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/** The plain arithmetic of a compression, kept apart from Android so it can be tested on the JVM. */
object PdfCompressMath {
    /** How much smaller [after] is than [before], in whole percent; 0 when it is not smaller. */
    fun savedPercent(before: Long, after: Long): Int =
        if (before <= 0L || after >= before) 0 else (((before - after) * 100) / before).toInt()

    /**
     * Whether a copy is worth keeping: it saves at least 2 % and 4 KB. Less than that, the user
     * gains nothing and loses the original's exact bytes.
     */
    fun worthKeeping(before: Long, after: Long): Boolean =
        after < before && before - after >= MIN_SAVED_BYTES && savedPercent(before, after) >= MIN_SAVED_PERCENT

    /** The copy's file name: [stem] with [suffix] (the localized "(smaller)") and `.pdf`. */
    fun copyName(stem: String, suffix: (String) -> String): String {
        val clean = stem.removeSuffix(".pdf").removeSuffix(".PDF").ifBlank { "Document" }
        return suffix(clean) + ".pdf"
    }

    private const val MIN_SAVED_BYTES = 4L * 1024
    private const val MIN_SAVED_PERCENT = 2
}
