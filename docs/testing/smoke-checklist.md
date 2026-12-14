# Phone smoke checklist

Run once per round, on the phone, after the single build, through `tools/adb-guard.sh`
(`install`, `launch`, `tap`, `swipe`, `text`, `screenshot`, `logcat`, `crashes`). Save a screenshot
at every step. A step fails if the screen is not what is described or a crash shows in `crashes`.

1. Install the debug APK, launch, choose the notes folder.
2. Typed note: New typed note, type 50 lines, wait for autosave three times, background and resume.
   No "changed elsewhere" message and exactly one new file in the folder.
3. Search: Home search finds text typed in step 2.
4. Open `text3.pdf`: the PDF tools button is in the toolbar; each tile opens its dialog.
5. Bates numbering on `text3.pdf` shows on all three pages; undo removes it.
6. Tap a word of the PDF with the text tool, type, Done: the text changed in the page; undo restores it.
7. Navigation drawer opens from the tool tray's Files icon; colour option changes it; a note drags
   onto a folder and moves.
8. Lock a note from its long-press menu; the padlock badge shows; unlock with the password.
9. Further steps are appended by each task as it lands (see its Accept lines in PLAN.md).
