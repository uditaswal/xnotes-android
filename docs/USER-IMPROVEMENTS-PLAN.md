# Editor and document improvements

Base and integration branch: `feat/pro-suite-next`. Each implementation branch starts from the
latest integrated head, uses a separate worktree and a `feat/` name, and is merged only after its
agent stops. Limit active coding agents to three. Avoid simultaneous edits to shared editor files;
integrate hooks serially. Do not modify vendored PDFium. Keep changes offline in both flavours.

## Phase 1: discoverability and immediate defects

- **Luna, `feat/selection-actions`:** expose paste, image and sticky actions in the PDF selection
  toolbar; provide colours for highlight, underline and strike; enable sticky copy/paste. Preserve
  clipboard availability and narrow-screen access. Verify selections and saved annotations.
- **Luna, `feat/password-controls`:** show/hide controls for every password and recovery-word input;
  prevent repeat submission and input while checking credentials, with accessible progress feedback.
- **Luna, `feat/template-options`:** repair the narrow template instruction layout seen in image 3;
  add user template creation and editing, respecting the existing format and built-in templates.

## Phase 2: editor reliability and customisation

- **Luna, `feat/pdf-text-reliability`:** investigate incorrect PDF selection text and deletion of
  edited PDF text. Cover reading order, glyph mapping, empty replacements, undo and reopening with
  representative fixtures. Keep OCR and text-layer cases distinct.
- **Luna, `feat/toolbar-customisation`:** correct the show/hide label; let users choose actual
  toolbar colours and which supported tools appear in the sidebar; show the active tool name and
  cancel control consistently. Preserve existing preferences and usable defaults.
- **Luna, `feat/daily-sleep`:** choose sleep times per daily note/date, with a reusable default and
  optional weekly pattern. Store the effective choice with the day so changing defaults never
  silently changes past dates; allow explicit edits of individual days and overnight intervals.

## Phase 3: document capabilities

- **Luna, `feat/handwritten-tools`:** make applicable signature, stamp, watermark, page numbers,
  compression, PDF export and Save As actions discoverable for handwritten notes. Reuse existing
  PDF tools and preserve the original editable note; explain operations that create a PDF copy.
- **Luna, `feat/pdf-lock`:** add the vault lock action to PDFs in the explorer independently of PDF
  password protection. Audit PDF open/save, temporary plaintext, exports, migration and failure
  handling; never label encryption as protection unless it is actually enforced. Keep PDF Protect
  as a separate action. Round-trip and failure tests are essential before shipping.

## Phase 4: integration and verification

Integrate one branch at a time into `feat/pro-suite-next`, review cross-feature hooks and resolve
conflicts without discarding unrelated work. Every task documents its cold-start tap path and writes
core unit tests where applicable, production reachability tests and device UI tests. Include narrow
and landscape screens, undo/redo, persistence, cancellation, accessibility and both app flavours.
No Gradle, Cargo, emulator or long-lived processes run while any agent codes. Once all agents stop
and all code is merged, request the user's approval for the repository's single low-memory test and
build run; the repository assigns that run to Claude. Device tests require a connected device.
