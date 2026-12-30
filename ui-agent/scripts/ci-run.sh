#!/usr/bin/env bash
# Disposable CI emulator only. Never uninstall/reset an attached phone.
# Build the real x86_64 payload and debug APK before spending CPU on the emulator.
# A trap preserves sanitized diagnostics and the failing stage on every exit.
set -Eeuo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
OUT="${UI_AGENT_OUT:-$ROOT/ui-agent-out}"
PKG="io.github.NoxiferaDev.opencode.debug"
SERIAL="emulator-5554"
STAGE="preflight"
HEALTH="not_checked"
DEVICE_STARTED=0
mkdir -p "$OUT"
RAW="$(mktemp -d "${RUNNER_TEMP:-/tmp}/ui-agent-raw.XXXXXX")"

SDK="${ANDROID_HOME:-/usr/local/lib/android/sdk}"
export ANDROID_HOME="$SDK" ANDROID_SDK_ROOT="$SDK"
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$SDK/avd}"
export PATH="$SDK/platform-tools:$SDK/emulator:$SDK/cmdline-tools/latest/bin:$PATH"
mkdir -p "$ANDROID_AVD_HOME"

say() { echo; echo "########## $* ##########"; }
adb_device() { adb -s "$SERIAL" "$@"; }
without_secrets() { env -u AI_STUDIO_API_KEY -u GH_TOKEN -u UI_AGENT_GH_TOKEN "$@"; }
fail() { echo "::error title=ui-agent::$*" >&2; exit 1; }

cleanup() {
  local rc=$?
  trap - EXIT
  set +e
  # Persist the failing stage and a readable report BEFORE optional adb/log/video cleanup.
  # An outer timeout may have killed the agent after a partial checkpoint; retain it as incomplete.
  python3 "$ROOT/ui-agent/ci.py" status --out "$OUT" --stage "$STAGE" --health "$HEALTH" --exit-code "$rc"
  python3 "$ROOT/ui-agent/ci.py" summary --out "$OUT" > /dev/null
  if [ "$DEVICE_STARTED" = 1 ]; then
    timeout 20s adb -s "$SERIAL" shell run-as "$PKG" tail -n 250 files/log/runtime.log > "$RAW/runtime.log.tail" 2>/dev/null
    timeout 20s adb -s "$SERIAL" logcat -d -v threadtime 2>/dev/null \
      | grep -Ei 'OpenCode|opencode|AndroidRuntime|FATAL EXCEPTION' | tail -n 400 > "$RAW/logcat.txt"
    timeout 10s adb -s "$SERIAL" shell getprop > "$RAW/device-properties.txt" 2>/dev/null
    if [ "$HEALTH" != ok ]; then
      timeout 10s adb -s "$SERIAL" exec-out screencap -p > "$OUT/health-failure.png" 2>/dev/null
    fi
    timeout 10s adb -s "$SERIAL" emu kill >/dev/null 2>&1
  fi
  for source in "$ROOT/phase4/out/emulator.log" "$ROOT/phase4/out/02-boot-emulator.log"; do
    [ -f "$source" ] && tail -n 150 "$source" > "$RAW/$(basename "$source")"
  done
  # No raw runtime log/logcat is put into an artifact or an annotation.
  for source in "$RAW"/*; do
    [ -f "$source" ] || continue
    # RAW is a new mktemp directory, separate from the artifact destination OUT.
    # shellcheck disable=SC2094
    python3 "$ROOT/ui-agent/ci.py" sanitize < "$source" > "$OUT/$(basename "$source")"
  done
  if [ "$rc" -ne 0 ]; then
    echo "::error title=ui-agent::stage=$STAGE exit=$rc health=$HEALTH; sanitized evidence is in ui-agent-report"
    [ -f "$OUT/runtime.log.tail" ] && tail -n 30 "$OUT/runtime.log.tail" | sed 's/^/runtime: /'
    if [ -f "$OUT/gradle-build.log" ]; then
      # Gradle's stack trace can push the real Kotlin/test error far outside a log tail.
      grep -n -B 2 -A 6 -E '^e: |^error: |FAILED$|^FAILURE:|^What went wrong:|^> .*failed|^Caused by:' "$OUT/gradle-build.log" \
        | head -n 110 | python3 "$ROOT/ui-agent/ci.py" annotate --title "build-error-context"
    fi
    for diagnostic in agent-run.log worktrees-ux-ui-tests.log automation-ui-tests.log permission-ui-tests.log boot-emulator.log gradle-build.log; do
      if [ -f "$OUT/$diagnostic" ]; then
        tail -n 70 "$OUT/$diagnostic" | python3 "$ROOT/ui-agent/ci.py" annotate --title "failure-$STAGE-$diagnostic"
      fi
    done
  fi
  rm -rf "$RAW"
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

python3 "$ROOT/ui-agent/ci.py" plan --out "$OUT/run-plan.json" --check-secrets
mapfile -t PLAN < <(python3 - "$OUT/run-plan.json" <<'PY'
import json, sys
plan = json.load(open(sys.argv[1], encoding="utf-8"))
for key in ("max_steps", "max_minutes", "focus", "skip_agent", "record_video", "require_coverage", "fail_on", "test_repo", "max_actions"):
    value = plan[key]
    print(int(value) if isinstance(value, bool) else value)
PY
)
[ "${#PLAN[@]}" = 9 ] || fail "could not read the validated run plan"
MAX_STEPS="${PLAN[0]}"; MAX_MINUTES="${PLAN[1]}"; FOCUS_ID="${PLAN[2]}"; SKIP_AGENT="${PLAN[3]}"
RECORD_VIDEO="${PLAN[4]}"; REQUIRE_COVERAGE="${PLAN[5]}"; FAIL_ON="${PLAN[6]}"; TEST_REPO="${PLAN[7]}"; MAX_ACTIONS="${PLAN[8]}"

SUITE=0
case "$FOCUS_ID" in worktrees-ux|worktrees-functions) SUITE=1 ;; esac

if [ "$FOCUS_ID" = worktrees-functions ] && [ "$SKIP_AGENT" != 1 ]; then
  STAGE="provider-preflight"
  # Read the separate same-run availability/calibration result, never start a paid retry here.
  python3 "$ROOT/ui-agent/provider_preflight.py" --out "$OUT" --check
fi

STAGE="sdk"
say "1/6 Android SDK"
IMAGE_DIR="android-34/google_apis/x86_64"
if [ ! -x "$SDK/emulator/emulator" ] || [ ! -d "$SDK/system-images/$IMAGE_DIR" ]; then
  without_secrets bash "$ROOT/phase4/scripts/50-install-sdk.sh"
fi
[ -d "$SDK/system-images/$IMAGE_DIR" ] || fail "Android 34 google_apis x86_64 system image is missing"
if [ "$SKIP_AGENT" != 1 ] && [ "$RECORD_VIDEO" = 1 ] && ! command -v ffprobe >/dev/null 2>&1; then
  sudo apt-get update -q && sudo apt-get install -y -q ffmpeg \
    || echo "warning: ffprobe unavailable; screen clips will be checked by size only"
fi

STAGE="payload"
say "2/6 embedded x86_64 runtime payload"
ENGINE="$ROOT/phase4/out/engine"
if [ -f "$ENGINE/assets/runtime-manifest.json" ] && [ -f "$ENGINE/assets/runtime-payload.tar.gz" ] \
  && [ -f "$ENGINE/assets/node26-v2.zip" ] && [ -f "$ENGINE/jniLibs/x86_64/libnode26.so" ]; then
  echo "reusing a complete x86_64 engine; Gradle verifies and stages its contents"
else
  without_secrets bash "$ROOT/phase4/scripts/10-build-payload.sh" x86_64
fi

STAGE="apk-build"
say "3/6 real debug APK (no mocked backend)"
TASKS=(:app:assembleDebug)
if [ "$SUITE" = 1 ]; then
  TASKS+=(:app:assembleDebugAndroidTest :app:testDebugUnitTest --tests 'ai.opencode.android.projects.*' --tests 'ai.opencode.android.github.GitSyncTest')
fi
without_secrets "$ROOT/gradlew" -p "$ROOT" "${TASKS[@]}" -PopencodeAbis=x86_64 --no-daemon --stacktrace \
  2>&1 | tee "$OUT/gradle-build.log"
APK="$(find "$ROOT/app/build/outputs/apk/debug" -maxdepth 1 -name '*.apk' -type f | sort | head -1)"
[[ -n "$APK" && -f "$APK" ]] || fail "no debug APK produced"

STAGE="emulator-boot"
say "4/6 fresh x86_64 emulator and install"
[[ -r /dev/kvm && -w /dev/kvm ]] || fail "KVM is missing or unusable"
AVDM="$(find "$SDK" -name avdmanager -type f -print -quit)"
[ -n "$AVDM" ] || fail "avdmanager not found"
printf 'no\n' | "$AVDM" create avd -n gates -k "system-images;android-34;google_apis;x86_64" --force \
  > "$OUT/avd-create.log" 2>&1
mkdir -p "$ROOT/phase4/out"
DEVICE_STARTED=1
bash "$ROOT/phase4/scripts/02-boot-emulator.sh" > "$OUT/boot-emulator.log" 2>&1
[ "$(adb_device shell getprop ro.product.cpu.abi | tr -d '\r')" = x86_64 ] || fail "unexpected emulator ABI"
# Observe the runner/emulator resolver path without changing DNS, proxy, hosts or TLS.
# ICMP may be blocked while HTTPS works: this is diagnostic evidence, never a network/UI pass.
if [ "$SUITE" = 1 ]; then
  {
    without_secrets timeout 20s python3 - <<'PYNET' || echo "runner DNS diagnostic unavailable or timed out (no network pass claimed)"
import os
import socket
for host in ("api.github.com", "github.com"):
    try:
        addresses = sorted({result[4][0] for result in socket.getaddrinfo(host, 443, type=socket.SOCK_STREAM)})
        print("runner DNS:", host, ", ".join(addresses))
    except OSError as exc:
        print("runner DNS:", host, type(exc).__name__)
print("runner proxy variable names:", ", ".join(sorted(key for key in os.environ if key.lower().endswith("_proxy"))))
PYNET
    for host in api.github.com github.com; do
      echo "emulator DNS/ICMP diagnostic only: $host (an ICMP failure does not prove HTTPS failure)"
      timeout 10s adb -s "$SERIAL" shell "ping -c 1 -W 2 $host" 2>&1 || true
    done
  } > "$RAW/github-network.txt"
  python3 "$ROOT/ui-agent/ci.py" annotate --title worktrees-network < "$RAW/github-network.txt"
fi
MOTION=0
[ "$SUITE" = 0 ] || MOTION=1
for setting in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb_device shell settings put global "$setting" "$MOTION"
done
adb_device shell svc power stayon true >/dev/null 2>&1 || true
# Explicit serial and fresh CI AVD: this cannot uninstall an attached phone's app.
adb_device uninstall "$PKG" >/dev/null 2>&1 || true
# Do not use -g: it would silently pre-grant camera/microphone/etc and hide the real first run.
adb_device install -r "$APK"
if [ "$SUITE" = 1 ]; then
  STAGE="permission-ui-tests"
  TEST_APK="$(find "$ROOT/app/build/outputs/apk/androidTest/debug" -name '*.apk' -type f -print -quit)"
  test -f "$TEST_APK" || fail "permission UI test APK was not built"
  adb_device install -r "$TEST_APK"
  INSTRUMENT_RC=0
  timeout --signal=INT --kill-after=15s 10m adb -s "$SERIAL" shell am instrument -w \
    -e class ai.opencode.android.ui.PermissionChoicesTest \
    "$PKG.test/androidx.test.runner.AndroidJUnitRunner" > "$OUT/permission-ui-tests.log" 2>&1 || INSTRUMENT_RC=$?
  cat "$OUT/permission-ui-tests.log"
  mkdir -p "$OUT/permission-screenshots"
  # Preserve partial rendering evidence on failure too; no credentials exist on this fresh install.
  if ! adb -s "$SERIAL" exec-out run-as "$PKG" tar -C files/screenshots/permissions -cf - . \
    | tar -C "$OUT/permission-screenshots" -xf -; then
    echo "warning: no permission screenshots were available; see instrumentation diagnostics"
  fi
  if [ "$INSTRUMENT_RC" != 0 ] || ! grep -Eq 'OK \(4 tests\)' "$OUT/permission-ui-tests.log"; then
    fail "permission rendering/animation regression tests did not all pass"
  fi
  echo "::notice title=permission-ui-tests::4 passed: animated selection, accessibility/callbacks, pending lock, compact large text and onboarding reuse"
  STAGE="automation-ui-tests"
  AUTOMATION_RC=0
  timeout --signal=INT --kill-after=15s 10m adb -s "$SERIAL" shell am instrument -w \
    -e class ai.opencode.android.ui.WorktreesAutomationTagsTest \
    "$PKG.test/androidx.test.runner.AndroidJUnitRunner" > "$OUT/automation-ui-tests.log" 2>&1 || AUTOMATION_RC=$?
  cat "$OUT/automation-ui-tests.log"
  mkdir -p "$OUT/worktree-screenshots"
  # Save header rendering before any exploration/credential entry, including a failed assertion.
  if ! adb -s "$SERIAL" exec-out run-as "$PKG" tar -C files/screenshots/worktrees -cf - . \
    | tar -C "$OUT/worktree-screenshots" -xf -; then
    echo "warning: no Worktrees component screenshots were available; see instrumentation diagnostics"
  fi
  if [ "$AUTOMATION_RC" != 0 ] || ! grep -Eq 'OK \(4 tests\)' "$OUT/automation-ui-tests.log"; then
    fail "Android accessibility/actionable-id regression tests did not all pass"
  fi
  echo "::notice title=automation-ui-tests::4 passed: actionable workspace selection, project/repository popups, Worktrees dialog/source options and linked-row menu in Android accessibility"
  STAGE="worktrees-ux-ui-tests"
  UX_RC=0
  timeout --signal=INT --kill-after=15s 10m adb -s "$SERIAL" shell am instrument -w \
    -e class ai.opencode.android.ui.WorktreesUxRegressionTest \
    "$PKG.test/androidx.test.runner.AndroidJUnitRunner" > "$OUT/worktrees-ux-ui-tests.log" 2>&1 || UX_RC=$?
  cat "$OUT/worktrees-ux-ui-tests.log"
  if ! adb -s "$SERIAL" exec-out run-as "$PKG" tar -C files/screenshots/worktrees -cf - . \
    | tar -C "$OUT/worktree-screenshots" -xf -; then
    echo "warning: no additional Worktrees UX screenshots were available"
  fi
  if [ "$UX_RC" != 0 ] || ! grep -Eq 'OK \(4 tests\)' "$OUT/worktrees-ux-ui-tests.log"; then
    fail "Worktrees compact form/contrast/menu/diff regression tests did not all pass"
  fi
  echo "::notice title=worktrees-ux-ui-tests::4 passed: compact large-text pinned CTA and scrollable pickers, light/dark contrast and 48dp targets, visible safe row menus, real patch rendering and Back"
fi
adb_device shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1

STAGE="runtime-health"
say "5/6 embedded server health"
HEALTH="waiting"
for i in $(seq 1 60); do
  timeout 20s adb -s "$SERIAL" shell run-as "$PKG" cat files/log/runtime.log > "$RAW/health.log" 2>/dev/null || true
  if grep -q 'health check OK' "$RAW/health.log"; then HEALTH=ok; break; fi
  if [ "$i" -gt 2 ] && ! adb_device shell pidof "$PKG" >/dev/null 2>&1; then
    HEALTH="app_exited"
    break
  fi
  sleep 10
done
[ "$HEALTH" = ok ] || fail "server never reported health check OK (health=$HEALTH; see diagnostics)"
echo "Runtime health passed. This is not a UI verdict."
if [ "$SKIP_AGENT" = 1 ]; then
  STAGE="complete"
  say "done: build + boot + runtime health only; UI checks were not run"
  exit 0
fi

STAGE="exploration"
ACTION_BUDGET="$MAX_ACTIONS"
TURN_BUDGET="$MAX_STEPS"
[ "$MAX_ACTIONS" != 0 ] || ACTION_BUDGET=unlimited
[ "$MAX_STEPS" != 0 ] || TURN_BUDGET=unlimited
say "6/6 UI focus: $FOCUS_ID ($ACTION_BUDGET actions / $TURN_BUDGET turns / $MAX_MINUTES minutes per review)"
AGENT="$ROOT/ui-agent/agent.py"
BUDGET_SECONDS="$((MAX_MINUTES * 60 + 60))"
ARGS=(--out "$OUT" --max-steps "$MAX_STEPS" --max-actions "$MAX_ACTIONS" --max-minutes "$MAX_MINUTES" --serial "$SERIAL"
      --focus "$FOCUS_ID" --test-repo "$TEST_REPO" --fail-on "$FAIL_ON")
if [ "$SUITE" = 1 ]; then
  AGENT="$ROOT/ui-agent/worktree_suite.py"
  ARGS=(--out "$OUT" --focus "$FOCUS_ID" --test-repo "$TEST_REPO" --max-minutes "$MAX_MINUTES")
  # Two preparations (20 min each), two core/review phases, 3 min read-only judge and cleanup grace.
  BUDGET_SECONDS="$(((MAX_MINUTES * 2 + 48) * 60))"
  export UI_AGENT_FRESH_EMULATOR=1
elif [ "$REQUIRE_COVERAGE" = 1 ]; then
  ARGS+=(--require-coverage)
fi
[ "$RECORD_VIDEO" = 1 ] || ARGS+=(--no-video)
# The agent has its own deadline (including API retries). The outer timeout is a last-resort guard;
# SIGINT gives finally a chance to save evidence, before a kill 30 s later.
set +e
timeout --signal=INT --kill-after=30s "${BUDGET_SECONDS}s" \
  python3 -u "$AGENT" "${ARGS[@]}" 2>&1 | tee "$OUT/agent-run.log"
AGENT_RC=${PIPESTATUS[0]}
set -e
[ "$AGENT_RC" = 0 ] || exit "$AGENT_RC"
STAGE="complete"
say "done: read ui-agent-result.json and the coverage table, not just the exit code"
