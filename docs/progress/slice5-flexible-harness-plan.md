# Slice 5 plan: Flexible Harness and Agent improvements

Status: plan, written before any Slice 5 code (owner requirement, 2026-12-01).
Source: `flexible-harness.md` (owner upload, read in full). Scope read from it:
new modes and customised built-in modes; Python tool; multi-layer memory;
higher execution step limit; senior-engineer behaviour.

## 1. Decisions this plan takes from the owner's spec

- The harness core stays fixed. The model changes configuration through a
  small, named set of operations, never by editing core code (spec §2, §6).
- Every change is a patch with an old value, a new value and a reason (spec §5),
  stored so it can be undone.
- Built-in modes are never overwritten. A customised mode is a copy with its own
  id; the original stays selectable (owner request).
- Sensitive changes (network access, code execution, private files) need an
  explicit user approval (spec §5).
- Core infrastructure changes are out of scope for the app. They need a separate
  release and review (spec §6).

## 2. What is in scope, and what is deliberately not

| Spec item | Slice 5 action | Status |
|---|---|---|
| Customise a built-in mode (e.g. a clone of Agent that researches first) | Mode definition store; clone creates a new id; original untouched | Phase A |
| Create new modes by conversation | Meta-agent proposes a patch; user approves; patch stored | Phase B |
| Patch history and rollback (spec §5, §10.5) | Append-only patch log per mode; undo = apply inverse | Phase B |
| Higher execution step limit | Set upstream per-agent `steps` (PositiveInt, present in 2.2.5 `Agent.Info`) | Phase C |
| Python tool | Expose the CPython already in the payload (v9.42). No new binary | Phase C |
| Multi-layer memory | Use the existing global `AGENTS.md` (`ProjectMemory`) as layer 1; per-project file as layer 2; session transcript as layer 3 | Phase D |
| Senior-engineer behaviour | Instruction text in the Agent brief, behind a mode setting | Phase C |
| Sub-agents, scheduler, evaluation, extensions, visual builder | Not in Slice 5 | Later slices, each needs its own plan |
| Core self-modification (spec §6 "core infrastructure") | Excluded | Out of scope |

## 3. Components and dependencies

- `client/AppModes.kt`: `AppMode` and `modeOfSession`. Today it knows three
  fixed modes. Extending it to user modes must keep `AppMode.AGENT`, `CHAT` and
  `WORKFLOW` working unchanged. Dependency: every mode-gated screen.
- `workflow/WorkflowAgents.kt` `mergeAgents` and `OpenCodeApi.patchGlobalConfig`:
  the agent config write path. A new mode is an `agents` entry, written through
  the same merge, so user keys are preserved.
- `runtime/EnvironmentBrief.kt`: the brief for each mode. Customised modes add a
  block here; the Agent brief text stays as it is.
- `memory/ProjectMemory.kt`: already writes `AGENTS.md` (global and per
  project). Item 13 (global memory toggle) uses it. Slice 5 layers build on it.
- `runtime/RuntimeEnv.kt`, `RuntimeManager.kt`: the environment. The Python tool
  depends on `RuntimePaths` exposing the bundled interpreter.
- Upstream: `agent.steps`, `agent.permissions`, `agent.model`, `agent.system`
  (`packages/schema/src/agent.ts`, v2.2.5).

## 4. Risk per major change

| Change | Risk | Why | Mitigation |
|---|---|---|---|
| Mode store and clone (A) | Medium | A new persisted shape; a bad read could drop a mode | Versioned JSON; unknown keys kept; built-in modes are code, not stored, so they cannot be lost |
| Meta-agent patch (B) | High | Model-written config can change permissions | Patches validated against an allow-list of keys; permission-widening keys need approval; no patch applies silently |
| Step limit (C) | Low | One numeric key | Bounded (1–200); default stays upstream's when unset |
| Python tool (C) | Medium | Executes code; payload headroom is about 4.4 MB below the 200 MB cap | No new binary. Runs only in the sandbox workdir; network off unless approved |
| Senior-engineer brief (C) | Low for code, medium for behaviour | Longer brief costs tokens and can change answers | Opt-in per mode; Agent default unchanged |
| Memory layers (D) | Medium | Silent injection of stored text | Visible and editable in Settings; off by default; no network send |

## 5. Compatibility and regression

- Existing Agent, Chat and Workflow sessions keep their mode (`modeOfSession`
  is unchanged for them). Custom modes add ids; they never reuse one.
- The static gate and the existing UI gates must stay green (`30-static-checks.sh`,
  `ChatUiGatesTest`). New UI is added behind the mode sheet; existing rows keep
  their test tags.
- Upstream config is merged, never replaced. `mergeAgents` already keeps
  unknown keys; tests cover it.
- No change to the protected payload, the signing setup or the API 36 target.

## 6. Data migration and persistence

- New prefs file `custom_modes` (JSON array, `version: 1`). Absent file means no
  custom modes; nothing to migrate.
- Patch log `custom_mode_patches` (append-only, capped at 200 entries per mode).
- Global memory stays in `AGENTS.md`; nothing is copied into a second store.
- Downgrade: an older build ignores `custom_modes` and sees only the built-in
  modes. Nothing it needs is deleted.

## 7. Phases and exit criteria

- **Phase A: custom mode store and clone.** Store, clone of a built-in mode,
  rename, delete, original preserved. Exit: unit tests for store round-trip,
  unknown-key preservation and clone-id uniqueness; CI green; device check of
  clone and delete.
- **Phase B: conversational proposal and patch log.** The meta-agent turns a
  request into a patch; the user approves; the log supports undo. Exit: patch
  validation unit tests (allow-list, widening rejected without approval); undo
  restores the exact previous value; CI green.
- **Phase C: step limit, Python tool exposure, senior-engineer setting.** Exit:
  the `steps` value reaches the server config (a config-read test); the Python
  tool runs `python3 -c "print(1)"` in the sandbox on device; the setting is
  off by default; CI green.
- **Phase D: memory layers.** Layer 1 global `AGENTS.md` (item 13), layer 2 the
  project file, layer 3 the transcript (no change). Exit: toggle off means no
  memory text reaches the brief; edit in Settings shows on the next turn.

Each phase is one pushed commit with its own CI run. A phase does not start
until the previous one is green on CI and, where listed, checked on a device.

## 8. Testing and validation

- Unit: store round-trip, patch validation, undo, clone ids, step bounds,
  memory toggle.
- Static gate: `phase10/scripts/30-static-checks.sh` (strings, accessibility,
  URL literals, brackets).
- CI: `phase10-release.yml` compile and JVM tests on each push.
- Device (owner): clone a mode, run a research-first turn, confirm the original
  mode still behaves as before, confirm a Python command prints output, confirm
  memory on/off changes the next answer.
- Any check that cannot run in this sandbox is stated as unverified in the
  commit message and the report.

## 9. Rollback and recovery

- Each phase is one commit; `git revert <commit>` restores the prior behaviour.
- Custom modes are data. Clearing the `custom_modes` prefs returns the app to the
  three built-in modes without touching chats.
- Patches are undone through the log. If the log is damaged, the mode is kept at
  its last valid value and the log is moved aside, not deleted.
- Memory is one file. Removing it (Settings, or `ProjectMemory.removeGlobal`)
  restores the default behaviour.

## 10. Open points for the owner

- Which built-in modes may be cloned (all, or Agent only for the first release).
- Whether the meta-agent may propose permission changes at all, or only
  behavioural ones in Phase B.
- Default `steps` value for Agent (proposed: upstream default unless the user
  sets one).

## 11. Review against the spec (2026-12-02)

The plan was checked line by line against `flexible-harness.md`. Gaps found, and what the plan now says:

1. **Python "network off" was overstated.** The app cannot enforce no-network for a plain subprocess. The plan no longer claims it. Phase C runs Python only when the user enables it for a mode, and it states that network isolation is not guaranteed. Unverified; the owner decides whether that is acceptable.
2. **Test before activation (spec §5)** was missing. Phase B adds a dry run: the proposed patch is validated against a copy, shown as a before/after list, and applied only after approval.
3. **Version comparison (spec §5)** is deferred. The patch log gives the history. A side-by-side comparison belongs to a later slice.
4. **Apply without restart (spec §10.8)** is unverified. Phase C checks on a device that a changed `agents` entry takes effect on the next turn with no app restart.
5. **Explicitly out of scope:** harness extensions (spec §8 level 3), the module registry (spec §4), sub-agents, temperature, and the visual builder. Each needs its own plan.
6. **Who enables a sensitive setting.** Python and network are switched on by the user, in the mode's settings. A patch the model proposes that touches a sensitive key goes through the Phase B approval.

### Phase A design decision

`AppMode` stays a fixed enum. It has about 47 uses across six files, and widening it is too risky to do without a compiler. A custom mode is therefore an Agent-family session, tagged on the device the same way Chat sessions are. Its instructions are added to each prompt as a tagged block, stripped from the transcript, in the same way as the GitHub block.

Phase A is split into two commits:

- **A1 (this commit):** the store, the JSON codec with unknown-key preservation, the clone and edit rules, and unit tests. Nothing is visible to the user yet.
- **A2 (next):** the mode-sheet entry, the create, rename and delete page, session tagging, the per-prompt instructions block, and the device check.

Owner decisions still open (section 10): cloning is limited to Agent in this release, which is the default that is built. The Agent `steps` default is still open.
