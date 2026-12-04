#!/bin/bash
# tv.sh : press keys on either device (only while Yosemite Arcade is in front), then print what is on the
# screen as text, with the focused item marked ">>". Usually enough to know where you are without a screenshot.
#
#   tests/device/tv.sh <tv|emu|serial> [KEY...]
#   tests/device/tv.sh tv DPAD_DOWN DPAD_CENTER =w3          keys are Android names without KEYCODE_
#   tests/device/tv.sh emu LONGOK =w4 =shot:invite           LONGOK = long-press OK, =wN = wait N s,
#                                                            =shot[:NAME] = screenshot (NAME.png + NAME.jpg)
#   tests/device/tv.sh tv                                    no keys: just read the screen
#
# Device: tv = $TV_SERIAL (else $ADB_SERIAL), emu = $EMU_SERIAL (else emulator-5554), anything else = an adb serial.
# Files (ui.xml, screenshots) go to $SHOT_DIR, default tests/device/shots/ (git-ignored). Needs python
# (Pillow only for =shot). Env UI_MAX = how many lines of text to print (default 60).
#
# A healthy run prints the window in front, the screen's texts top to bottom ("  >> " in front of the
# focused item and what is inside it), and "FOCUS: <its text> <its bounds>".
# "NOT IN FRONT: ..." (exit 1) = another app has the focus; nothing more was pressed.
# "no ui dump" = uiautomator could not read the window (a running stream, a web view).
# It prints real names that are on screen (people online, hosts): don't paste its output anywhere public.
# Texts drawn by a game stream or inside a web view are not listed, and FOCUS can be wrong while the party
# call's small web view is showing.
here=$(cd "$(dirname "$0")" && pwd)
case "$1" in
  tv) S="${TV_SERIAL:-$ADB_SERIAL}";;
  emu) S="${EMU_SERIAL:-emulator-5554}";;
  *) S="$1";;
esac
[ -n "$S" ] || { echo "usage: tv.sh <tv|emu|serial> [KEY...]   (tv needs TV_SERIAL or ADB_SERIAL)"; exit 2; }
shift
SP="${SHOT_DIR:-$here/shots}"; mkdir -p "$SP"
if command -v cygpath >/dev/null 2>&1; then SP="$(cygpath -m "$SP")"; here="$(cygpath -m "$here")"; fi
export MSYS_NO_PATHCONV=1
for k in "$@"; do
  case "$k" in
    =shot*) n="${k#=shot}"; n="${n#:}"; n="${n:-shot}"; adb -s $S shell screencap -p /sdcard/a.png; adb -s $S pull /sdcard/a.png "$SP/$n.png" >/dev/null
            python -c "
import sys
from PIL import Image
im=Image.open(sys.argv[1]).convert('RGB'); im.resize((1152,648)).save(sys.argv[2], quality=72)" "$SP/$n.png" "$SP/$n.jpg"; continue;;
    =w*) sleep "${k#=w}"; continue;;
    LONGOK) adb -s $S shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 0.5; continue;;
  esac
  f=$(adb -s $S shell "dumpsys window | grep mCurrentFocus | tail -1")
  case "$f" in *com.yosemite.arcade*) ;; *) echo "NOT IN FRONT: $f"; exit 1;; esac
  adb -s $S shell input keyevent KEYCODE_$k; sleep 0.45
done
adb -s $S shell "dumpsys window | grep mCurrentFocus | tail -1"
# an old dump must never pass for the screen: remove both copies first (a sleeping TV makes no new one)
adb -s $S shell rm -f /sdcard/ui.xml >/dev/null 2>&1; rm -f "$SP/ui.xml"
adb -s $S shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
adb -s $S pull /sdcard/ui.xml "$SP/ui.xml" >/dev/null 2>&1
if [ ! -s "$SP/ui.xml" ]; then
  echo "no ui dump ($(adb -s $S shell "dumpsys power | grep -o 'mWakefulness=[A-Za-z]*' | head -1" | tr -d ''): the screen is asleep, or a stream or web view is in front)"
  exit 1
fi
python -X utf8 "$here/ui.py" "$SP/ui.xml"
