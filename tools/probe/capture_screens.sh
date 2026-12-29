#!/usr/bin/env bash
# Runs inside the emulator (android-emulator-runner). Installs the debug APK,
# opens the launcher and every declared activity, and saves a screenshot of each.
# Screens that need in-app navigation (fragments, dialogs) are not covered here.
set -u
APK="app_hybrid/build/outputs/apk/noruntime/debug/app_hybrid-noruntime-debug.apk"
PKG="git.vortex.hybridlauncher.debug"
SHOTS="out/screens"
mkdir -p "$SHOTS"

shot() {  # shot <name>
  sleep 6
  adb exec-out screencap -p > "$SHOTS/$1.png" || echo "screencap failed for $1"
  echo "captured $1"
}

adb install -r "$APK" || { echo "install failed"; exit 1; }
for p in android.permission.READ_EXTERNAL_STORAGE android.permission.WRITE_EXTERNAL_STORAGE android.permission.POST_NOTIFICATIONS; do
  adb shell pm grant "$PKG" "$p" 2>/dev/null || true
done

# 1) The real entry point (LAUNCHER intent)
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
shot "00-launcher-entry"
adb shell am force-stop "$PKG"

# 2) Every declared activity
while read -r short cls; do
  [ -z "$short" ] && continue
  adb shell am force-stop "$PKG"
  # am can fail without a non-zero exit (e.g. SecurityException for non-exported
  # activities), so check its output; a failed start must not produce a screenshot.
  out=$(adb shell am start -n "$PKG/$cls" 2>&1)
  if echo "$out" | grep -q "Error"; then
    echo "could not start $cls: $(echo "$out" | head -1)"
    continue
  fi
  shot "activity-$short"
done < out/activities.txt
adb shell am force-stop "$PKG"
ls -la "$SHOTS"
