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
- Device test 2 (owner, 2026-12-10, mobile-30): the fork failed at the worktree step ("its worktree could not be made"), after the first-commit step had passed. The raw server error is in the device log under tag `OpenCode/fork`; it is not yet read.
- Owner (2026-12-10): the restore confirmation button reads "Go anyway" (it was "Go back anyway"), because the owner restores to a new checkpoint. Back to latest no longer asks for confirmation (it only exists after a restore without trim).
- Device test (owner, 2026-12-09, mobile-30): the fork was not made. The server answered `fatal: invalid reference: HEAD`: the project has no commit yet, and a worktree starts from HEAD. Open decision: what a fork does in a project with no commit (chat-only fork with a notice, a folder copy, or ask the owner to make a first commit). Until decided, the fork stops with the short notice from `ForkFailureText`.
- Not done: Phase 4 (device acceptance) and Phase 5 (deleting a fork removes its worktree; the UI delete path still needs wiring).

## Decisions needed from the owner

1. Answer the four Phase 1 decisions above before Phase 2 is built.

## 2026-12-10 (evening): undo of the fork-files work (owner: "undo change that damaged")

- Owner screenshot `Screenshot_20261210-202024.png` (mobile-31, after build `25054985`): plain Restore still fails, `revert failed: HTTP 500 on POST .../revert/stage`, `UnknownError`, ref `err_5071af04`. The owner said the fork did not fix it and the fork changes damaged manual restore.
- Finding: the plain Restore request (`api.revert`) is the same as before the fork work (`cb9624e8`); the only app-side difference is what the fork flow did to project folders (a commit in the original, worktree records in its git) and the startup repair. Restore cannot be fixed by the repair alone, so the fork-flow commits are undone instead.
- Undone, as new commits (history kept, nothing force-pushed), newest first: `25054985` (startup repair), `07dad9b5` (fork as a new folder), `88634ac5` (device-git worktree), `4a7eb095` (first commit in the original before a fork), `8341c604` (server worktree and move fork files; `ForkFiles.kt` and its test removed).
- The fork is the owner-approved option 1 again: copies the chat before the prompt, no file or git change, notice says files were not rolled back.
- Kept: the restore guard and its label (`2069dc9d`, `1edbbde8`, `5dee43e8`), the diagnostics routing (`cff72a02`), the checkpoint and trim changes, and `cb9624e8` (the safe.directory trust).
- Not undone by code: any project folder that already has the app's first commit, and any `.git` backup the repair made under app storage (`files/git-repair/`). Those need the owner's decision; see the device check in the notes.
- Not device-verified. Compiled in CI only.

## 2026-12-11: new projects, and the fork options that do not touch plain restore

- Owner: plain Restore works in old projects, fails in a new one (mobile-31). Upstream `snapshot.ts` (pinned): the snapshot repository is found by `git.repo.discover`; if git refuses the folder, restore fails. The server's git trust list is built at server start (`RuntimeManager`), so a folder created while the server runs is not trusted until the next start.
- Change (`GitTrust.kt`, `ProjectStore.ensureGitRepo`): each project folder, as it is and as its real path, is added to `safe.directory` in the server's own `$HOME/.gitconfig`. git reads that file on every command, so a new project works at once, with no server restart. Still only project folders, by name. Not device-verified.
- Restore code is unchanged by this. Plain Restore still calls only `revert/stage` (and `revert/commit`, `DELETE revert`) as before.

### Fork options (none of them changes plain restore)
1. **Chat-only fork** (current, owner-approved option 1). Copies the chat before the prompt; files stay as they are now. No file or git change. Undo in the fork works (same project).
2. **Read-only extraction into the new folder.** Take the snapshot tree of the prompt's first reply (`turnSnapshots`), read it with the device git through a temporary index (`GIT_INDEX_FILE`), write the files into `<name>-fork`. The server's snapshot repository and the original folder are only read. Gap: undo inside the fork would need the snapshot objects in the new project's snapshot repository, which the server creates under the new project's ID. Without that, undo in the fork fails the same way (HTTP 500). Needs the server's snapshot-directory layout.
3. **Snapshot-copy plus move.** Option 2, plus copy the snapshot objects into the new project's snapshot repository so the fork can undo. Depends on the server's layout (project ID hash, `Hash.fast` of the worktree) and is fragile across server versions.
4. **Revert the original, copy, then un-revert** (the earlier design). Touches the original's revert state at the moment the fork runs; if the un-revert fails the original stays staged. It is the route that failed on the device.
5. **Reconstruct from the diff route** (`GET /api/session/:id/diff?from=P`). Reverse the later prompts' diffs on a copy of the current files. Depends on the diff's content, not the snapshot; fragile for binary files and renames.

Recommendation: option 2 without undo in the fork (the fork's undo is off, and the notice says so), or option 1 if the owner wants no file work. Option 3 only after the owner accepts the layout risk.

### 2026-12-11: option 2 built (owner: "start with option 2")
- Owner report: plain Restore works in NEW projects after `665131da`; it still fails in OLD projects.
- Fork option 2, as built: `ForkFiles.kt` (`ForkFilesFlow.forkBefore`): (1) the files before the prompt = the snapshot the server saved when the earliest reply to the prompt began (`stateBefore`); (2) find the snapshot repository that holds that tree (`SnapshotReader.findRepo`, searched across `<data>/opencode/snapshot/*/*`); (3) make `<name>-fork` next to the original (`ProjectStore.makeFolder`, which does not change the active project); (4) write the files (`SnapshotReader.extract`: `read-tree` and `checkout-index` with a temporary index); (5) fork the chat before the prompt (`POST /api/session/:id/fork`); (6) move the fork (`POST /api/session/:id/move`). A failure before the move removes the new folder and keeps no fork. A failed move keeps the fork in the original folder with a notice.
- Why it does not change plain restore: it never calls `revert`, `revert/stage`, `revert/commit` or `DELETE revert`. It only reads `GET .../message`, the snapshot store (with a temporary index, so the server's index is not written), and creates the fork and the new folder. The original folder is not written.
- Known gaps: (a) undo inside the fork reads snapshots the fork's project does not have, so it fails (the notice says undo is not available in the fork); (b) files git ignores are not in the snapshot, so they are not in the fork; (c) the move route is not yet verified on a device.
- Old projects: still broken per the owner. Not explained yet. Cause candidates: a commit the app made in the folder during an earlier fork attempt (the repair that targeted that was undone), or a stale server state. Needs the owner's answer about which projects are old and whether fork attempts ran in them.
- Not device-verified. CI compiles and runs `ForkFilesTest` and `SnapshotReaderTest` (host git).

### 2026-12-11 (later): device report of fork option 2 (mobile-32)
- Owner: plain Restore is healthy now. The fork's notice appeared ("Forked before this prompt into project mobile-32-fork-4") but the owner saw no new project in the projects list and no file restored. The folder suffix `-4` means `mobile-32-fork`, `-2` and `-3` already existed (leftovers of earlier attempts; empty or not, not checked).
- Change: a fork is reported as made only when (a) the folder holds exactly as many files as the snapshot tree (`ls-tree -r`), and (b) the server itself names the new folder for the forked chat (`GET /api/session/:id` directory). Otherwise the folder is removed (a) or the fork stays in the original folder with a notice (b). The notice gives the file count, and the runtime log (Settings > Diagnostics, tag `fork`) gets a line per fork.
- A file count of 0 is valid: a fork before the first prompt has no files to write. The owner should compare the prompt number with the count.
- The projects list reloads when the Projects page opens; it is not refreshed by the fork itself.
- Not device-verified.

### 2026-12-12: why the fork showed a notice but no project (owner, screenshot `Screenshot_20261211-054906.png`)
- The Diff header still read `mobile-32` and the chat was the ORIGINAL chat, while the notice named `mobile-32-fork-6`.
- Cause 1: the app scopes every API call to the OPEN project (`location[directory]`). After the move the app stayed on
  `mobile-32`, so the fork (now in `mobile-32-fork-6`) could not be seen or opened from there. Nothing switched the open project.
- Cause 2: the check added in eb79d64f read the fork with `getSession`, which is also scoped to the open project. It
  could not see the moved fork, so it would have failed and deleted the new folder under a session that already pointed at it.
  That check is replaced by the folder-scoped session list (the same list the Projects page reads).
- Change: after a confirmed move, the open project switches to the fork's folder and the fork's chat opens there, with
  the notice. A failed move call is only trusted when the listing agrees. The folder is deleted only when the server
  does not list the fork in it AND the move call failed. Otherwise the folder is kept and the notice says so (`Unconfirmed`).
- Owner's note: the old projects (mobile-29..32) were created in builds before commit `25054985`.
- Not device-verified; CI compiles it.
