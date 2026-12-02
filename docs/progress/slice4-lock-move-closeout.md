# Slice 4 (item 11): Lock, Move, Pin - close-out

Date: 2026-12-01. Branch: `arena/01a0b9d5-opencode-app`.
Status: **built, CI green, closed in code. Device verification pending** (the owner tests on a device).

## What shipped

| Commit | Scope | CI run | Result |
|---|---|---|---|
| `86f6dbdf`, `a2c9fc16` | Pin: per-device pinned chats, listed first | `46801203138` | success |
| `5babac70` | Lock: per-chat password, required on every open | `46807032909` | success |
| `51a20f92` | Move Chat <-> Agent (copy with history) | `46813120538` | success (rerun; first attempt failed in Gradle, see below) |
| `79324a63` | Move an Agent chat to another project | `46823423755` | success (rerun; first attempt failed, see below) |
| (this commit) | Close-out: delete clears pin/lock, moved chat leaves the unlocked set, this record | pending | pending |

## Design, per feature

**Pin.** Stores ids only, in SharedPreferences `session_pins`. Pinned chats sort first in `SessionList`. Pin and Unpin are in the chat's ⋮ menu.

**Lock.** A password per chat, stored as PBKDF2-SHA256 (120k iterations, 16-byte salt, 256-bit key) in the form `v1:salt:hash`, in SharedPreferences `session_locks`. The password itself is never stored.
- A locked chat shows a cover (`chat_lock_gate`) and draws nothing of the chat beneath it.
- Only the chat being opened stays unlocked. Leaving the chat screen re-locks everything (`relockChats`).
- The row menu offers Lock chat, or Remove lock (current password required).

**Move, Chat <-> Agent and Agent -> project.** Move copies, it does not re-point:
1. `GET /api/experimental/session/:id/export` returns `{info, messages}`.
2. `POST /api/experimental/session/import` creates the copy under a new `ses_` id. For a project move, the body carries `location.directory`, and the query carries `location[directory]`.
3. The copy is exported again and its message count is compared with the original. A mismatch aborts.
4. `DELETE /api/session/:id` removes the original. This is the only step that removes data, and it runs last.

Failure handling: if any step before step 4 fails, the original is untouched and any partial copy is deleted. If the original is already gone, the copy is kept, because it is then the only copy.

Guards: refused for the running chat, for a locked chat that is not unlocked, and for Workflow chats. Project moves are offered only for Agent chats, and only to projects other than the active one.

Carried across a move: pin, lock hash, GitHub-per-chat setting. The mode stores decide where the copy is listed: `AppModeStore` for Chat versus Agent, and the active project for project moves.

**Attachments in a copy.** An attachment is a `file://` URL into the app's private files directory (`ui/Attachments.kt`). Staged files are never deleted, so a copied transcript still resolves them. Verified by reading the code, not on a device.

## Close-out fixes (2026-12-02, slice 4 final)

Open issues from review, and their status:

1. Move's final delete ignored the HTTP status. Fixed: `OpenCodeApi.removeSession` throws on refusal (404 counts as removed). Move uses it for the original and for a partial copy.
2. The copy id is generated locally (`ses_` + 26 characters) and the server confirms it on import. Unverified on a device. Known limit.
3. The `Project` field name was checked. `Project.path` exists (`dir.absolutePath`). No change needed.
4. The failure path tried to delete the local id even when the import was refused. Fixed: the candidate id and the confirmed id are tracked separately, and a 404 counts as removed.
5. A failed move gave no error and no UI update. Fixed: `fail("move chat", …)` shows the error. The list is unchanged, because the original is still there and nothing was added.
6. Cross-project copies skip `getSession`, because this instance cannot read another project's directory. Verified by the export count in the target instead. By design.

## Close-out fixes (2026-12-01)

- A deleted chat now clears its pin, lock and unlock entries. Before, the lock hash of a deleted chat stayed in prefs.
- A moved chat's old id is removed from the unlocked set. The copy has its own lock state and is locked on its next open.

## CI notes

- Move runs `46813120538` and `46823423755` each failed once, in the same way: the build reached compile or unit tests (`BUILD FAILED in 2m 46s`), with no `e:` error captured in the committed evidence. Both passed on rerun with no code change. The CI job-log endpoint returned EOF, so the first error could not be read. Treat this as unexplained. If it recurs, the job log must be captured before rerunning.
- The `main`-branch evidence commits are automatic. They do not reflect a code change.

## Review of the `originalGone` risk (2026-12-02)

The question was whether the failure branch of `copyAndRemove` could delete the only copy of a chat. It cannot.

- `OpenCodeApi.getSession` throws on any non-2xx status (`request` throws `ApiException`). A 404 therefore counts as "original gone".
- The original is removed last. After a successful removal, `getSession(original)` fails, so the copy is kept. That is the intended result.
- If the removal is refused, the original still exists, `getSession` succeeds, and the partial copy is removed.
- The check uses the default scope, which is the project the chat was listed from. The original was read from the same scope by `exportSession`, so the check looks where the original is. For a cross-project move, the partial copy is removed in the target directory, as before.
- Residual limit: a network or server error during the check also counts as "gone". The partial copy is then kept, and the user sees `move chat failed: …` with a possible duplicate. No data is deleted by this path. Clear the duplicate by hand if it happens. A retry-with-verification step is not built.

Status: slice 4 closed as CI-green on `a1113b5b` (run `46879585206`, rerun after a transient failure). The device checklist below is still owner-verified.

## Device verification checklist (owner)

Lock
- [ ] Lock a chat. Leave it, reopen it. The password is asked for each time.
- [ ] A wrong password is refused. The right one opens the chat.
- [ ] Remove lock asks for the current password, then opens without one.
- [ ] Deleting a locked chat leaves no lock behind (no password prompt for a new chat).

Move
- [ ] Chat -> Agent and Agent -> Chat. The copy has the same messages and the same title. The original is gone.
- [ ] A chat with attachments: the copy shows them, and the model can read them.
- [ ] Agent -> another project: the copy appears in the target project and not in the source.
- [ ] A pinned chat stays pinned after a move.
- [ ] A locked chat asks for its password before it can be moved.

Pin
- [ ] Pin and unpin. Pinned chats appear first.

## Known limits

- The transcript of a locked chat stays in memory behind the cover. A cover is not encryption.
- The hash check runs on the UI thread, for about 0.1–0.3 s.
- The export and import endpoints are experimental upstream (OpenCode 2.2.5). Their behaviour on a device is unverified.
- A failed move now shows an error (`move chat failed: …`) and leaves the original in place.
- Move copies the server transcript. It does not copy local-only state other than pin, lock and GitHub setting.

## Rollback

Each feature is a separate commit. Revert them in reverse order (`79324a63`, `51a20f92`, `5babac70`, then `86f6dbdf`/`a2c9fc16`). A move that has already run is not undone by a revert: the moved chat stays in its new place. Locks are stored locally, so reverting the lock commit leaves `session_locks` as dead data, which is harmless.
