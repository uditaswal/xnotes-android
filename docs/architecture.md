# Architecture of the added features

This describes what was added on top of the original app, how it fits the existing layers, and
where its code lives. It is meant for reviewers and for anyone extending these features.

## Principles

1. **Offline by default.** The `foss` flavour has no INTERNET permission. The `full` flavour adds
   it (in `app/src/full/AndroidManifest.xml` only) for optional Google Drive sync and handwriting
   model downloads.
2. **Files stay portable.** Notes are ordinary files in the user's folder. Typed notes are plain
   `.md` that Obsidian and other editors open; images sit in `attachments/` beside them, linked by
   relative paths.
3. **Nothing heavy runs in the background.** Recognition, OCR and indexing run on demand, off the
   UI thread, with bounded memory, and release their models afterwards.
4. **Rust only where it earns its place.** The PDF engine work (text editing, redaction, OCR) uses
   pdfcraft's proven Rust code. Everything else is Kotlin.

## Layers

```
ui (Compose)        explorer tree and drag and drop, editor, tasks, lock dialogs, PDF tools
canvas              CanvasView, interaction, flow text on ruled paper
platform (Android)  storage, PDFium (C++/JNI), PdfKit (Rust/JNI), Keystore + biometrics,
                    ML Kit ink (full flavour), OCR
core (pure Kotlin)  model, text, pdf, history, md, tasks, crypt, legal, handwriting
rust/xnotes-pdfkit  cdylib over pdfcraft crates: edit, redact, organize, ocr
```

`core` has no Android imports and is covered by JVM unit tests under `app/src/test`; `platform`
adapts Android; `canvas` and `ui` sit on top. New code goes in new files, with only small hooks
into the large existing ones (`ui/Editor.kt`, `EditorActivity.kt`, `canvas/CanvasState.kt`). New
strings live in `res/values/strings_<feature>.xml`.

## Features

### PDF text editing and redaction (`rust/xnotes-pdfkit`, `platform/PdfKit*.kt`, `ui/PdfEdit*.kt`)
The crate wraps pdfcraft behind a JSON-answering JNI surface (`PdfKitNative`). A session holds the
document with a 32-step undo. Text edits rewrite the page's own glyph operators, so untouched rows
keep their kerning. A subset font is completed from a full face when it lacks a letter, else the
glyph is drawn as an outline from a fallback; pages do not reflow as a whole. True redaction
removes text, image pixels and vector paths under the marked area and forces a full (not
incremental) save so nothing recoverable remains. The crate builds with cargo-ndk through the
`buildRustPdfKit` Gradle task; when cargo-ndk is missing, `PdfKit.available` is false and the
menu items hide.

Text is edited in place on the page (`preview.rs`, `fontx.rs`, `canvas/PdfInlineEdit*.kt`,
`ui/PdfInlineEdit*.kt`). On a PDF page the Text tool's tap on the page's own text opens that
paragraph; a tap elsewhere adds a text box. PDFium draws a copy of the page without the
paragraph's glyphs beneath a text field set in the paragraph's embedded font (when Android can
draw it), and each keystroke is laid out by pdfcraft's rewrite. Done appends one incremental
revision, so undo cuts it off and redo appends it again. The full-screen editor stays for redaction.

### PDF forms (`rust/xnotes-pdfkit/src/forms.rs`, `platform/PdfForms*.kt`, `core/pdfform/`, `ui/PdfForm*.kt`)
pdfcraft's `forms` crate lists a PDF's AcroForm fields with their widget rectangles and tab order,
writes values with fresh appearance streams, clears the form and finds the lines and boxes of a
printed blank (`forms::detect`). A tap on a field (Hand tool, a finger that pans, or the Text tool)
opens it in place: a field over the widget, with Previous, Next, Done and one-tap suggestions from
a small profile above the keyboard; check boxes and radio buttons turn at the tap. Each value is
one incremental revision and one undo step, as in-place text edits are. PDF tools ▸ Forms fills,
makes a page fillable, clears or flattens (a full rewrite, so no fillable revision stays beneath).

### PDF pages, signatures, stamps (`core/legal/`, `ui/PdfPages*.kt`, `ui/Signature*.kt`)
Insert blank or template sheets, reusable signatures, Bates numbering, page and date stamps,
exhibit labels, and splitting a PDF.

### Word and Excel (`core/ooxml/`, `core/sheet/`, `platform/OfficeImport*.kt`, `ui/ImportFile*.kt`, `ui/Sheet*.kt`)
Home, New, Import file… (and "Open with" or Share from another app) converts a file into a note in
the folder on screen. A `.docx` becomes a typed `.md` note with its pictures in `attachments/` and
`xnotes: imported-from: word` in its frontmatter; that mark makes the note show a banner with
Export to Word, Export to PDF and Annotate as PDF (the note's own PDF export, saved beside it and
opened as a PDF note, so signatures, stamps and Bates numbers apply). A `.xlsx` or `.csv` becomes an
`.xsheet`. The sheet screen has tabs per sheet, a menu (insert and delete rows and columns, freeze
the first row, sort a column, export to Excel or PDF, annotate as PDF) and drag fill. Row and
column edits rewrite every formula's references (`SheetFormulaParser.shift`) and undo by restoring a
snapshot. The PDF of a workbook is drawn by `SheetPdf`: gridlines, column letters and row
numbers, shrunk to the page width and split into bands of columns when it is wider.

### Scan to PDF (`core/scan/`, `platform/ScanCapture*.kt`, `ui/Scan*.kt`)
Home, New, Scan document (and, in an open PDF, Insert, Scan pages or PDF tools, Scan pages) takes
photos with the system camera into a FileProvider address, so there is no camera permission, or
pictures from the gallery. `ScanPageFinder` shrinks the photo to about 800 px, blurs it, splits
paper from table with Otsu's threshold, takes the largest patch's convex hull and cuts it to the
four corners enclosing the most area; the outline that lies on stronger Sobel edges wins between
the bright and the dark reading. The corners are draggable handles. `ScanWarp` solves a
homography and resamples the page flat; `ScanFilters` gives Original, Colour (white balance),
Greyscale and B&W document (an adaptive threshold from an integral image). `ScanPdfWriter` writes
the pages itself as one JPEG each (DCTDecode) so the quality setting really sets the file size.
Make searchable runs the OCR engine on the saved PDF and keeps its words under the PDF's content hash.

### Explorer tree and drag and drop (`ui/ExplorerTree*.kt`, `ui/ExplorerDrag*.kt`, `core/util/ExplorerTree.kt`)
An Obsidian-style folder tree, breadcrumbs, and long-press drag and drop of notes and folders
across the explorer layouts, tree nodes and breadcrumbs.

### Markdown notes and editing (`core/md/`, flow-text additions)
A `.md` document kind on the existing flow engine, with YAML frontmatter, `attachments/`, wikilinks
and backlinks, and Markdown export of `.xnote` files. Editing adds table handles (Enter adds a
row, Tab a column), slash-menu items, embedded images, link and video cards, and text that snaps to
the rules of a ruled sheet.

### Embedded notes (`core/md/Embeds.kt`, `core/text/FlowEmbed.kt`, `ui/EmbedSource.kt`, `ui/EmbedChrome.kt`)
A typed-note paragraph that is exactly `![[note]]`, `![[note#heading]]`, `![[note#^block]]` or
`![[scan.pdf#page=3]]` is an embed; the `.md` file keeps that Obsidian syntax (the parser keeps the
paragraph as one plain run and the writer does not escape it). `FlowLayout.embeds` lays each one out as
a framed block under its source line: the target's section is cut out by `Embeds.section`, parsed and
laid out by a nested pageless `FlowLayout`, and painted live and read-only. `EmbedHost` reads targets
off the main thread into a cache the layout asks, and reads them again on focus. A note already in the
trail is cut as a cycle, and nesting stops after three notes. Exports write embeds out as their text.

### Annotation summary (`core/pdf/AnnotationSummary.kt`, `core/md/PageLink.kt`, `ui/AnnotationSummary*.kt`)
PDF tools, Summary (or the side panel's Annotations tab, Summarise to note) writes the highlights,
stickies, comments and a line per inked page into `<PDF name> – notes.md` beside the PDF, under a heading
per page or per colour. Each entry is a block quote ending in `[[file.pdf#page=N&mark=id|p. N]]`; the
mark id is the entry's stable id, so a second run swaps its blocks in place, adds new marks, drops
deleted ones and leaves whatever else the user typed. `PageLink` reads and writes that address and is
shared with the wikilink resolver, which opens the PDF at the page and scrolls the mark into view.

### Tasks (`core/tasks/`)
Tasks are Markdown (`- [ ]`) with a due-date chip, nested subtasks and `[[links]]`, a Tasks view,
a date picker and optional reminders.

### Locks (`core/crypt/`, `platform/Vault*.kt`, `ui/Vault*.kt`)
A random 256-bit vault key is stored only wrapped, in `.xnotes-vault/keys.bin`, in the notes
folder. It is wrapped three ways: by a password (PBKDF2-HMAC-SHA256, 600k iterations), by a
24-word BIP-39 recovery phrase, and, per device, by an Android Keystore key that needs biometrics.
Each locked note has its own random key wrapped by the vault key; content is AES-256-GCM in 64 KiB
chunks whose authentication detects truncation and reordering. Locked notes keep their names and
are recognised by a 7-byte magic. Decryption and sealing hook only at the note read and write
paths. A locked folder is a marker file plus its sealed notes. PDFs are not lockable. Synced
copies are ciphertext.

### Handwriting to text (`core/handwriting/`, `platform/Handwriting*.kt`, `src/full`)
`InkLines` groups strokes into text lines so a recogniser reads one line at a time.
`HandwritingProvider` is declared once per flavour: `foss` returns no engine; `full` returns an ML
Kit Digital Ink engine. Download the English (US) model over Wi-Fi from Preferences → Input →
Google handwriting recognition, or let the first conversion download it. Once the model is ready,
Lasso → Convert to text runs offline and swaps the strokes for a text box as one undo step.

### OCR (`rust/xnotes-pdfkit/src/ocr.rs`, `platform/PdfOcr.kt`)
Scanned PDFs are drawn with the framework `PdfRenderer`, read by pdfcraft's `ocrs` engine, and the
words are kept in a sidecar keyed by the PDF's content hash, leaving the PDF untouched. The two
models (about 12 MB) are fetched into the app's assets by `tools/fetch-ocr-models.sh` during CI
builds. Local builders can run the same script before building. The pinned ONNX models are
loaded for a run and dropped after it. Attribution is in `assets/ocr/ATTRIBUTION.txt`.

## Comments
A `CommentThread` (`core/model`) is a page item built like the sticky: a margin anchor, an optional
target box and quote, and a list of messages (the first is the comment, the rest replies). The
select-text/ink/area menus start one, `ui/CommentLayer.kt` draws the margin markers and the thread
sheet, and the side panel's Comments tab lists open and resolved threads. PDF export writes each as
a `/Text` annotation with `/IRT` replies (`platform/CommentPdfAnnotations.kt`). Typed notes keep
threads in a `.<name>.comments.json` sidecar anchored by quote plus context (`core/comments`,
`format/CommentSidecar.kt`), so the `.md` stays clean. The author name is a preference.

## Sync
The app can use a separate sync app to mirror the notes folder; it notices external changes and
recognises conflict copies. The full flavour also offers Google Drive sync in Preferences > Sync.
Locked notes and the encrypted vault files needed to open them on another device require a separate,
default-off opt-in. Attachments referenced by locked Markdown notes are encrypted for Drive while the
vault is unlocked; local attachments remain unencrypted. Turning the option off stops future locked
note sync, but does not delete existing Drive copies. Older plaintext Drive revisions can remain after
a note is locked. The Foss flavour has no Internet permission or Drive sign-in.

An attachment is uploaded, changed or deleted only while every Markdown note beside and below its
folder is readable and synced, since an unread note could name it and be locked. A copy this device
never had is downloaded as soon as one synced note names it.
