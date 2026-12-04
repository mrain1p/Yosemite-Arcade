#!/bin/bash
# go.sh : press keys only while Yosemite Arcade is in front, wait, take a screenshot, say which screen is up.
# The careful one for scripts (padrun.sh uses it): it stops at the first key when another app is in front
# (the TV's launcher or screensaver), instead of pressing OK into it.
#
#   tests/device/go.sh NAME WAIT [KEY...]
#   tests/device/go.sh menu 2 BACK                     Back, wait 2 s, screenshot "menu"
#   tests/device/go.sh page 8 DPAD_DOWN DPAD_CENTER    keys are Android names without KEYCODE_; LONGBACK = hold Back
#
# Device: $TV_SERIAL, else $ADB_SERIAL (use TV_SERIAL=$EMU_SERIAL to point it at the emulator).
# Screenshots: $SHOT_DIR/NAME.png (full size) and NAME_s.jpg (960 wide; needs python with Pillow), default
# tests/device/shots/ (git-ignored).
#
# A healthy run prints one line: the activity in front after the wait, e.g. "com.yosemite.arcade.GameActivity".
# "NOT IN FRONT: ..." (exit 1) = another window has the focus; nothing more was pressed.
# The check reads the LAST mCurrentFocus line: a TV can list a stale second one.
export MSYS_NO_PATHCONV=1
here=$(cd "$(dirname "$0")" && pwd)
S="${TV_SERIAL:-$ADB_SERIAL}"
[ -n "$S" ] && [ $# -ge 2 ] || { echo "usage: go.sh NAME WAIT [KEY...]   (needs TV_SERIAL or ADB_SERIAL)"; exit 2; }
D="${SHOT_DIR:-$here/shots}"; mkdir -p "$D"
if command -v cygpath >/dev/null 2>&1; then D="$(cygpath -m "$D")"; fi
name=$1; wait=$2; shift 2
for k in "$@"; do
  f=$(adb -s $S shell dumpsys window | grep mCurrentFocus | tail -1)
  case "$f" in *com.yosemite.arcade*) ;; *) echo "NOT IN FRONT: $f"; exit 1;; esac
  if [ "$k" = LONGBACK ]; then adb -s $S shell input keyevent --longpress KEYCODE_BACK; else adb -s $S shell input keyevent KEYCODE_$k; fi
  sleep 0.35
done
sleep $wait
adb -s $S shell screencap -p /sdcard/arcade-shot.png
adb -s $S pull /sdcard/arcade-shot.png "$D/$name.png" >/dev/null
python -c "
import sys
from PIL import Image
im=Image.open(sys.argv[1]).convert('RGB'); im.resize((960,540)).save(sys.argv[2],quality=80)" "$D/$name.png" "$D/${name}_s.jpg"
adb -s $S shell dumpsys window | grep mCurrentFocus | tail -1 | sed 's/.*arcade\///;s/}//'
