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

## 12. Build record: Phase A2, chat rules and step limit (2026-12-02)

Built in this batch, as one commit set with one CI run:

- **Mode menu.** Custom modes are listed under Agent in the mode menu, each with an edit button. A row at the end creates one. Create, rename, edit and delete run in a dialog (name, instructions, optional step limit, senior-engineer switch). Errors are shown by reason.
- **Session tagging.** A chat started in a custom mode is recorded on the device (`custom_mode_sessions`). It keeps that mode after a restart. A chat whose mode is later deleted keeps its record and runs as plain Agent.
- **Per-prompt blocks** (`ModeBlocks.kt`). A Chat conversation gets a `<chat-rules>` block that says it is not an Agent session. The environment brief is still sent, because OpenCode 2.2.5 appends `config.instructions` to every agent. The block asks the model to ignore it. This is a request to the model, not a removal. A custom mode gets a `<mode-instructions>` block, with the senior-engineer rules when switched on. Both blocks are stripped from the chat view by `WorkflowAgents.stripBlocks`.
- **Step limit.** A custom mode with a step limit is sent as its own agent entry (`arena-<id>`) with `mode: primary`, `steps`, and the one `build` permission the app relies on (`question: allow`). Upstream `plugin/agent.ts` gives `build` that rule, and a new key starts from defaults. Without a device check, it is not known whether a running server applies the entry without a restart. A mode with no step limit runs as Agent.

Not built in this batch (still open):

- **Model-created modes** (owner request, 2026-12-02). The route is not decided: a tool the model calls, or a proposed patch under Phase B with approval. Only the user can create a mode today.
- **Phase B** (patch proposal, allow-list, approval, undo log).
- **Phase C items:** Python exposure, the opt-in brief, and the Agent default step limit. The Agent default is not changed.
- **Phase D:** multi-layer memory.
- **Spec §6, §7, §8 mapping** (category mapping, evaluation before presentation, level mapping) is not yet in this plan.

Known limits of this batch:

- Deleting a custom mode leaves its `arena-<id>` entry in the server config. The entry is unused and harmless.
- A chat sent through steering (`steer`) may not carry the per-prompt block. Its context is already in the session.

Device checklist (owner):

- [ ] Create a custom mode from the mode menu. Its name shows, and it lists under Agent.
- [ ] Start a chat in it. Restart the app. The chat still runs as that mode (the chat's instructions take effect, which the model should show).
- [ ] Edit and delete a custom mode. The original Agent is unchanged.
- [ ] Chat conversations still work and show no rules text in the transcript.
- [ ] With a step limit set, a long task stops at the limit. Check whether the limit applies without an app restart.

## 13. Build record: Phase B, model-proposed modes (2026-12-02)

Route taken (my proposal; the owner asked for model-created modes and has not yet confirmed this route, so change it if it is wrong): **the model proposes, the user approves.** The model never saves a mode itself.

- **The tool.** A local MCP server, `arena_modes`, written by the app to `<config>/mcp/arena-modes.mjs` at each start and wired into `config.json` under `mcp` with `type: local`, `command: [node26, script]`, `timeout: 10000`. It has one tool, `propose_mode` (exposed by OpenCode as `arena_modes_propose_mode`). The tool records nothing and only answers that the proposal waits for the user. It has no dependencies and no network access. The script runs under the app's own node binary, the same one the v2 launcher uses.
- **The fields a proposal may set.** Name, instructions, step limit, senior-engineer switch, and the id of an existing custom mode to change. There is no permission, network, file, or widening key. The tool checks the same limits as the app (name 40, instructions 4000, steps 1–200, reason 300).
- **Approval.** In an Agent chat, a completed `propose_mode` call shows as a banner above the conversation with Save and Not now. A proposal that the app cannot save (a taken name, an unknown mode id) shows its reason and can only be dismissed. Nothing changes until Save. Save runs through the same create-or-edit path as the editor. A handled call id is kept in prefs `mode_proposals`, so it is not shown again.
- **Patch log and undo.** Every change to a custom mode, whether typed by the user, approved from a proposal, or an undo, is appended to prefs `custom_mode_patches` with the values before and after, the source, and the reason. The editor's Undo restores the values from before the latest change. Undo is itself logged, so undoing an undo works. A create has nothing to undo.

**Phase C (partly):** the step limit is now written by a pure builder (`CustomModeAgentConfig`) and tested on the JVM. It still has not been checked against the 2.2.5 agent schema, and it has not been checked whether a running server applies it without a restart.

Limits and unverified points (device or upstream):

- `codemode` is on by default in OpenCode 2.2.5. It may route MCP tools through a wrapper, so the tool name and the transcript part may differ from `arena_modes_propose_mode`. If the banner never appears, check the tool name in the transcript first.
- An MCP server that fails to start only fails its own tools, but it may add up to 10 seconds to a turn that calls the tool.
- A proposal made in a Chat or Workflow session is stored but not shown, because the banner is for Agent chats only.
- Proposals are read from the selected chat only.
- Per-mode patch log is capped at 200 entries. Deleting a mode does not remove its log.
- The tool call appears in the transcript as a normal tool call.

Device checklist (owner):

- [ ] Ask the model to make a mode, for example "make a mode that researches before it answers". A banner appears with Save and Not now. Nothing is listed in the mode menu yet.
- [ ] Press Not now. The banner goes away and does not come back after a restart.
- [ ] Ask again and press Save. The mode lists under Agent, and the original Agent is unchanged.
- [ ] Ask the model to change that mode. The banner shows "Proposed change". Save it, then open the editor and press Undo last change. The previous values return.
- [ ] Ask for a mode with a name that is already taken. The banner shows the reason and only Not now.
- [ ] Chat, Workflow and ordinary Agent chats still work with the server installed (no proposal, no change).

## 14. Build record: Phase C and Phase D (2026-12-02)

Owner decisions (ask_user, 2026-12-02):

- **Python stays on for Agent.** The Agent brief keeps listing `python3`, so Agent behaviour is unchanged, as §10 says. A per-mode Python switch, off by default for custom modes, is a follow-up and is not built.
- **Memory has one switch.** The global memory toggle is the only on/off control. Project `AGENTS.md` (layer 2) has no switch and stays as it is, consistent with the 2026-11-23 removal of the project card and the 2026-12-01 "one global memory file" decision. The Phase D exit line "toggle off means no memory text reaches the brief" applies to layer 1 (global) only. Layer 3 (transcript) is OpenCode's own.

Built and checked:

- **Step limit reaches the server config.** `CustomModeAgentConfigTest` (six JVM tests) reads the patch that `OpenCodeRepository` sends: it writes `steps` under `arena-<modeID>`, touches no other config key, accepts 1 and 200, and refuses 0 and 201 before anything is sent. Commit `35ec8f3c`.
- **Senior-engineer is off by default.** It applies per custom mode, and `ModeBlocks.mode` adds its note only when the mode has it on (`9ad6bdf0`).
- **CI.** Run `46956131495` on `35ec8f3c`. The first attempt failed after about 40 seconds with no log (results-receiver EOF). That was setup, not a test: no evidence was written. `gh run rerun --failed` then succeeded. Evidence written 20:57:30 UTC by the pipeline that started 20:16:06 UTC, inside the run window (startedAt 20:11:05). JVM summary: 792 tests, 0 failures, 0 errors. All six `CustomModeAgentConfigTest` cases passed.

Not verified (device or upstream):

- Python on device: `python3 -c "print(1)"` in the sandbox. Owner device check.
- A running server applies the step limit without a restart. Unknown. Owner device check, from §12.
- The `arena-<id>` agent entry against the 2.2.5 schema, including whether `codemode` routes it. Not yet checked upstream.

Not built:

- Per-mode Python switch (follow-up, see the decision above).
- Agent default step limit. It stays at the upstream default; this is still open in §10.
- Project-memory switch (declined by the owner).

## 15. Batch close-out (2026-12-02): item 9 and the last owner decisions

Built in this batch, one CI run:

- **Item 9, prompt restoration.** When an untouched turn is stopped before the model receives or produces anything, its prompt goes back into the input (earlier commit `9be0270e`). This batch adds the visual part:
  - **Capsule flight.** The restored prompt's capsule flies from where the last prompt sat in the chat to the composer, then fades out as it lands. It is drawn by `PromptFlightLayer` in `ui/chat/PromptFlight.kt`. A restore counter (`UiState.promptFlightSeq`) starts the flight, and the first composition never replays one. A restore with no text (attachments only) does not fly.
  - **Blank-chat return.** When the blank-chat heading and icon are shown again, they rise in and fade up to their places (`Modifier.blankChatReturn`).
  - **Pause rotation and immediate removal** were already in `9be0270e`.
  - Pure arithmetic (fade, interpolation, duration) is tested on the JVM (`PromptFlightMathTest`). The flight itself is device-only.

Owner decisions taken for this batch (ask_user, 2026-12-02):

- **Agent Incognito: Chat only.** Chat's New keeps Chat and Incognito Chat. Agent's New stays direct, as the spec keeps it.
- **Agent default step limit: upstream default.** Only custom modes get a limit. Agent is unchanged.
- **Python: on for Agent** (see §14). **Memory: one global switch** (see §14).

Not verified until the owner's device run:

- The capsule flight: start point, landing on the composer, and that it does not cover the typed text in a way that looks wrong.
- The blank-chat return timing.
- Restore with attachments only (no flight, the files come back in the tray).

## 16. Batch 2026-12-03 (CI run 1 of 2)

Owner answers (ask_user, 2026-12-03): two CI runs in total; icon.txt used exactly as supplied; the Move page offers
keep-original, attachments and project-context switches (destination always chosen there).

| Item | State in this run |
|---|---|
| 1 Move | "Move to..." labels replaced by one "Move" item; it opens the Move page (`ui/chat/MoveChatScreen.kt`, route `move`). Copy gets upstream-format ids (`UpstreamIds`) and `ChatCopy.renumber` remaps message/part/parent ids, in order. Failures log class and message start to logcat (`ChatMove`). Crash root cause NOT confirmed: needs the device log. |
| 2 Auto-restart | `RuntimeManager.backoffOrGiveUp` no longer gives up; retries at `RestartBackoff.CAP_MS`. `RestartBackoff.shouldGiveUp` kept (its test pins it), unused by the supervisor. |
| 3 Restore | `fetchMessages` hides messages from the server's revert marker on; undo and untouched-turn restore reload the transcript. |
| 4 Model-created custom modes | NOT in this run. The owner's model-creates-modes design needs its own plan; the Phase B proposal path is unchanged. |
| 5 Attachments | Input: rounded-square tiles above the prompt text, inside the input container. Chat: tiles above the prompt capsule. |
| 6 GitHub | Projects-page mark in Plan/Build. Connect button when not connected; switch when connected. Per-chat state saved in `GitHubChats.kt` (prefs `github_chats`); never cleared on close. |
| 7 Chat list | "Updated" and "Reverted" text removed; workflow icon removed; capsules more compact. Order by last sent message (`SessionSentTimes.kt`); opening a chat does not reorder. Chats never sent from this device fall back to creation time. |
| 8 Global Memory auto-save | NOT in this run. |
| 9 Voices | Each voice card gets its own pitch (`VoiceCast.pitchFor`), used in preview and reading. Swipe: not changed; needs a device check. |
| 10 Mode icons | `icon.txt` converted to Android vector drawables (`ic_mode_{chat,agent,workflow,custom}.xml`), used everywhere a mode icon appears. `custom` is the fourth icon in the file, used for custom modes. |
| 11 Mode menu | Glyph-only versions (`*_glyph.xml`) without a tile. Glyphs are drawn as one tinted silhouette, so inner details are not shown. |

**CI run 1 result (`47058765786`, commit `3f75752d`): failed at `:app:compileDebugKotlin`.** One error:
`MoveChatScreen.kt:154 Unresolved reference: ArrowForward` (its import had been removed as unused; it is used). Fixed
locally by importing `androidx.compose.material.icons.automirrored.filled.ArrowForward`. The static gates passed in that
run (`check-kotlin-balance` 268 files, 0 findings). The test-source compile and JVM tests did not run after the compile
failure, so they are still unverified. Also fixed locally: `ChatCopy.renumber` now assigns every new id before it
rewrites references, so a reference that appears before its target keeps the right id.

Items 4 (model-created custom modes) and 8 (Global Memory auto-save) are not built yet.
