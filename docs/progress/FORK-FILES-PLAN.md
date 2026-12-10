# Fork files plan: make a fork carry the files of its prompt

**Problem (owner, device test):** a fork copies the chat before the chosen prompt, but not the files. The fork's
timeline says "Prompt 1", while the files on disk are the latest ones. Restoring inside the fork then goes back only to
the state before the fork's own new prompt. So the fork is of little use for file work.

**Goal:** a fork starts with the files as they were at the chosen prompt, and its own changes never touch the original
chat's files.

**Non-goals (this plan):** named checkpoints; changing how the original chat restores (already works on device).

## Facts this plan rests on (source: upstream v2.4.5, `891bb1ba`)

**Server version (corrected 2026-12-09):** the app pins OpenCode v2.4.5 (`891bb1ba`, `versions.lock`). That source has the
worktree routes and the session move route listed below. An earlier note said the pinned server lacked them; that was
wrong, because it looked at the old 1.18.23 tree. Which server the phone runs is still unconfirmed (see the last bullet).

- A fork keeps the parent's folder: `projectFork` sets `directory: parent.directory`. The fork route takes `before`.
- A staged revert on message M restores the files that assistant replies after M changed, each to its earliest
  `snapshot.start` (`revert.ts` `plan`). Back to latest (`clear`) restores those files to the snapshot taken when the
  revert was staged.
- A fork can't restore files on its own: it has no replies after the chosen prompt, so a revert on it restores nothing.
- Routes that exist: `POST /api/worktree` (creates a local worktree with the project's strategy, then runs the project's
  setup script), `POST /api/session/:id/move` (move a session to another project directory). Worktrees default to
  `<global data>/worktree/<project id prefix>`.
- Open: a worktree starts from git HEAD. Whether it carries the parent's uncommitted files is not verified, and the
  files this app works with are usually uncommitted.
- Open: which server the phone runs. `versions.lock` pins 1.18.23, whose fork route takes `messageID` (not `before`).
  The app sends `before`. The device fork behaviour matches v2.4.5, so this must be confirmed on the phone.

## Options

| Option | How | Server support | Verdict |
|---|---|---|---|
| A. Worktree fork (recommended) | Stage a revert on the original at the prompt, copy its pre-prompt files into a new worktree, unstage the original, fork the original, move the fork into the worktree | worktree create, session move, revert, fork | Build after the Phase 0 spike |
| B. Folder-copy fork | Same as A, but copy the whole folder (with `.git`) instead of a worktree | revert, fork, session move | Fallback if worktrees fail on the phone; costs disk |
| C. Keep as is, document | Fork copies chat only | fork | Current state; not enough for file work |
| D. Fork restores files in place | Stage revert on the original, fork, leave the original restored | revert, fork | Rejected: changes the original; the original's back to latest can overwrite the fork |

## Plan

**Phase 0 — device spike (gate; no app feature yet).** Script: `phase4/scripts/device/gate-16-fork-files-spike.js`.
It first probes which routes the device server has. Exit 3 (`AUTH_REQUIRED`) means the server wants its password: set
`OPENCODE_SERVER_PASSWORD` first. Exit 2 (`ROUTES_MISSING`) means a route answered 404; only a 404 counts as missing. Run with a test project on the phone:
1. Create a worktree from the app's server; note where it lands and whether the setup script ran.
2. Check whether the worktree carries uncommitted files of the project.
3. Move a fork (made before a prompt) into the worktree; check its history is kept and its next prompt edits the worktree
   file, not the original's.
4. Restore inside the moved fork; check only the worktree files change.
5. Check the original's files are unchanged by all of the above.
6. Remove the worktree; check the folder is gone.
Gate: steps 1–6 pass. If step 2 fails, use option B for the pre-prompt files. If move or restore fails, stop and keep C.

**Phase 1 — decisions (owner).**
- How the pre-prompt files get into the worktree: copy from the staged state, or restore from the snapshot.
- Where worktrees live, and whether they show in the project list.
- A fork whose move fails: delete it, or keep it in the original folder with a notice.
- Cleanup: deleting a fork removes its worktree.

**Phase 2 — build the orchestration (repository).** Steps for "fork before prompt P":
1. Refuse while the agent runs (already).
2. Stage a revert on the original at P (files go to before P).
3. Create the worktree; copy the pre-P files into it.
4. Back to latest on the original (its files return to latest).
5. Fork the original before P.
6. Move the fork into the worktree.
7. Select the fork and say "forked before this prompt; its files are the files before this prompt".
Rollback: any failure after step 2 unstages the original, and removes the worktree and any fork made. The original's
files are always put back.
Testing seam: the API calls go behind a small interface, so JVM tests can fail each step.

**Phase 3 — tests.** JVM: success path; failure at each step, checking the rollback. Static checks. CI.

**Phase 4 — device acceptance.** Repeat the owner's test: fork before prompt 2 in a project with files at 3 prompts.
Expect the fork's file to match prompt 1's end state; edits in the fork don't change the original's files; restore
in the fork changes only the fork's worktree; restore and back to latest in the original still work.

**Phase 5 — lifecycle.** Deleting a fork removes its worktree; a worktree left behind is listed in the additional options report.

## Risks

- Worktrees and the bundled git: git 2.48.1 supports worktrees, but this has to be run on the phone (Phase 0).
- Snapshot storage: the snapshots must be readable from the worktree. Verify in Phase 0 step 3–4.
- Setup script on worktree create may do work or have side effects. Check it in Phase 0 step 1.
- Large projects: a folder copy (option B) can fill the device. Prefer the worktree.
- Two sessions in one folder remain possible for the original; the restore guard covers that case.

## Status (2026-12-09)

- Phase 0 (device spike): **not run on the device.** The CI attempts failed before gate-16: run 48337118731 and retry 48340001794 stopped at the emulator boot. The x86_64 emulator gates are retired (`docs/progress/v2-full-migration-plan.md`, 2026-11-16). The owner chose to skip the spike (option 2) and to proceed on the source facts. The temporary spike workflow, its trigger file and the `P4_FORK_SPIKE` block were removed. `gate-16-fork-files-spike.js` stays for a future device run.
- Layout (owner, 2026-12-09): **option A, worktree fork.**
- Phase 1 decisions (owner, 2026-12-09): pre-prompt files by **copy** from the staged original (the server can't restore a snapshot into another folder, so the owner approved copy in its place); worktrees in the server's app-data folder, hidden from the project list; a failed move keeps the fork in the original folder with a notice; deleting a fork removes its worktree.
- Phase 2 (built, `ForkFiles.kt`, `OpenCodeApi.createWorktree/removeWorktree/moveSession`): the six steps, with rollback before the move. A worktree that cannot be made stops the fork with a notice; no chat-only fallback was chosen.
- Phase 3 (JVM tests, `ForkFilesTest.kt`): success, failure at each step, the failed-move case, and a failed back to latest. Compiled and run in CI only (no JDK in the development sandbox).
- Device test (owner, 2026-12-09, mobile-30): the fork was not made. The server answered `fatal: invalid reference: HEAD`: the project had no commit, and a worktree starts from HEAD. Owner decision (2026-12-09): make an initial commit in the project. Before a fork, if the project's git has no commit, the app commits the project's files as they are now (`git add -A`, which honours .gitignore, then one `--allow-empty` commit; the app's own identity is used only if git has none). It never pushes or changes branches. The commit stays even if the fork later fails, and the notice says no fork was kept. Code: `runtime/GitFirstCommit.kt`, step 0 in `ForkFiles.kt`. Not device-verified yet.
- Device test 2 (owner, 2026-12-10, mobile-30): the fork failed at the worktree step ("its worktree could not be made"), after the first-commit step had passed. The raw server error is in the device log under tag `OpenCode/fork`; it is not yet read.
- Device test 3 (owner, 2026-12-10, mobile-29): the first commit worked (git has HEAD). The server's worktree route failed with `Command failed: git worktree add --detach -- <app data>/xdg/data/opencode/worktree/56f8ec/playful-island HEAD: Unknown: ChildProcess.exitCode`. The server hides git's own text. Owner (2026-12-10, "go carefully"): the app now makes the worktree itself with the device git (`GitFirstCommit.addWorktree`, the same folder the server uses) and keeps git's full output in Diagnostics. Removal uses `git worktree remove --force` and `prune`. The server's session move needs only the folder to exist and resolve to the project, so no server record is needed. Not device-verified yet.
- Device test 4 (owner, 2026-12-10): `git worktree add` failed with exit 139 (git crashed, SIGSEGV) during the checkout ("Preparing worktree (detached HEAD bb77aac)"). Owner decided (2026-12-10, after a worktree-vs-copy question): a fork is a **new project**, not a worktree. Choices recorded: folder next to the original in the project root, named `<original>-fork` (a numbered name if taken, through the project store); files copied from the restored state at the prompt (step 1 restores them from the server's snapshots, then the copy reads them), not from the files as they are now; the new folder gets its own first commit so the server can name it; the fork is then moved into the new folder. The original no longer gets an initial commit (it was only needed for the worktree). A failure before the move removes the new folder (only a folder directly in the project root, made by this fork). Not device-verified. Open: whether the server needs a restart to see a new folder (the app restarts it for new projects when idle; the fork does not restart it, so the move may fail, and the notice says so).
- Restore root cause (2026-12-10, owner confirmed: restore worked before the fork builds, fails in every build since, including plain Restore): the server derives a project's ID from its root commit. Earlier fork builds made the app's first commit in the original folder, so the ID changed, and snapshots of older prompts were no longer found (HTTP 500 on `revert/stage`). Owner: "fix restore like past". Fix: `runtime/GitHistoryRepair.kt` removes only that app-made commit (single commit, no parent, app message, only ref), after copying `.git` to `files/git-repair/`. Forks (`-fork`) are skipped. Runs once per project at app start. Not device-verified yet.
- Owner (2026-12-10): the restore confirmation button reads "Go anyway" (it was "Go back anyway"), because the owner restores to a new checkpoint. Back to latest no longer asks for confirmation (it only exists after a restore without trim).
- Not done: Phase 4 (device acceptance) and Phase 5 (deleting a fork removes its worktree; the UI delete path still needs wiring).

## Decisions needed from the owner

1. Device acceptance (Phase 4) is the owner's test after the build.
