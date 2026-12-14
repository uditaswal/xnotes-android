package com.xnotes.platform

/** File-to-file protection through the pdfkit library. */
internal object PdfPasswordNative {
    @JvmStatic external fun encrypt(
        input: String, output: String, password: String, owner: String, permissions: Int, seed: ByteArray,
    ): Boolean

    @JvmStatic external fun preparedPassword(password: String): ByteArray?

    @JvmStatic external fun decrypt(input: String, output: String, password: String, permissions: IntArray): Boolean
}
