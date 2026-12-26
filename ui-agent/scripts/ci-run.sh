#!/usr/bin/env bash
# UI agent on CI: build the debug app with its embedded payload, boot a fresh emulator, install the app,
# and let the agent test it. Runs from .github/workflows/ui-agent.yml (manual only).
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
fail() { echo "FAILED: $*" >&2; exit 1; }

if [ -e /dev/kvm ]; then sudo chmod 666 /dev/kvm 2>/dev/null || true; fi

say "1/6 Android SDK and emulator"
if [ ! -x "$SDK/emulator/emulator" ] || [ ! -d "$SDK/system-images" ]; then
  bash "$ROOT/phase4/scripts/50-install-sdk.sh" || echo "warn: SDK installer reported failure; the checks below decide"
fi

say "2/6 fresh emulator"
# Newest android 30-49 x86_64 image, preferring google_apis (same rule as phase 6).
IMAGE_DIR=""; BEST=""
for d in $(find "$SDK/system-images" -mindepth 3 -maxdepth 3 -type d 2>/dev/null | sort -r); do
  rel="${d#"$SDK/system-images/"}"
  api="${rel%%/*}"; rest="${rel#*/}"; tag="${rest%%/*}"; abi="${rest#*/}"
  case "$api" in android-3[0-9]|android-4[0-9]) ;; *) continue ;; esac
  [ "$abi" = "x86_64" ] || continue
  s=0; case "$tag" in google_apis) s=3 ;; default) s=2 ;; *) s=1 ;; esac
  key="$api-$s"
  if [ -z "$BEST" ] || [ "$key" \> "$BEST" ]; then BEST="$key"; IMAGE_DIR="$rel"; fi
done
[ -n "$IMAGE_DIR" ] || fail "no x86_64 system image under $SDK/system-images"
API="${IMAGE_DIR%%/*}"; REST="${IMAGE_DIR#*/}"; TAG="${REST%%/*}"; ABI="${REST#*/}"
AVDM="$(find "$SDK" -name avdmanager -type f | head -1)"
[ -n "$AVDM" ] || fail "avdmanager not found"
echo "system image: $API/$TAG/$ABI"
if ! echo no | "$AVDM" create avd -n gates -k "system-images;$API;$TAG;$ABI" --force > "$OUT/avd-create.log" 2>&1; then
  cat "$OUT/avd-create.log"; fail "could not create the emulator (avdmanager)"
fi
# The boot script starts AVD "gates" headless and waits for boot. Unmodified copy from phase 4.
bash "$ROOT/phase4/scripts/02-boot-emulator.sh" || fail "emulator did not boot"
adb shell settings put global window_animation_scale 0 >/dev/null 2>&1 || true
adb shell settings put global transition_animation_scale 0 >/dev/null 2>&1 || true
adb shell settings put global animator_duration_scale 0 >/dev/null 2>&1 || true
adb shell svc power stayon true >/dev/null 2>&1 || true

say "3/6 embedded runtime payload"
if [ ! -f "$ROOT/phase4/out/engine/assets/runtime-manifest.json" ]; then
  bash "$ROOT/phase4/scripts/10-build-payload.sh" || fail "payload build failed"
else
  echo "reusing phase4/out/engine payload"
fi

say "4/6 debug APK, fresh install"
"$ROOT/gradlew" -p "$ROOT" :app:assembleDebug --no-daemon --stacktrace || fail "gradle assembleDebug failed"
APK="$(ls "$ROOT"/app/build/outputs/apk/debug/*.apk 2>/dev/null | head -1)"
[ -f "$APK" ] || fail "no debug APK produced"
adb uninstall "$PKG" >/dev/null 2>&1 || true
adb install -r -g "$APK" || fail "adb install failed"
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || fail "could not launch the app"
sleep 15

say "5/6 UI agent"
if [ -n "${TEST_REPO:-}" ]; then
  GOAL="First connect GitHub: open the GitHub settings and use type_saved_token on the token field, then save. \
Then add the GitHub project $TEST_REPO and open its branch, worktree and pull-request screens. \
After that explore every other screen you can reach."
else
  GOAL="Explore the app from its first screen: every tab, sheet, form and list you can reach. \
Skip GitHub connection steps if no token is needed to reach a screen."
fi
python3 "$ROOT/ui-agent/agent.py" --out "$OUT" --max-steps "$MAX_STEPS" --serial emulator-5554 --goal "$GOAL"
AGENT_RC=$?

say "6/6 done (agent exit $AGENT_RC)"
ls -la "$OUT" || true
exit "$AGENT_RC"
