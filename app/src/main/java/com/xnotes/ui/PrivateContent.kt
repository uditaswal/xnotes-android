package com.xnotes.ui

import com.xnotes.platform.VaultSession

/**
 * Whether this pane may be showing text the user locked away: the vault is unlocked, so a locked
 * note can be open, or the note is a password-protected PDF.
 *
 * Both are known before anything decrypted is drawn, and are cheap to ask on the main thread, so
 * the window can turn secure and copies be marked sensitive without waiting for a file read.
 * It errs on the safe side: with the vault unlocked, ordinary notes count too.
 */
internal val Editor.mayShowPrivate: Boolean
    get() = VaultSession.unlockedRoot.value != null || holdsPasswordPdf

/** Whether the open note is a PDF that needed its password to open. */
internal val Editor.holdsPasswordPdf: Boolean
    get() = PdfPasswordSessions[state.document]?.protection != null
