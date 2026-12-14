# Agent rules for this fork

Read `docs/architecture.md` first for the architecture of the added features (a local `docs/fork/PLAN.md` may also hold the task list). These
rules bind every coding agent working on this repository (Codex and Claude alike).

## 1. This machine has 4 GB of RAM

Two or three agents work at once, so memory is the scarce resource.

- **While any agent is coding, nobody builds or tests.** No `./gradlew`, no `cargo build`,
  `cargo check` or `cargo test`, no Android emulator, no Kotlin daemon. Use reading,
  `grep`/`rg`, and careful review of your own diff instead.
- **Testing happens once, at the very end, after ALL code for ALL waves is written and merged
  and no agent is running.** Claude runs it alone, one build at a time, with the low-memory
  settings in section 6, and only then fixes (or hands back) what fails. Until then, every agent
  writes code only: a compile error found late is cheaper than a heavy build on every wave.
- Don't start long-lived processes (watchers, servers, language servers). Don't read huge files
  whole: `ui/Editor.kt` is 11k lines, so read it in ranges.
- Never touch `app/src/main/cpp/pdfium` or other vendored code.

## 2. Branches and worktrees

- Integration branch: `feat/pro-suite`. Each task works on its own `feat/<topic>` branch in
  its own git worktree under `../xnotes-wt/<topic>`, made from `feat/pro-suite`.
- Branch names are `feat/<topic>` only. They never contain `codex`, `claude`, `ai` or an agent
  name.
- Stay inside the files your task owns (see the table in section 5). If you must touch a
  shared file, keep the change small and say so in your final report.

## 3. Commits

- **Commit early and often:** after each working step, and at least every 30 minutes of work, so
  nothing is lost. Never leave a finished change uncommitted.
- Author: the repository's configured git user (Udit Aswal). Don't change `user.name` or
  `user.email`, and don't pass `--author`.
- **No AI attribution in commits:** no `Co-Authored-By`, no `Generated with`, and no mention of
  Codex, Claude or AI in titles or bodies. (AI usage is recorded in the pull request
  description only.)
- Style (CONTRIBUTING.md): the title is a plain imperative sentence with no `feat:` prefix and
  no trailing period. Wrap at 72 columns. The body says what was wrong or missing and why the
  change does what it does.
- Don't push, rebase shared branches or rewrite history. Claude merges and pushes.

## 4. Code conventions (follow the existing code)

- Layers: `core/` is pure Kotlin with no Android imports and has JVM unit tests under
  `app/src/test`; `platform/` adapts Android; `canvas/` and `ui/` (Compose) sit on top.
- Put new features in **new files** in the package the plan names. Hook into big existing files
  (`ui/Editor.kt`, `EditorActivity.kt`, `canvas/CanvasState.kt`) with as few lines as possible.
- Strings: add new ones to a per-feature file, `app/src/main/res/values/strings_<feature>.xml`,
  never to the shared `strings.xml`, to avoid merge conflicts.
- Commands that change a document go through the existing undo history (`core/history`).
- KDoc in the house style: short, plain sentences saying what something is and why.
- Write JVM unit tests for new `core/` logic next to the existing ones in `app/src/test`. Don't
  run them (section 1); they run once per wave.
- No new network access, and no INTERNET permission, outside the `full` flavour.
- New dependencies need a reason in the commit body; prefer what's already in the build.
- Design: match the app's existing look (`ui/glass`, `XnotesIcons`, theme tokens). It should feel
  premium and quiet: no new colour systems, no stock-looking Material defaults.

## 5. Ownership in the current wave (round 2)

The task list, designs and acceptance checks are in `docs/fork/PLAN.md` (local, not published).
Each branch is `feat/<topic>` in a worktree `../xnotes-wt/<topic>`, made from `feat/pro-suite`.

| Branch | Owner | Task |
|---|---|---|
| `feat/save-stamps` | Claude | T1 stop false "changed elsewhere" alerts and stray copies |
| `feat/pdf-tools-hub` | Codex A | T3 PDF tools sheet, `ui/PdfTools*.kt` |
| `feat/search-all` | Codex B | T2 search across all note kinds, `core/search/`, `platform/NoteSearch*.kt` |
| `feat/nav-explorer` | Claude (Sonnet) | T4 nav drawer, colour option, drag and drop, `ui/ExplorerTree*.kt`, `ui/ExplorerDrag*.kt` |

Later tasks (T5 to T27) are added to this table as their wave starts.

## 6. The single final test run (Claude only)

```
source ~/.local/xnotes-tools/env.sh
./gradlew --no-daemon --no-parallel --max-workers=2 \
  -Dorg.gradle.jvmargs=-Xmx1536m -Pxnotes.abi=arm64-v8a \
  testFossDebugUnitTest testFullDebugUnitTest assembleFossDebug assembleFullDebug
```

Rust: `cargo ndk -t arm64-v8a build --release -j 2`.

## 7. Every task proves it can be found and works

- Say in the task's report the **tap path** from a cold start to the feature.
- Write three kinds of test (do not run them, see section 1): JVM unit tests for `core/` logic;
  a reachability test in `app/src/test/java/com/xnotes/wiring/` (use `Reachability`) that fails if
  the feature's entry composable or menu item is not called from production code; and a device UI
  test in `app/src/androidTest/` that performs the tap path (fixtures in
  `androidTest/assets/fixtures/`, opened with `TestDocs.fixture`).
- When all coding is done every agent stops. Claude merges into `feat/pro-suite` and asks the user
  before any build.

## 8. When you finish

End with a short report: what was built, the files touched outside your ownership, what is
untested or uncertain, and anything the reviewer must check on a device.
