package com.xnotes.platform

import com.xnotes.core.pdf.PdfCompressPreset
import java.io.File
import org.json.JSONObject

/**
 * The JNI surface over the Rust optimizer (`rust/xnotes-pdfkit/src/optimize.rs`), in the same
 * library as [PdfKitNative]. Both calls read and write files and answer JSON, `{"ok": value}` or
 * `{"error": "message"}`; [PdfCompress] is the only caller.
 */
internal object PdfCompressNative {
    @JvmStatic external fun nativeEstimate(input: String, password: String?, preset: String): String

    /** [control] has two entries: set the first to 1 to stop; the second hears progress in thousandths. */
    @JvmStatic external fun nativeCompress(
        input: String, output: String, password: String?, preset: String, control: IntArray,
    ): String
}

/** Smaller copies of PDFs: an estimate first, then the copy, file to file, off the main thread. */
internal object PdfCompress {
    val available: Boolean get() = PdfKitNative.loaded

    /** What the dialog shows before any work: the size now and a likely size after. */
    class Estimate(val size: Long, val estimate: Long, val pages: Int, val signed: Boolean)

    /** What a finished copy came to. */
    class Done(val before: Long, val after: Long, val imagesResampled: Int)

    /** Why there is no copy. */
    enum class Failure { SIGNED, PASSWORD, CANCELLED, FAILED }

    sealed class Outcome {
        class Ok(val done: Done) : Outcome()
        class Failed(val why: Failure) : Outcome()
    }

    /** Null when the engine is missing or could not read [input]. IO. */
    fun estimate(input: File, password: String?, preset: PdfCompressPreset): Estimate? {
        if (!available) return null
        val json = runCatching { JSONObject(PdfCompressNative.nativeEstimate(input.path, password, preset.id)) }.getOrNull()
        val ok = json?.optJSONObject("ok") ?: return null
        return Estimate(ok.optLong("size"), ok.optLong("estimate"), ok.optInt("pages"), ok.optBoolean("signed"))
    }

    /**
     * Write the smaller copy of [input] to [output]. [control] is as [PdfCompressNative.nativeCompress]
     * takes it. [output] is removed again when there is no copy. IO, and long: one call at a time.
     */
    fun compress(input: File, output: File, password: String?, preset: PdfCompressPreset, control: IntArray): Outcome {
        if (!available) return Outcome.Failed(Failure.FAILED)
        val answer = runCatching {
            JSONObject(PdfCompressNative.nativeCompress(input.path, output.path, password, preset.id, control))
        }.getOrNull()
        val ok = answer?.optJSONObject("ok")
        if (ok == null) {
            output.delete()
            val why = when (answer?.optString("error")) {
                "signed" -> Failure.SIGNED
                "password" -> Failure.PASSWORD
                "cancelled" -> Failure.CANCELLED
                else -> Failure.FAILED
            }
            return Outcome.Failed(why)
        }
        return Outcome.Ok(Done(ok.optLong("before"), ok.optLong("after"), ok.optInt("imagesResampled")))
    }
}
