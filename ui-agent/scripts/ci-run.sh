#!/usr/bin/env bash
# UI agent on CI: build the debug app with its embedded x86_64 payload (the phase10-release steps, x86_64 option), boot a fresh
# x86_64 emulator, install the app, check that the server reports healthy, then let the agent test it.
# Runs from .github/workflows/ui-agent.yml.
# SKIP_AGENT=1 stops after the health check (no model calls).
#
# Environment: AI_STUDIO_API_KEY (required by agent.py), GH_TOKEN (optional), TEST_REPO (owner/name, optional),
# MAX_STEPS (optional). Without TEST_REPO the agent skips the add-project step.
# Steps mirror phase6/scripts/00-run-phase6.sh (same SDK, image choice, emulator and payload scripts).
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
OUT="${UI_AGENT_OUT:-$ROOT/ui-agent-out}"
PKG="io.github.NoxiferaDev.opencode.debug"
MAX_STEPS="${MAX_STEPS:-150}"
mkdir -p "$OUT"

SDK="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK"
export ANDROID_AVD_HOME="$SDK/avd"
export PATH="$SDK/platform-tools:$SDK/emulator:$SDK/cmdline-tools/latest/bin:$PATH"
mkdir -p "$ANDROID_AVD_HOME"

say() { echo; echo "########## $* ##########"; }
# On failure: say why, and put the emulator and device facts on the run as annotations (readable via the API).
fail() {
  echo "FAILED: $*" >&2
  echo "::error title=ui-agent::$*"
  for f in "$OUT/avd-create.log" "$OUT/boot-emulator.log" "$ROOT/phase4/out/emulator.log"; do
    [ -f "$f" ] || continue
    tail -n 12 "$f" | grep -v '^[[:space:]]*$' | tail -n 8 | while IFS= read -r line; do
      echo "::error title=$(basename "$f")::${line//$'\r'/}"
    done
  done
  echo "::error title=kvm::$(ls -la /dev/kvm 2>&1 | head -1)"
  exit 1
}

if [ -e /dev/kvm ]; then sudo chmod 666 /dev/kvm 2>/dev/null || true; fi

say "1/6 Android SDK and emulator"
# ffprobe checks each screen clip (length and size). Install it on the runner when it is missing.
if ! command -v ffprobe >/dev/null 2>&1; then
  sudo apt-get update -q >/dev/null 2>&1 && sudo apt-get install -y -q ffmpeg >/dev/null 2>&1 \
    || echo "warn: ffprobe could not be installed; clips are checked by size only"
fi
echo "ffprobe: $(command -v ffprobe || echo missing)"
# The one image this job uses: android-34 google_apis x86_64 (the image 50-install-sdk.sh installs).
IMAGE_DIR="android-34/google_apis/x86_64"
if [ ! -x "$SDK/emulator/emulator" ] || [ ! -d "$SDK/system-images/$IMAGE_DIR" ]; then
  echo "installing emulator and $IMAGE_DIR via phase4/scripts/50-install-sdk.sh"
  bash "$ROOT/phase4/scripts/50-install-sdk.sh" || echo "warn: SDK installer reported failure; the checks below decide"
fi
echo "emulator: $(ls -la "$SDK/emulator/emulator" 2>&1 | head -1)"
echo "image: $(ls -d "$SDK/system-images/$IMAGE_DIR" 2>&1)"

say "2/6 fresh emulator"
[ -d "$SDK/system-images/$IMAGE_DIR" ] || fail "system image $IMAGE_DIR is missing after the SDK step"
AVDM="$(find "$SDK" -name avdmanager -type f | head -1)"
[ -n "$AVDM" ] || fail "avdmanager not found under $SDK"
if ! echo no | "$AVDM" create avd -n gates -k "system-images;android-34;google_apis;x86_64" --force > "$OUT/avd-create.log" 2>&1; then
  fail "could not create the emulator (avdmanager)"
fi
echo "kvm: $(ls -la /dev/kvm 2>&1 | head -1)"
# The boot script writes its own log under phase4/out, which a fresh checkout does not have yet.
mkdir -p "$ROOT/phase4/out"
bash "$ROOT/phase4/scripts/02-boot-emulator.sh" > "$OUT/boot-emulator.log" 2>&1 || {
  cat "$OUT/boot-emulator.log"
  fail "emulator did not boot (see the annotations for its log)"
}
echo "emulator booted"
adb shell settings put global window_animation_scale 0 >/dev/null 2>&1 || true
adb shell settings put global transition_animation_scale 0 >/dev/null 2>&1 || true
adb shell settings put global animator_duration_scale 0 >/dev/null 2>&1 || true
adb shell svc power stayon true >/dev/null 2>&1 || true

say "3/6 embedded runtime payload"
if [ ! -f "$ROOT/phase4/out/engine/assets/runtime-manifest.json" ]; then
  bash "$ROOT/phase4/scripts/10-build-payload.sh" x86_64 || fail "payload build failed"
else
  echo "reusing phase4/out/engine payload"
fi

say "4/6 debug APK, fresh install"
"$ROOT/gradlew" -p "$ROOT" :app:assembleDebug -PopencodeAbis=x86_64 --no-daemon --stacktrace || fail "gradle assembleDebug failed"
APK="$(ls "$ROOT"/app/build/outputs/apk/debug/*.apk 2>/dev/null | head -1)"
[ -f "$APK" ] || fail "no debug APK produced"
adb uninstall "$PKG" >/dev/null 2>&1 || true
adb install -r -g "$APK" || fail "adb install failed"
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || fail "could not launch the app"
say "5/6 server health"
HEALTH=none
for i in $(seq 1 60); do   # up to ~10 min
  LOG="$(adb shell run-as "$PKG" cat files/log/runtime.log 2>/dev/null | tr -d '\r' || true)"
  if printf '%s\n' "$LOG" | grep -q 'health check OK'; then HEALTH=ok; break; fi
  sleep 10
done
printf '%s\n' "$LOG" | tail -n 200 > "$OUT/runtime.log.tail"
adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
echo "health: $HEALTH (runtime.log tail in the artifact)"
if [ "$HEALTH" != ok ]; then
  # The artifact cannot always be downloaded, so the evidence goes into one run annotation (readable through the API):
  # the last lines of runtime.log, then any crash lines from logcat. Newlines are escaped; the text is capped at 12 KB.
  {
    echo "runtime.log (last 40 lines):"
    tail -n 40 "$OUT/runtime.log.tail"
    echo "logcat, crash lines:"
    grep -E 'AndroidRuntime|FATAL|opencode' "$OUT/logcat.txt" 2>/dev/null | tail -n 30 || true
  } | tr -d '\r' | head -c 12000 > "$OUT/health-evidence.txt"
  esc="$(sed -e 's/%/%25/g' "$OUT/health-evidence.txt" | awk '{printf "%s%%0A", $0}')"
  echo "::error title=health-evidence::${esc}"
  fail "server did not report 'health check OK' within ~10 min (evidence in the health-evidence annotation)"
fi
if [ "${SKIP_AGENT:-0}" = 1 ]; then say "done: build, boot and health only (SKIP_AGENT=1)"; exit 0; fi

say "5/6 UI agent"
# The secret may hold several keys separated by commas (the same rule as ai-review.yml). Each key is masked in the log;
# agent.py rotates through them, then moves from Helium to Hydrogen when every key has reached its limit.
raw="${AI_STUDIO_API_KEY:-}"
raw="${raw//،/,}"
clean="$(printf '%s' "$raw" | tr ';\n\r' ',,,' | LC_ALL=C tr -cd 'A-Za-z0-9._,-')"
n=0
IFS=',' read -r -a model_keys <<< "$clean"
for k in "${model_keys[@]}"; do
  [ -n "$k" ] || continue
  echo "::add-mask::$k"
  n=$((n + 1))
done
export AI_STUDIO_API_KEY="$clean"
echo "model keys in the secret: $n"
FOCUS_ID="$(python3 "$ROOT/ui-agent/focus.py" resolve --explicit "${FOCUS:-}" --message "${COMMIT_MSG:-}")" \
  || fail "the focus is not valid (see ui-agent/features.json)"
echo "focus: $FOCUS_ID"
echo "$FOCUS_ID" > "$OUT/focus.txt"     # the job summary heading reads it
# agent.py reads the focus's goal and numbered checks from features.json (--focus); this note only adds the test repo.
NOTE=""
if [ -n "${TEST_REPO:-}" ]; then
  NOTE="Test repo: $TEST_REPO. If a check needs GitHub, open GitHub settings and use type_saved_token on the token field first; add the test repo as a project only when a screen needs one."
fi
python3 "$ROOT/ui-agent/agent.py" --out "$OUT" --max-steps "$MAX_STEPS" --serial emulator-5554 --focus "$FOCUS_ID" --max-requests "${MAX_REQUESTS:-0}" --goal "$NOTE" 2>&1 | tee "$OUT/agent-run.log"
AGENT_RC=${PIPESTATUS[0]}

say "6/6 done (agent exit $AGENT_RC)"
ls -la "$OUT" || true
exit "$AGENT_RC"
