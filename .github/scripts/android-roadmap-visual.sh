#!/usr/bin/env bash
set -euo pipefail

mkdir -p visual
gradle -p android :app:assembleDebug :app:assembleDebugAndroidTest --no-daemon

adb install -r android/app/build/outputs/apk/debug/app-debug.apk
adb install -r android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell wm density 320

run_visual_check() {
  local width="$1"
  local height="$((width * 2))"
  local log="visual/test-${width}dp.log"
  local screenshot="visual/roadmap-${width}dp.png"

  adb shell wm size "${height}x1688"
  adb shell am force-stop uk.archis.nextdoviaggi
  adb shell run-as uk.archis.nextdoviaggi rm -f files/roadmap-visual.png

  adb shell am instrument -w -r \
    -e class uk.archis.nextdoviaggi.RoadmapVisualTest \
    uk.archis.nextdoviaggi.test/androidx.test.runner.AndroidJUnitRunner | tee "${log}"

  grep -E 'OK \\([0-9]+ tests?\\)' "${log}"
  if grep -Fq "FAILURES!!!" "${log}"; then
    echo "Roadmap visual test failed at ${width} dp" >&2
    exit 1
  fi

  adb exec-out run-as uk.archis.nextdoviaggi cat files/roadmap-visual.png > "${screenshot}"
  test -s "${screenshot}"
}

run_visual_check 360
run_visual_check 390
