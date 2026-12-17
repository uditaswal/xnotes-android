# PDF vault locking design

## Status and scope

PDF vault locking is not enabled. PDF password protection remains a separate
export feature. The vault currently excludes PDFs in `VaultActions.vaultCanLock`.
The PDF write policy rejects sealed and unreadable targets in the ordinary
PDF write paths. This is a defensive guard, not a complete vault implementation.

A locked PDF should retain its document URI and original bytes. Opening it
requires an unlocked vault session. Edits must remain sealed at rest. Opening a
vault PDF must never silently create an ordinary PDF copy. An explicitly
requested export or unlock can produce plaintext after authentication and a clear
destination confirmation.

## Current boundaries

- `Editor.readStoredNote`, `pagesOfPdf`, `readProtectedPdf` and
  `adoptOpenPdf` own PDF opening and replacement. PDFium needs a seekable
  source. Ordinary PDF opening can copy a provider stream into the PDF source
  directory. Note decoding can also extract embedded images into temporary
  directories. Neither path is suitable for decrypted vault content unchanged.
- `Editor.writeNoteSafelyUnstamped`, `writePdf`, `writePdfTail` and
  `writePdfWhole` choose incremental or full PDF writes. The PDF branch
  precedes the normal note locking decision. Incremental writes use a file
  descriptor, and full writes and export can use plaintext staging.
- `PdfExports.exportNow`, `takeNote`, `replace`, `copyIn` and `recover`
  manage pending PDF exports and provider replacement. The export store and
  staging directories can contain plaintext. The ordinary replacement guard
  must remain in place when a dedicated vault transaction path is added.
- `Editor.saveNoteGuarded` and `forkPdf`, note creation, Save As, share,
  print, conversion and batch PDF tools can create or hand off copies. Audit
  each entry and its worker before enabling the menu. `createNoteFile` and
  `OfficeFiles.create` currently exclude PDFs from folder sealing.
- `VaultFiles` provides sealed format detection and note rewriting.
  `VaultStreams` authenticates chunks and wraps per-file keys. Full
  authentication requires reading through EOF. `VaultFiles.rewriteNote`
  stages plaintext and only attempts rollback after a provider write failure.
  Its current staging and recovery behavior is insufficient for PDF locking.
- Search indexing, PDF thumbnails and OCR, widget snapshots, recent-document
  metadata, extracted images and password sessions are separate consumers.
  Each needs an explicit sealed-document policy. URI aliases must resolve to
  the same document identity used by `PdfExports.keyOf`.

## Open and lifetime

Introduce a vault PDF session and a scoped lease for its seekable source.
Inspect the provider header before dispatching to ordinary PDF opening.
Treat an unreadable header, unknown format, missing key or failed
authentication as an error. Never fall back to treating sealed bytes as a PDF.
Use the vault associated with the document's root and verify its session
generation on every new operation.

Decrypt into a unique app-private, no-backup session directory only when the
renderer requires a file. Consume and authenticate the entire stream before
publishing the source. Place extracted assets in the same scoped directory.
Keep paths private and exclude them from all share intents, content providers,
backup and media scanning. The existing password PDF directory is shared and
cleared independently, so it cannot own these leases.

The document, renderer, native handles, background jobs and each visible pane
must hold leases. Release native handles before deleting their files. A
replacement document acquires its own lease before releasing the old one.
Handle tabs, undo snapshots and multiple windows explicitly. Set the secure
window flag before showing decrypted content. Prevent screenshots and
clipboard, widget, search, thumbnail or OCR persistence from bypassing the
chosen vault policy.

On vault lock, screen-off policy, root change or session revocation, stop
admitting new operations and revoke access to the UI. Cancel or finish
outstanding jobs before releasing their handles. Save edits while an
authenticated session is available. Maintain an encrypted recovery draft for
unsaved edits so forced revocation never requires retaining a vault key.
If saving fails, surface the encrypted draft and offer recovery after the
next unlock. Never claim a failed save succeeded.

At startup, discard abandoned plaintext session directories before restoring
documents. Restore sealed documents by URI only and require authentication
again. Use per-process ownership and lease bookkeeping so cleanup cannot
remove live files. Deletion is best effort on flash storage. A crash can leave
private plaintext until cleanup runs, and secure erasure cannot be promised.
Review Android backup configuration and every path that could expose these
files before shipping.

## Saving and conversion

Add a dedicated vault PDF transaction service. Keep normal PDF writes guarded.
Serialize app operations using a canonical document identity shared with PDF
exports and vault operations. The service must check the destination again
before writing, and detect a changed source using a complete content digest
and length. Provider metadata alone cannot prove that content is unchanged.
External writers are outside the app's lock.

Generate the complete updated PDF in the leased private workspace. Preserve the
existing PDF writer's rules for embedded notes and full rewrites. In
particular, redaction must use a full rewrite that removes the underlying
content. Stream the completed PDF through vault encryption to a durable
ciphertext stage. Authenticate the stage through EOF and compare its plaintext
digest with the generated PDF. A sealed save must never fall back to the
ordinary `PdfExports` plaintext staging or a plaintext fork.

For initial locking, encrypt the exact original PDF bytes without parsing or
rebuilding them. For an explicit unlock, authenticate the entire sealed source
before writing plaintext to the chosen destination. Preserve document names,
MIME types and URI identity when replacing in place. For new destinations,
confirm the target and apply the destination folder's vault policy. A failed
conversion must leave a recoverable original.

## Provider transactions and recovery

SAF providers need not support atomic replacement, seekable descriptors or
reliable truncation. A write can fail after destroying the previous contents.
Implement a durable journal in no-backup storage before opening the provider
for replacement. Keep the original and replacement in encrypted private
stages, including when the original was plaintext. Verify both stages and
sync their files and the journal before advancing. Journal metadata should
include operation ID, canonical URI, expected digests and lengths, and phase.
Never record plaintext or keys in the journal.

1. Prepare and verify both encrypted stages. Record the source fingerprint.
2. Re-read the provider and compare its fingerprint immediately before write.
   Abort on change or loss of access.
3. Persist the writing phase, then stream the replacement to the provider
   with the appropriate truncating mode. Treat short writes and close errors
   as failures.
4. Reopen the provider and verify its complete content against the intended
   output. For sealed output also authenticate the full stream. Record
   completion before removing recovery stages.
5. On failure, retain both stages. A provider may have been partially written.
   Compare the current content with known fingerprints. Never overwrite an
   ambiguous external change automatically. Offer authenticated recovery
   with the available original and replacement and an explicit choice.

Before normal open or write after a restart, check for pending journal entries
for the URI. Complete verification when the provider already contains the
intended output. Otherwise require recovery before allowing edits. Retain
encrypted stages if permissions have been revoked and request renewed access.
Recovery must itself be journaled and verified. Do not delete the last
recoverable copy on a failed rollback. There is no atomic guarantee across
external provider writers or devices.

## Exports and policy

Separate explicit PDF password protection from vault locking. Ordinary share,
print, Save As, PDF tools and conversion must authenticate and explain when
the result leaves the vault. Use an explicitly approved output destination or
a narrowly scoped, short-lived export lease with controlled URI grants.
Never expose the internal decrypted renderer file. Revoke grants and release
export leases after use. Do not promise that recipients delete copies.

Define folder inheritance for PDFs and apply it to creation, moves, copies,
imports and recursive vault actions. Reject raw transfers into sealed folders
when they would bypass encryption. Existing folders may contain ordinary
PDFs, so offer an explicit migration with per-file progress and recoverable
failures. Never infer that a PDF is sealed from its extension or folder alone.
Enable the Protect PDF vault action only after all entry points enforce this
policy. Keep PDF password protection separately named.

## Verification before enabling

- JVM tests for policy decisions, document identity, transaction transitions,
  digest comparison, and recovery choices. Exercise wrong keys, truncated
  streams, modified chunks and files spanning multiple chunks.
- Provider tests for nonseekable sources, rejected truncation, short writes,
  close failure, revoked grants and external modification. Inject failure
  after every journal transition and provider write boundary. Confirm that
  recovery retains an authenticated copy and never overwrites an ambiguous
  change automatically.
- Device tests for opening, editing, saving, undoing and reopening a sealed
  PDF, including a scanned PDF and one with embedded note data. Check full
  rewrite and redaction behavior. Exercise two panes, background jobs,
  screen-off, vault lock, process death and restart during save.
- Inspect private directories and persistent stores after normal close,
  failure and restart. Check extracted assets, search, thumbnails, OCR,
  widgets, clipboard and temporary export grants. Verify that deliberate
  exports contain the expected bytes and that ordinary exports cannot access
  the internal source.
- Add a reachability test for the vault action and a device tap-path test
  from the document browser through authentication and reopen. Verify that
  existing PDF password protection remains independently reachable.

The current write guard cannot prevent a separate provider writer from
changing a target between inspection and write. The transaction design must
account for that race and preserve recovery data before any destructive write.
