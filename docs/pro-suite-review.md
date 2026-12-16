# Pro suite review

Reviewed the working tree on `feat/pro-suite` based on `e14341cb`. The plan has 27 tasks. The fork differs from master across 557 files. This review followed production entry points and selected failure paths, with extra attention to private data, concurrent saves and sharing. The routes below are from source inspection. None were exercised on Android in this review.

## Findings that affect daily use

- **Redaction and sharing.** A full Rust rewrite could still be embedded in an incremental Android save that retained old PDF bytes. Redaction now uses a fresh working file, one native undo step, a full destination rewrite and SHA-256 readback before acknowledgement. Save snapshots share an acknowledgement only for their revision. A later redaction starts over. Sharing checks the open or parked document, waits for writes and rejects stale handoffs. An explicit export can run while the open file holds off background exports. Temporary shares get separate directories.
- **Privacy.** Sealing clears pinned widget data and removes search rows. Cached search and tag results recheck protection. The editor avoids plaintext conflict copies of protected notes. Markdown comments follow note encryption. A folder removal prompt explains the scope. Offline speech checks the selected voice and stops on relock. Incoming shares reject local paths and the app’s own providers. Private document IDs, file names and descendant copies are checked.
- **Data loss.** Sheets commit pending input before navigation and close, report failed saves and keep original bytes for a rollback attempt. Tag changes and undo check the previous text. Office creation, sharing into notes, Markdown updates and vault rewrites coordinate with protection changes. Daily-note requests and embed results check their owner. Summary refresh avoids deleting unrelated quotes and links.
- **Visibility.** The pageless typed editor now mounts its side panel. Its toolbar scrolls on narrow screens. The template picker avoids nested vertical scrolling. PDF edit controls wrap and disable during work. OCR shows its missing-model state. Relative image and PDF embeds use the document tree. Embedded PDFs inherit the 48 MiB attachment limit.
- **Build risk.** Gradle tracks the Rust lockfile and ABI selection and rejects stale generated native libraries when cargo-ndk is missing. CI requests CMake, both instrumentation APKs and checks for the ARM64 engine. The workflow has not run. A clean build without cargo-ndk can still omit native features.

## What remains uncertain

1. **OCR is unavailable in this checkout.** Both RTen model files and the trusted checksum list are missing. Automatic approval review rejected the unpinned external model download. The current packaging check warns when models are absent. Neither flavour has evidence of working recognition.
2. **Do not rely on redaction for sensitive distribution until checked independently.** Verify the stored file, its embedded note and the shared copy with an independent reader. Comments, annotations, OCR caches, earlier copies, provider history and backups may separately retain text. A cloud provider may delay readback. A mismatch reports a save failure.
3. **Folder protection is selective.** PDFs and separate attachment files do not inherit note encryption. Removing a folder lock can decrypt individually locked descendants because the marker has no record of prior per-note locks. Other marked subfolders stay protected. A launcher may show old widget content until refreshed after an external lock. Index removal does not establish forensic erasure.
4. **Partial plan coverage.** The optional typed block drag handle, narration of recognised handwriting, drag or snip with citation, and flashing the quoted passage were not established. Test the direct quote action separately. Calendar and Read aloud may need adding to the tray.
5. **Static evidence only.** Each supplied debug report had 327 suites and 3,346 cases with 3,345 passing and one skipped OCR asset check. These reports predate the review edits. Source-string assertions can pass with hidden UI, disabled actions or incorrect data. New JVM, native, wiring and device cases were written but not run. No Gradle, Cargo, emulator or device execution took place. Whitespace review passed with `git diff --check`.

## Tap paths and acceptance checks

Start at Home unless the first step names another app. Use disposable fixtures for destructive operations. Prioritise T1, T3, T5, T7, T12, T18, T23 and T25 in the first device pass.

| Task | Route | What to verify |
| --- | --- | --- |
| T1 | Open a note → edit → Home → reopen | Own save creates no duplicate. Real external edits survive. |
| T2 | Search → enter a body phrase → result | Correct note, page or cell opens. Locked titles and snippets disappear. |
| T3 | Open writable PDF → PDF tools → Redact → Done | Undo before Done restores the text. Save and reopen a redacted copy and inspect previous revisions. |
| T4 | Note → tab strip → Files (or Home → tree button) → expand folder → long-press and drag a note | Destination updates and invalid moves leave the original intact. |
| T5 | Long press note or folder → Lock → Preferences → Security | Relock and inspect search, tags, thumbnails, widgets and folder removal warning. |
| T6 | PDF → Text → tap paragraph, or PDF tools → Edit text | Check layout after editing, undo and reopen. |
| T7 | PDF tools → Protect → save → reopen | Wrong password fails. Verify permissions and password after sharing. |
| T8 | Home → + → New note → Typed → Create → side panel | Check long scrolling, keyboard, Back and narrow toolbar. |
| T9 | New → templates, or empty typed note → template picker | Scroll and apply a template on a small screen. |
| T10 | Open note → insert sticky → pin widget | Edit then lock the source and check the launcher. |
| T11 | Open drawing note → Shape and diagram controls | Move connected objects, undo and reopen. |
| T12 | Home → + → Import file… → Word or Excel | Type into a cell and press Back without confirming. Check persistence, failure feedback and export. |
| T13 | PDF tools → Recognise text (shown only when the OCR models are packed) | Without models the tile and the scan Make searchable switch are absent. With trusted models, check cancellation, retry and search. |
| T14 | Home sidebar → Go to note… (or Ctrl/⌘ K) → typed note → ⓘ Note info, or side panel → Contents | Check shortcuts, favourites, metadata and heading navigation. |
| T15 | PDF tools → Forms | Fill, undo, save and reopen a form. |
| T16 | Home → + → Scan document, or PDF tools → Scan pages | Deny camera access, then allow and check crop and page order. |
| T17 | Mark PDF → PDF tools → Summary, or side panel → Annotations → Summarise | Refresh after deleting the final mark. Preserve user-authored text. |
| T18 | Another app → Share → xnotes | PDF Just save creates no Inbox entry. Check repeated text, image and invalid shares. |
| T19 | Home sidebar → Today or Calendar; Go to note… → Open the calendar; or tray → + → Calendar | Tap a date, then open an entry from the list below it, and switch libraries. Check one note per date. |
| T20 | Files drawer → Tags (shown once a tag exists) → long-press a tag → rename → undo | Intervening edits survive and locked notes stay hidden. |
| T21 | Typed note → enter `![[note#heading]]` or `![[attachments/image.png]]` | Check relative assets, missing targets, cycles and switching notes. |
| T22 | Typed note → heading chevron or toggle block | Fold, edit nearby text, expand and reopen. |
| T23 | Select text → Comment → side panel → Comments | Post, reply and reopen. Inspect the Markdown sidecar while locked. |
| T24 | PDF tools → watermark, header/footer or page numbers | Check rotation, selected range, undo and output. |
| T25 | PDF tools → Compress, or Share smaller | Compare the latest saved revision, password and two consecutive shares. |
| T26 | PDF tools → Read aloud, select text → speaker, Go to note… → Read this note aloud, or tray → + → Read aloud | Check offline voice, no voice, screen off and vault relock. |
| T27 | PDF tools → Note beside → select passage → Quote to note | Follow the citation back to the correct PDF and page. |
