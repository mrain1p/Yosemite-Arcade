#!/bin/bash
# padrun.sh : one console's phone pad, end to end. Starts a game on the TV as a stream, opens the phone QR in
# the game menu, reads it from a screenshot, lets a fake phone (padtest.mjs) join and touch the controls you
# name, takes TV screenshots before and after, prints the app's log lines about the phone, then quits the
# game without saving.
#
#   tests/device/padrun.sh ROMID NAME ACTION...
#   tests/device/padrun.sh 1234 n64 A wait:1500 Start wait:1500 drag:Stick:40:0
#
# ROMID = the game's id in RomM, NAME = a label for the screenshots, ACTION... = padtest.mjs actions.
# Device: $TV_SERIAL, else $ADB_SERIAL. Needs on the TV: the app's Debug mode on (the game page is opened
# with the debug-only start hook `--ei rom ID`). Needs on the PC: adb, node 22+, a local Chrome, python with
# Pillow, a JDK and libs/zxing-core-3.5.3.jar (the build downloads it) for the QR reader.
# Env:  PRE=1   the stream is already running: skip starting it
#       KEEP=1  leave the game running at the end
#       WAIT=35 seconds to wait for the game after pressing Play
#       PICK_KEYS      keys pressed on the start screen 8 s after Play (default DPAD_CENTER; "" = none,
#                      for games that go straight in)
#       QR_KEYS        keys from the running game to the phone QR (default: BACK DPAD_DOWN DPAD_CENTER)
#       QR_CLOSE_KEYS  keys back to the game from there (default: BACK BACK)
#       QUIT_KEYS      keys from the open game menu to "Quit without saving" (default: 3x DPAD_DOWN, DPAD_CENTER)
# THE DEFAULT KEY PATHS WERE WRITTEN FOR THE GAME MENU OF 0.17. The menu has been rebuilt since: walk it once
# with tv.sh / d.sh and set QR_KEYS, QR_CLOSE_KEYS and QUIT_KEYS to match before trusting a run, or the
# presses go to the wrong buttons (and with the remote as player 1, into the game).
# Screenshots: $SHOT_DIR (default tests/device/shots/): sr_*.png (start + QR), pr_NAME_0 (before),
# pr_NAME_phone.png (the phone's view), pr_NAME (after).
#
# A healthy run prints padtest's lines ("joined: ...", then "Label -> [what the page sent]" per touch), the
# activity in front (...StreamActivity), and up to three log lines naming the tester's phone.
# "NO QR: ..." = the screenshot held no readable QR code (the menu path is wrong, or the QR was not up yet).
# It proves the press left the phone page and the TV seated the phone; whether the game reacted is in the
# before / after screenshots, which you have to look at.
export MSYS_NO_PATHCONV=1
here=$(cd "$(dirname "$0")" && pwd); repo=$(cd "$here/../.." && pwd)
S="${TV_SERIAL:-$ADB_SERIAL}"; P=com.yosemite.arcade
[ -n "$S" ] && [ $# -ge 2 ] || { echo "usage: padrun.sh ROMID NAME ACTION...   (needs TV_SERIAL or ADB_SERIAL)"; exit 2; }
export TV_SERIAL="$S"
shots="${SHOT_DIR:-$here/shots}"; mkdir -p "$shots"
herew="$here"   # for node: a Windows program does not understand /c/... when path conversion is off
if command -v cygpath >/dev/null 2>&1; then shots="$(cygpath -m "$shots")"; herew="$(cygpath -m "$here")"; fi
export SHOT_DIR="$shots"
rom=$1; name=$2; shift 2
go() { "$here/go.sh" "$@"; }

if [ -z "$PRE" ]; then
  # open the game's page (debug hook), Play, wait; leaves the stream running
  case "$S" in *:*) adb connect "$S" >/dev/null 2>&1;; esac
  adb -s $S shell input keyevent KEYCODE_WAKEUP
  adb -s $S shell am force-stop $P; sleep 2
  adb -s $S logcat -c
  adb -s $S shell am start -n $P/.HomeActivity --ei rom "$rom" >/dev/null 2>&1
  sleep 9
  go sr_page 8 DPAD_CENTER >/dev/null 2>&1
  go sr_play "${WAIT:-35}" ${PICK_KEYS-DPAD_CENTER} >/dev/null
fi
go sr_inv 4 ${QR_KEYS-BACK DPAD_DOWN DPAD_CENTER} >/dev/null
( cd "$repo" && java -cp libs/zxing-core-3.5.3.jar tests/device/QrRead.java "$shots/sr_inv.png" 2>&1 | tail -1 > "$shots/qr.txt" )
go sr_b 1 ${QR_CLOSE_KEYS-BACK BACK} >/dev/null
url=$(tr -d '\r' < "$shots/qr.txt" | sed "s/?v=[^#]*/?v=t$RANDOM/")
case "$url" in https://*|http://*) ;; *) echo "NO QR: $url"; exit 1;; esac
go "pr_${name}_0" 0 >/dev/null
node "$herew/padtest.mjs" "$url" "$@" "shot:$shots/pr_${name}_phone" 2>&1 | cut -c1-400
go "pr_$name" 0 | tail -1
adb -s $S logcat -d -s ArcadeTV:* | grep -iE "tester|keyboard" | tail -3 | cut -c30-200
if [ -z "$KEEP" ]; then
  # in a native stream: game menu -> Quit without saving
  go q_m 2 BACK >/dev/null; go q_q 6 ${QUIT_KEYS-DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_CENTER} | tail -1
fi
