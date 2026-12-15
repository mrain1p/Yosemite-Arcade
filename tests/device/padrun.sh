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
#       QR_KEYS        keys from the running game to the phone QR (default: BACK BUTTON_R1 DPAD_CENTER DPAD_DOWN
#                      DPAD_CENTER = open the game menu, RB to the Party tab, where the focus is on the first free
#                      seat; OK = "Add player N"; Down to "A phone"; OK = the big QR)
#       QR_CLOSE_KEYS  keys back to the game from there (default: BACK BACK BACK = the QR, the Add player panel,
#                      the menu)
#       QUIT_KEYS      keys from the open game menu to the end of the game (default: BUTTON_L1 to the Game tab,
#                      10x DPAD_DOWN (the last row's Down goes to "Save and quit", more stay there), DPAD_RIGHT to
#                      "Quit without saving", DPAD_CENTER; in the "Quit without saving?" question DPAD_RIGHT and
#                      DPAD_DOWN reach its red button whether the two sit side by side or one under the other,
#                      DPAD_CENTER)
# The default key paths are for the game menu with a Game and a Party tab (2026-12), as the host, alone, with
# player 2 free and nobody asking to join or a message just in (either opens the menu on the Party tab, on that
# person's row). Rows of the Game tab come and go per game (save states, discs, RetroArch), so quitting goes to
# the bottom with extra Downs instead of counting them. Walked in the code, not yet on the TV: the first run on
# the TV is the check (design/untested.md).
# Guards: it stops, without pressing more keys, when the stream is not in front before the QR keys, when the
# screenshot holds no readable QR ("NO QR": the TV is left as it is, the menu open), and says "STILL IN THE
# GAME" when the quit keys did not end it. go.sh stops any key when another app is in front.
# Screenshots: $SHOT_DIR (default tests/device/shots/): sr_*.png (start + QR), pr_NAME_0 (before),
# pr_NAME_phone.png (the phone's view), pr_NAME (after), q_m / q_q (the menu, after the quit keys).
#
# A healthy run prints "QR: <the link>", padtest's lines ("joined: ...", then "Label -> [what the page sent]" per
# touch), the activity in front (...StreamActivity), up to three log lines naming the tester's phone, and
# "quit: the game is closed".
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
# the activity on top (a dialog over the game still counts as the game: the focused window may be the dialog's)
front() { adb -s $S shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | head -1 | tr -d '\r'; }
stop() { echo "$1"; exit 1; }

if [ -z "$PRE" ]; then
  # open the game's page (debug hook), Play, wait; leaves the stream running
  case "$S" in *:*) adb connect "$S" >/dev/null 2>&1;; esac
  adb -s $S shell input keyevent KEYCODE_WAKEUP
  adb -s $S shell am force-stop $P; sleep 2
  adb -s $S logcat -c
  adb -s $S shell am start -n $P/.StartActivity --ei rom "$rom" >/dev/null 2>&1
  sleep 9
  go sr_page 8 DPAD_CENTER >/dev/null 2>&1
  go sr_play "${WAIT:-35}" ${PICK_KEYS-DPAD_CENTER} >/dev/null
fi
# the game must be running before the menu keys: otherwise they work whatever screen is up
case "$(front)" in *StreamActivity*) ;; *) stop "NOT IN THE GAME: $(front) (see $shots/sr_play.png); no menu keys pressed";; esac
go sr_inv 4 ${QR_KEYS-BACK BUTTON_R1 DPAD_CENTER DPAD_DOWN DPAD_CENTER} >/dev/null || stop "stopped: go.sh found a window not named for the app in front (see the last screenshot)"
( cd "$repo" && java -cp libs/zxing-core-3.5.3.jar tests/device/QrRead.java "$shots/sr_inv.png" 2>&1 | tail -1 > "$shots/qr.txt" )
url=$(tr -d '\r' < "$shots/qr.txt" | sed "s/?v=[^#]*/?v=t$RANDOM/")
# no code: the path went somewhere else. Stop here, so no more keys land in the menu or the game
case "$url" in https://*|http://*) echo "QR: $url";; *) stop "NO QR: $url (see $shots/sr_inv.png; fix QR_KEYS). The TV is left as it is.";; esac
go sr_b 1 ${QR_CLOSE_KEYS-BACK BACK BACK} >/dev/null || stop "stopped: go.sh found a window not named for the app in front (see the last screenshot)"
go "pr_${name}_0" 0 >/dev/null
node "$herew/padtest.mjs" "$url" "$@" "shot:$shots/pr_${name}_phone" 2>&1 | cut -c1-400
go "pr_$name" 0 | tail -1
adb -s $S logcat -d -s ArcadeTV:* | grep -iE "tester|keyboard" | tail -3 | cut -c30-200
if [ -z "$KEEP" ]; then
  # in a native stream: game menu -> Quit without saving -> yes
  case "$(front)" in *StreamActivity*) ;; *) stop "NOT IN THE GAME before quitting: $(front); no quit keys pressed";; esac
  go q_m 2 BACK >/dev/null || stop "stopped: go.sh found a window not named for the app in front (see the last screenshot)"
  go q_q 6 ${QUIT_KEYS-BUTTON_L1 DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_RIGHT DPAD_CENTER DPAD_RIGHT DPAD_DOWN DPAD_CENTER} >/dev/null
  case "$(front)" in *StreamActivity*) stop "STILL IN THE GAME: see $shots/q_m.png and $shots/q_q.png (fix QUIT_KEYS)";; esac
  echo "quit: the game is closed ($(front | sed 's/.*arcade\/\.*//;s/[ }].*//'))"
fi
