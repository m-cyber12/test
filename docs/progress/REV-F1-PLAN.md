# REV-02 F1: Reject on an earlier change fails after a later edit above it (plan and status)

**Status: Option A implemented, not verified on a device.** See "Implemented" at the end.

Source: `docs/progress/REV-AUDIT-2026-12-04.md`, finding F1 (high). Reproduction: `docs/progress/rev-audit/Stale.kt.txt`.

## The problem, in code

`HunkWriter.reviewStateOf` rebuilds the text before an agent edit by reverse-applying the server's patch to the file
on disk, after first undoing the later patches (`reverseChain`). The reverse apply matches by line position and
context. A later edit that adds lines above the earlier one, or changes its context lines, makes the match fail.
`reviewStateOf` returns null. `toggle` then returns `Conflict(-1, ...)` and the card says "Not changed: the file
changed since the agent's edit. Nothing was written."

## Rules this plan must keep

- Plain Restore and the current Keep / Reject flow must not change. The owner has confirmed Reject writes the file
  (REV-01, device-confirmed on `517ff560`).
- Every edit that works today must keep working through the same code path, byte for byte.
- No new file is written into the user's project for this.

## Option A (recommended): remember the text at the moment the edit first appears

When the app first sees an agent edit part (a tool part with a patch), it stores that edit's **before** and **after**
text for the file, keyed by part id (and the file path). Reject then uses the stored before-text. It does not reverse-
apply anything.

- **Additive.** Rows with no stored text keep the current `reviewStateOf` path. Nothing that works today is removed.
- **Persisted.** The store is the existing `HunkReviewStore` (one JSON file per part, in the app's private storage), so it
  survives a process death (this also helps F2).
- **Size limit.** Not in this change. Each stored text is the whole file before and after the edit. Add a cap if large
  files turn out to matter.
- **Cleanup.** Not in this change. Stored files are not removed when a session is deleted.
- **Check before use.** Before using a stored before-text, check that the file on disk still matches the stored
  after-text with all later patches undone (`reverseChain`), or that it equals the stored after-text when there are no
  later edits. If neither matches, the file changed outside the app. Then show the existing conflict message. Nothing is
  written.
- **Where the risk is.** Only the place where the state is read changes: `reviewStateOf` gets an optional stored
  state argument, tried first. The apply path (`HunkApply`, `applyParsed`) is not touched.

What Option A does not fix: an edit whose part was never seen by the app (for example, made while the app was
closed). It has no stored text, so it stays on the current path. That is the same as today.

## Option B (not recommended now): match the hunk by its text, not its line position

Change `HunkApply` so a hunk is found by searching the file for its context lines.

- Pros: works with no stored state.
- Cons: it changes the matcher used by every Keep and Reject, which the owner has device-confirmed. Identical lines in
  one file can match in the wrong place. `reverseChain` already has a forward check for this, but it would need to be
  rewritten and re-tested against every REV-01 case. This is the higher risk to working behaviour.

## Steps (for Option A, when the owner approves)

1. Add a unit test that reproduces F1 with the `Stale.kt.txt` case. It must fail before the change.
2. Add the store (before/after text per part id, size-capped) and write to it when an edit part is first seen.
3. Add the optional stored-state argument to `reviewStateOf`. Use the stored state first, but only after the check above.
4. Keep every existing test unchanged and passing: `HunkWriterTest`, `LineReviewTest` (7 cases), and the others.
5. Run `phase10/scripts/30-static-checks.sh`. Push only after the owner approves.
6. Device check (owner): an edit, a later edit that adds three lines above it, then Reject on the first edit. Expected:
   the file changes and the card shows the reject. Then one plain Restore on an old project, to confirm nothing else
   moved.

## Not in this plan

- F2 (comments lost on process death) and F3 (line numbers): separate decisions, owner-led.
- F4 (Send clears before send): separate fix.

## Implemented (Option A)

- `OpenCodeRepository.captureReviews()` runs on every transcript publish. It takes the selected session's completed,
  non-Bash edits and, for each one with no stored review, calls `HunkWriter.reviewStateOf` with the later edits and saves
  the result with `HunkReviewStore`.
- Jobs are serialised by a lock. Each job takes a fresh snapshot, so the last frame's edits are captured.
- A success is remembered in memory. A failure is retried on later frames, up to 20 tries per part, because the file may
  hold a later edit that the snapshot did not show yet.
- `reviewOf`, `setHunkRejected`, `HunkWriter`, and plain Restore are unchanged. The existing reject path uses the stored text
  when it exists.
- Test: `HunkWriterStaleReviewTest` (F1 sequence with the stored text). Not run locally (no JDK in this sandbox); CI runs it.

Limits that remain:
- An edit the app never saw complete (for example, made while the app was closed) has no stored text. It keeps the old path.
- Bash edits (server rows) are not in the later-edit list. This matches the existing code.
- Edits are captured only for the selected session.
