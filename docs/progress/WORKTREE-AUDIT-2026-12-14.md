# Worktree feature: focused audit (2026-12-14)

Scope: the worktree feature only (Sandbox entry, worktree dialog, create/list/chat/remove, git trust, project lookup).
Method: code read against the pinned engine source (v2.4.5, `packages/core/src/worktree.ts`, `git.ts`, `project.ts`),
the static checks (`phase10/scripts/30-static-checks.sh`), the UI accessibility check (`phase6/scripts/check-ui-a11y.py`),
and CI. Device behaviour is listed separately and was not re-tested in this audit.

## Verified in code

| Area | Result |
| --- | --- |
| Project main folder cannot be removed | Holds on both sides. The UI hides Remove for the root row. The engine's `remove` refuses a folder with no stored strategy (`InvalidDirectoryError`). |
| Force removal | Only after the user's second answer (`worktree_force_*`). The engine never forces by itself. |
| Initial commit for repos without commits | Skipped when the repo has an `origin` remote (`ProjectGit.ensureInitialCommit`). Owner's option A. |
| Git trust for new worktrees | `newWorktreeSlot()` trusts the exact new folder before the create call (`fd772538`). |
| Project lookup after restart | Reads the store, not the Projects-page list (`dca7424c`). Failures are logged (`45e5a038`, `dca7424c`). |
| Static checks and UI a11y | Pass locally for `581c707e`. CI build for this push not yet confirmed. |

## Findings

| # | Severity | Status | Finding | Proposed fix |
| --- | --- | --- | --- | --- |
| 1 | High | Open | Remove is guarded only for the folder of the open chat. A worktree that another chat runs in can be removed, and that chat loses its folder. | Before Remove, check every loaded session whose `directory` equals the folder. If any, show a warning and require a second confirmation. |
| 2 | Medium | Open, verify on device | "Active" compares the open chat's `directory` with the engine's canonical path. For the root row, the session directory may be the app's path (`/storage/emulated/0/...`) rather than the canonical one, so the root row might not be marked. | Compare canonical paths on both sides before the row is drawn. |
| 3 | Medium | Open | The "Enter your own commit" switch is not linked to its label, so screen readers may announce it without a name. | Make the whole label-and-switch row toggleable, or set the switch's own label. |
| 4 | Low | Open | `GitTrust` appends `[safe]` lines to `<HOME>/.gitconfig` on each create. Remove does not delete them. | Prune lines for worktrees that are gone, on refresh. |
| 5 | Low | Known behaviour | Opening the dialog on a local repo with no commit writes an empty first commit (owner's option A). | None; note it in the user docs. |
| 6 | Low | Open | "Continue on this worktree" checks `uiState.selectedInfo`. If the sessions list has not loaded, a new chat is started instead of continuing. | Re-check after the sessions list loads, or wait for it. |
| 7 | Low | Open | Stale worktree folders from earlier builds are still in the app's store (not deleted). | Manual cleanup for now. |
| 8 | Info | Open | Test coverage: `WorktreeApiTest` (14), `GitTrustTest`, `ProjectGitTest`, `GitProbeTest`. No test covers the dialog rows, Active marking, the switch, or the Remove guard. | Add a Compose test for the dialog rows after the device check. |
| 9 | Info | Resolved | The duplicate private `projectHasCommits` in `WorktreeDialog.kt` no longer exists. | None. |

## Device checks still needed

- Sandbox → Worktrees after an app restart on an existing project (finding from `dca7424c`).
- Row tap on a worktree that is not the open chat: it starts one chat there and goes to the chat page.
- Row tap on the worktree the open chat already runs in: it returns to that chat without a new one.
- Active marking on the root row, and on a worktree row (finding 2).
- Remove while another chat is in that folder (finding 1).
- TalkBack on the own-commit switch (finding 3).
