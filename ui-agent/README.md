# UI bug agent (developer-only)

A model taps through the debug app on a phone, reads the app's log after every tap, and writes a bug report.
It runs on your computer, against your phone, over USB. Nothing runs in GitHub Actions.

## Why a phone, not CI
- The app's backend (the OpenCode server) comes from the embedded runtime payload. That payload is arm64 only and
  needs the Node 26 build chain, which is hours on a cache miss.
- The CI emulator is x86_64. A phone is arm64, runs the real backend, and is quick.

## One-time setup
1. On the phone: enable Developer options and USB debugging. Plug it in and accept the prompt.
   Check: `adb devices` lists the phone.
2. Install the debug build you already use (it must be debuggable, because the agent reads the app's log with `run-as`).
3. Use the test repo "a" in your other account. In the app, connect GitHub with a classic token that has the
   `repo` and `workflow` scopes (the app's classic token link sets them). A classic token reaches every repo in
   that account, so keep it only in `GH_TOKEN` on this computer and never paste it anywhere else. A fine-grained
   token limited to repo "a" (Contents, Pull requests, Workflows: write) is safer if you can use it.
   The agent does not need a repo name. The app uses repo "a" once you add it as a project on the phone.

## Run
```bash
export AI_STUDIO_API_KEY='...'   # Google AI Studio key
export GH_TOKEN='...'            # the test token above (optional; without it, token fields are skipped)
python3 ui-agent/agent.py --out ui-agent-out --max-steps 150 --serial <phone-serial>
```
`<phone-serial>` is the first column of `adb devices` (leave it out with one device connected).

Output in `ui-agent-out/`:
- `ui-agent-report.md`: bugs with steps to reproduce, expected and actual results, and log evidence.
- `ui-agent-transcript.json`: every action, with the log lines that came back after it.

## Safety
- Controls labelled merge, close, delete, remove, disconnect, sign out, log out, revoke, reset, discard, forget,
  clear, wipe, uninstall, or force are refused before any tap.
- The model never sees the GitHub token. It asks for `type_saved_token`, and the agent types the value. The value is
  redacted from the report, the transcript, and what is sent to the model. Screenshots are not redacted, so a token
  shown in a plain text field can appear in a screenshot. Keep the test token limited to the test repo.
- Screenshots and log lines are sent to Google's Gemini API. The free tier's terms may let Google use them to improve
  its products. Use test data only.
- Use `--max-steps` to cap cost. Each step is one model call with an image.

## Tests (no phone or network)
```bash
cd ui-agent && python3 -m unittest -v test_agent
```

## CI runs

- The emulator is x86_64, so the payload and APK are built for x86_64 (the arm64 payload cannot run there). Node 26 for x86_64 comes from `ui-agent/x86-node26` (its own cache key; `spike/node26` and the arm64 release cache are untouched).
- Push runs (branch `arena/01a0b9d5-opencode-app`) build the payload and APK, boot the x86_64 emulator, and check that the server reports `health check OK` in `runtime.log`. They stop there, with no model calls (`SKIP_AGENT=1`).
- A push whose commit message contains `[ui-agent-run]` also runs the agent, against the test repo `mkl745/a`, after the health check passes. Push runs take 20 steps (`MAX_STEPS` default in `ui-agent.yml`); manual runs take `max_steps` (default 150).
- Screen clips: the agent records about one minute of screen per clip, cut between actions. The clips and `clips.json` (which steps each clip covers) are the `ui-agent-video` artifact. `ai-review.yml` sends a spread of them to Gemini (`ui_run_id`, `max_clips`).

## Model keys

- `AI_STUDIO_API_KEY` may hold several keys separated by commas. The agent tries each key on `gemini-helium`. A key that hits its limit or is refused moves the call to the next key. When every key has failed on Helium, the calls move to `gemini-4-hydrogen` and start from the first key again. The run stops with a clear message when every key has failed on both models.

## How the agent judges

The agent is a judge, not a tester who explores freely. For each run:

- The focus has numbered **checks** in `ui-agent/features.json` (two to four per feature). The agent rules on each one
  with `judge_check`: `pass` or `fail` (both need the text or log line it saw), or `not_reached`. A ruling is final.
- A **bug** (`report_bug`) needs evidence (the exact text or log line) and is one a user would hit. It is `confirmed`
  when seen twice or shown by the log, and `suspected` otherwise. Suspected bugs are listed apart and are not counted
  as confirmed.
- **Bounded effort.** The same control can be tapped twice on an unchanged screen; a third tap is refused. An action
  with no new screen, ruling, bug, or error counts as no progress. After 8 such actions the agent is told to rule on
  what it has and finish; after 4 more, the run stops.
- The report starts with one line per check (PASS, FAIL, NOT REACHED, or NOT JUDGED), then the confirmed bugs by
  severity, then the suspected ones. The same report is in the job summary of the run.

## UX critique (`ux-review`)

- The `ux-review` focus is a critique, not a bug hunt. The agent visits every top-level screen, examines the buttons,
  the layout and the placement of items, and records each problem with `critique`: the area, a severity (high, medium,
  low), what is wrong, the evidence it saw, and the specific change that fixes it. The report lists them under
  `## UX critique`, most severe first. The tone is blunt by design, but every critique needs something seen on screen.
- Request budget: `max_requests` (manual input, default 60; push runs 20) caps the model requests, retries included.
  Each step is one request, and the cap is checked before each step. When it runs out, the report says so and the
  checks that were not reached stay NOT JUDGED. `max_steps` is still a maximum; the agent finishes on its own when
  the review is complete.

## Reports survive interruptions

- The report and the transcript are written after every step (through a temp file, so a half-written file is never
  left). A crash, a failed step, or a cancelled job (SIGTERM) still leaves the steps finished so far.
- The `ui-agent-report` artifact and the job summary upload with `if: always()`, so they appear even when the run is red.
- GitHub shows about 10 annotations per step, so the run page lists only the first few critiques and bugs. The full
  list is in the report (the artifact and the job summary).

## One feature per run

- Each run judges one feature from `features.json`. Manual runs choose it with the `focus` input. A push run takes `[focus:<id>]` from its commit message, or the default (`onboarding`).
- The step limit (`max_steps`, `MAX_STEPS`) is a maximum, not a target: the agent calls `finish` when the feature is covered.
- `ui-agent/features.json` and the `focus` choices in `ui-agent.yml` must list the same ids (a test checks this).

## Speed

- After a device action the agent waits only until the screen stops changing: two screenshots in a row match, after at least 0.4 s, and at most about 3 s. Each action's `settle` time and whether the screen settled (`settled`) are in the transcript.
- The model may chain up to three actions in one turn. A later action runs only if the controls are the same as the ones the model saw. A refusal, an error in the new logs, or a changed screen skips the rest of the turn.
- Each step sends the newest screenshot. The last five steps are sent in full; older steps keep only their action results, without their screen listing or log text.
- Routine steps use the low thinking level (`LOW` on Helium, `low` on Hydrogen). The first step, every tenth step, and the step after a refusal or error use the high level. If the API refuses the thinking setting, the call is sent again without it.
- Baseline before these changes: run `52358441748` (`dbfb5fdf3`, focus `onboarding`) took 15.4 s per action.

## Checks on the run

- Each step's time is logged per part (image, model, action, settle) in the transcript and the run log. The run ends with the average seconds per action.
- Screen clips are recorded at the device size (up to 1920 px tall) at 4 Mbps. Each clip is measured with `ffprobe`; a clip that is too small or too short is marked `valid: false` in `clips.json` and a note explains it. The review skips invalid clips.
