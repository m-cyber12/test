# UI agent (developer-only)

Exploratory UI testing of the **real Android debug app and its embedded backend**, either on a fresh
CI emulator or an already configured test phone. The agent is not shipped in the app. Python 3.10+
and the standard library are sufficient; `adb` drives the device.

The plans in [`features.json`](features.json) are grounded in production screens and navigation, not a
generic "tap everything" prompt. Each plan names its production source files, entry route, checklist,
and data prerequisites. Offline tests reject missing source references and workflow/catalog drift.

## What a result means

Each required check ends as **passed**, **failed**, **blocked**, or **not_run**. Passed/failed outcomes
and bug reports must cite a short exact quote from a saved screen/control listing or new runtime log.
The host verifies the quote and attaches the corresponding screenshot, redacted UI hierarchy, and log
context. This verifies the evidence reference, **not the correctness of the model's judgment**.

- `passed`: every checklist item was recorded as passed and the agent finished.
- `findings`: the agent finished with a reported bug or failed check. Read the coverage table too.
- `blocked`: the agent finished but at least one check lacked credentials or test data.
- `incomplete`: step/time budget expired before completion, or checks were left untested.
- `error`: a harness/device/API failure prevented exploration; it is not reported as an app bug.

A fresh CI install has **no app provider key, chat history, populated diffs, or extra branches**.
`AI_STUDIO_API_KEY` powers the UI tester; it does not configure a provider inside OpenCode. An empty
project cannot prove that streaming replies, tools, restore, file diffs, or PR details work. Those
checks must be reported as blocked, not silently passed. To explore populated states, use a disposable
phone/emulator that you have already prepared with the relevant test data and app provider.

## GitHub Actions

Workflow: [`.github/workflows/ui-agent.yml`](../.github/workflows/ui-agent.yml).

| Trigger | Work performed |
|---|---|
| Relevant push or pull request | Offline harness checks plus app/instrumentation compilation and targeted real-Git JVM tests, without payload packaging. No model secrets, native build, or emulator. |
| Push with `[ui-agent-health]` | Offline checks, real x86_64 payload/APK build, fresh emulator, embedded server health. **Not a UI pass.** |
| Push with `[ui-agent-run] [focus:worktrees]` | Same build/health checks, then that feature's exploratory checklist; 20 model turns and 20 total action attempts by default. |
| `workflow_dispatch` | Choose one focus, budgets, optional test repo, video and failure policy. `skip_agent=true` runs health only. `calibration_only=true` with `worktrees-functions` requests only the bounded provider/blind-control gate, not Android or exploration. |

Push markers apply when a path watched by this workflow changes. Both markers together select exploration.
An explicit manual focus takes precedence over a commit marker; the fallback is `onboarding`.
There is no hard-coded session branch or other account's test repository. If the workflow is not yet
installed on the default branch, use a push marker to run it on a development branch.

### Inputs

- `focus`: one checklist below; default `onboarding`.
- `test_repo`: optional `owner/name` of a **disposable** repository. Blank means do not connect any repo.
  URLs, extra slashes, shell expressions and malformed owners are rejected before native builds.
- `max_steps`: 0-300 **model turns**, default 150 manually / 20 on pushes; **0 disables the count limit**.
  A turn may contain up to three guarded actions. The agent should finish early, not consume the whole allowance.
- `max_actions`: 0-900 total tool/action attempts, across all batches; **0 means unlimited**. Blank defaults to `max_steps`,
  so a 20-step smoke run cannot silently execute 60 batched actions. Refusals, check records and `finish`
  count toward this cap. Reaching it before `finish` produces an incomplete result, not a false pass.
- `max_minutes`: 1-60, default 20. Bounds exploration and model retries, not the native build. CI also
  has an outer timeout allowing a short cleanup grace period.
- `fail_on`: `none` (report-only default), `high`, `medium`, or `low`. Fail for that severity or worse.
  A failed checklist item without a bug severity counts as medium.
- `require_coverage`: default false. When true, any failed, blocked or untested check fails the run.
- `record_video`: default true. Disable clips to reduce recording/storage overhead; screenshot evidence remains.
- `skip_agent`: default false for manual runs. Build, boot and health only, without a model key or API calls.
- `calibration_only`: default false; manual `worktrees-functions` dispatch only, incompatible with `skip_agent`.
  Runs the independent provider/blind-control gate, with **no Android build, emulator or app exploration**.
  It requires a model key, not a GitHub test token or test repository. It never continues into a device run automatically.

Harness failures and incomplete exploration always return nonzero, regardless of `fail_on`.
Blocked-but-completed runs can exit zero in report-only mode, but the summary explicitly says **blocked**.

### Secrets and cost

Set repository secret `AI_STUDIO_API_KEY` for exploration. One secret may contain a pool of keys as a
JSON array or comma-, semicolon-, newline- or whitespace-separated values (including CRLF). Duplicates
are removed in order; spaces separate keys rather than joining them. A run of complete standard
Google API keys is also separated if copy/paste removed a delimiter. A short **distinct-token
preflight** reports supplied-entry, distinct-token and duplicate counts, never credential values.
Counts are configuration diagnostics, **not provider availability**. Functions runs additionally require
an independent, bounded live provider/blind-control gate before payload/device work (described below).
Other focuses retain their existing counts-only prerequisite. Nine entries with one
duplicate represent eight distinct credentials; repeating a value does not add independent capacity.
On HTTP 429/quota or authentication failure, retry the **same saved conversation/request immediately
with the next token**. All configured tokens are tried on `gemini-helium` before falling back to
`gemini-4-hydrogen`; providers are never silently switched. Safe check notices identify only the token
ordinal/count and failure code. The selected token/model persists between the two Worktrees reviewers,
although each review has a fresh conversation. If the entire pool fails on both models the run is
blocked/error, never passed. Nine-token parsing, rotation, order and exhaustion have offline regression
coverage; keys can share provider-project quotas, so a pool is not a guarantee of independent capacity.
The deadline also bounds retries and rotation. Health/offline checks do not need a key.

Optionally set `GH_TOKEN` (preferred), or the legacy `UI_AGENT_GH_TOKEN` fallback, for a disposable GitHub account.
Use the narrowest token/repository permissions the app requires. Never use a personal account containing
important repositories. The value is supplied only to the secret preflight, device and redacted reporting steps, typed through a dedicated masked
field tool, and withheld from the testing model. Native build steps do not receive these secrets; the
runner also removes them from the SDK/payload/Gradle subprocess environment.

The x86_64 runtime is separate from the arm64 release payload. A Node 26 cache miss can still take
**2-3 hours**. The workflow saves the successful Node build immediately, so a later app/UI failure does
not waste it, and also caches native bindings, the complete x86_64 runtime payload and Gradle dependencies.
The complete payload cache is keyed by its recipes, native sources, runtime bundle patches and version
pins; it contains no app state/credentials and is saved before device testing. Gradle staging and the
runtime's manifest checks still run on restored payloads. Ordinary pushes/PRs never start
that expensive build. A separate secret-free compile/JVM job catches source or local-Git regressions before
any native build; its `skipPayload` switch is compile/test-only, never used for the device APK. Superseded push runs are cancelled via concurrency; manual runs are not interrupted.

### Inspectable Git/runtime evidence

The Worktrees suites also publish a separate `worktrees-audit-local-*` and `worktrees-audit-github-*`
check-annotation series from the **saved review transcript**. These include actual `inspect_worktrees`
state (origin, registered folders, HEADs, status and recent commits), fixture-operation state, runtime
log tails and saved screenshot/tree references. Reassemble the numbered JSON chunks in order. No
model-authored summary is substituted for Git output. A functional review with no successful actual-Git
observations fails this reporting step, even if its model claimed a pass; a review that never ran is
explicitly `not_run`, not passed.

Before a suite, resolver/ICMP diagnostics for the two fixed GitHub hosts are saved and annotated;
ICMP failure is not treated as an HTTPS failure or a passing prerequisite. The runner never overrides
DNS, host mappings, proxy or TLS verification. A visible repository-loading error blocks preparation
with that exact redacted message instead of repeatedly tapping the retry button until the watchdog.

These previews are bounded only for check-API display: they retain the first and latest Git states and
disclose omitted records or oversized states. They **do not cap review actions/turns or modify the full
artifact transcript**, and are not independent coverage verdicts. All configured secrets are redacted
again before publication. Keep the full `ui-agent-report` artifact as the evidence of record.

## Focus catalog

| ID | Surfaces / important prerequisites |
|---|---|
| `onboarding` | Welcome/beta notice, workspace, Ask permissions, provider skip, Projects |
| `chat` | Empty composer, drawer/new chat, attachments, draft/navigation; live reply needs an app provider |
| `projects` | Local creation/validation, expandable sessions, menus, opening the correct project |
| `remote-branches` | Sandbox -> Worktrees -> Remote, refresh, details, New form; needs a **cloned** test repo |
| `worktrees` | Main/active row, refresh, source/commit picker, Details and dismissal |
| `worktrees-ux` | Separate prepared manual + GitHub projects; focused layout/navigation review, no remote writes |
| `worktrees-functions` | Separate prepared projects; scoped local mutations correlated with actual Git/runtime evidence |
| `pull-requests` | Local Open/Closed lists, comparison/New form, details/diff; populated checks need branches/PRs |
| `restore` | Diff timeline and confirmation/cancellation only; needs earlier prompts |
| `github-settings` | Settings -> Advanced -> Connectors, masked entry and connection state |
| `diagnostics` | Settings -> Runtime -> Agent runtime / Diagnostics and refresh |
| `diff-and-commits` | Diff stages plus Worktrees -> Details -> commits/file diff; needs changed files |
| `providers-and-models` | Dedicated Providers page, search/readiness, custom form, model picker/variants |
| `files-and-terminal` | Chat/Sandbox/Diff/Terminal round trip, storage info, viewer and read-only console |
| `settings-and-accessibility` | Nested Back, About/Workspace, light/dark, text sizing, advanced pages |
| `workflows` | Mode choices, discovery/templates, custom builder and worker setup; no workflow execution |

Selecting a GitHub repo does **not** prove a clone happened. Opening Worktrees prepares the explicitly
selected checkout through a remote-read-only clone; the first-prompt path remains separate and may
publish a project branch. Read-only plans never send a prompt just to force a clone/push. Verify the
actual origin, checked-out files and Git/runtime evidence before claiming populated remote coverage.

## Run on a test phone or prepared emulator

1. Install the **debug** APK, enable USB debugging, accept the adb prompt, and check `adb devices`.
2. Use disposable projects/data. Prepare history, files, branches and an app provider yourself if needed.
3. Open the app. The local driver does not uninstall the app or reset its data.
4. Provide model keys through the environment or your local secret manager, never command-line literals.

```bash
# AI_STUDIO_API_KEY must already be exported; GH_TOKEN is optional.
python3 ui-agent/agent.py --out ui-agent-out --serial <device-serial> \
  --focus files-and-terminal --max-steps 80 --max-minutes 15 --no-video

# Optional gates for a prepared test device:
python3 ui-agent/agent.py --out ui-agent-out --serial <device-serial> \
  --focus chat --fail-on high --require-coverage
```

For GitHub coverage also pass `--test-repo owner/name`; the only configured token field is the app's
masked `github_token_field`. An optional `--goal` adds detail inside the selected scope; it does not
remove the checklist or safety rules. `--token-env` / `--api-key-env` can select other environment names.
Use a fresh output directory per run; the CLI refuses directories containing earlier UI evidence.

`ui-agent/scripts/ci-run.sh` is **CI-emulator-only**: it builds and reinstalls on `emulator-5554`, never
an attached phone. It builds the APK before booting the emulator, does not use `adb install -g`, and
collects the failing stage and sanitized logs in an exit trap. The runtime health condition remains
production's `health check OK` in `files/log/runtime.log`.

## Evidence and artifacts

`ui-agent-report` (7-day retention) contains:

- `run-plan.json`: validated, credential-free inputs.
- `ci-status.json`: last runner stage, exit code and runtime health, including failures after the runner
  starts. Earlier setup/native-build failures are identified by their Actions step and the summary.
- `ui-agent-report.md`: coverage, reproducible bugs, expected/actual behavior, evidence links and source paths.
- `ui-agent-result.json`: versioned machine-readable status, limits, coverage, findings and run provenance.
- `ui-agent-transcript.json`: actions, arguments/results, observation references and timings; its existing array
  shape is preserved for `ai-review.yml`.
- `evidence/`: numbered screenshots, redacted XML hierarchy and visible-control/log text per model observation;
  `-after-N` files preserve the state after each attempted device action, including the final turn.
- Sanitized runtime/logcat/device/boot diagnostics, build log and agent output as available.

Optional `ui-agent-video` (3-day retention) contains `clips.json` and `clips/*.mp4`. Artifact names and
clip manifest shape remain compatible with [`ai-review.yml`](../.github/workflows/ai-review.yml).
Clips are excluded from the report artifact rather than uploaded twice. The Actions job summary includes
coverage counts, blockers, findings and failed stages without requiring an artifact download. Structured
outcomes and actual-Git audits publish before optional screenshots, whose per-image annotation previews
are bounded to 18000 base64 characters so images cannot crowd out the complete finding/check tables.
Generated captures, logs and videos belong in ignored `ui-agent-out/`, never Git.

### Reports survive slow calls, interruption and cleanup

The runner writes an initial report **before device initialization**, then atomically replaces the
report, result and transcript before every model request/retry and after every completed action or
check record. An unwritable checkpoint stops the harness before another API call. Interim results
are explicitly `partial: true`, `status: incomplete`, `stop_reason: in_progress`; they must never be
interpreted as final passes, even if the recorded checks so far passed. A hard kill retains the last
completed checkpoint, not evidence from an unfinished action. No process can promise a new report
after SIGKILL or a failed disk; the previous checkpoint is the fallback.

Worktrees updates the **root** report and `suite-progress.json` throughout each phase, not just when
that phase returns. `runs` preserves each phase's exact stop reason, error, unrun checks, last
completed action, last model request and elapsed time. Final reports are saved before waiting for
workers/video; the shell exit trap also saves the failing stage and `ui-agent-summary.md` before adb
cleanup. The Actions summary/check annotations publish **before artifact/video uploads**. A bounded
phase-result annotation provides a fallback if final suite publication is interrupted.

Provider `usageMetadata` is retained as prompt/output/thinking/cached/total token counters, alongside
request attempts, HTTP/network failures, rotations, request time and retry waiting time. Shared-model
usage is counted as per-phase deltas, not duplicated between reviewers. Request start/completion and
periodic suite progress appear in plain logs without flooding the check-annotation budget. Input bytes
are diagnostic sizes, **not token estimates**. Missing/partial usage and failed requests have unknown
cost, not zero cost; no dollar spend is inferred. Existing older runs cannot acquire usage metadata
retroactively. These diagnostics do not introduce action-count/model-turn caps or change key rotation.

If an artifact's blob/download host is inaccessible, recover the published report using **only gh and
the GitHub check API** (no emulator, model requests or workflow dispatch):

```bash
python3 ui-agent/collect_report.py --repo owner/name --run EXISTING_RUN_ID \
  --out ui-agent-out/recovered-EXISTING_RUN_ID
```

Open `latest-report.md` in that directory. The collector selects the real device job, never an offline
validation summary; checks the summary's chunk-count/character-count manifest; and retains phase
results when final publication is missing. Legacy summaries without a manifest are labelled unverified
for missing tails. By default it reads once. Optional `--wait-minutes 30` watches that **existing** run
with bounded API reads and a finite deadline; API failures return without indefinite retries. Exit 0
means report recovery succeeded, **not that the UI tests passed**; exit 2 means delivery is unavailable
or incomplete, and exit 3 means only an unfinished snapshot was recovered. Read the actual verdict.

For additional **saved judge transport/size diagnostics** (not a new judgment), the separate
`ui-agent-evidence.yml` workflow can download the existing `ui-agent-report` on GitHub's runner and
publish numeric/structural diagnostics through check annotations. Supply an explicit `source_run_id`.
The source must be completed, from `ui-agent.yml`, in this repository and on the current branch;
exactly one unexpired report artifact at most 64 MB is accepted. This reader has only `contents: read`
and `actions: read`, no model secrets, no emulator/native build and no app actions. It never executes
downloaded artifact code, repairs a response, or overwrites the source verdict. The local reader
refuses escaped/symlinked, malformed or over-1-MB JSON inputs and emits at most 18,000 diagnostic
characters. It publishes no raw response, logs, source excerpts or credentials. Missing termination
metadata stays unknown; a parse error alone cannot prove an output-limit truncation.

To bootstrap this workflow on a non-default branch, an explicit push commit marker
`[ui-agent-evidence:EXISTING_NUMERIC_RUN_ID]` may select **one saved run**. Ordinary pushes and PRs do
not recover artifacts or opt into model/device work. After that read-only job completes, collect its
manifest-verified diagnostic report without downloading blobs:

```bash
python3 ui-agent/collect_report.py --repo owner/name --run EVIDENCE_RECOVERY_RUN_ID \
  --stage evidence --out ui-agent-out/recovered-diagnostics
```

This command monitors only the already-started recovery job. A successful recovery is **not** an
Android pass or an accepted critical judgment. The original run and its spending are not repeated.

## Safety and privacy limits

- Host-side guards refuse destructive labels and known production write controls, including remote
  branch/PR submission, PR updates/reopen, restore/overwrite confirmation, hunk Keep/Reject and runtime restart.
  Exact known sheet Close ids are allowed; **Close PR is not**. A timeline checkpoint can open its
  confirmation, but its submit is blocked.
- Taps/typing stay in the selected `.debug` app. The only outside-app tap exception is a recognized
  Android permission-controller **Deny** button. Use Android Back to leave a picker or browser.
- Token injection requires the exact GitHub field, expected app package and password masking. Generic
  `type_text` accepts at most 200 printable ASCII characters and rejects recognized credentials.
  It appends by default; `clear_first=true` selects/replaces text in that same validated field. No arbitrary coordinates, shell commands, or raw token
  tool arguments are exposed to the model.
- Batch execution rechecks ids, bounds, package and password masking, and stops on a changed screen,
  refused action, or suspicious new logs. Screens settle with bounded screenshot polling. Model images
  preserve up to 1080x1920 resolution for readable UI text (JPEG quality 80 when ImageMagick is available);
  saved screenshot evidence remains full-resolution PNG. Only the newest model image and last five
  detailed turns are retained in context; older turns retain action results.
- Known secret values and common key/token patterns are redacted from text sent to the model and saved
  reports/logs. If a credential is detected in the UI hierarchy, that screenshot is withheld and the
  run's clips are discarded/recording disabled. **This is not general pixel-level redaction**: images or
  canvas content can contain sensitive data absent from the hierarchy. Use test data only; turn video off
  when unnecessary. Existing output directories are not retroactively scrubbed.
- Screenshots, control text and relevant logs are sent to the configured Gemini API. Review its applicable
  data-use terms. UI action guards and prompt-injection instructions are defense in depth, not a sandbox
  or a guarantee against every app side effect. Do not use an important device/account/project.

## Offline tests and plan inspection

No phone, JDK, Android SDK, model key or network is needed for the regression tests:

```bash
python3 -m unittest discover -s ui-agent -p 'test_*.py' -v
python3 ui-agent/focus.py validate
python3 ui-agent/focus.py goal worktrees
bash -n ui-agent/scripts/ci-run.sh
```

The tests cover input ranges/repo validation, trigger budgets, focus/workflow parity, production source
references, partial/error reports, evidence validation, coverage completion, privacy/action boundaries,
key rotation/deadlines, and a mocked Gradle failure through the actual CI runner (exit-code/diagnostic
preservation and build-secret isolation). They prove the harness contracts, **not Android behavior**.
When changing a screen, update its plan and prerequisites along with its production/device tests.

### Staged Worktrees tests (manual + GitHub)

`worktrees-ux` and `worktrees-functions` are strict, two-project suites for a **fresh disposable CI
emulator only**. Dispatch with an explicit `test_repo`, `max_steps=0`, `max_actions=0` and a per-review
`max_minutes` (for example 30). Zero disables count limits, not the timeout. Both `AI_STUDIO_API_KEY`
and `GH_TOKEN` are required; `GH_TOKEN` takes precedence over the legacy `UI_AGENT_GH_TOKEN` fallback.
Never put tokens in a goal or a workflow input.

Each case first runs a separate deterministic known-ID preparation driver (no model/API calls): complete setup, create `ui-agent-local` or
`ui-agent-github`, clone **only** the exact configured repository for the GitHub case, seed two local
fixture commits for the manual case, and create one local linked worktree. In the **functions** suite
only, two fixture commits are also made locally in the verified GitHub clone so a one-commit remote
can exercise historical source choices; the UX suite leaves its cloned history untouched. No fixture
history is pushed, and an existing fixture filename is never overwritten. Actual Git state and the
open project's resource id must validate before a fresh reviewer starts **in Worktrees**. Probes first
use the app's debug `run-as` context. On Android images where that context cannot access the external
FUSE workspace, only an exact standard external project root may fall back to `adb shell`, using the
bundled x86_64 Git binary verified against the installed APK. Root/`.git` symlinks and parent repositories
are refused; GitHub origin validation still runs before any fixture write. No arbitrary paths, root,
permission grants or remote commands are added. App runtime logs are always read through `run-as`.
Failed probes retain bounded/redacted per-path access diagnostics instead of assuming the project was
not created. Offline storage tests exercise the real lookup/routing methods rather than pre-setting a
root; actual device exploration is still required to validate Android storage behavior. The driver uses
the same observed-control, package, masked-token and disposable-project guards as exploration; unknown
screens, missing exact repository options, backend probe failures and stuck UI fail closed with saved
blockers, including bounded redacted observed controls/text, last actions and tagged-node geometry
through check annotations when navigation stalls. Menu taps must fall inside the observed project-list
viewport, not a clipped row behind another part of the screen. The Projects creation form shares the
list's scroll and retains its draft/repository pick while scrolled away. The Worktrees heading/project
and circular action toolbar occupy separate rows, keeping the title intact on compact screens; the
device gate also checks complete text and non-overlapping actions at 1.8x text scale. Header screenshots
and layout metrics are preserved even if an assertion fails; the component-fixture preview is labelled
separately from actual project exploration evidence. It never guesses
a similarly named repository or sends a chat prompt. Four device gates check actionable workspace
selection plus actual Android accessibility resource ids across project/repository popups and Worktrees
dialog windows (not only Compose's in-process test tree). Small check-API screenshot previews retry
at a lower resolution/quality when a text-heavy screen exceeds the annotation budget; original PNGs
remain in artifacts. Linked rows expose accessible Chat and
long-press menu actions, plus visible 48dp row menus. Main offers read-only Details and explicit Main/Active
labels, never Delete. Source/commit fields scroll within the available body height with a visible scroll hint;
Create stays pinned outside that viewport. At every text size the open form prioritizes its fields over the
list (close New to restore it). Opening Source or Commit temporarily gives that picker the fields viewport;
choosing an option or tapping its arrow restores the other fields, rather than leaving their labels half-clipped.
The Remote branch source uses the same explicit selection view. Large text uses explicit line heights
and omits the CTA's redundant icon. The device
regression requires at least one complete 52dp field, not just a visible footer. Gold controls use a theme-paired foreground, independent of
Material You. A minus collapses New so it cannot be confused with the sheet's Close X. Four additional
device reproductions check compact forms at both 1x and 1.8x text (including both collapsed normal-size controls), both-theme text/icon contrast and touch targets,
main/linked menu safety, and an actual commit patch's Back navigation/platform id. A commit patch identifies its
subject/SHA and every named file, including a one-file commit; the device regression explicitly checks that context. The tester's long_press
gesture is restricted to observed linked rows in the exact disposable project's sheet. Scoped permitted
menu actions are labelled as such in both prompts and saved observations; execution still revalidates
the same guards. A context-menu Delete can only open its confirmation; UX may only cancel it, and functional
confirmation still requires a registered run-owned folder. Preparation
is not counted as UX/function coverage. Missing prerequisites or either missing project case fail
the suite, rather than being presented as successful coverage.

The UX suite reviews layout, controls, pickers, Details/diff, feedback and project variants; inspect
Delete and Cancel. Each separate reviewer owns only its own variant: local verifies the lack of Remote tabs;
GitHub verifies its actual clone and read-only Remote views. Neither must wait for the other's review. Details/diff cannot pass from a zero-commit or loading state: the host requires an
observed, loaded patch marker from the actual debug app. The main row's Details exposes its full history,
so it can supply a real patch without adding commits to the UX GitHub clone. Fix/retest UX before dispatching the functions suite. The latter additionally
checks real create/commit-source/switch/remove behavior against bounded, fixed bundled-Git probes and
runtime logs. A known untracked fixture can exercise the app's dirty-removal guard; **force deletion
is never allowed**. No generic command execution is exposed to the model. All writes are confined to
run-owned local projects/worktrees; remote branch/PR/push actions and chat prompts remain prohibited.
Functional passes also require **independent, per-transition witnesses** from the host, not just the
reviewer's evidence quote: Latest and explicitly selected older-commit HEADs plus actual tracked-file
bytes, corresponding UI rows and app create logs; linked Active/Details/patch and switch logs; normal
clean deletion from Git **and disk**, removed source options and automatic Main fallback; and the app's
dirty warning followed by Cancel with exact fixture-byte survival. Refresh and cancelled New must
preserve Git state, an unselected Create must be disabled, and Main's actual menu must lack Delete.
The protocol deliberately challenges these negative paths without a bug quota. Witness gaps refuse a
pass; observed contradictions are retained in checkpoints and the published report and cannot leave
an all-passed green result. Missing prerequisites/harness limitations remain blocked or untested, not
invented app defects. Offline adversarial tests use real temporary Git repositories to check wrong
HEADs, changed bytes, data loss, orphan folders, stale options and misleading success claims. These
host checks are narrower than exhaustive correctness proof; the device review is still necessary.

### Functional execution is not model-driven navigation

`worktrees-functions` now runs the core UI transactions through `FunctionalDriver`, not a model
choosing each tap. It uses the same guarded `Agent` executor, real app, exact disposable projects,
known-fixture rules and independent Git/disk/runtime witnesses. No direct backend call substitutes
for a UI operation. Both variants retain separate evidence and six contract outcomes. Setup and
execution make **zero model requests**; partial progress is saved after each action. An unavailable
control or a stage stalled for 90 seconds is a concrete blocker, not an invented application defect.
There is still no action/turn cap and the configured per-core wall-clock ceiling remains.

Before any functions-suite device work, `provider_preflight.py` tests actual provider response and
blind control discrimination independently. Its child worker has a **60-second hard wall**, **15-second
requests**, **3072 output tokens**, no action tools, and no same-key overload backoff. Quota/auth/network/
overload errors rotate distinct keys within that wall; it does not claim every key is unavailable if
the wall expires first. Only public injected fixture facts are sent, not app captures. Missing, invalid,
uncalibrated or stale readiness blocks the device job. The successful token/model cursor is preserved
for the eventual judge instead of reusing a known limited slot. Readiness is bound to the same CI run
and commit; later provider availability is not guaranteed. Reusing an output directory cannot start
another paid preflight. Use `calibration_only=true` to validate this stage alone; health/offline runs
make no provider calls. Its report and exact control conclusions publish before artifact upload in
`ui-agent-provider-preflight`; preflight usage is included in the functions root totals.
Its chunk manifest permits verified recovery without blob downloads or rerunning calibration:
`python3 ui-agent/collect_report.py --repo owner/name --run EXISTING_RUN_ID --stage provider --out ui-agent-out/recovered-provider`.

Only after **both cores** have all independent witnesses does `critical_judge.py` submit the saved
transaction bundle, selected non-sensitive screenshots and relevant production source excerpts to a
read-only skeptical judge. It has **no device/action tools**. It challenges correctness, safety,
state clarity, feedback and recovery. The provider stage has its own **180-second wall-clock budget**
and **30-second request timeouts**, with a **12,288-token combined thinking + output ceiling**; distinct-key rotation is preserved
without same-key overload backoff. The judge runs in
an isolated child process with a hard timeout, not an unkillable provider thread. Missing core evidence
skips paid judging entirely. A provider failure/invalid response retains core results and ends without
another project conversation or an automatic paid repair/rerun request.
The provider's output allowance includes thinking: run `52782070112` used 3,354 thinking + 2,790
visible-output tokens, exactly its former 6,144 cap, and returned an unterminated JSON string. Its
finish reason was not retained, so the provider's explicit termination classification is unknown.
The judge now requests schema-constrained JSON with concise conclusions/exact citations and saves
allowlisted finish metadata before parsing. Only `STOP` may proceed to the unchanged independent
validator; even parseable `MAX_TOKENS`, missing termination metadata or a malformed response blocks
without a paid repair. The larger ceiling is finite, not a spending target or a promise of success.
This transport/budget repair is offline-validated until a separately authorized live test says otherwise.


Before requesting a judgment, the host **replays the saved transcript** against the independent
functional oracle. It saves observed target ids, deterministic transaction labels, before/action/after
UI and raw Git/disk/runtime facts, not evaluator pass summaries. A tampered wrong HEAD cannot inherit a
saved green manifest. UI views are deduplicated without dropping transactions; each accepted contract
must separately cite **action, UI and Git** records belonging to that transaction. Exact citations,
all six contract ids, consistent rollups, impact/reproduction for concerns and concrete untested
boundaries are checked. Source context cannot masquerade as runtime evidence. Milestone PNGs must
remain inside the evidence bundle, have a PNG signature and be at most 4 MB each; missing/invalid
referenced images block rather than being silently omitted. Credentials still withhold captures at source. A 400 KB text input ceiling blocks oversized evidence without
truncation or another paid compaction call. These are input budgets, not action/turn count limits.
The outgoing wire deterministically interns repeated UI nodes and long string values, then verifies
an exact expansion round trip to that original packet before any request. It does not summarize,
select facts, drop contradictions/transactions/controls, lower screenshots, or make a compaction
model call. A reserved/ambiguous reference or failed round trip blocks. The original evidence and
`judge-wire-evidence.json` remain saved; `judge-request-manifest.json` records original/wire **bytes**
(not token estimates). Citations still bind to the original record's exact facts, including their
canonical minified JSON form, never to sharing-table references. The root check-API report includes
these sizes, combined budget usage and finish classification so diagnosis needs no paid rerun.

Both provider calibration and final adjudication include blind controls: correct older-source creation,
wrong HEAD/bytes despite success feedback, dirty-Cancel fixture loss, orphan-folder deletion,
backend failure/no-op with a success notice, correct deletion/fallback, truthful retryable failure,
and a pending operation whose outcome is unverified. Expected verdicts are withheld from the model.
A failed control withholds real-case judgments. **Controls are not Dalki bugs.** Offline tests calibrate
the controller/oracle against real temporary Git and simulated UI, plus real saved-transcript extraction,
path/size guards and mocked provider responses. Their one-pixel transport PNGs are not Android UI
renderings; these tests do not establish app coverage or a live model's discrimination. Live control
performance is reported separately. Model concerns are `defect_candidate`, `quality_concern`, or `risk`,
never confirmed bugs without deterministic reproduction. Mandatory host-reported untested boundaries
include overlapping requests, pending-operation navigation/cancellation, injected app-backend failures,
stale responses, process death and arbitrary dirty/partial operations. No bug quota or exhaustive claim.


The root report keeps **core contracts** and **critical judgment** separate. Green core checks alone
cannot make an overall green result: pending, unavailable, uncalibrated or unverified judging remains
non-passing. Even accepted scope means only the exercised contracts, never a bug-free product.
`judge-evidence.json`, `judge-response.json` and `critical-judge.json` retain the bundle and adjudication
in the report artifact; the root check-API summary preserves every contract verdict, exact citations,
calibration, concerns and untested boundaries. Provider unavailability is a harness/provider outcome,
not a product defect or an automatic green.

Worktrees prepares an uncloned GitHub checkout without the first-prompt path's README seeding or
branch publishing, so opening the feature needs neither an app provider nor remote write permission.

Android animation scales stay **enabled** for these reviews. Before exploration, four deterministic
Compose instrumentation tests check the shared permission selector's animation, accessibility,
pending-state callbacks and compact/large-text layouts, including onboarding reuse. Captured pixels
also verify that Deny remains a saturated red in both themes, independent of Material You's error tint. Targeted real-Git
JVM tests also run. Each project's preparation/review reports, trees, screenshots, logs and clips are
stored separately; root results prefix checklist IDs with `local-` or `github-`. The aggregate video
manifest remains compatible with the separate `ai-review` workflow. A finding or non-passing coverage
makes these suites fail regardless of the ordinary exploratory `fail_on` default.
