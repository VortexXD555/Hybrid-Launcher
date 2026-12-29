#!/usr/bin/env bash
# Runs inside the emulator (android-emulator-runner). Installs the debug APK, then
#  1. saves the real entry point,
#  2. walks the UI by tapping (tools/probe/explore_ui.py) and saves every new screen
#     (activities, fragments, dialogs) it reaches,
#  3. opens every declared activity directly and saves it if it actually comes to the front.
set -u
APK="app_hybrid/build/outputs/apk/noruntime/debug/app_hybrid-noruntime-debug.apk"
PKG="git.vortex.hybridlauncher.debug"
SHOTS="out/screens"
mkdir -p "$SHOTS"

shot() {  # shot <name>
  sleep 4
  adb exec-out screencap -p > "$SHOTS/$1.png" || echo "screencap failed for $1"
  echo "captured $1"
}

# Name of the activity currently in front (stdin closed so adb cannot eat our input).
resumed() {
  adb shell dumpsys activity activities </dev/null 2>/dev/null | tr -d '\r' | grep -m1 "mResumedActivity"
}

adb install -r "$APK" || { echo "install failed"; exit 1; }
for p in android.permission.READ_EXTERNAL_STORAGE android.permission.WRITE_EXTERNAL_STORAGE android.permission.POST_NOTIFICATIONS; do
  adb shell pm grant "$PKG" "$p" 2>/dev/null || true
done

# 1) The real entry point (LAUNCHER intent)
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 </dev/null >/dev/null 2>&1
shot "00-launcher-entry"

# 2) Every screen reachable by tapping from the entry point
python3 tools/probe/explore_ui.py "$PKG" "$SHOTS" || echo "UI explorer failed"

# 3) Every declared activity, opened directly. Read the list from fd 3 so adb cannot consume it.
while read -r short cls <&3; do
  [ -z "$short" ] && continue
  adb shell am force-stop "$PKG" </dev/null
  out=$(adb shell am start -W -n "$PKG/$cls" </dev/null 2>&1)
  if echo "$out" | grep -q "Error"; then
    echo "could not start $cls: $(echo "$out" | head -1)"
    continue
  fi
  sleep 3
  if ! resumed | grep -q "$short"; then
    echo "skip $short: not in the foreground (it finished or redirected)"
    continue
  fi
  shot "activity-$short"
done 3< out/activities.txt

adb shell am force-stop "$PKG" </dev/null
ls -la "$SHOTS"
