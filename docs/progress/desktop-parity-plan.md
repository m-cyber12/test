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

## Current step

- Step 2, first milestone: REV-01 hunk-level review. Blocked on design decisions below.

## Open decisions for the owner

1. CI budget for parity work (runs per week or total).
2. Confirm the target: literal 100% (every row at 1.00) or the document's 90–96% with the remaining rows listed.
3. Storage default for new installs: move off broad `MANAGE_EXTERNAL_STORAGE` as SEC-02 requires, which may affect existing projects.
4. Hunk-review write-back: approve writing accepted hunks through the server or directly to project files, with the baseline model in REV-01.
