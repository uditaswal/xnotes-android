<p align="center">
  <img src="docs/readme-banner.png" width="100%" alt="xnotes: a handwriting-first notebook for Android" />
</p>

<p align="center">
  <a href="https://github.com/uditaswal/xnotes-android/actions/workflows/build.yml?query=branch%3Afeat%2Fpro-suite"><img src="https://github.com/uditaswal/xnotes-android/actions/workflows/build.yml/badge.svg?branch=feat%2Fpro-suite" alt="Pro Suite CI" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-orange?style=flat-square" alt="License" /></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
  <a href="https://github.com/sponsors/shardulvs"><img src="https://img.shields.io/badge/sponsor-%E2%9D%A4-ec6cb9?style=flat-square&logo=githubsponsors&logoColor=white" alt="Sponsor" /></a>
</p>

**xnotes Pro Suite** is an Android fork of [xnotes](https://github.com/shardulvs/xnotes-android).
It adds PDF editing, portable Markdown notes, spreadsheets and an encrypted note vault to the
original handwriting app. The pre-suite version of this fork is preserved on the
[`original_xnotes`](https://github.com/uditaswal/xnotes-android/tree/original_xnotes) branch.

<p align="center">
  <img src="docs/screenshots/editor.png" width="90%" alt="The xnotes editor with a PDF open in dark mode, annotated by hand with a note, an arrow, a highlight and an underline, and page thumbnails down the left" />
  <br />
  <em>Annotating a PDF in dark mode, with the pages inverted</em>
</p>

<p align="center">
  <img src="docs/screenshots/explorer.png" width="90%" alt="The xnotes file explorer in gallery view, showing a grid of imported book covers with page counts" />
  <br />
  <em>Browsing imported PDFs in the gallery view</em>
</p>

---

## What the Pro Suite adds

### PDF tools and scanning

- **Edit PDF text and redact content.** Edit selectable text in place and undo changes. Apply redactions that remove covered text, image pixels and vector paths from the saved PDF.
- **Fill and create forms.** Fill PDF form fields on the page, turn detected lines and boxes into fillable fields, then clear or flatten the form.
- **Manage pages.** Insert blank or template sheets, import pages from another PDF, rotate, reorder, delete and split pages.
- **Sign and mark documents.** Reuse signatures, add stamps and exhibit labels, and apply Bates numbering, page numbers, headers, footers and watermarks.
- **Protect and compress.** Open password protected PDFs, add or remove a password, set copy and print permissions, and create smaller copies for sharing.
- **Scan paper.** Capture pages with the camera or choose images, adjust the detected corners, apply document filters and save a multipage PDF with a quality setting.
- **Recognise text offline.** Search text from scanned PDFs when the OCR models are packaged. The tools for recognition are hidden in builds without those models.
- **Summarise and cite.** Turn highlights, comments and other annotations into a linked Markdown note, or open a note beside a PDF and quote a passage with a link to its source page.

### Notes, Office files and drawing

- **Write portable Markdown.** Typed notes are `.md` files with YAML frontmatter and relative image attachments. Use wikilinks, backlinks, and live embeds of notes, sections, blocks and PDF pages.
- **Work in a continuous editor.** Use the keyboard formatting bar, slash commands, editable tables, collapsible headings, toggle blocks, note outlines, covers and icons. Start from templates or turn a typed note into a handwritten copy.
- **Comment and review.** Add threaded comments to typed notes, handwritten notes and PDFs. Reply, resolve and jump back to the marked passage.
- **Import Word, Excel and CSV.** Convert Word documents to typed notes and workbooks to editable sheets. Use formulas, sheet tabs, row and column editing, sorting, frozen headers and drag fill. Export to Word or Excel as applicable, export to PDF, or open a PDF copy for annotation.
- **Sketch diagrams and leave sticky notes.** Create diagrams with connected shapes, place sticky notes on page edges, and pin a sticky to the Stickies home screen widget.
- **Convert selected handwriting.** The `full` build can convert ink to editable text after downloading its recognition model.

### Find and organise your work

- **Browse and search the library.** Use the Files drawer, folder tree, breadcrumbs, colour labels and drag and drop. Search note bodies across document types and open matching pages or cells.
- **Switch notes quickly.** Use the quick switcher, favourites, recent notes and open tabs to jump between documents and common actions.
- **Use tags and tasks.** Type or complete hashtags, browse nested tags, and rename tags across typed notes. Track Markdown tasks and subtasks with due dates and optional reminders.
- **Plan and track time.** Open a daily note from the calendar, view dated work across notes, and run a timer with billing rounding and Markdown timesheet export.
- **Capture from other apps.** Send text, links, pictures or PDFs to xnotes. Save to the Inbox, a folder or a supported existing note.
- **Listen offline.** Read typed notes and selectable PDF text aloud with an installed offline Android voice.

### Storage and privacy

- **Lock notes and folders.** Use the encrypted vault with a password, recovery phrase or device biometrics. Vault protection applies to supported notes. Use PDF password protection for PDFs, and handle standalone attachments separately.
- **Keep your folder portable.** Work in app storage or a folder you choose. If another app mirrors that folder, xnotes detects external changes and labels conflict copies. The `full` build also offers Google Drive sync, with a separate opt-in for locked notes. See the [sync notes](docs/architecture.md#sync).
- **Choose a build.** `foss` has no Internet permission. `full` uses Internet access for optional Google Drive sync and handwriting recognition model downloads. Neither requires an xnotes account.

See the [architecture guide](docs/architecture.md) for implementation and build details.

## Features

- **Ink that feels like a pen**: pressure-sensitive and low latency, with pens and highlighters.
- **Neon glow**: make any pen glow.
- **Disappearing ink**: ink that fades away on its own, great for teaching and presenting.
- **Tape**: cover answers with tape and tap to peel it back, for testing yourself.
- **Shape snapping**: draw a rough shape, hold, and it snaps clean.
- **Sharp at any zoom**: ink and PDFs stay crisp however far you zoom in.
- **Notebooks and an infinite canvas**: pages when you want structure, endless space when you don't.
- **Book layouts**: single, double or cover pages, scrolling or page flips.
- **PDF import**: bring in any PDF and write all over it.
- **Room for side notes**: widen a PDF's margins on any edge and take notes on the side.
- **Insert space**: drag anywhere on a page to open up room there, even in the middle of a PDF.
- **PDF text markups**: highlight, underline and strike out text, add comments, search it.
- **PDF colour filters**: invert, sepia, contrast, brightness, multiply and screen.
- **Images stay untouched**: filter a PDF and its photos and images keep their true colours.
- **Dark and OLED modes**: easy on the eyes at night, true black on OLED screens.
- **Real PDF export**: sharp vector output with selectable text, links and bookmarks.
- **Markdown**: write in markdown and it formats as you type.
- **Typed notes**: tables, LaTeX equations and code highlighting, right on the page.
- **Audio recording**: record a lecture as you write, and your ink replays in sync with it.
- **20+ page templates**: Cornell, planners, music staves, isometric and more.
- **Endless themes**: any accent colour, eight styles for each, dual tone and Material You.
- **Make it yours**: rearrange the toolbar, float it or dock it on any edge, and pick its size.
- **Split view**: two notes side by side.
- **A real file explorer**: grid, gallery, list, column and timeline views, with plenty to customise.
- **Your notes, your folders**: notes are saved as files in a folder you choose, not locked away in an app's database, so you stay in full control of them.
- **Works with stylus pens**: S Pen and many others.
- **Always editable**: nothing gets flattened, so every stroke can be moved, restyled or erased later.
- **Private**: open source, no ads or tracking. The Foss build has no Internet permission; the Full build uses the network for optional handwriting model downloads.

## Stylus pens

These are the pens that users reported problems with, and support for them has been added. This is not an exhaustive list: xnotes works with many other pens as well.

How a pen's button behaves depends on what the pen reports to Android:

- **Hold:** hold the button to switch to a tool (eraser, pan) while you write, or while hovering if "Activate during hover" is on.
- **Click:** a click runs an action (toggle eraser, undo).

| Pen | Button | What you can set |
|---|---|---|
| Samsung S Pen | Hold | A tool while held |
| OnePlus Stylo | Hold and click | A tool while held, an action on a click |
| Xiaomi Focus Pen Pro | Pinch, as hold and click | A tool while pinched, an action on a quick pinch. Double-tap and slides need Xiaomi's own software ([#378](https://github.com/shardulvs/xnotes-android/issues/378)). |
| Redmi Smart Pen | Two buttons, click | An action for each button |
| Positivo Vision Pen | Two buttons, hold | A tool for each button |
| Honor Magic-Pencil 4s | Click | An action on a click |
| Huawei M-Pencil 3 | Double-tap on the barrel | An action on a double-tap |
| Lenovo Tab Pen Plus | Click | An action on a click |

You set all of these in Preferences, under Input.

**If your pen is not listed above** and its button doesn't work, install [stylus diagnostics](https://github.com/shardulvs/stylus-diagnostics/releases), record yourself pressing the button, and attach the report to a [new issue](https://github.com/shardulvs/xnotes-android/issues/new). If Android passes the button to apps at all, support can usually be added.

## Install

For this fork, open a successful run in [GitHub Actions](https://github.com/uditaswal/xnotes-android/actions/workflows/build.yml?query=branch%3Afeat%2Fpro-suite),
download **xnotes-full** to use Google handwriting recognition. In the app,
open **Preferences → Input → Google handwriting recognition → Download English model**.
Once the English (US) model is ready, use the Lasso to select handwriting and choose
**Convert to text**. Recognition runs offline after the Wi-Fi download.

Choose **xnotes-foss** for the offline build without the Google recognizer. APKs
include the app version and CI run, for example
`xnotes-full-0.9.13-debug-ci.42.apk`. Reruns add the attempt number, such as
`ci.42.2`. Both are ARM64 debug builds with package name `com.xnotes.debug`.
Instrumentation APKs are listed separately under **xnotes-android-tests**.

The original upstream app is available from [GitHub Releases](https://github.com/shardulvs/xnotes-android/releases/latest),
[F-Droid](https://f-droid.org/en/packages/com.xnotes) and [Google Play](https://play.google.com/store/apps/details?id=com.xnotes).

## Build from source

Needs JDK 17, Android SDK Platform 36, NDK 27.0.12077973 and CMake 3.22.1.
Install Rust and `cargo-ndk` for the native PDF tools.

```bash
git clone https://github.com/uditaswal/xnotes-android.git
cd xnotes-android
JAVA_HOME=/path/to/jdk-17 ./gradlew assembleFossDebug assembleFullDebug -Pxnotes.abi=arm64-v8a
```
