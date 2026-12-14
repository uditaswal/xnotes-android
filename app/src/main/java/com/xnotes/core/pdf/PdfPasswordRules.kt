package com.xnotes.core.pdf

/** Input rules and permission flags for an AES-256 protected PDF. */
object PdfPasswordRules {
    fun canOpen(password: String): Boolean = password.isNotEmpty() && '\u0000' !in password

    fun canProtect(password: String): Boolean =
        canOpen(password) && password.toByteArray(Charsets.UTF_8).size <= 127

    fun permissions(print: Boolean, copy: Boolean): Int {
        var bits = -1
        if (!print) bits = bits and (0x004 or 0x800).inv()
        if (!copy) bits = bits and 0x010.inv()
        return bits
    }
}
