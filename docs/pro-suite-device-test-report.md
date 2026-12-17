# Pro Suite device test report

Tested on 18 December 2026 on a Xiaomi M2101K6I phone running Android 13. The installed Full debug app reported version `0.9.13-debug`, version code 74. The test APK came from [CI run 50080134727](https://github.com/uditaswal/xnotes-android/actions/runs/50080134727) for `c2c74324` on `feat/pro-suite-next`. Android accepted its matching signature. The USB link negotiated 480 Mbit/s. Three 4 MiB ADB reads took 0.16–0.18 seconds each.

## Recovered checkpoint

Antigravity stopped at step 3 of 5 due to its quota. Its session and screenshots establish that it created `DeviceTestTmp`, drew a finger stroke in a handwritten fixture, and reached **More → Show in top bar**, where it attempted to unpin Files and pin Timer. The resumed run checked the resulting toolbar and continued with a separate typed fixture. The original session had no completed report.

## Results

| Check and tap path | Result |
| --- | --- |
| Handwritten note → Pen → Draw with finger | A visible stroke is documented in Antigravity’s screenshot with finger input enabled. The disabled-state comparison and physical stylus input were not verified in this run. |
| Open a note → More → Show in top bar | Timer was visible and Files was absent from the tab bar after launch. This verifies the persisted pin selection. |
| Home → DeviceTestTmp → New → New Note → Typed note → Create | Entered a synthetic marker, backgrounded the app and returned. The marker was visible after resume. Closing the tab left one matching Markdown file in the fixture folder with the expected marker. Its thumbnail appeared in the gallery and reopened the note. |
| Home → DeviceTestTmp → New → Import PDF → fixture → Keep as PDF → open its card | The imported PDF matched the repository fixture byte for byte. It reopened in the editor and the PDF tools sheet opened. |
| PDF tools → Bates numbering → Apply | The saved three-page PDF retained its original text and contained `000001` on the first page. This matches the dialog’s current-page default. All-page numbering and undo remain unverified. |
| Initial Full Android instrumentation | The runner discovered 71 cases. MIUI denied the first case’s launch of `EditorActivity`, so the app stayed behind the launcher and the first test never returned. The stalled process was stopped. The runner’s final “Process crashed” message followed that forced stop. There were no completed assertions. |
| Scripted note-save instrumentation placeholder | The isolated `SaveNoStrayCopiesTest` was reported ignored. The source delegates this check to the manual smoke run. |
| Google offline handwriting | Previously confirmed working by the user. This run preserved the downloaded model and did not repeat a conversion or offline download. |

## Permission retry

The retry temporarily allowed MIUI background activity launches for Xnotes Debug only. It verified that the editor opened and restored the original denied setting after testing. A normal app launch succeeded afterward.

| Case | Retry result |
| --- | --- |
| Annotation summary and PDF citation | Passed after a debugger interrupted the stalled Espresso idle wait in `AnnotationSummaryDeviceTest.editorOf`. The runner returned status 0 for the case. |
| Seal Markdown comments and replies | Blocked twice. In the Full suite, the runner waited in `Instrumentation.startActivitySync` before the test body. An isolated retry with the runner’s animation option also timed out without an assertion result. |
| Signature tint dimensions and alpha | Passed as an isolated device test. |
| Remaining Full suite | Pending. It discovered 71 cases and stalled at case 2. Its final “Process crashed” line appeared when the stalled process was stopped. |

The retry transcripts and runner thread stacks were saved with the original device logs. No build or push was started.

## Isolated retry

Five cases were run in separate app processes with a 45-second limit per case. The signature tint case passed again. Comments protection, three-page Bates numbering and undo, blank-page insertion and undo, and repeated compression for sharing all timed out without assertion results. The Bates thread trace places the stall in Android’s `Instrumentation.startActivitySync`, before the test body. The runner reported “Process crashed” after each stalled app process was stopped.

The original MIUI permission was restored, and Xnotes opened normally from a cold start afterward. The installed APK was reused. No build or push was started.

## Technical review

- **Device runner.** The first case uses a Compose rule to start `EditorActivity`. The exact device log is `MIUILOG- Permission Denied Activity` for that intent. A regular launch through `MainActivity` works. The [build workflow](../.github/workflows/build.yml) assembles both instrumentation APKs. A green build alone does not provide device results.
- **PDF replacement.** [PdfFileStage.kt](../app/src/main/java/com/xnotes/ui/PdfFileStage.kt) writes the adjacent staged file, calls `fd.sync()` before the rename, and deletes an unpublished stage on failure. [PdfWriteHandoff.kt](../app/src/main/java/com/xnotes/ui/PdfWriteHandoff.kt) runs a rollback callback if the written revision fails to reach the editor’s acceptance step. The stage helper has no explicit parent-directory sync. Sudden power-loss recovery was outside the run.
- **Handwriting download status.** [The model preference](../app/src/main/java/com/xnotes/ui/HandwritingModelPreference.kt) monitors validated Wi-Fi and has a waiting label. [The editor’s first-conversion path](../app/src/main/java/com/xnotes/ui/Editor.kt) still emits “Downloading…” before calling the Wi-Fi-only preparation method. This is a source finding for a fresh Full install without the model. It was not reproduced on this phone.
- **Remaining device coverage.** The suite did not reach PDF editing, OCR, the remaining vault and locked-note cases, rich typed editing, spreadsheet persistence, sharing, or phone rotation. These results are pending on a device where the runner can open the editor. A physical pen is required to verify the tablet’s actual stylus and buttons.

Evidence includes the raw runner transcript, filtered MIUI launch line, recovered finger-drawing screenshot, and screenshots of the typed note and PDF fixture. The installed app was kept in place. The matching test APK, the two fixtures under `DeviceTestTmp`, and the source copy in Downloads were left available for retesting. No build or push was started.
