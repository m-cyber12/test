# Desktop Parity Assessment and Implementation Roadmap

| Field | Value |
|---|---|
| **Product** | OpenCode for Android |
| **Assessment date** | 2026-12-03 |
| **Repository baseline** | Commit `35d7ddf18ec7766f6910a638220e4151b2dae1e7` |
| **Working branch** | `arena/15da374f-test` |
| **Application version** | `0.0.1-beta` (`versionCode` 8) |
| **Embedded engine** | OpenCode `2.4.5`, upstream commit `891bb1ba27226896e237752663fa4d9e5067ed1d` |
| **Runtime baseline** | Node.js `26.4.0`, npm `11.17.0`, runtime payload version 10 |
| **Status** | Source-backed planning baseline; not a vendor-certified score |

---

## Table of contents

1. [Executive result](#1-executive-result)
2. [Purpose, scope, and reference products](#2-purpose-scope-and-reference-products)
3. [Evidence rules and scoring method](#3-evidence-rules-and-scoring-method)
4. [Current Android implementation baseline](#4-current-android-implementation-baseline)
5. [Desktop reference capabilities](#5-desktop-reference-capabilities)
6. [Weighted feature matrix](#6-weighted-feature-matrix)
7. [Score calculations and category subtotals](#7-score-calculations-and-category-subtotals)
8. [Gap analysis and architectural interpretation](#8-gap-analysis-and-architectural-interpretation)
9. [Implementation roadmap](#9-implementation-roadmap)
10. [Detailed engineering backlog](#10-detailed-engineering-backlog)
11. [Roadmap score projections](#11-roadmap-score-projections)
12. [Acceptance gates and score-change policy](#12-acceptance-gates-and-score-change-policy)
13. [Recommended delivery order](#13-recommended-delivery-order)
14. [Appendix A: source map](#appendix-a-source-map)
15. [Appendix B: external references](#appendix-b-external-references)
16. [Appendix C: claims not made](#appendix-c-claims-not-made)

---

## 1. Executive result

The Android application currently achieves the following **desktop functional parity** against the two reference products:

| Desktop reference | Available weighted points | Earned weighted points | Exact result from the matrix | Rounded |
|---|---:|---:|---:|---:|
| Claude Code desktop workflow | 117 | 68.00 | **58.119658%** | **58.12%** |
| OpenAI Codex desktop workflow | 117 | 69.00 | **58.974359%** | **58.97%** |
| Combined, equal product weighting | 234 | 137.00 | **58.547009%** | **58.55%** |

The defensible headline number is therefore:

> **58.55% desktop parity, or approximately 59%.**

This is not an official Anthropic or OpenAI metric. It is the deterministic result of the explicit weights and scores in this document. The decimal places describe arithmetic precision, not statistical confidence or a claim that the products can be measured with laboratory precision.

### Main conclusion

The application is not merely a remote chat client. It packages and supervises a real OpenCode runtime, supplies Android-native process management and UI, and implements a substantial mobile development workflow. Its strongest areas are the agent loop, file operations, multi-file editing, session/context handling, provider integration, and Android-specific runtime supervision.

The largest remaining gaps are:

1. **IDE-grade code intelligence and editing**;
2. **desktop-compatible plugins and lifecycle hooks**;
3. **headless, SDK, scripting, and CI operation**;
4. **a complete interactive terminal, editor, and multi-pane workspace**;
5. **selective diff review and checkpoint-oriented workflows**;
6. **OS-enforced, per-project execution and filesystem isolation**;
7. **desktop-class toolchain breadth and remote execution options**;
8. **worktree-isolated parallel sessions and complete PR/CI automation**.

A realistic product target is **90–96% functional parity**. Reaching a literal 100% under this unchanged rubric is possible only by closing every remaining row; it must not be achieved by deleting difficult desktop requirements or redefining them as irrelevant after the fact.

---

## 2. Purpose, scope, and reference products

### 2.1 Purpose

This document combines four artifacts that must remain synchronized:

- a source-backed comparison with Claude Code and Codex;
- a weighted parity calculation with full, partial, and absent capabilities;
- a complete inventory of Android-specific substitutions and limitations; and
- an implementation roadmap describing the changes required to approach 100%.

It is intended to guide engineering priorities and to prevent unsupported parity claims.

### 2.2 Application under assessment

The assessed application is the native Android ARM64 application in this repository. Its important baseline properties are:

- application ID `io.github.NoxiferaDev.opencode`;
- `arm64-v8a`, minimum SDK 29, target SDK 36;
- Kotlin and Jetpack Compose client;
- embedded OpenCode `2.2.5` server rather than a Kotlin reimplementation of the agent;
- Node.js `26.4.0` runtime packaged as `libnode26.so`;
- local REST and SSE communication on `127.0.0.1:4111`;
- Android foreground-service supervision, payload validation, health checks, and restart handling;
- Agent, Chat, and Workflow experiences, custom modes, and an approval-gated mode-proposal mechanism.

### 2.3 Reference A: Claude Code desktop workflow

**Reference date:** documentation available on 2026-12-03.

The reference is the Claude Code desktop coding workflow documented by Anthropic, including the Code tab/Desktop application and the documented capabilities that form part of that workflow. Relevant capabilities include:

- local, remote, and cloud-oriented session concepts where documented;
- parallel sessions and Git worktree isolation;
- manual, accept-edits, plan, auto, and bypass-style permission behavior;
- visual diff review, line comments, code review, and PR monitoring;
- integrated terminal and file editing;
- browser/app preview and computer-use features where documented;
- subagents, background commands, tasks, and session activity;
- memory and instructions;
- MCP, skills, plugins, hooks, and related extension mechanisms;
- checkpoints, sandboxing, and non-interactive automation surfaces.

This is a **rolling documentation reference**, not a claim that one frozen Claude Desktop binary was installed and benchmarked. Some documented workspace features have their own minimum desktop-version requirements.

### 2.4 Reference B: OpenAI Codex desktop workflow

**Reference date:** documentation available on 2026-12-03.

The reference is the Codex desktop coding workflow documented by OpenAI, using the ChatGPT desktop application’s Codex surface together with the official Codex CLI and IDE documentation for capabilities explicitly presented as parts of the same development workflow. Relevant capabilities include:

- local repository exploration, editing, and command execution;
- model and reasoning-effort selection;
- approvals, permissions, writable roots, and sandboxing;
- Git checkpoints and code review;
- IDE context, focused diffs, and editor integration;
- skills and plugins;
- local and remote MCP servers;
- subagents and web search;
- integrated terminal and Git worktrees;
- local/cloud handoff;
- non-interactive `codex exec`, scripting, SDK, and CI-oriented operation.

As with Claude, this is a rolling official-documentation reference rather than a claim that a single frozen desktop binary was tested.

### 2.5 What “desktop parity” means here

Parity means **functional development capability**, not visual identity. A phone does not need to reproduce a desktop window pixel for pixel, but it must let the user accomplish the underlying task with comparable control, safety, and recoverability.

The following are therefore in scope:

- agent and tool execution;
- editing, review, testing, and debugging;
- permissions, isolation, and recovery;
- session and context management;
- Git, GitHub, PR, and parallel work;
- memory and extensions;
- automation and external integration;
- workspace and interaction surfaces needed to operate those capabilities.

The following are out of scope for the numerical score:

- brand, visual style, animation, and marketing quality;
- model answer quality independent of the host application;
- app-store rating, price, or distribution;
- raw phone performance unless it prevents a capability from working;
- implementing a feature merely because a server library contains an unused code path.

### 2.6 Android substitutions

An Android-native substitution can receive full credit when it provides the same user-facing capability. Examples include:

- a foreground service instead of a desktop background daemon;
- Android Keystore-backed secret storage instead of a desktop keychain;
- Storage Access Framework or app-specific storage instead of an unrestricted desktop home directory;
- a touch-first Compose interface instead of a desktop TUI;
- a remote build runner instead of a locally installed desktop toolchain, provided the substitution is explicit and functionally equivalent.

A substitution receives only partial credit when it removes important behavior, control, compatibility, or security.

---

## 3. Evidence rules and scoring method

### 3.1 Source-first rule

The README is stale and is not the primary source of truth. Current implementation evidence comes from:

1. Kotlin/Compose source under `app/src/main`;
2. `AndroidManifest.xml` and Gradle configuration;
3. runtime and payload scripts under `phase4`;
4. JVM, instrumentation, static, and device-gate source; and
5. only then, repository documentation for historical context.

For example, current source identifies OpenCode `2.2.5` and Node.js 26. Older repository documents still describe a Bun/OpenCode `1.18.23` architecture. Those older descriptions must not override the current implementation.

### 3.2 Embedded-server credit is not automatic client parity

OpenCode remains responsible for sessions, the agent loop, model calls, tools, permissions, and message persistence. The Android application hosts and supervises that server and implements the client, storage, security, and UI layers.

A server capability is credited only to the extent that the Android product exposes a usable and controllable workflow. In particular:

- an API route is not automatically a complete user feature;
- a seeded library is not automatically a plugin ecosystem;
- an MCP configuration screen is not automatically remote MCP parity;
- a prompt-level mode is not automatically a separate security sandbox;
- a read-only command log is not automatically an interactive terminal;
- a diff view is not automatically selective review and recovery.

### 3.3 Evidence states

Each capability is classified as one of the following:

| State | Meaning |
|---|---|
| **Full** | The required workflow is implemented with no material reduction identified in the reviewed source. |
| **Partial** | A meaningful implementation exists, but behavior, compatibility, safety, control, or platform coverage is reduced. |
| **Absent** | No adequate implementation was found in the reviewed application source. |
| **Inherited** | The engine supplies the core behavior, while Android supplies hosting and client integration. This is an evidence origin, not an automatic score. |
| **Unverified at runtime** | Source exists, but this assessment did not produce a fresh build or device-test result. |

The matrix uses numerical scores so that partial implementations can be represented more precisely than a three-value checklist.

### 3.4 Score scale

Scores are continuous in the interval `[0, 1]`. The anchor points are:

| Score | Interpretation |
|---:|---|
| **1.00** | Full capability under the stated reference requirement. |
| **0.75** | Mostly complete; a material but bounded limitation remains. |
| **0.50** | A substantial partial implementation or a reduced equivalent. |
| **0.25** | Minimal, indirect, or heavily constrained support. |
| **0.00** | Absent from the reviewed product surface. |

Intermediate values such as `0.55`, `0.80`, and `0.90` are deliberate and distinguish different degrees of partial completion. They are not test pass rates.

### 3.5 Weight scale

Weights represent importance to a professional desktop coding workflow, not implementation effort:

- **10:** foundational agent operation;
- **7–8:** essential coding and execution;
- **5–6:** important control, safety, editing, or ecosystem capability;
- **3–4:** significant supporting capability.

The total weight is **117 points per reference product**.

### 3.6 Formula

For capability `i`:

- `w[i]` is its weight;
- `s[i]` is the implementation score for the reference product;
- `p[i] = w[i] × s[i]` is the earned weighted points.

Parity is:

```text
parity = sum(w[i] × s[i]) / sum(w[i]) × 100
       = earned weighted points / 117 × 100
```

Combined parity gives Claude Code and Codex equal product-level weight:

```text
combined = (Claude parity + Codex parity) / 2
         = (68 + 69) / (2 × 117) × 100
         = 58.547008547…%
```

### 3.7 Assessment limitations

- No fresh build or test suite was run for this assessment.
- The checkout does not contain the generated `phase4/out/engine` runtime payload required for a normal application build.
- The assessment environment has no usable JDK/Android SDK toolchain.
- The repository contains 86 JVM test files and 14 instrumentation test files, plus static and device-gate scripts, but their presence is not represented as a fresh passing run.
- Existing test and evidence files may describe older runtime generations and must be tied to the current source before being used as release evidence.
- Product documentation is rolling; a future reassessment should record the documentation date and any relevant product versions again.

---

## 4. Current Android implementation baseline

### 4.1 Runtime and process architecture

The application embeds and supervises OpenCode instead of merely connecting to a remote desktop server.

Relevant implementation includes:

- `runtime/RuntimeService.kt`: Android foreground-service ownership;
- `runtime/RuntimeManager.kt`: startup, supervision, health, and restart behavior;
- `runtime/RuntimeProcess.kt`: Node/OpenCode process launch;
- `runtime/RuntimeEnv.kt`: runtime environment construction;
- `runtime/RuntimePaths.kt`: executable, data, and storage paths;
- `runtime/PayloadExtractor.kt` and `RuntimeManifest.kt`: payload extraction and validation;
- `runtime/HealthChecker.kt`: readiness based on server health rather than process existence;
- `runtime/LoopbackAudit.kt`: loopback exposure checks;
- `runtime/ServerEngine.kt` and `RuntimeVersion.kt`: current engine identity;
- `security/SecretStore.kt`, `Secrets.kt`, and related classes: protected credentials;
- `phase4/scripts/10-build-payload.sh`: pinned runtime and native tool construction.

The server listens on loopback. Startup includes payload checks, executable preparation, health verification, provider provisioning, and supervised recovery with jittered backoff after unexpected exits. A running process is not treated as equivalent to a healthy server.

### 4.2 Client and state architecture

- `client/OpenCodeApi.kt` implements the local HTTP API surface used by the app.
- `client/OpenCodeEventStream.kt` and `SseAccumulator.kt` consume server events.
- `client/v2/V2Translator.kt` and related v2 mapping code translate OpenCode state into application state.
- `client/Transcript.kt` reduces messages and parts into the visible transcript.
- `client/OpenCodeRepository.kt` owns the shared UI-facing state and operations.
- `ui/AppRoot.kt` is the principal composition and process-level integration point; screens otherwise receive state and callbacks.

### 4.3 Implemented product surface

The reviewed source contains the following implemented or partially implemented surfaces:

- Agent, Chat, and Workflow top-level modes;
- Build and Plan agents;
- custom modes and mode configuration patches;
- approval-gated `propose_mode` behavior through the app’s MCP/mode integration;
- projects and per-project OpenCode instances;
- streaming chat, tool cards, questions, permissions, todos, and steering;
- files, patches, per-turn changes, and diff displays;
- a read-only terminal/console derived from agent shell activity;
- model/provider selection, provider setup, and credential storage;
- GitHub clone/fetch/push support and agent Git access;
- `AGENTS.md` project memory and memory switches;
- skill discovery, creation, import, and display;
- MCP configuration, package-based setup, status, connect, and disconnect;
- web preview, console capture, screenshots, and render probes;
- speech recognition/voice typing and text-to-speech/read-aloud features;
- background-task models, notices, receivers, and runtime supervision;
- drafts, pinned sessions, locks, incognito markers, and session movement;
- transcript and provider caching;
- Android share intake and attachments;
- subagent/worker configuration and live activity derived from child sessions;
- undo/retry through OpenCode’s staged revert/unrevert mechanism and manual context compaction.

### 4.4 Important boundaries and non-equivalences

The following limitations must remain visible in any parity claim:

1. **Chat mode is not an independent tool sandbox.** Chat and custom-mode distinctions are partly prompt-level and app-side metadata, not separate OpenCode security boundaries.
2. **Per-chat GitHub selection is not automatically token isolation.** Credential scope and access must be evaluated separately from the UI association.
3. **Shared-storage access is broad.** `MANAGE_EXTERNAL_STORAGE` is used for the current path-based project model; it is not equivalent to a narrow per-project desktop sandbox.
4. **Agent shell commands are not confined to the project by an Android-enforced filesystem sandbox.** The Android UID boundary and project-path conventions are not the same as per-command filesystem and network isolation.
5. **The terminal surface is read-only.** It presents commands and output captured from agent activity; it is not a general interactive PTY terminal.
6. **The file surface is not a full IDE.** Browsing, displaying, exporting, and reviewing files do not provide language-server refactoring, diagnostics, completion, or a complete editing workflow.
7. **MCP support is not universal.** The runtime brief distinguishes supported local process servers from unsupported remote HTTP/SSE configurations. Desktop-style OAuth and remote transport must not be inferred.
8. **Workflow workers are not automatically isolated parallel desktop sessions.** Child sessions and worker views do not by themselves provide separate worktrees or filesystem boundaries.
9. **OpenCode plugin artifacts are not a complete user-facing plugin/hook platform.** Installation, lifecycle, compatibility, permissions, logs, updates, and failure isolation all matter.
10. **Debug and test harnesses are not a public headless SDK or CI product.**

---

## 5. Desktop reference capabilities

The matrix consolidates the two products into 24 requirements. A requirement represents a user-facing capability, not a particular vendor’s internal implementation.

| ID | Reference requirement | Why it matters |
|---|---|---|
| A1 | Multi-step agent loop | The agent must inspect, act, observe results, and continue across multiple steps. |
| A2 | File, search, and navigation tools | The agent needs reliable repository discovery and file access. |
| A3 | Multi-file editing | Real tasks routinely span several files and must remain coherent. |
| A4 | Shell/build/test execution | The agent must run commands, tests, builds, and debugging workflows. |
| A5 | General toolchain breadth | Desktop development depends on more than one language runtime. |
| A6 | IDE and code intelligence | Completion, diagnostics, navigation, rename, and editor context reduce errors and effort. |
| R1 | Diff review and selective control | Users need to inspect and control individual changes before accepting them. |
| R2 | Undo and checkpoints | Risky agent work requires reliable recovery and restorable states. |
| R3 | Planning and permission modes | Users need graduated autonomy and understandable approval behavior. |
| R4 | OS-enforced execution sandbox | Permissions alone are insufficient if commands can exceed their intended boundary. |
| S1 | Sessions, resume, and fork | Work must survive interruption and support branching investigations. |
| S2 | Context and compaction | Long tasks require context visibility and controlled compaction. |
| S3 | Local Git | Status, diff, commit, branch, history, and related local operations are fundamental. |
| S4 | GitHub and PR workflow | Review, CI status, comments, and merge workflows are part of modern delivery. |
| S5 | Subagents and parallel work | Independent work should be delegable without corrupting the main checkout. |
| E1 | Memory and instructions | Project/user instructions and durable memory improve continuity. |
| E2 | MCP | External tools and data sources require compatible transports, auth, and control. |
| E3 | Skills and commands | Reusable instructions and invocable workflows must be discoverable and controllable. |
| E4 | Plugins and hooks | A desktop ecosystem needs lifecycle extension, compatibility, and failure isolation. |
| E5 | Models, providers, and auth | Users need model choice, reasoning settings, and secure account/provider handling. |
| E6 | Web and multimodal workflows | Browser preview, web context, images, and other modalities support real tasks. |
| E7 | Background and scheduled work | Long-running and recurring tasks must survive beyond one foreground interaction. |
| E8 | Headless, scripting, SDK, and CI | Desktop coding tools can be automated and integrated into delivery pipelines. |
| E9 | Desktop-class workspace | Terminal, editor, diff, preview, panes, windows, and input methods make the capabilities operable together. |

---

## 6. Weighted feature matrix

“Factor” is the implementation score. “Points” equals weight multiplied by factor. All rows apply to both references unless separate Claude and Codex factors are shown.

### 6.1 Agent and tools

| ID | Capability | Weight | Claude factor | Codex factor | Claude points | Codex points | Current evidence and remaining gap |
|---|---|---:|---:|---:|---:|---:|---|
| A1 | Multi-step agent loop | 10 | 1.00 | 1.00 | 10.00 | 10.00 | **Full/inherited.** OpenCode owns the loop; Android hosts it and renders streamed messages, tools, questions, permissions, and status through REST/SSE. |
| A2 | File, search, and navigation tools | 5 | 1.00 | 1.00 | 5.00 | 5.00 | **Full/inherited.** OpenCode file/search tools plus bundled native utilities and the Android file surface. |
| A3 | Multi-file editing | 7 | 1.00 | 1.00 | 7.00 | 7.00 | **Full/inherited.** OpenCode write/edit/patch tools operate on real project files; Android exposes tool state, changes, and patches. |
| A4 | Shell/build/test execution | 8 | 0.55 | 0.55 | 4.40 | 4.40 | **Partial.** Real commands and native tools run, and noexec paths have an interpreter fallback. The terminal UI is read-only, there is no general PTY, and Android/noexec/ARM64 constraints reduce desktop equivalence. |
| A5 | General toolchain breadth | 6 | 0.25 | 0.25 | 1.50 | 1.50 | **Partial.** Node, npm, Python, Git, ripgrep, OpenSSH, shell tools, jq, and related utilities are present. Arbitrary desktop SDKs, a full JDK, Docker, many native packages, and normal package-manager assumptions are absent or constrained. |
| A6 | IDE and code intelligence | 4 | 0.00 | 0.00 | 0.00 | 0.00 | **Absent.** No complete language-server/LSP workflow, IDE bridge, diagnostics model, refactoring UI, or editor-context integration was found. |
|  | **Subtotal** | **40** |  |  | **27.90** | **27.90** | **69.75% of this category** |

### 6.2 Review, safety, and control

| ID | Capability | Weight | Claude factor | Codex factor | Claude points | Codex points | Current evidence and remaining gap |
|---|---|---:|---:|---:|---:|---:|---|
| R1 | Diff review and selective control | 6 | 0.50 | 0.50 | 3.00 | 3.00 | **Partial.** `ChangesScreen`, `WorkLog`, and tool metadata expose files, counts, and patches. Per-hunk accept/reject, line comments, review findings, and selective application are not complete. |
| R2 | Undo and checkpoints | 4 | 0.50 | 0.75 | 2.00 | 3.00 | **Partial.** `revert`/`unrevert`, undo/retry, transcript handling, and file restoration exist. A desktop-style visual checkpoint timeline, named restore points, and branchable recovery workflow are not complete. Codex’s checkpoint-oriented reference is credited slightly more closely. |
| R3 | Planning and permission modes | 5 | 0.75 | 0.75 | 3.75 | 3.75 | **Mostly partial-to-full.** Build/Plan, permission policy, questions, approvals, and custom modes exist. Classifier/auto behavior and the complete semantics of each desktop mode are not equivalent. |
| R4 | OS-enforced execution sandbox | 5 | 0.25 | 0.25 | 1.25 | 1.25 | **Minimal/partial.** Loopback checks, payload validation, executable sealing, and the Android UID boundary provide real protection. They do not provide a per-project filesystem/network sandbox around every agent command. |
|  | **Subtotal** | **20** |  |  | **10.00** | **11.00** | **Claude 50.00%; Codex 55.00%** |

### 6.3 Sessions, context, Git, and collaboration

| ID | Capability | Weight | Claude factor | Codex factor | Claude points | Codex points | Current evidence and remaining gap |
|---|---|---:|---:|---:|---:|---:|---|
| S1 | Sessions, resume, and fork | 5 | 0.80 | 0.80 | 4.00 | 4.00 | **Mostly complete.** Create/list/switch/delete, persistence, drafts, pins, locks, incognito markers, and movement exist. Desktop-equivalent share/fork and complete session-branch workflows are not uniformly exposed. |
| S2 | Context and compaction | 4 | 1.00 | 1.00 | 4.00 | 4.00 | **Full/inherited.** OpenCode supplies history and compaction; Android exposes manual compaction and maintains transcript/provider state. |
| S3 | Local Git | 4 | 0.75 | 0.75 | 3.00 | 3.00 | **Mostly complete.** Real Git operations and app/agent integration exist. Worktree lifecycle, advanced branch workflows, and some desktop operations are not fully exposed. |
| S4 | GitHub and PR workflow | 4 | 0.50 | 0.50 | 2.00 | 2.00 | **Partial.** GitHub connectivity, repository operations, clone/fetch/push, and access controls exist. Complete PR review, CI monitoring, auto-fix, and merge-when-ready workflows remain. |
| S5 | Subagents and parallel work | 5 | 0.60 | 0.60 | 3.00 | 3.00 | **Partial.** Worker configuration, child sessions, subagent calls, and live activity are implemented. Worktree-isolated parallel sessions and complete desktop task management are not. |
|  | **Subtotal** | **22** |  |  | **16.00** | **16.00** | **72.73% of this category** |

### 6.4 Extensibility, automation, and workspace

| ID | Capability | Weight | Claude factor | Codex factor | Claude points | Codex points | Current evidence and remaining gap |
|---|---|---:|---:|---:|---:|---:|---|
| E1 | Memory and instructions | 3 | 0.75 | 0.75 | 2.25 | 2.25 | **Mostly complete.** `AGENTS.md`, project memory, and memory switches exist. Desktop-style automatic memory and complete environment/instruction editing are not equivalent. |
| E2 | MCP | 4 | 0.60 | 0.60 | 2.40 | 2.40 | **Partial.** Local configuration, package setup, status, connect/disconnect, and tool integration exist. Remote HTTP/SSE and complete OAuth/auth workflows remain constrained. |
| E3 | Skills and commands | 4 | 0.50 | 0.50 | 2.00 | 2.00 | **Partial.** `SkillCatalog`, `SKILL.md` creation/import, settings, and the skill tool exist. A complete slash-command palette, arguments, autocomplete, scopes, reload, and compatibility lifecycle are missing. |
| E4 | Plugins and hooks | 5 | 0.00 | 0.00 | 0.00 | 0.00 | **Absent at the product-parity level.** No complete user-facing, desktop-compatible plugin/hook lifecycle with permissions, logs, updates, and crash isolation was found. Embedded plugin artifacts do not close this row. |
| E5 | Models, providers, and auth | 3 | 0.80 | 0.80 | 2.40 | 2.40 | **Mostly complete.** Provider catalog/setup, secure key storage, model selection, variants, defaults, and refresh behavior exist. Some account/OAuth and provider-specific desktop flows differ. |
| E6 | Web and multimodal workflows | 4 | 0.75 | 0.75 | 3.00 | 3.00 | **Mostly partial-to-full.** Web preview, console/screenshot support, attachments, share intake, webfetch through the engine, voice typing, and TTS exist. Full desktop browser automation, computer use, and all image workflows are not equivalent. |
| E7 | Background and scheduled work | 3 | 0.35 | 0.35 | 1.05 | 1.05 | **Partial.** Foreground runtime supervision, background-task state, notices, and receivers exist. General scheduled tasks, recurring automation, and complete long-running task semantics remain. |
| E8 | Headless, scripting, SDK, and CI | 4 | 0.00 | 0.00 | 0.00 | 0.00 | **Absent.** No supported public CLI, non-interactive automation contract, SDK, or CI action was found. Internal harnesses are not a public automation product. |
| E9 | Desktop-class workspace | 5 | 0.20 | 0.20 | 1.00 | 1.00 | **Minimal.** Compose provides useful phone-native screens, files, changes, preview, and a read-only console. A full editor, interactive terminal, configurable panes/windows, mature tablet/DeX workflow, and desktop-style computer use are absent. |
|  | **Subtotal** | **35** |  |  | **14.10** | **14.10** | **40.29% of this category** |

---

## 7. Score calculations and category subtotals

### 7.1 Category results

| Category | Weight | Claude points | Claude category parity | Codex points | Codex category parity |
|---|---:|---:|---:|---:|---:|
| Agent and tools | 40 | 27.90 | 69.75% | 27.90 | 69.75% |
| Review, safety, and control | 20 | 10.00 | 50.00% | 11.00 | 55.00% |
| Sessions, context, Git, and collaboration | 22 | 16.00 | 72.73% | 16.00 | 72.73% |
| Extensibility, automation, and workspace | 35 | 14.10 | 40.29% | 14.10 | 40.29% |
| **Total** | **117** | **68.00** | **58.12%** | **69.00** | **58.97%** |

### 7.2 Claude Code calculation

```text
Agent/tools:       10 + 5 + 7 + 4.40 + 1.50 + 0     = 27.90
Review/safety:      3 + 2 + 3.75 + 1.25             = 10.00
Sessions/collab:    4 + 4 + 3 + 2 + 3                = 16.00
Extensibility:      2.25 + 2.40 + 2 + 0 + 2.40
                    + 3 + 1.05 + 0 + 1               = 14.10

Total = 27.90 + 10.00 + 16.00 + 14.10 = 68.00
Parity = 68 / 117 × 100 = 58.119658119…%
```

### 7.3 Codex calculation

```text
Agent/tools:       10 + 5 + 7 + 4.40 + 1.50 + 0     = 27.90
Review/safety:      3 + 3 + 3.75 + 1.25             = 11.00
Sessions/collab:    4 + 4 + 3 + 2 + 3                = 16.00
Extensibility:      2.25 + 2.40 + 2 + 0 + 2.40
                    + 3 + 1.05 + 0 + 1               = 14.10

Total = 27.90 + 11.00 + 16.00 + 14.10 = 69.00
Parity = 69 / 117 × 100 = 58.974358974…%
```

### 7.4 Combined calculation

```text
Combined = (68 + 69) / (117 + 117) × 100
         = 137 / 234 × 100
         = 58.547008547…%
```

### 7.5 Fully absent weight

The three zero-scored requirements are:

| Requirement | Weight |
|---|---:|
| IDE and code intelligence | 4 |
| Plugins and hooks | 5 |
| Headless, scripting, SDK, and CI | 4 |
| **Total** | **13** |

These alone represent `13 / 117 = 11.11%` of the total available weight per product. The rest of the missing percentage comes from partial scores, not just from these three absent rows.

---

## 8. Gap analysis and architectural interpretation

### 8.1 The engine is stronger than the workbench

The embedded OpenCode engine gives the app a strong agent foundation. The weaker layer is the surrounding professional workbench: selective review, code intelligence, interactive execution, isolation, extensibility, and automation.

This means that adding more chat UI or another settings page will not materially improve desktop parity. The highest-value work improves the user’s ability to **control, verify, isolate, and automate real software changes**.

### 8.2 Safety must be enforced, not only displayed

A permission dialog is useful, but it is not equivalent to an operating-system boundary. The current broad shared-storage model and agent shell access require a stronger design:

- per-project readable/writable roots;
- explicit handling of additional directories;
- network policy for spawned commands where supported;
- secret isolation by project and execution backend;
- a clear audit record of command, working directory, backend, and policy;
- safe behavior when the sandbox cannot start.

### 8.3 Parallel agents need filesystem isolation

Multiple child sessions are not sufficient for safe parallelism. Two agents editing the same checkout can still conflict even if their conversations are separate. Worktree or equivalent copy isolation must be part of the parallel-work feature.

### 8.4 Android constraints require honest execution choices

Some desktop toolchains cannot be made universally available as native Android ARM64 binaries. The product should not pretend otherwise. A strong solution is an explicit execution-backend abstraction:

1. **Local Android:** bundled and verified tools;
2. **SSH:** a user-controlled development machine; and
3. **Remote/cloud runner:** an isolated build environment for heavier tasks.

The session, diff, permission, and review experience should remain consistent while the UI clearly identifies where commands run.

### 8.5 Compatibility matters more than inventing a new extension format

A new plugin API can be valuable, but it does not automatically create parity with Claude Code or Codex. Parity requires documented compatibility or migration for the relevant public skills, commands, MCP configurations, plugin manifests, and hook events, backed by compatibility tests.

### 8.6 A literal 100% is different from a sensible mobile target

Closing the last few points requires complete compatibility, broad toolchains, full IDE behavior, and a highly capable multi-pane workspace. Some of that work has limited phone-only value. The recommended product target is therefore **90–96%**, while retaining the original 100-point destination as an honest long-term benchmark.

---

## 9. Implementation roadmap

## Phase 0 — Establish reproducible evidence and quality gates

No parity increase should be claimed from this phase alone. It makes every later increase auditable.

### Required work

- Restore a reproducible JDK 17/Android SDK/Gradle build in CI.
- Build or retrieve the pinned runtime payload through a documented, checksum-verified process.
- Run JVM tests and instrumentation tests against the current runtime generation.
- Add at least one ARM64 physical-device gate and an emulator gate.
- Exercise cold start, warm start, process death, server kill, storage pressure, and network loss.
- Add an end-to-end coding scenario:

```text
open repository
→ inspect files
→ run a failing test
→ edit multiple files
→ rerun the test
→ review the diff
→ accept/reject changes
→ commit and push
```

- Link every matrix row to source paths, tests, and known limitations.
- Separate current-generation evidence from historical Bun/OpenCode 1.x evidence.

### Exit criteria

- A clean checkout can be built from documented inputs.
- The exact tested commit and runtime manifest are recorded.
- Test failures are visible; skips are not counted as passes.
- A release-shaped artifact passes the same critical smoke scenarios as the debug artifact.

---

## Phase 1 — Make agent changes reviewable, reversible, and isolated

This phase targets the trust and control layer.

### 1.1 Selective diff review

Implement:

- file-by-file and hunk-by-hunk diff navigation;
- accept/reject per hunk and per file;
- line/range comments attached to the next agent instruction;
- review findings grouped by file and severity;
- “fix this finding” and “apply remaining fixes” actions;
- a clear model of the baseline against which each hunk is applied;
- conflict handling when the file changes while a review is open.

### 1.2 Checkpoint and recovery center (REV-03, rewritten 2026-12-09: server routes only)

The app uses only what the OpenCode server (protocol of the pinned v2.4.5 engine) provides. Nothing is restored by the phone.

Server capabilities used:

- restore to a prompt: `POST /api/session/:id/revert/stage` (`messageID`). The server restores the files from its own snapshots and moves the boundary. A second restore moves the boundary again; the server keeps the original snapshot. **Device: confirmed 2026-12-09 (files restored).**
- return to the latest state: `DELETE /api/session/:id/revert`. The server puts the staged files back. Shown as the newest prompt's circle (the separate button was removed). **Device: not yet confirmed.**
- trim the later prompts: `POST /api/session/:id/revert/commit`. Implemented (the "Trim prompts" switch). **Device: not yet confirmed.**
- sending a new prompt from a restored point: the server commits the staged revert before it admits the prompt. It deletes the later messages and clears the marker, and the app drops the undone prompts from the Diff. The files stay where the restore left them. Claude Code behaves the same way for the conversation: its rewound messages are saved away when you send the next prompt, and the restored files stay. **Device: not yet confirmed.**
- fork a session before a prompt: `POST /api/session/:id/fork` with `before`. The new session has the chat before that prompt. **It does not restore files:** the server copies the history only, and the project folder is shared, so the files stay as they are now (owner-approved, 2026-12-09). The menu on each prompt offers it ("Fork from before this prompt"); the notice says the files were not rolled back. **Device: not yet confirmed.**
- per-prompt diffs: `GET /api/session/:id/diff?from=` (already shown on the timeline).

Not built, because the server has no such route: named checkpoints, checkpoints stored outside the session, and linking a checkpoint to a test result. Any of these needs a server feature first.

Acceptance: restore, return to latest and repeated restores work on a device against the pinned server, and the log shows `DELETE .../revert` and `POST .../revert/stage` with a 2xx answer. Status 2026-12-09: restore confirmed on the device; return, repeated restore, trim and the fork control still to confirm.

### 1.3 Enforced execution policy

Implement:

- per-project read/write roots;
- explicit grants for additional directories;
- a safer default than broad all-files access for new installations;
- per-project credential scope;
- command/network audit records;
- policy enforcement around spawned processes, not only tool-level prompts;
- fail-closed or clearly degraded behavior when the requested sandbox cannot start.

### 1.4 Session, Git, and GitHub completion

Implement:

- complete fork/resume/share semantics where supported;
- branch and history operations needed by the review workflow;
- worktree create/list/switch/remove;
- one isolated worktree per parallel agent session;
- PR status, review comments, CI checks, auto-fix, and merge-when-ready behavior;
- protection against two sessions silently editing the same checkout.

**Status 2026-12-12 (GIT-01, client layer only).** The pinned engine (v2.4.5, read from the upstream source archive) has worktree routes: `GET`/`POST`/`DELETE /api/worktree` and `POST /api/worktree/refresh`. `client/WorktreeApi.kt` builds and reads them, and `OpenCodeApi` calls them (`worktrees`, `createWorktree`, `removeWorktree`, `refreshWorktrees`). `removeWorktree` never forces by itself. A session is bound to a worktree by `createSession(locationDirectory = …)`, which sends the server's `location` (no new route). Unit tests: `WorktreeApiTest`. **UI added 2026-12-13 (owner-approved scope: list, create, remove, session picker).** The open project's menu has *Worktrees* (`ui/projects/WorktreeDialog.kt`): it lists the worktrees, creates one by branch name, removes one (a second answer is needed when the server reports uncommitted work), and *New chat here* starts a chat bound to that folder (`startChatInWorktree`, the server's `location`). Only the open project is offered, because its server is the only one the app reaches. **Not done:** the two-agent isolation check (E2E-04), and worktrees of projects that are not open. Device: not tested; CI verifies the build.

---

## Phase 2 — Build a real development workbench

### 2.1 Interactive terminal

Replace the read-only console’s limitations with a PTY-backed terminal while retaining the agent command log as a separate view:

- multiple terminal tabs;
- interactive stdin and process lifecycle;
- terminal resize and ANSI rendering;
- Ctrl/Alt and hardware-keyboard support;
- copy/paste, selection, search, and scrollback;
- background execution with notification and reattachment;
- explicit local/SSH/remote backend identity.

### 2.2 Toolchain and execution backends

- Keep a verified local bundle for Node, npm, Python, Git, ripgrep, and shell utilities.
- Add versioned, checksum-verified optional tool bundles where legally and technically feasible.
- Introduce the local/SSH/remote execution abstraction.
- Preserve environment, working directory, command identity, and output streaming across backends.
- Report unsupported local tools honestly and offer a remote route instead of a fake success.

### 2.3 Editor and code intelligence

- editable files with save/autosave and external-change conflict handling;
- syntax highlighting, search/replace, tabs, and keyboard navigation;
- LSP lifecycle management and per-project server configuration;
- completion, hover, definition, references, rename, formatting, and diagnostics;
- initial language targets: TypeScript/JavaScript, Python, Kotlin, JSON, and Markdown;
- “send diagnostic/selection to agent” and “open agent edit in editor” actions;
- remote language servers when local ARM64 execution is unavailable.

### 2.4 Workspace and background operation

- tablet/foldable/DeX multi-pane layouts;
- chat, editor, terminal, diff, files, and preview panes;
- persistent layout per project;
- hardware keyboard/mouse and external-display behavior;
- long-running task notifications and resumable output;
- scheduled/recurring task primitives with explicit permission and audit behavior.

---

## Phase 3 — Complete the ecosystem and automation surface

### 3.1 Plugins and hooks

Implement a versioned extension platform with:

- session start/end;
- prompt submission and preprocessing;
- before/after tool calls;
- file-change events;
- permission requests;
- stop, error, and notification events;
- per-plugin permissions and user consent;
- logs, timing, timeout, disable, uninstall, and update;
- crash/hang isolation;
- compatibility/import tests for relevant public Claude Code and Codex formats.

### 3.2 Skills and commands

- slash-command picker and autocomplete;
- typed arguments and validation;
- project/user scopes and enable/disable;
- live reload without a full runtime restart where safe;
- visible indication of which skill/command was loaded;
- source path and resource visibility;
- compatibility tests for supported public skill formats.

### 3.3 MCP completion

- local stdio servers;
- remote HTTP/SSE through a supported implementation or an explicit app-managed bridge;
- OAuth/authentication flows and secure secret storage;
- health, reconnect, timeout, and actionable error reporting;
- per-server and per-tool permissions;
- no claim of remote support until a real remote fixture passes.

### 3.4 Headless, SDK, scripting, and CI

- documented machine-readable local API;
- host-callable CLI, initially through `adb` if appropriate;
- JSON/JSONL event output and meaningful process exit codes;
- non-interactive permission policies;
- prompt-from-file and session resume;
- cancellation and artifact collection;
- a versioned SDK;
- a CI/GitHub Action or equivalent runner integration;
- secret redaction and deterministic logs.

---

## Phase 4 — Close the final compatibility and workspace gaps

Reaching 100% requires every row to reach 1.00 under the unchanged rubric:

- shell/build/test reaches full required behavior;
- toolchain coverage reaches the reference requirement locally or through an explicitly equivalent remote backend;
- IDE/LSP workflows are complete;
- plugin/hook compatibility and lifecycle are complete;
- headless/SDK/CI coverage is complete;
- the multi-pane workspace is complete for the supported desktop-class form factors;
- all acceptance gates pass on the exact release candidate.

If the product intentionally stops before this point, the final report should state the achieved score and the remaining rows rather than silently changing the denominator.

---

## 10. Detailed engineering backlog

The following backlog converts the roadmap into implementable work packages. “Done” requires tests and user-visible behavior, not only a new class or API wrapper.

| ID | Priority | Work package | Main changes | Matrix rows | Minimum acceptance evidence |
|---|---|---|---|---|---|
| VER-01 | P0 | Reproducible build | Pin toolchain inputs; document payload acquisition; build current source in CI. | All | Clean CI build records commit, hashes, and artifacts. |
| VER-02 | P0 | Current test evidence | Run JVM/instrumentation/device gates on the Node 26/OpenCode 2.2.5 generation. | All | Published pass/fail/skip report with no historical substitution. |
| REV-01 | P1 | Hunk-level review | Parse/apply/reject individual hunks; preserve baseline and detect conflicts. | R1 | Multi-file fixture accepts one hunk, rejects another, and produces the expected tree. |
| REV-02 | P1 | Review comments | Attach comments to file/line/range and submit them as structured agent feedback. | R1, S4 | Comments survive recomposition and produce a revised diff. |
| REV-03 | P1 | Checkpoint timeline | Restore to a prompt, return to latest, trim, and fork before a prompt, using only the server's revert and fork routes. Named checkpoints are not on the server and are not built. | R2, S1 | Restore, return to latest and repeated restores work on a device; the log shows `DELETE .../revert` and `POST .../revert/stage` answered 2xx. |
| SEC-01 | P1 | Command sandbox | Enforce per-project filesystem roots and explicit extra-directory grants. | R4, A4 | Adversarial path-escape tests fail; allowed project operations pass. |
| SEC-02 | P1 | Storage/secret scope | Reduce broad default access; isolate credentials by project/backend. | R4, E5 | One project cannot read another project’s granted secrets or files. |
| GIT-01 | P1 | Worktree manager | Create/list/switch/remove worktrees and bind sessions to them. | S3, S5 | Two agents edit separate worktrees without cross-contamination. |
| GIT-02 | P1 | PR/CI workflow | Show PR state, comments, checks; support auto-fix and merge-when-ready. | S4 | A test repository exercises failing check → fix → green check → merge gate. |
| SES-01 | P1 | Session branching | Complete fork/resume/share semantics and checkpoint-linked branches. | S1, R2 | Interrupted and forked sessions restore the correct messages and files. |
| EXE-01 | P2 | Interactive PTY | Add terminal sessions, resize, ANSI, input, tabs, and reattachment. | A4, E9 | An interactive command and a long-running process work across background/foreground. |
| EXE-02 | P2 | Toolchain manager | Versioned optional tool bundles with hashes and compatibility reporting. | A5 | Install/verify/remove fixture works without mutating the sealed runtime. |
| EXE-03 | P2 | Remote backends | Add SSH and remote-runner execution behind one repository/UI abstraction. | A4, A5, E9 | Same task runs locally and remotely with explicit backend identity and equivalent diffs. |
| IDE-01 | P2 | Editor core | Editing, saving, autosave, conflict handling, tabs, search, and keyboard support. | A6, E9 | External modification conflict is detected and no data is silently overwritten. |
| IDE-02 | P2 | LSP integration | Completion, navigation, references, rename, formatting, and diagnostics. | A6 | Language fixtures pass for each supported language server. |
| WRK-01 | P2 | Multi-pane workspace | Tablet/DeX panes for chat/editor/terminal/diff/preview and saved layouts. | E9 | Layout survives restart and supports keyboard/mouse/external display. |
| BG-01 | P2 | Background/scheduling | Durable task queue, notifications, cancellation, retry, and schedules. | E7 | Process death and reboot behavior matches the documented task policy. |
| EXT-01 | P3 | Plugin runtime | Versioned API, permissions, lifecycle, logs, timeout, update, and isolation. | E4 | Malicious/hanging plugin fixtures cannot crash or block the host indefinitely. |
| EXT-02 | P3 | Hook compatibility | Implement documented hook events and compatibility/import tests. | E4 | Supported public fixtures produce the same allow/block/modify outcomes. |
| EXT-03 | P3 | Skills/commands | Picker, arguments, scopes, reload, visibility, and compatibility. | E3 | Project/user commands execute with validated arguments and visible provenance. |
| MCP-01 | P3 | Remote MCP/auth | HTTP/SSE or supported bridge, OAuth, secrets, reconnect, and tool permissions. | E2 | Real local and remote fixtures pass, including auth failure and reconnect. |
| AUT-01 | P3 | Headless CLI/API | JSONL output, exit codes, non-interactive policy, resume, cancel, artifacts. | E8 | A host script runs a complete task without UI interaction and parses the result. |
| AUT-02 | P3 | SDK and CI | Versioned SDK and CI action/runner integration with redaction. | E8 | A clean CI job runs tests, collects artifacts, and fails on agent/test failure. |
| MEM-01 | P2 | Memory completion | Automatic memory controls, provenance, editing, and project/user scope. | E1 | User can inspect, edit, disable, and delete every durable memory source. |
| MOD-01 | P2 | Provider/auth completion | Missing account/OAuth flows and reasoning/model controls. | E5 | Provider fixtures cover add, refresh, switch, revoke, and failure states. |
| WEB-01 | P2 | Browser/multimodal completion | Browser actions, image context, preview diagnostics, and permission boundaries. | E6 | Browser fixture performs navigation/inspection without exposing unintended app data. |
| A11Y-01 | P1–P3 | Accessibility and input | Touch targets, screen-reader labels, font scaling, keyboard traversal. | E9 and all UI | Accessibility checks pass for every new workbench surface. |

### Cross-cutting requirements for every work package

- No secret in logs, fixtures, screenshots, or crash reports.
- No silent fallback from a stronger security policy to a weaker one.
- No “success” state when a process, patch, or remote action actually failed.
- Configuration must be recoverable if malformed.
- Process death must not corrupt sessions, checkpoints, or task state.
- New UI must remain usable on a phone even when a tablet/DeX layout is added.
- Source comments and user-facing strings must describe actual behavior.
- Documentation and the parity matrix must be updated in the same change.

---

## 11. Roadmap score projections

These projections are **conditional scenarios**, not delivery promises. A phase earns its projected points only when its target scores are implemented and pass the acceptance gates. The values below were recalculated directly from the target-score maps; they supersede the slightly less precise intermediate estimates used during discussion.

### 11.1 Phase 1 target scores and gain

| Row | Baseline | Phase 1 target | Weighted gain |
|---|---:|---:|---:|
| Diff review | 0.50 | 1.00 | +3.00 |
| Sandbox | 0.25 | 0.75 | +2.50 |
| Planning/permissions | 0.75 | 1.00 | +1.25 |
| Undo/checkpoints, Claude | 0.50 | 1.00 | +2.00 |
| Undo/checkpoints, Codex | 0.75 | 1.00 | +1.00 |
| Sessions | 0.80 | 1.00 | +1.00 |
| Local Git | 0.75 | 1.00 | +1.00 |
| Subagents/parallel work | 0.60 | 0.90 | +1.50 |
| GitHub/PR | 0.50 | 0.85 | +1.40 |

Result:

```text
Claude: 68.00 + 13.65 = 81.65 / 117 = 69.786325%
Codex:  69.00 + 12.65 = 81.65 / 117 = 69.786325%
```

### 11.2 Phase 2 target scores and gain

| Row | Phase 1 state | Phase 2 target | Weighted gain |
|---|---:|---:|---:|
| Shell/build/test | 0.55 | 0.90 | +2.80 |
| Toolchain breadth | 0.25 | 0.85 | +3.60 |
| Sandbox | 0.75 | 1.00 | +1.25 |
| IDE/code intelligence | 0.00 | 0.75 | +3.00 |
| Desktop workspace | 0.20 | 0.75 | +2.75 |
| Web/multimodal | 0.75 | 1.00 | +1.00 |
| Memory | 0.75 | 1.00 | +0.75 |
| Models/providers/auth | 0.80 | 1.00 | +0.60 |
| Background/scheduling | 0.35 | 0.75 | +1.20 |
| Subagents/parallel work | 0.90 | 1.00 | +0.50 |
| GitHub/PR | 0.85 | 1.00 | +0.60 |

Phase gain: **18.05 points per product**.

```text
Both products: 81.65 + 18.05 = 99.70 / 117 = 85.213675%
```

### 11.3 Phase 3 target scores and gain

| Row | Phase 2 state | Phase 3 target | Weighted gain |
|---|---:|---:|---:|
| MCP | 0.60 | 1.00 | +1.60 |
| Skills/commands | 0.50 | 1.00 | +2.00 |
| Plugins/hooks | 0.00 | 0.75 | +3.75 |
| Headless/SDK/CI | 0.00 | 0.75 | +3.00 |
| Desktop workspace | 0.75 | 0.90 | +0.75 |
| Background/scheduling | 0.75 | 1.00 | +0.75 |
| Toolchain breadth | 0.85 | 0.95 | +0.60 |
| Shell/build/test | 0.90 | 0.95 | +0.40 |

Phase gain: **12.85 points per product**.

```text
Both products: 99.70 + 12.85 = 112.55 / 117 = 96.196581%
```

### 11.4 Phase 4 final gain

| Row | Phase 3 state | Final target | Weighted gain |
|---|---:|---:|---:|
| Shell/build/test | 0.95 | 1.00 | +0.40 |
| Toolchain breadth | 0.95 | 1.00 | +0.30 |
| IDE/code intelligence | 0.75 | 1.00 | +1.00 |
| Plugins/hooks | 0.75 | 1.00 | +1.25 |
| Headless/SDK/CI | 0.75 | 1.00 | +1.00 |
| Desktop workspace | 0.90 | 1.00 | +0.50 |

Final gain: **4.45 points per product**.

```text
Both products: 112.55 + 4.45 = 117.00 / 117 = 100%
```

### 11.5 Projection summary

| Milestone | Claude weighted points | Claude parity | Codex weighted points | Codex parity |
|---|---:|---:|---:|---:|
| Current baseline | 68.00 | 58.12% | 69.00 | 58.97% |
| After Phase 1 | 81.65 | 69.79% | 81.65 | 69.79% |
| After Phase 2 | 99.70 | 85.21% | 99.70 | 85.21% |
| After Phase 3 | 112.55 | 96.20% | 112.55 | 96.20% |
| After Phase 4 | 117.00 | 100.00% | 117.00 | 100.00% |

The convergence after Phase 1 occurs because the scenario gives Codex a smaller remaining undo/checkpoint gain: its baseline is already 0.75 versus Claude’s 0.50.

---

## 12. Acceptance gates and score-change policy

### 12.1 Mandatory end-to-end scenarios

| Gate | Scenario | Required proof |
|---|---|---|
| E2E-01 | Real repository bug fix | Agent runs a failing test, edits multiple files, reruns successfully, and leaves a reviewable diff. |
| E2E-02 | Selective review | User accepts one hunk, rejects another, comments on a line, and receives a corrected revision. |
| E2E-03 | Checkpoint recovery | User restores a checkpoint containing new, modified, and deleted files, then forks the session. |
| E2E-04 | Parallel isolation | Two sessions work in separate worktrees and merge without reading or overwriting each other’s uncommitted files. |
| E2E-05 | Sandbox escape resistance | Commands attempting path, symlink, credential, and working-directory escapes are denied or explicitly approved. |
| E2E-06 | Process death | Android kills the app/server during a turn; restart preserves truthful session, task, and file state. |
| E2E-07 | Interactive execution | A PTY command requiring input, resize, cancellation, and background reattachment works. |
| E2E-08 | Remote execution | The same task runs through SSH/remote backend with visible location and no false local-toolchain claim. |
| E2E-09 | IDE workflow | Diagnostics, definition, references, rename, and agent-opened edits work for each supported language. |
| E2E-10 | Extension safety | A crashing, hanging, or over-privileged plugin/hook is isolated and reported. |
| E2E-11 | MCP interoperability | Local and remote servers pass auth, reconnect, tool discovery, invocation, and denial tests. |
| E2E-12 | Headless CI | A clean CI runner executes non-interactively, emits parseable events, returns the right exit code, and uploads artifacts. |
| E2E-13 | Workspace | Phone and tablet/DeX layouts preserve state and expose all core workflows with touch and keyboard/mouse. |
| E2E-14 | Accessibility/security | Screen reader, font scaling, keyboard traversal, redaction, and permission denial paths pass. |

### 12.2 Rules for increasing a score

A matrix score may be increased only when all of the following are true:

1. the implementation is present in the exact assessed revision;
2. the user can reach and control the feature without internal test-only knowledge;
3. success, failure, cancellation, and permission-denied states are represented honestly;
4. relevant unit/integration/device tests pass;
5. security and storage implications have been reviewed;
6. the source map and this document are updated; and
7. the evidence is not inherited from an older runtime generation without revalidation.

### 12.3 Rules against inflating the result

Do not:

- count an unused server route as a complete feature;
- count a read-only console as an interactive terminal;
- count a prompt-level mode as a sandbox;
- count per-chat repository selection as credential isolation;
- count a seeded package as a working plugin ecosystem;
- count an internal debug harness as a public SDK;
- remove a difficult requirement without publishing a new rubric and recalculating the old score under that rubric;
- report “100% of supported mobile features” as though it were 100% of the original desktop benchmark.

---

## 13. Recommended delivery order

The recommended order is:

```text
Reproducible evidence
→ selective diff review and checkpoints
→ enforced sandbox and credential scope
→ worktrees and PR/CI
→ interactive terminal and toolchain/backends
→ editor and LSP
→ multi-pane workspace and durable background work
→ plugins/hooks and skills/commands
→ complete MCP
→ headless/SDK/CI
→ final compatibility closure
```

### First implementation milestone

The best first product milestone is:

> **A user can ask the agent for a multi-file change, run the relevant tests, accept or reject individual hunks, comment on the diff, restore a checkpoint, and run two sessions in isolated worktrees without cross-contamination.**

This milestone is preferable to a visual redesign because it improves the rows that most directly affect trust: review, recovery, execution safety, Git, and parallel work. It also creates the foundation required for credible PR automation and higher autonomy.

### Practical target

- **Near-term:** complete Phase 0 and Phase 1; target approximately **70%** under this rubric.
- **Strong mobile development product:** complete Phase 2; target approximately **85%**.
- **Desktop-class functional product:** complete Phase 3; target approximately **96%**.
- **Literal benchmark completion:** complete Phase 4 without changing the rubric.

The final product decision should weigh the cost of the last 4% against phone-specific usability. That is a product choice, not a reason to misstate the measured parity.

---

## Appendix A: source map

The following paths are the principal implementation evidence used for this baseline. They are starting points for the next audit, not a substitute for reading the complete call path.

| Area | Source paths |
|---|---|
| Application composition | `app/src/main/java/ai/opencode/android/ui/AppRoot.kt`, `AppContainer.kt`, `MainActivity.kt` |
| Runtime service and supervision | `runtime/RuntimeService.kt`, `runtime/RuntimeManager.kt`, `runtime/RuntimeStateMachine.kt`, `runtime/RestartBackoff.kt` |
| Engine/process launch | `runtime/RuntimeProcess.kt`, `runtime/RuntimeEnv.kt`, `runtime/RuntimePaths.kt`, `runtime/ServerEngine.kt`, `runtime/RuntimeVersion.kt` |
| Payload integrity | `runtime/PayloadExtractor.kt`, `runtime/RuntimeManifest.kt`, `harness/sealed/*`, `phase4/scripts/10-build-payload.sh` |
| Health and loopback | `runtime/HealthChecker.kt`, `runtime/LoopbackAudit.kt`, `client/LoopbackGuard.kt` |
| REST/SSE and translation | `client/OpenCodeApi.kt`, `client/OpenCodeEventStream.kt`, `client/SseAccumulator.kt`, `client/v2/V2Translator.kt`, `client/Transcript.kt` |
| Shared state and operations | `client/OpenCodeRepository.kt`, `client/WorkLog.kt`, `client/SubagentCalls.kt` |
| Modes and permissions | `client/AppModes.kt`, `client/CustomModes.kt`, `client/CustomModeAgent.kt`, `client/CustomModePatches.kt`, `client/ModeBlocks.kt`, `client/ModeProposals.kt`, `runtime/GlobalConfigDefaults.kt` |
| Undo/compaction | `client/OpenCodeApi.kt` (`revert`, `unrevert`, `summarizeSession`), `client/OpenCodeRepository.kt` |
| Changes and files | `ui/changes/ChangesScreen.kt`, `ui/files/FilesScreen.kt`, `client/ToolMeta.kt`, `client/ToolInputPreview.kt` |
| Read-only terminal | `ui/terminal/TerminalScreen.kt`, `client/WorkLog.kt` |
| Sessions and UI metadata | `client/Drafts.kt`, `client/SessionPins.kt`, `client/SessionLocks.kt`, `client/IncognitoMarks.kt`, `client/ChatMove.kt` |
| Projects/storage | `projects/*`, `runtime/StorageChoice.kt`, `runtime/StorageMode.kt`, `runtime/RuntimePaths.kt` |
| GitHub | `github/*`, `security/GithubConnector.kt`, `client/GitHubAccess.kt`, `client/GitHubChats.kt` |
| Memory | `memory/ProjectMemory.kt`, `memory/MemorySwitch.kt`, `runtime/EnvironmentBrief.kt` |
| Skills | `runtime/SkillCatalog.kt`, `ui/settings/SettingsScreen.kt` |
| MCP/modes integration | `ui/settings/SettingsScreen.kt`, `runtime/ModesMcpScript.kt`, `runtime/EnvironmentBrief.kt` |
| Workflow/workers | `workflow/*`, `ui/chat/WorkersScreen.kt`, `client/SubagentCalls.kt` |
| Preview | `preview/*`, `ui/chat/LivePreviewConsole.kt` |
| Voice/multimodal | `speech/*`, `ui/Attachments.kt`, `ui/ShareIntake.kt` |
| Background tasks | `task/*`, `runtime/RuntimeService.kt` |
| JVM tests | `app/src/test` — 86 test files at the assessment baseline |
| Instrumentation tests | `app/src/androidTest` — 14 test files at the assessment baseline |

---

## Appendix B: external references

All references were consulted or surfaced through official-documentation search results on **2026-12-03**. They define the reference requirements; they are not evidence that the Android implementation is complete.

### Claude Code / Anthropic

1. [Claude Code desktop application](https://code.claude.com/docs/en/desktop) — sessions, panes, terminal, file editing, browser, diffs, PR monitoring, background tasks, and related desktop workflows.
2. [Get started with the desktop app](https://code.claude.com/docs/en/desktop-quickstart) — permission modes, review, parallel sessions, worktrees, and task activity.
3. [Run parallel sessions with worktrees](https://code.claude.com/docs/en/worktrees) — worktree isolation, subagent isolation, and enforcement boundaries.
4. [Configure the sandboxed Bash tool](https://code.claude.com/docs/en/sandboxing) — filesystem/network isolation and permission interaction.
5. [Permission modes](https://code.claude.com/docs/en/permission-modes) — manual, automatic, plan, accept-edits, bypass, and sandbox relationships.

### OpenAI Codex

6. [ChatGPT desktop app](https://learn.chatgpt.com/docs/app) — desktop workspace, projects, parallel work, files, browser/computer use, and scheduled work.
7. [Codex CLI](https://learn.chatgpt.com/docs/codex/cli) — interactive and non-interactive operation, resume, images, subagents, web search, MCP, permissions, review, skills/plugins, and cloud handoff.
8. [Codex IDE extension](https://learn.chatgpt.com/docs/codex/ide) — editor context, focused diffs, local/cloud work, and IDE integration.

---

## Appendix C: claims not made

This document does **not** claim that:

- the current checkout was compiled successfully;
- the 86 JVM test files or 14 instrumentation test files were executed for this assessment;
- a physical Android device passed the proposed acceptance gates;
- the generated runtime payload is present in this checkout;
- the README or older architecture documents describe the current runtime accurately;
- Anthropic or OpenAI endorses the weighting or the resulting percentage;
- Claude Code and Codex are identical products with identical native surfaces;
- every CLI, IDE, or cloud capability is necessarily a button in a desktop window;
- remote execution is equivalent to local execution in every privacy, offline, latency, or cost dimension;
- the Android app is 100% compatible with either desktop product today;
- the projected roadmap scores are guaranteed before implementation and verification.

Any future revision should preserve these distinctions, recalculate both product scores, and explain every changed factor with source and test evidence.