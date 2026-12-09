# Additional options report

**Rule (owner, this round):** desktop parity is pursued first with features the OpenCode server already has. Options
the server does not support are not built until the server base features are verified on device. Every additional
option, built or deferred, is recorded here so it can be picked up when feature work resumes.

Kinds: **server** = uses a route the server has; **app** = behaviour the app adds on top of server data.

| # | Option | Kind | Status | Notes |
|---|---|---|---|---|
| 1 | Restore guard: warn before going back or back to latest would overwrite another chat's file changes in the same folder | app (uses server session list, messages, per-prompt diff) | Built; device check pending | Pure decision in `RestoreGuard.kt` (tested). Asks once, "Go back anyway" or "Cancel". Read errors are not named (fail open). The time check is approximate for back to latest: it uses the marker prompt's time. |
| 2 | Each fork in its own folder: fork in place, create a worktree (`/api/worktree`), then move the fork there (`session.move`) | server | Planned: see `FORK-FILES-PLAN.md` (Phase 0 device spike first) | Routes exist in the v2.4.5 source. Unverified: a worktree starts from git HEAD, so the parent's uncommitted files may not be in it. Needs a device test before it is built. |
| 3 | Fork that also restores files: stage a revert on the original, fork, then leave the original restored | server | Rejected for now | Changes the original chat, and a later back to latest in the original can overwrite the fork's files. |
| 4 | Fork notice for the model (upstream's fork-notice plugin: files are shared, check state before changing shared things) | server (plugin) | Deferred | Upstream adds it on the server side; the app cannot add it. |
| 5 | Fork does not roll back files: notice text and docs | app | Built | `forkBefore` notice and the parity doc say so. Superseded in part by option 1. |
| 6 | Named checkpoints | server | Not built | No server route. |
| 7 | "Fork from before this prompt" on each prompt's menu | server (`/api/session/:id/fork`) | Built; device check pending | The menu sits on the prompt header; disabled while the agent runs. |
| 8 | Swipe a prompt header to go back to it | app (gesture) | Existing | Extra gesture on top of the circle; no server change. |
| 9 | Keep and Reject for each hunk, written to the file on the device | app | Existing (REV-01) | Writes files directly, not through the server. |
| 10 | Restore notice names the cause, with a git probe on the device | app (diagnostic) | Built | `RevertOutcome`, `GitProbe`. |
| 11 | Per-project `safe.directory` trust for the bundled git | app (runtime environment) | Decided, not built | Owner chose the narrow option (trust each project folder by name). |
| 12 | Trim prompts also removes prompts from the Diff page | server (`revert/commit`) + app | Built | Renamed from "trim chat". Not an extra server feature. |

## Next step after server base features are verified

Option 1 is built; check it on the device against two chats in one folder. Options 2 and 4 are the only server-backed
ways to get a separate folder per fork; decide them after the base features pass.
