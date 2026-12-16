# Add PDF tools and portable notes to xnotes

The Pro Suite adds PDF editing, document import, typed notes, library
navigation, and private storage to the handwriting and annotation workflow.
The suite was developed on `feat/pro-suite`. For the full fork comparison, use
[`original_xnotes` through `feat/pro-suite`](https://github.com/uditaswal/xnotes-android/compare/original_xnotes...feat/pro-suite).

## PDF editing, forms, and scanning

| Change | What it adds | Where to try it |
| --- | --- | --- |
| PDF tools | One toolbar sheet for editing, forms, page management, signatures, marks, summaries, compression, and protection. Tools that depend on native support or OCR assets appear when their requirements are met. | Open a writable PDF → toolbar → PDF tools. |
| Inline text editing | Tap existing PDF text and edit it on the page. The editor previews placement and uses the embedded font when possible. Each completed edit is undoable. Unsupported fonts or text that cannot fit can limit an edit. | PDF tools → Edit text → tap an existing paragraph → type → Done → Undo. |
| Redaction | Mark a region or search for text to mark. Applying redaction removes covered PDF content and overlapping note annotations. Preview and undo while the editor is open. Finishing forces a full save so the previous PDF revision is removed from that destination. | PDF tools → Redact → mark an area → apply → Undo or Done. |
| PDF forms | Fill AcroForm fields over the page with Previous, Next, and Done. Toggle checkboxes and radio buttons, use suggestions from a local profile, add fields to a printed blank, clear values, or flatten the form. | PDF tools → Forms, or tap a field with the Hand or Text tool. |
| Page management | Insert blank or template sheets and pages from other PDFs. Rotate, reorder, delete, and split pages into ranges. | PDF tools → Pages. |
| Signatures and document marks | Save reusable signatures, add stamps and exhibit labels, apply Bates numbers, and place watermarks, headers, footers, and page numbers. Marking tools offer previews and page ranges where applicable. | PDF tools → Sign & mark. |
| PDF passwords | Open a password protected PDF, remember its password on the device, or add, change, or remove protection. Set printing and copying permissions when protecting a PDF. | Open a protected PDF, or use PDF tools → Protect. |
| Compression and sharing | Preview compression presets and save or share a smaller copy of the current revision. Keep the source PDF. If the copy would be larger, the app reports that the original is already compact. | PDF tools → Compress, or Share → Share smaller. |
| Scan to PDF | Capture pages with the system camera or choose photos. Adjust detected corners, correct perspective, apply colour, greyscale, or document filters, and set the output quality. Save a PDF or insert the scans in an open PDF. | Home → New → Scan document, or PDF tools → Scan pages. |
| Offline OCR | Recognise text in scanned pages and index it for search. Keep recognised text in a sidecar keyed to the PDF content. The recognition tile and searchable scan option require the packaged OCR models. | PDF tools → Recognise text, or Scan document → Make searchable. |
| Annotation summaries | Write highlights, stickies, comments, and entries for inked pages into a Markdown note beside the PDF. Group by page or colour. Refresh generated entries while keeping the text the user added. Links return to the source page or mark. | PDF tools → Summary, or side panel → Annotations → Summarise to note. |
| Notes beside sources | Open a companion note beside a PDF. Send a selected passage to it as a quote with a link back to the source page. | PDF tools → Note beside → select a passage → Quote to note. |

## Typed notes, handwriting, and drawing

| Change | What it adds | Where to try it |
| --- | --- | --- |
| Portable Markdown notes | Save typed notes as `.md` with YAML frontmatter and relative attachments, for use with editors such as Obsidian. Add wikilinks and backlinks, and export eligible handwritten notes to Markdown. | Home → New → New Note → Typed note. |
| Continuous editing | Write on one scrolling page. Use the keyboard formatting bar, the side panel, slash commands, table handles, link and video cards, and embedded images. Text in paged notes can also align to ruled paper. | Open a typed note → tap the body and type. |
| Templates and note metadata | Start from new typed or handwritten templates, set note icons and covers, and jump to headings from the note outline. Make a handwritten copy of a typed note with Draw. | New Note → choose a template, or open a typed note → Note info, Contents, or Draw. |
| Headings and toggle blocks | Collapse headings or toggle blocks to focus on part of a long note. Heading navigation opens a folded section when needed. | Open a typed note with headings → tap a heading chevron, or use the toggle block control while editing. |
| Live embeds | Use `![[note]]`, `![[note#heading]]`, `![[note#^block]]`, or `![[scan.pdf#page=3]]` for linked content. Relative images can be embedded as well. Embedded blocks render in place and can open the source or a section picker. | Enter an embed on its own line in a typed note. |
| Comment threads | Start a thread from selected text, ink, or an area. Open it from a margin marker or the Comments tab, then reply or resolve it. Typed note comments follow renames and moves. PDF export includes comment annotations and replies. | Select text or ink → Comment → Post, or side panel → Comments. |
| Sticky notes and widgets | Add a coloured sticky with a page edge flag. Quick sticky widgets can capture a note, and an installed Stickies widget can display a pinned sticky. The app offers standard and wide widget layouts. | Long press a drawing page or PDF → Sticky note → Show on home screen. |
| Diagram tool | Draw flowcharts with shapes, text, frames, arrows, and connectors that follow their shapes. Edit and move objects on the canvas and undo changes. | Open a drawing note → toolbar → Diagram. |
| Handwriting recognition | Convert selected ink into editable text as one undo step. Available in `full` after the handwriting model downloads. | Select handwriting → Convert to text. |

## Office files, library, and daily work

| Change | What it adds | Where to try it |
| --- | --- | --- |
| Word import and export | Convert `.docx` into typed Markdown with images alongside the note. Export to Word or PDF, or create a PDF copy to annotate. | Home → New → Import file → choose a `.docx` → use the import banner. |
| Spreadsheets and CSV | Create sheets or import `.xlsx` and `.csv` as `.xsheet`. Use worksheet tabs, formulas, drag fill, row and column edits, a frozen first row, sorting, and undo. Export to Excel or PDF, or annotate a PDF copy. Pending cell edits are kept when leaving the sheet. | Home → New spreadsheet or Import file → open the sheet menu. |
| Files drawer and folder moves | Browse the tree from Home or an open note. Use breadcrumbs, folder colours, and drag notes or folders onto new destinations. Open and parked documents follow moves and renames. | Open a note → Files in the tab strip → expand a folder → long press and drag. |
| Search across the library | Find titles and content across note kinds, then open the result at its note, PDF page, or sheet cell. Locked notes are excluded. Handwriting and scanned text search depend on recognition availability. | Home → Search all notes, or editor → side panel → Search. |
| Quick switcher and favourites | Open recent and favourite notes or run actions such as creating a typed note, showing Files, or opening Calendar. | Home sidebar or Files → Go to note, or press Ctrl/Command+K. |
| Hashtags | Complete known hashtags in the editor. Browse counts and nested tags, open matching notes, and rename tags across typed notes with Undo. | Type a hashtag → Files → Tags → tap or long press the tag. |
| Tasks | Add Markdown checklists with subtasks, note links, due-date chips, and optional reminders. See tasks from the side panel. | Add a checklist item → set its date → side panel → Tasks. |
| Calendar and daily notes | Open or create one daily note per date in the selected library. Browse a month or agenda and view dated items from other notes. | Home sidebar → Today or Calendar → pick a date → Open the daily note. |
| Time tracking | Run a timer with matter and purpose labels. Use billing rounding and copy a Markdown timesheet. | Open a note → side panel → Time. |
| Incoming shares | Send text, links, pictures, and PDFs to xnotes. Route a share to the Inbox, a folder, or a supported existing note. Keep the option to save files directly without appending to Inbox. | In Android’s Share sheet → xnotes → choose a destination → Save. |
| Read aloud | Read typed notes and selectable PDF text using an installed offline Android voice. Use the player, speed controls, sentence highlighting, and optional notification controls. | PDF tools → Read aloud, select text → speaker, or open note → Go to note → Read this note aloud. |

## Storage, privacy, and reliability

- **Encrypted note vault.** Lock supported notes or folders from Files.
  Unlock with a password, recovery phrase, or configured device biometrics.
  Locked notes and their supported comment data stay encrypted. The app
  hides protected previews and search entries and blocks screen capture
  when viewing locked content. PDFs use their own password flow. Separate
  attachments are outside the vault's note encryption.
- **External sync and save handling.** Keep notes in App storage or a
  chosen folder. An external sync app can mirror the folder. xnotes detects
  externally changed files and badges conflict copies. Save tracking
  distinguishes the app's own edits from external changes and follows a
  renamed or moved file to avoid stray copies.
- **Build variants.** `foss` has no Internet permission. `full` adds the
  one-time handwriting model download. Native PDF operations use the Rust
  library alongside PDFium. See the [architecture guide](architecture.md).
- **Device fixes included.** Restore the typed note formatting bar, label
  typed thumbnails correctly, fit comment actions on phones, keep Home in
  a folder renamed from Files, avoid duplicate notification prompts, save
  Markdown hashtags, and replace the whole tag when picking a completion.

## Testing

| Evidence | Result |
| --- | --- |
| [GitHub Actions run 49817212236](https://github.com/uditaswal/xnotes-android/actions/runs/49817212236), commit `157fd32d` | Passed the Rust tests and the Foss and Full Android JVM suites. Built both debug APKs and both instrumentation APKs, and checked native PDF packaging. The instrumentation suites were compiled on CI. Device execution is recorded separately below. |
| Physical phone | Redmi `sweetinpro` product ID, Android 13, 1080 × 2400, portrait in light and dark app themes. Input was finger-style touch through the guarded ADB tool. Stylus used: none. |
| Phone build | Foss `0.9.13-debug` (74), ARM64, [CI run 49702821552](https://github.com/uditaswal/xnotes-android/actions/runs/49702821552), commit `480c63da`. The phone pass preceded the seven source fixes. |
| Phone smoke checks | Exercised typed note save and reopen, folder drag and rename, typed and PDF search, heading fold and embed, comments and replies, incoming text share, daily notes, reading with an installed voice, spreadsheet edits surviving Back, and sticky insertion. On a generated PDF, checked redaction preview and undo, form fill and reopen, password protection, watermark and page number placement, inline text editing, and consecutive undo. |

### Remaining device checks

- Reinstall the [updated debug APK](https://github.com/uditaswal/xnotes-android/actions/runs/49817212236/artifacts/17010347499) and repeat the phone paths for the seven device fixes.
- Finish coverage for landscape and smaller screens, widget rendering,
  vault relock and recovery, imported Office fixtures, successful tag rename,
  reopening a compressed copy, and Read aloud with no installed offline voice.
- Test live OCR with trusted models packaged. The CI APKs omit the models.
- Recheck added page-number contrast in dark PDF view. The phone pass found
  the numbers difficult to read on the inverted page.

## Screenshots and recordings for the PR

Attach screenshots of the PDF tools sheet, form entry, typed note formatting
bar, Files drawer, and Calendar. Include short recordings for in-place PDF
editing with Undo and dragging a note into a folder. For existing behavior
changes, capture before and after clips for Home after folder rename and tag
completion in the middle of a hashtag. Use disposable notes and sample PDFs.

## AI usage

- **OpenAI Codex desktop** with GPT-6.2 Sol and GPT-6 Luna for the device
  fixes, source review, and CI follow-up. Earlier implementation also used
  Codex sessions. Confirm the earlier model identifiers from their sessions
  before posting the PR.
- **Claude Code** with Claude Opus and Claude Sonnet for Pro Suite
  implementation, integration, and review. Confirm the exact Claude model
  versions from their sessions before posting the PR.

Before submission, the contributor should review the full diff and be ready
to explain the changes, as required by [CONTRIBUTING.md](../CONTRIBUTING.md).
