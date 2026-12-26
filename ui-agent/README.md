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
3. Create a **private test repository** with a few files, and a fine-grained token that can access only that repo, with:
   Contents: write, Pull requests: write, Workflows: write (the same scopes the app's token links ask for).
   Do not use your real repo or a token for it.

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
