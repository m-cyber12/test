# Desktop parity: execution plan (started 2026-12-03)

Source of truth: `docs/progress/DESKTOP-PARITY.md` (copied from the owner's upload, assessed at `35d7ddf1`).
Baseline per that document: **58.55%** (Claude 58.12%, Codex 58.97%). Owner target: **100%** under the same rubric.
The document's own practical target is 90–96%; the last rows need full LSP, a plugin platform, an SDK/CI and a PTY terminal.

## Parked for v0.0.2 (owner decision, 2026-12-03)

- **Item 4, model-created custom modes** (flexible, extensible, auto-added to Build/Plan, natural-language capability requests). Design needed; see the 2026-12-03 batch notes in `slice5-flexible-harness-plan.md` §16.
- **Item 8, Global Memory auto-save** of personal details when Memory is on. Not built.

## Rules for this work

- Session branch is fixed to `arena/01a0b9d5-opencode-app`. The parity document names `arena/15da374f-test`; that name is not used.
- Every row score changes only with the evidence rules in DESKTOP-PARITY.md §12.2. No inflation (§12.3).
- Each push starts a CI run. CI budget for parity work must be set by the owner before pushes.

## Execution order (from DESKTOP-PARITY.md §13)

1. **Reproducible evidence** (VER-01, VER-02). Current generation evidence exists in CI (run `47064623205`: JVM 798, 0 failures). Device gates are skipped (x86_64 retired), so on-device evidence is still missing.
2. **Selective review and checkpoints** (REV-01, REV-02, REV-03). Current `ui/changes/ChangesScreen.kt` shows server patches read-only, grouped by turn (`client/WorkLog.kt`). Per-hunk accept/reject needs a patch applier and a baseline model. Writing files back is a data-safety change: it needs its own design before code.
3. **Enforced sandbox and credential scope** (SEC-01, SEC-02). Requires a product decision: `MANAGE_EXTERNAL_STORAGE` is the current broad access model.
4. **Worktrees and PR/CI** (GIT-01, GIT-02, SES-01).
5. **Interactive terminal, toolchain, remote backends** (EXE-01..03).
6. **Editor and LSP** (IDE-01, IDE-02).
7. **Multi-pane workspace, background work** (WRK-01, BG-01).
8. **Plugins/hooks, skills/commands, MCP** (EXT-01..03, MCP-01).
9. **Headless/SDK/CI** (AUT-01, AUT-02).
10. **Memory, provider/auth, browser/multimodal, accessibility** (MEM-01, MOD-01, WEB-01, A11Y-01). Memory completion (MEM-01) includes item 8 above.

## Owner decisions (2026-12-03)

- CI: no run limit; quality is what matters. Each package is pushed and verified before the next one.
- Target: the practical **90–96%** target from DESKTOP-PARITY.md §8.6 and §13. Rows that stay short are listed in the final report, not hidden.
- Storage (SEC-02, broad `MANAGE_EXTERNAL_STORAGE`): decide later, after the review milestone.

## Current step

- Step 2, REV-01 (hunk-level review), first package:
  - Done in this change: `client/HunkReview.kt` (pure parse and render of a unified patch into hunks, no file access) and `HunkReviewTest.kt` (round trip, subset, empty, no trailing newline).
  - CI `47073747771` (`a1f88230`): success. JVM 804, 0 failures; `HunkReviewTest` 6/6 pass (evidence `P10_SUMMARY 2026-12-03T09:57:22Z`).
  - CI `47082283666` (`34b20a8e`): failed at the static gate: an apostrophe in a backtick test name (`HunkApplyTest`). Fixed and re-checked locally with `phase6/scripts/check-kotlin-balance.py` and `phase9/scripts/30-static-checks.sh` (both rc=0).
  - CI `47083300476` (`d17925b5`): success. JVM 812, 0 failures. `HunkApplyTest` 8/8 and `HunkReviewTest` 6/6 (evidence `P10_SUMMARY 2026-12-03T10:54:33Z`). The pure apply logic is verified. No matrix score has changed: §12.2 requires the feature to be reachable in the UI, and it is not yet.
  - Added: `client/HunkWriter.kt` and `HunkWriterTest.kt` (write with backup, conflict writes nothing, path escape refused, restore, new file). Not yet verified in CI.
  - CI `47094932288` (`b20d3549`): first attempt failed with no compiler lines in the evidence (infrastructure-style failure, logs unavailable). `gh run rerun --failed`: success, pipeline step green. The committed evidence was not refreshed by the rerun (the 7 `HunkWriterTest` cases are confirmed by the green step only).
  - Review UI (this package): `ChangesScreen` expanded rows show each hunk with Keep (default) or Reject. Revert writes only the rejected hunks, and only if the file still matches what the agent wrote; otherwise nothing is written and the row says so. The agent has already written the edit, so Reject reverses the hunk (`HunkReview.reverse`) and applies it to the current text. A new file cannot be reverted hunk by hunk and shows the plain diff. Backups go to the app's private `hunk-backups` folder.
  - CI `47131640719` (`dde7d693`): success. JVM 825, 0 failures; `HunkApplyTest` 10/10, `HunkReviewTest` 6/6, `HunkWriterTest` 11/11 (evidence `P10_SUMMARY 2026-12-03T15:39:19Z`). Not yet checked on a device.
  - Undo (this package): after a revert, "Undo revert" restores the backup only if the file still holds the text the revert wrote (`HunkWriter.undo`). If it changed, nothing is written.
  - REV-02 (this package): each line of a hunk in the Changes screen opens a comment dialog (removed lines cannot be commented). Comments show under their line. "Send comments to the chat" puts a structured review (`ReviewComments.format`: file, line, the line's text, the comment; asks the agent to revise) into the chat draft and opens the chat; the user reads it and presses Send. Comments are kept in memory for the screen (`ReviewComments.Store`) and are lost on process death.
  - Not done: range comments (a comment on a span of lines), comments that stay after a process death, and checkpoints (REV-03).
  - Open: the write-back design (decision 4 below). Applying a hunk writes to project files, so it needs a reviewed design.

## Decision: hunk write-back (2026-12-03)

Owner answered "faster and better function" (no option picked). Chosen: **direct write with a conflict check**.
- Accepted hunks are applied to the file in one pass (`client/HunkApply.kt`). Each accepted hunk must match the current file text; if any accepted hunk does not match, nothing is written and the user sees a conflict.
- Rejected and untouched hunks leave the file as it is.
- Owner approved direct writes on 2026-12-03 ("approve_direct"), for this feature only: `client/HunkWriter.kt` checks the path stays inside the project (no `..`, no absolute, no symlink escape), computes the text first, backs up the original (verified) to a folder outside the project, then writes a temp file and renames it. Restore uses the same backup. The rule in `OpenCodeApi.kt` (server owns writes) still holds for every other feature.
- Not chosen: a server revert and re-apply (slower, and it reverts unrelated hunks first).

## Open decisions for the owner

1. Write-back for accepted hunks: apply through the server or directly to project files, and how a rejected hunk is reverted (baseline model in REV-01).

## Rule: transitions (owner, 2026-12-03)

Every UI item added from now on gets a transition: an enter and exit animation for anything that appears, disappears or changes state. Each commit that adds UI must say how its transitions work.

## REV-01 / REV-02 fixes (2026-12-03)

- Keep and Reject are two visible choices per hunk, Keep selected by default. Choosing one animates the chip colour.
- A change with no file name cannot be reverted. The panel says so, the Revert button is disabled, and `HunkWriter` refuses with the reason. Before this, the refusal gave no reason.
- Refusals show the reason ("Not reverted: <reason>. Nothing was written."). Failures show "Could not write the file. It was not changed."
- The hint "Choose Reject on a hunk to revert it." shows when nothing is rejected.
- Revert, Undo, the comment send button, comment rows and messages animate in and out.
- Open question: the agent's edit in the screenshot showed "unnamed file". That change had neither a tool file path nor a `+++` header, so its file name is still unknown. This needs the tool name from the device to fix.
- 2026-12-03 (device report): edit cards showed "unnamed file" because the app read `relativePath`/`filePath` only, and upstream v2.2.5 names the file in `file`. Fixed in `ToolMeta` with a test; `WorkLog` also falls back to the patch's own file header.
- 2026-12-03 (device report): Revert refused any hunk with "\ No newline at end of file". `HunkApply` now understands the marker only where a hunk ends the file and only when it agrees with the file's real ending; otherwise it refuses with a reason. Tests cover the edit from the device report.
- 2026-12-04 (device report): the review state was held only in screen memory, so leaving the Diff screen lost the Reject and the Undo button, and the card looked unreverted while the file was reverted. Fixed: each choice is saved on disk (`HunkReviewStore`, `filesDir/hunk-review`) with the baseline text, and the card reads it back.
- 2026-12-04 (owner): Keep and Reject are one visible choice per hunk and write the file at once; there is no Revert or Undo step. `HunkWriter.toggle` checks that the file still holds what the review last wrote, backs it up, then writes. The baseline is the file as the agent left it, rebuilt on the first Reject and checked against the file.
- Open: a `write` that creates a new file is listed as a change with a "+N -0" card. Owner to confirm what should happen (see the chat for the question).
- 2026-12-04 (owner decision): a created file (a `write` with no file header, or a `/dev/null` header, or a hunk at `-0,0`) is labelled "Created. New files are not reviewed hunk by hunk." and has no Keep/Reject. `HunkReview.isNewFile` is the one check, used by the Diff card and by `HunkWriter.toggle`. This replaces the earlier open question.
- 2026-12-04 (device report, "edit rewrites every line"): the server's patch compares lines including their newline. A file with no final newline showed its first line as removed and re-added once lines were added after it. The model is not at fault: its edit kept line 1 and only added lines. Fixed: the Diff now shows a line diff of the text before and after the edit (`LineReview`, compared by text only). Accepting or rejecting a hunk rebuilds the file from those two texts (`LineReview.Model.compose`). The server's patch is used only when the texts cannot be rebuilt (a new file, a file that no longer matches the edit, or a diff too large to compare, over 2M cells).
- 2026-12-04 (device report, animation): Keep/Reject chips were disabled while a write ran, which animated every chip at once. Chips are no longer disabled; a tap during a write is ignored.
- 2026-12-04 (device report, created files): a created file is its own card (`CreatedFileCard`): name, a Created pill, its line count, and its contents on request. It has no Keep or Reject. The stage summary counts edited files and shows "Created: N" separately.
- Limit: a change that only adds a final newline to a file has no hunk, so it is not reviewable (the card shows the server's patch in that case).

## REV-01 / REV-02 status (2026-12-04, end of session)
- REV-02 CI run `47154658523` on `fe2e6783`: success. Device check of comments and Send still pending.
- REV-01 CI: `e2336b39` failed in the JVM test step (compile error in `LineReviewTest`: `assertNotNull(...)!!` is `Unit`). Fixed in `21dc0484`. Next failure: `HunkWriterTest` no-final-newline case used the wrong file name (`hello.py` against the `notes.txt` fixture). Fixed in `bded4cbd`. CI `47302049775` on `bded4cbd`: success (JVM tests 856, failures 0).
- Local check without Gradle: the Kotlin 2.5 compiler and a JDK 25 were taken from npm (`kotlin-compiler`) and PyPI (`jdk4py`). A JUnit shim and an org.json shim ran `LineReviewTest`, `HunkReviewTest`, `HunkWriterTest`, `HunkApplyTest` and `HunkReviewStoreTest`: 52/52 pass. These shims are not the real libraries, so this is a sanity check; CI is the gate.
- Device checks still owed by the owner, on `bded4cbd`: (1) an edit that adds lines after line 1 shows line 1 as context, not removed; (2) Keep or Reject changes only the tapped hunk; (3) a created file shows the Created card with no Keep or Reject; (4) Reject survives leaving and returning to the screen.
- Still open: Revert on no-newline files (`HunkApply`) is superseded by the line-diff toggle, not device-verified. Mode icon defect (chat glyph fills at `#FF000000`) not fixed.

## REV structure: status log (2026-12-05)

Owner (2026-12-04): asked how Claude Code works, then "fix or upgrade all". Claude Code's model: each proposed edit is
its own unit with its own Accept and Reject per change (see code.claude.com/docs/en/ide-integrations); /diff shows
the changes per turn; /rewind restores files per prompt. This app already keeps one review per tool call, so the
structure stays per call. The "per file per turn" wording I put to the owner is dropped in favour of this.

- **F1 (stale Reject), mitigated.** `HunkApply` finds each hunk by its own text, nearest to its header line. A verified
  `HunkWriter.reverseChain` rebuilds the text before a change, checking each step forwards. The first view of a change
  saves its before-text. Residual: with duplicate lines and a shift above, two valid earlier texts can exist; the
  adversarial local check found 3 wrong results in 2,573 cases (alphabet of 4 lines). Pushed as `5f82e923`, CI green
  (run 47343545154).
- **F2 (comments on disk), done.** `ReviewComments.Store.attach` loads and saves `review-comments.txt` in filesDir.
- **F3 (line numbers), done by label.** The review text says the numbers are those of the edited text shown in the
  review. Numbering against the current file is not done.
- **F4 (clear on send), done.** `ReviewComments.Queued` keeps a queued review's comments until the chat sends a message
  containing that review text. Queued reviews are not persisted; after a process death the worst case is a repeat.
- **F5 (final newline), done.** `LineReview` shows a newline-only change as the last line removed and added again, and
  `Model.compose` decides the final newline by the side each kept line came from. Random check: 20,000 cases, 0 bad.
  The shown patch has no "no newline" markers.
- **Not device-checked.** The Compose changes (`ChangesScreen` send button, `AppRoot` send and onSend, `AppContainer`
  attach) are compiled only in CI.
- **Local evidence.** JUnit shim: 64 cases in the REV set plus 3 in `LineReviewNewlineTest` pass. Balance and phase-9
  checks are run before push.

## REV review display and sandbox comments: status log (2026-12-05)
- **Requested by the owner (2026-12-05):** created-file cards must not open by default and must take comments; hunks are
  offered only for the latest diff of a file; the sandbox file viewer takes comments too.
- **Done.** `WorkLog.latestDiffIds` picks the last change to each file, newest turn first; `ChangesScreen` gives hunks
  only to those rows. Older rows show their patch with a note. `CreatedFileCard` is closed by default, and each line of
  its contents takes a comment (shared `ReviewCommentDialog`), sent with the same Send as the hunks.
- **Done.** `FileViewer` shows the source line by line (`SourceLines`); a tap on a line opens the comment box, and the
  comments are sent to the chat with `ReviewComments.formatFiles` (header: "Review of files in the sandbox"). Keyed
  `sandbox:<path>`, so they persist like the review comments.
- **Caveat.** A sandbox comment's line numbers are those of the file as it was when the viewer opened it. If the agent
  changes the file afterwards, the comment can point at a different line. Not fixed.
- **Local evidence.** `latestDiffIds` and `formatFiles` compiled and checked with Kotlin 2.5.0 (10/10 cases). Balance
  gate, phase-9, phase-10 and ui-lists gates clean. The Compose changes (`ChangesScreen`, `FilesScreen`, `AppRoot`) are
  compiled only in CI and are not device-checked.

## Owner decisions and REV-03 timeline: status log (2026-12-05, second round)
- **Owner choices (2026-12-05):** permission option A (one "edit files" permission, the proposed change is shown in
  the ask before it is approved; no separate "write files" permission); audit F6, F7 and F8 all option (a); the
  Keep and Reject buttons must work on earlier diffs (they were removed in the earlier version because taps did nothing);
  a vertical timeline beside the diff to go back to any point; Bash edits in the Diff.
- **Keep and Reject on earlier diffs.** Cause of "nothing happens": `HunkWriter.toggle` required the file to equal the
  text right after that change, so any later edit to the same file made every tap a conflict, and Keep on a kept hunk
  wrote nothing silently. Now the text after a change is rebuilt by undoing the later edits to that file
  (`WorkLog.laterPatches`, `HunkWriter.reviewStateOf(..., laterPatches)`), and a hunk is written by its changed lines
  alone (`HunkReview.changesOnly`), so later edits stay. A conflict or a no-op says why. Not device-verified.
- **F6 and F7.** Comments are placed again on their line's text when the review is sent (`ReviewAnchors.relocate`,
  `OpenCodeRepository.prepareReview`). A moved line gets its new number; a line that is gone keeps the comment with a
  "(this line is no longer in the file)" mark. A note at the top of the review says what moved.
- **F8.** Earlier diffs keep Keep and Reject (see above).
- **REV-03 (turn-level timeline).** `WorkLog.checkpoints` lists every prompt, newest first. `ChangesScreen` draws them
  with a rail; a node asks for confirmation, then `OpenCodeRepository.revertToTurn` stages upstream's revert to that
  prompt (`POST /api/session/:id/revert/stage`). Return to the latest state uses `DELETE /api/session/:id/revert`.
  (The phone-side file restore described here at first was removed on 2026-12-09; see the last section.)
- **F10 (Bash edits).** A prompt that ran a shell command has its server diff fetched once it is complete
  (`GET /api/session/:id/diff?from=<user message>&context=3`, `OpenCodeRepository.refreshTurnDiffs`). A file no edit
  tool reported is added to that prompt's last stage as a `bash` row. Limits: a file changed by both a shell command and
  an edit tool shows only the edit tool's diff; the server diff covers the whole prompt, not one step.
- **Still open.** F9 (`ReviewComments.Queued` is not persisted; Send after a restart may not clear the comments).
- **Local evidence.** Balance gate 288 files, 0 findings; phase-9 and phase-10 static checks rc=0, zero FAIL; ui-lists
  and ui-strings clean. `HunkWriter`, `HunkReview.changesOnly`, `ReviewAnchors` and `ReviewComments.formatFor` compiled
  with Kotlin 2.5.0 and checked with a 20-case program (all pass). The new `HunkWriterTest` case and `ReviewAnchorsTest`
  run in CI only. Compose, Android and repository code compile only in CI.
- **Follow-up (2026-12-05).** `WorkLog.latestDiffIds` and `LatestDiffTest` removed (the latest-only rule is gone).
  New tests, CI-only: `WorkLogServerDiffTest` (Bash rows, no double-count with an edit tool, `laterPatches`,
  `checkpoints`) and `HunkReviewChangesOnlyTest`. The `changesOnly` and writer cases were re-run locally (Kotlin 2.5.0,
  all pass). A misplaced KDoc above `permissionProposedPatch` was moved.
- **Open for the owner.** The REV-03 timeline (rail, restore confirmation, "return to the latest state") was pushed
  before its design was confirmed. It stays on the working branch and is not merged until the owner confirms it.
- **Open.** F9 (`ReviewComments.Queued` persistence) is not started; the owner has not asked for it.
- **CI `47471014723` (`3d0bfca2`) failed in the Phase 10 pipeline.** The evidence committed by that run shows the cause: one JVM unit test,
  `HunkWriterTest` "a file with no final newline ... restores the one line" (Gradle: 883 tests, 1 failed). Compile succeeded.
  Cause: my new write path (applying the hunk by its context) did not know the "no newline at end of file" marker, which
  `LineReview` does not model. Fix: the whole text is again composed from the saved choices when the file still matches them
  (as before the later-edit support); the context-based apply runs only after a later edit changed the file, and tries the
  full hunk first, then the changed lines alone. `HunkReview.changesOnly` also keeps the marker after the last changed
  line. Verified locally: the shim-run of the pure client unit tests (75 of 75, including all 22 `HunkWriterTest`).

## REV-03 timeline: owner confirmation (2026-12-05)
- **Owner decision:** the timeline design is confirmed, with trim. Going back restores the files to before a prompt (after a
  confirmation). "Trim the chat" also commits upstream's staged revert (`POST /api/session/:id/revert/commit`), which removes the
  later prompts from the session. Without trim, the later prompts stay greyed out as "Undone" until the next message.
- **Settings.** A settings button at the top right of the Changes (diff) page opens the timeline settings: "Remove later prompts
  when going back" (a switch). Stored on the device (`client/TimelineSettings.kt`, preferences file `changes_timeline`).
- **First-use notice.** The first time the timeline is shown, a notice on the page asks "Trim the chat" or "Keep the chat". The
  answer is saved as the setting, and the notice is not shown again.
- **Not verified on a device.** Both trim and the notice are compiled only in CI. Trim has not been run against a live server.

## Owner round (2026-12-06): timeline bug, trim on the page, F9
- **Bug fixed: restoring to an early prompt removed every diff.** The chat hides the messages from the restore point on
  (2026-12-03 rule), and the timeline was built from that same hidden view. The repository now keeps the hidden tail per
  session (`OpenCodeRepository.visibleMessages`) and `timelineView` shows it on the timeline, so the undone prompts stay
  there, greyed out as "Undone", with their diffs. The stream-repair path now hides the tail too (before, it showed the
  restored prompts again). The chat itself is unchanged.
- **Undone diffs cannot be kept or rejected** (their change is not applied to the files now). Their diffs still show.
- **Trim on the page.** The Trim chat switch is on the Changes page, above the timeline, with a small circled "?" beside its
  name that opens a short explanation. It is no longer in the settings. The first-use notice is removed.
- **Settings** keep the top-right button and the dialog, which says there are no options yet. Further options go there.
- **Swipe.** On a prompt's header, a swipe to the left past 72 dp asks the same restore question as the circle.
- **F9 fixed.** `ReviewComments.Queued` is saved to `filesDir/review-comments/review-queued.txt`, loaded at startup next to the
  comment store, and written on every add and on every sent match. Local test `ReviewQueuedPersistenceTest` (3 cases) passes in
  the shim run (78 of 78 pure client tests).
- **Not verified:** the Compose changes, the timeline, the swipe and the trim switch compile in CI only. Nothing has run on a
  device or against a live server.

## Owner round (2026-12-06, circles): keep the diff, one undo-all
- **Owner decision.** Every prompt's circle keeps that prompt's own changes and undoes only the prompts after it. Going
  back to the newest prompt returns to the latest state. A single extra circle sits at the bottom of the oldest prompt and
  undoes every prompt (back to before the first prompt).
- **Why the old circle removed the diff.** Upstream `revert/stage` undoes the replies after the chosen user message, and that
  includes the chosen prompt's own reply. `revert/commit` deletes the messages from the revert point on, so with trim on the
  tapped prompt was deleted too. The app now passes the NEWER prompt as the restore point; the restore marker is that prompt,
  the prompt just older than it is the current point, and the marker and newer prompts show as Undone.
- **Swipe.** The block follows the finger, reveals a Restore strip, and springs back on release. Past 72 dp, letting go asks the
  same question as the circle.
- **Not verified.** The file-restore symptom from the 2026-12-06 report (the file was not restored) is not explained by the
  code read here. Upstream `snapshot.restore` removes a file that did not exist at the restore point. Re-test on a device
  with a file created by the first prompt.
- **Not verified on device.** Compose layout, the swipe transition, the bottom circle, and the trim behavior against a live
  server. No Kotlin compiler is available in this sandbox, so the Kotlin is checked only by the repository gates and CI.

## REV-03 rewrite (2026-12-09): server routes only
- **Cause of the "stuck" state.** The app cleared a staged revert with `POST /api/session/:id/revert/clear`. The pinned
  engine's protocol defines the clear as `DELETE /api/session/:id/revert` (the same in v2.2.5 and v2.4.5). Every clear got
  a 404, so the staged revert stayed, and each later restore (which clears first) failed too. The 2026-12-07 change to POST
  was wrong and is reverted here.
- **Removed.** The phone-side file restore (`TurnRestore`, its records, and `turn-restores` storage). The server restores
  the files from its own snapshots; the phone does not write files for REV-03. Leftover `filesDir/turn-restores` files
  from earlier builds are ignored and can be deleted.
- **Now.** Restore: `POST /api/session/:id/revert/stage` with no `files` field (the server default restores files). Return
  to latest: `DELETE /api/session/:id/revert`. Trim: `POST .../revert/commit`. Restore and return both wait while the
  agent runs and say so. They share one lock, so two of them never overlap.
- **Not built.** Named checkpoints (no server route). Fork before a prompt exists on the server (`POST .../fork`,
  `before`) and is not exposed in the app yet.
- **Not verified on a device.** Tests: the HTTP test now pins `DELETE /api/session/ses_1/revert`. Compile and CI only.

## Owner round (2026-12-09): trim prompts, no question when moving, restore notice
- **"Trim chat" is now "Trim prompts".** With it on, going back removes the later prompts from the session, so they leave
  the Diff page too (`POST .../revert/commit`). With it off, the chat still hides the later prompts, and they stay in the
  Diff page greyed out as Undone. The old label was wrong about the chat.
- **The question is asked only with trim prompts on.** Going back from a prompt's circle or swipe is otherwise immediate,
  since it can be undone by moving again.
- **"Files do not change" (owner, 2026-12-09).** The server saves file snapshots only for a project that is a git
  repository, and a capture that fails is logged on the server and not returned. Then `revert/stage` answers with no
  `snapshot`, and no file is restored, while the chat still moves. The app now reads the answer and says which case it
  is: no snapshot, nothing changed after the prompt, or how many files were restored (`client/RevertOutcome.kt`, test
  `RevertOutcomeTest`). The cause on the device is not confirmed; the notice shows it on the next test. Not device-verified.

## Owner round (2026-12-09, second): no notice, return button still there
- **No notice appeared.** The restore and return results were set in the app state, but the Changes page never drew
  them, and neither did its errors. The page now shows the notice and the error in a line above the timeline
  (`changes_timeline_notice`, `changes_timeline_error`).
- **Return to latest.** The button stays while the session has a revert marker. Return now clears the marker as soon as the
  server answers (the server's answer is 204), so the button goes away without waiting for the next list refresh. A return
  that is blocked (the agent is running) or fails now says so on the page. Cause on the device not yet confirmed.
- **CI (2026-12-09).** Run `48085755890` on `348c7c37` failed once in `phase10-release` (the Gradle step; the log was not
  retrievable). A rerun of the same commit passed (run `48085755890`, attempt 2). The failure was not reproduced. The
  `unrevert` call is `DELETE /api/session/:id/revert`, covered by `OpenCodeApiHttpTest`.
- **Next device check.** Go back once with a file changed after the prompt, and read the notice line. "restored N file(s)"
  means the server restored. "files not restored: the server saved no file snapshot" means the server did not capture a
  snapshot for that project; that is the cause to chase on the server side (the `git` capture is best-effort).

## Owner round (2026-12-09, third): snapshot diagnosis, return button removed
- **Return button removed.** The header no longer has "Return to the latest state". The newest prompt's circle does the same
  thing (it calls the return), so the separate button had no duty of its own. The restore notice still shows above the
  timeline. The string `changes_timeline_latest` is removed.
- **The notice now says why no file was restored.** When the server's answer has no snapshot, the app asks two things:
  1. `GET /api/project`: is the project's `canonical` folder present, and does it carry `vcs`? No `vcs` means the server does
     not see git ("the server does not see this project as a git repository").
  2. `GET /api/session/:id/message` (read raw): did the turns after that prompt record `snapshot.start`? If none did, the
     notice says "the server recorded no file snapshot for the prompts after this one".
  If a read fails or the project is not in the list, the notice keeps the general text. Nothing is guessed.
  (`client/RevertOutcome.kt`, `OpenCodeApi.turnSnapshots/projects`, `RevertOutcomeTest`, `OpenCodeApiHttpTest`.)
- **Edit tool is not the cause.** A snapshot is taken for the whole project at the start and end of each turn, whatever the
  tool, so bash and edit changes are both covered when a snapshot exists.
- **Not done.** No device gate yet that restores a file and checks it changed. The next device test is the notice text.

## Owner round (2026-12-09, fourth): the device's own git is asked (the server's reason)
- **Owner's device report:** the restore notice said "the server does not see this project as a git repository". The server
  lists the project (its folder is known) but gives it no `vcs`.
- **Why the server drops git (upstream v2.4.5).** Its discovery runs `git rev-parse --git-dir --git-common-dir
  --show-toplevel` in the folder. Its `run` helper turns any failure into an empty answer, so a git refusal (for example
  "dubious ownership", a permission error on the storage, or a git that does not run) leaves the project with no `vcs`, and
  no log line says why. Projects live on shared storage by default (`Documents/OpenCode`), which is the likeliest place
  for such a refusal, but this is not yet confirmed on the device.
- **What the app does now.** `runtime/GitProbe.kt` runs the bundled git with the same arguments, in the same folder, as the
  app's own user, and reports: whether `.git` exists, git's exit code, and git's first message line. That line is added
  to the NOT_GIT restore notice as "(on the device: ...)". Wiring: `AppContainer` passes the probe to `OpenCodeRepository`.
- **How to read it.** ".git folder missing" means the JGit init did not leave a repo. "git exit 128: ..." gives git's own
  reason. "git reads the repository (exit 0)" with the server still saying "not git" means the server's project record is
  stale, which is a server-side cache problem.
- **Not verified on a device.** Compile and CI only. Tests: `GitProbeTest` (wording), `RevertOutcomeTest` (notice).

## Owner round (2026-12-09, fifth): the cause, and the fix chosen
- **Cause confirmed on the device.** The restore notice, with the device's git added (GitProbe), read: "git exit 128: fatal:
  detected dubious ownership in repository at '/storage/emulated/0/OpenCode/opencode/mobile-27'". Git refuses a repository
  whose folder owner is not the running user, and shared storage reports another owner. Without the repository the
  server never saves a snapshot, so restore cannot change files. The server's own git is the same binary and user, so it
  is refused the same way (its "not git" answer is the same refusal).
- **Fix chosen by the owner: trust the project folders by name.** `RuntimeEnv.gitTrustEnv` adds one `safe.directory` entry
  per project folder (as it is and as its real path) as command-line git config (`GIT_CONFIG_COUNT`, git 2.31 or later;
  the bundled git is 2.48.1). `RuntimeManager` passes the project list when it starts the server. Only those folders are
  trusted, and only by the server's git.
- **Trade-off, accepted.** A project folder created after the server started is trusted from the next server start.
- **Not done.** The server's project path is `/storage/emulated/0/OpenCode/opencode/<project>`, while the docs say
  `Documents/OpenCode/<project>`. The trust list follows the path the server uses, but the docs should be reconciled.
- **Not verified on a device.** Compile and CI only. Test: `RuntimeEnvTest.gitTrustListsEachProjectFolderOnce`.

## Owner round (2026-12-09, sixth): REV-03 parity, and sending from a restored prompt
- **Restore works on the device** (owner, 2026-12-09: "yes file restored"). Return to latest, repeated restores and trim
  still need a device run.
- **Sending a new prompt from a restored point.** OpenCode (server v2.4.5): the staged revert is committed before the new
  prompt is admitted. The later messages are deleted, the marker is cleared, and the files stay where the restore left
  them. The app drops the undone prompts from the Diff once the marker is gone. Claude Code (checkpointing docs): rewound
  messages stay only until the next prompt, which saves the rewound conversation together with it, and the restored
  files stay. Both drop the later conversation and keep the files. The Claude docs do not say whether undone prompts
  leave the rewind menu; that is not confirmed.
- **Fork before a prompt (REV-03 gap closed in the code).** `OpenCodeApi.forkSession` (`POST /api/session/:id/fork`,
  `before`), `OpenCodeRepository.forkBefore` (opens the child session; refused while a turn runs). Tests:
  `forkSendsTheBoundaryAndReturnsTheChildSession`. **No control is on the screen yet.** Where it goes (a menu, a long
  press, or a line under the prompt) is the owner's decision, since it is a visible UI change.
- **Parity status:** see `DESKTOP-PARITY.md` section 1.2. Named checkpoints stay out of scope (no server route).
- **Fork: files stay as they are (owner approved option 1, 2026-12-09).** A fork copies the chat before the prompt. It does
  not restore files: the server cannot restore files on a fork from its own data, and staging the original first would
  change the original and risk overwriting the fork's files. The notice says so. Menu placement: on each prompt's ⋮ menu.
- **Additional options (owner, this round).** Parity first, with server features only. Every option we add beyond the server
  goes into `ADDITIONAL-OPTIONS-REPORT.md`, built or deferred. The restore guard (option 1 there) is built: a restore
  or back to latest asks first when another chat in the same folder changed the files it would overwrite.

## Round 2026-12-12: notices as bubbles, colours, one error manager, REV-02/REV-03 audit

**Owner asks:** every notice as a bubble from the right; it leaves to the right after 3 s, or when the user drags it to the
right; colours (green done, yellow working, red failed); one error manager that keeps the full error out of the UI; audit
REV-02 and REV-03 for bugs; transitions where actions were jumpy.

**Built (not device-verified; CI compiles it):**
- **Notice bubbles** (`ui/notice/NoticeBubbles.kt`, placed over every page from `AppRoot`). A queue of up to 3. Slides in from
  the right, leaves to the right after 3 s (6 s for errors), or sooner by a drag to the right (past 64 dp). A drag to the left
  does nothing. A yellow progress bubble shows while a restore, a return to latest or a fork runs.
- **Colours** (`NoticeTone`): SUCCESS green, PROGRESS yellow (`goldBright`), ERROR red, INFO grey. Set per notice in the repository.
- **Every notice goes through the counter** (`noticeSeq`), so the same text twice still shows. The Changes page no longer shows
  its own notice and error lines; they are bubbles now.
- **Error manager** (`client/ErrorManager.kt`). `fail()` logs the full scrubbed text under a reference (`err_xxxxxxxx`) and the
  screen gets one short line, for example "Restore did not finish. The agent failed on the server. Try again. (ref err_…)".
  Tests in `ErrorManagerTest.kt`.
- **Transitions:** the bubble animations; the restored-point label fades in on the timeline.

**Audit of REV-02 (review comments):** the findings in `docs/progress/REV-AUDIT-2026-12-04.md` still stand, none fixed in this round.
F1 (high): Reject of an earlier change fails after a later edit above it. F2 (owner decision): comments are lost on process death.
F3 (medium): a comment's line number can differ from the file after a Reject or a later edit. F4 (low): Send clears the comments
before the message is sent. F5 (low): a change that only adds or removes the final newline has no hunk.

**Audit of REV-03 (checkpoints), found while reading the code this round:**
- R1 (fixed): when the restored prompt is not in the list (trimmed away, or a fork), the newest prompt was marked "current".
  Now no prompt is marked current in that case.
- R2 (fixed): two overlapping restores/returns/forks cleared the yellow progress when the first one finished. Now counted.
- R3 (open, owner decision): after a fork, the child's undo reads snapshots the new project does not have (known gap, in the notice).
- R4 (open, minor): a restore of a prompt that was already trimmed away is not checked against the list before the call.

**Not done:** transitions for the rest of the chat screen. The owner should name the jumpy actions (screen and tap) for the next round.
