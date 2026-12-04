# REV audit checks

These two programs are not compiled by Gradle (they are `.kt.txt`). Copy each to `*.kt` with a Kotlin compiler and
run them against `app/src/main/java/ai/opencode/android/client/{HunkReview,HunkWriter,HunkApply,LineReview,ReviewComments}.kt`.

- `LineCheck.kt.txt`: for random edits, every commentable line number matches the after-text, and compose(all) and compose(none)
  rebuild the after-text and before-text. Last run: 3000 cases, 0 failures on hunks, 244 trailing-newline-only cases (no hunk, by design).
- `Stale.kt.txt`: reproduces finding F1 in `docs/progress/REV-AUDIT-2026-12-04.md`. Run with `-Dmode=top` (a later insert above the
  earlier edit) and `-Dmode=inside` (a later edit inside it). Last run: `reviewStateOf` returned null in both modes.
