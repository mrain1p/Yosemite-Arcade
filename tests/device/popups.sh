#!/bin/bash
# popups.sh : photograph one of every kind of pop-up the app has (the samples in Popups.java), each over the
# library, into a folder: the "before" and "after" of any change to how pop-ups look, read or move.
#
#   tests/device/popups.sh <tv|emu|serial> <folder name> [key...]
#   tests/device/popups.sh emu before                     every sample -> tests/device/shots/popups/before/<key>.png
#   tests/device/popups.sh emu after toast card-invite    only those two
#   tests/device/popups.sh emu after --film               also a film of each one arriving (<key>.mp4)
#
# Then  python tests/device/popups_sheet.py before after  lays the two folders side by side in one page.
#
# Needs Debug mode on (Settings, Updates & about) on a device that is signed in: the start hook
# "--es popup <key>" only works then. Each sample restarts the app (about 8 s a sample), so stop any game first
# and never run it on a device someone is using. The samples are made-up people and games; the library behind
# them is the device's own, so use the screenshot emulator with the made-up library (demolib.py) for pictures
# that get shared.
# "NOT SHOWN" after a key = the app was not in front when the picture was due (asleep, another app, first run).
here=$(cd "$(dirname "$0")" && pwd)
case "$1" in
  tv) S="${TV_SERIAL:-$ADB_SERIAL}";;
  emu) S="${EMU_SERIAL:-emulator-5554}";;
  *) S="$1";;
esac
[ -n "$S" ] && [ -n "$2" ] || { echo "usage: popups.sh <tv|emu|serial> <folder name> [--film] [key...]"; exit 2; }
out="${SHOT_DIR:-$here/shots}/popups/$2"; shift 2
film=0; [ "$1" = "--film" ] && { film=1; shift; }
mkdir -p "$out"
if command -v cygpath >/dev/null 2>&1; then out="$(cygpath -m "$out")"; fi
export MSYS_NO_PATHCONV=1
keys="$*"
[ -n "$keys" ] || keys=$(grep -o 'new Sample("[a-z0-9-]*"' "$here/../../app/java/com/yosemite/arcade/Popups.java" | cut -d'"' -f2)
for k in $keys; do
  adb -s $S shell am force-stop com.yosemite.arcade; sleep 1
  if [ $film = 1 ]; then # the film runs from before the start, so the arrival is always in it
    adb -s $S shell screenrecord --time-limit 7 --bit-rate 6000000 /sdcard/pop.mp4 >/dev/null 2>&1 &
    sleep 1
  fi
  adb -s $S shell am start -n com.yosemite.arcade/.StartActivity --es popup "$k" >/dev/null
  if [ $film = 1 ]; then
    wait
    adb -s $S pull /sdcard/pop.mp4 "$out/$k.mp4" >/dev/null 2>&1
  else
    sleep 5.5
  fi
  f=$(adb -s $S shell "dumpsys window | grep mCurrentFocus | tail -1")
  case "$f" in *com.yosemite.arcade*) ;; *) echo "$k NOT SHOWN: $f"; continue;; esac
  adb -s $S shell screencap -p /sdcard/pop.png; adb -s $S pull /sdcard/pop.png "$out/$k.png" >/dev/null
  echo "$k"
done
adb -s $S shell rm -f /sdcard/pop.png /sdcard/pop.mp4
echo "-> $out"
