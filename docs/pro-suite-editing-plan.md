# Pro Suite editing and toolbar plan

Use local topic branches from `feat/pro-suite`. Commit each reviewed change. Land the topics locally in dependency order. Keep Gradle, Cargo, APK builds and device installation out of this round. Run source checks and record the tests that require a later build.

| Order | Topic | Work and acceptance |
|---|---|---|
| 1 | Sticky notes and bookmarks | Give each sticky a title independent of its body. Preserve legacy stickies, undo and redo, and refresh the bookmark row after renaming. Put Bookmarks near the start of the editor toolbar. Opening a sticky from Bookmarks keeps the panel open until its close command. Verify save and reopen and the handwritten and PDF tap paths. |
| 1 | Annotation summary | Let readers select markup types, including underline, and decide whether the summary includes the marked PDF text. Keep scope and grouping controls. Re-running with a subset must preserve handwritten summary content and handle old generated blocks correctly. |
| 1 | PDF text editing | Trace deletion through the inline editor, preview and Rust commit on empty replacement. Support deleting all or part of original and previously inserted text. Verify save, reopen, PDF text extraction, undo and redo. |
| 1 | Downloadable handwriting and release packaging | Keep both variants. Make the versioned Full APK easy to locate and identify as the recommended download for Google ML Kit handwriting recognition. Expose model download from the app and verify the Full entry point and Foss permission boundary. Later, verify on a device that a language downloads and converts ink offline. |
| 2 | Toolbar and selection | Put a recognizable Highlighter next to Pen in the defaults and preserve toolbar order customization. Add per-item top navigation visibility with a More menu that keeps every hidden action reachable, including after restoring preferences. Share text selection actions between Move and Arrow and retain their distinct object selection behavior. |
| 2 | PDF signatures and batch markings | Give signatures a color choice. Give Bates, page numbers, headers, footers and similar batches text and style controls including color and underline. Save stable batch membership so that edit or delete can target this item or the whole set after reopening. Older ungrouped annotations remain individually editable. Verify undo, redo and export colors. |
| 2 | Find and replace | Add Find, Replace and Replace all for note text, editable PDF text and workbook cells. Preserve note styling and Markdown structure, use the validated PDF text edit path, keep spreadsheet formula references intact unless editing formulas explicitly, and group Replace all into one undo unit. Explain skipped read-only or image-only matches. |
| 3 | Typed-note editing parity | Expose applicable formatting and insert actions from handwritten notes in the typed editor. Keep the note as one continuous Markdown document with portable attachments and accessible toolbar overflow. Verify formatting after save and reopen on phone and tablet layouts. |

Before delivery, audit each tap path and check local commits, resource references, and workflow syntax. A later authorized build should run both flavor unit suites and assemble the Full APK before device verification.

## Verification before the next APK

The integrated changes are on the local `feat/pro-suite-next` branch. Use that
revision or a later `feat/pro-suite` revision that includes it for the next
authorized build. The branch name and commit are shown on the GitHub Actions run.

- The consolidated Kotlin/JVM run reported 3,010 tests and zero failures. It
  covered core logic, file formats, settings, source reachability, and the Google
  Tasks cancellation adapter. The optional OCR model-file check was skipped
  because the files are absent locally. The runner used project resources and
  two geometry constants extracted from the Android controller.
- All six modified Rust files passed syntax parsing. Native execution and
  Android instrumentation still require a build.
- A local simulation verified the CI staging script for consecutive runs and a
  rerun. It also verified that staging rejects a Full APK missing Internet
  permission and a Foss APK with that permission. A real run must still inspect
  the actual APKs.
- The workflow builds both variants and uploads the app separately from its UI
  test APK. Use the `xnotes-full` artifact for the handwriting checks below.
  The older Foss APK cannot verify the download or offline conversion.

## Resuming verification

The session log shows many repeated status reads, polling calls, and local test
invocations. Several tool outputs were large and two context compactions
occurred. The automation also resumed this same goal after interruption. These
observations explain how work accumulated. The available records do not
establish the exact charges for both six-hour allowance windows. A short
handoff with the commit and the remaining Android checks arrived late in the
thread.

On resume, read this section, check branch and cleanliness once, and inspect
only changes since the last verified commit. Keep full test output in its log
and show the result plus any failing names. Run a focused regression after a
code change and run the broad local suite once per handoff. Track the active test
session instead of restarting it after an observation timeout. If no new source
or APK has appeared, record that and keep the next check tied to the missing
build. Review logs and test counts before treating a prompt to resume as
permission to build or push.

## Device checks for the next authorized build

- **Handwriting model** — install the Full APK, open Preferences → Input → Google handwriting recognition, request the English (US) model without Wi-Fi, verify Waiting for Wi-Fi, then connect and verify the download. Disconnect and use Lasso → Convert to text on a handwritten note.
- **Sticky notes and Bookmarks** — add a sticky to a handwritten note or PDF, edit its Title, collapse it, and reopen it from the Bookmarks toolbar button. The panel stays open until Close. Reopen the saved note and check that title and body remain independent.
- **Toolbar** — check Pen followed by Highlighter on a fresh default bar and after upgrading without customizing the old default. Use Preferences → Toolbar to change the tool order, then restart and check that it persists. In the top tab strip, use More → Show in top bar to change visibility. Unpin a running timer and reopen its controls from More.
- **Find and Replace** — open Find in a typed note, handwritten note or PDF and choose Find and replace beside the query field. Check Replace on the current match and Replace all, then undo once. In a spreadsheet use the sheet menu and check both scopes, with formula and literal cells in the same workbook.
- **PDF selection and summary** — hold on the same PDF word with Move and Arrow to compare the actions. Open PDF tools → Summary and select Underline, first with marked text and then without it. Keep personal writing in the generated note when refreshing the summary.
- **PDF marks and signatures** — change signature color in the library, then place it. Add styled Bates numbers, headers/footers, a watermark and page numbers. Save as an editable PDF and reopen. Select a generated mark with Arrow and try edit or delete for that mark and for its batch. Check the rendered style in the exported copy.
- **PDF text deletion** — use Text on an original PDF paragraph, delete selected words and then the remaining text. Repeat on text inserted by xnotes. Reopen and check the PDF text and undo/redo.
- **Typed note editing** — with the caret active, open More editing tools. Apply underline, strikethrough or a quote, save and reopen. Verify the document stays one continuous Markdown note.
