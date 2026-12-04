#!/bin/bash
# d.sh : drive either device with short key names, the quickest way to walk a screen by hand.
#
#   tests/device/d.sh <tv|emu|serial> [key...]
#   tests/device/d.sh tv D D R OK s2 =game f       down, down, right, OK, wait 2 s, screenshot "game", print focus
#
# Device: tv = $TV_SERIAL (else $ADB_SERIAL), emu = $EMU_SERIAL (else emulator-5554), anything else = an adb serial.
# Keys:   U D L R = D-pad, OK = select, B = Back, LOK = long-press OK, LB = long-press Back,
#         s<sec> = sleep, f = print the window in front, =NAME = screenshot to $SHOT_DIR/NAME.jpg
#         (default tests/device/shots/, git-ignored; 1280 px wide; needs python with Pillow, else the .png stays).
#
# It presses keys blind: it does NOT check that Yosemite Arcade is in front (go.sh and tv.sh do), so after a
# restart, or when the TV's screensaver is up, the presses land somewhere else. Put "f" first when unsure.
# A healthy run prints nothing except what "f" prints: mCurrentFocus=... com.yosemite.arcade/.<Activity>.
here=$(cd "$(dirname "$0")" && pwd)
case "$1" in
  tv) S="${TV_SERIAL:-$ADB_SERIAL}";;
  emu) S="${EMU_SERIAL:-emulator-5554}";;
  *) S="$1";;
esac
[ -n "$S" ] || { echo "usage: d.sh <tv|emu|serial> [keys...]   (tv needs TV_SERIAL or ADB_SERIAL)"; exit 2; }
shift
A="adb -s $S"
T="${SHOT_DIR:-$here/shots}"; mkdir -p "$T"
if command -v cygpath >/dev/null 2>&1; then T="$(cygpath -w "$T")"; fi
for k in "$@"; do case "$k" in
 U) $A shell input keyevent KEYCODE_DPAD_UP;; D) $A shell input keyevent KEYCODE_DPAD_DOWN;;
 L) $A shell input keyevent KEYCODE_DPAD_LEFT;; R) $A shell input keyevent KEYCODE_DPAD_RIGHT;;
 OK) $A shell input keyevent KEYCODE_DPAD_CENTER;; B) $A shell input keyevent KEYCODE_BACK;;
 LOK) $A shell input keyevent --longpress KEYCODE_DPAD_CENTER;; LB) $A shell input keyevent --longpress KEYCODE_BACK;;
 s*) sleep "${k#s}";; f) $A shell dumpsys window | grep mCurrentFocus | tail -1;;
 =*) n="${k#=}"; MSYS_NO_PATHCONV=1 $A shell screencap -p /sdcard/s.png; MSYS_NO_PATHCONV=1 $A pull /sdcard/s.png "$T/$n.png" >/dev/null
     python -c "
from PIL import Image; import sys,os
im=Image.open(sys.argv[1]).convert('RGB'); im.thumbnail((1280,720)); im.save(sys.argv[1][:-3]+'jpg',quality=78); os.remove(sys.argv[1])" "$T/$n.png";;
esac; sleep 0.45; done
