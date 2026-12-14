# Findings from on-device smoke tests

Each entry says what failed, the cause, the fix, and the test that now guards it.

## 1. A spreadsheet did not open from Home

- **Seen:** tapping a `.xsheet` tile in the explorer did nothing.
- **Cause:** `SheetScreen` was composed in the layer that only exists while a note is open
  (`noteOpen && !tabs.home`). Opening from Home sets `sheetOpen`, but no note is open, so the
  dialog was never composed.
- **Fix:** `SheetScreen(editor)` is composed in the base layer, outside that gate.
- **Test:** `EditorActivityLayoutTest` fails if `SheetScreen(` appears after the note-open layer.

## 2. Spreadsheet tile shows a generic file icon (cosmetic, open)

- `ThumbImage` falls back to the note file icon for every kind without a thumbnail. It should use
  the kind's own icon.

## 3. Formula bar is blank after committing a cell (cosmetic, open)

- Selecting or committing a cell leaves the bar empty. It should show the cell's raw content
  (for example `=A1*B1+1`). Cell values and formulas themselves calculate correctly.

## Verified working on a phone (Redmi Note 10, 1080x2400)

- App installs and launches; first-run folder choice; App storage explorer.
- New-document menu lists New spreadsheet; the Typed note flow offers the bundled templates.
- Spreadsheet grid: numbers, and `=A1*B1+1` giving 36.
