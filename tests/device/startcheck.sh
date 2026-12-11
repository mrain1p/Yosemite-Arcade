#!/bin/bash
# startcheck.sh : the game-start pass, by itself. Starts a real game and walks the ways in and out of it that
# cost a save or a console when they break, reading the app's event log for what happened. About four minutes.
#
#   tests/device/startcheck.sh <tv|emu|serial> <rom id>
#   tests/device/startcheck.sh emu 21724
#
# Run it before a release, and after any change to StreamStart, StreamRunning, StreamSession or StreamActivity.
# Use a device signed in as a TEST account: it quits games without saving and saves-and-quits one. Pick a game
# on a console that streams (a small one starts fastest); its id is the number in RomM's address for the game.
#
# The steps, each "ok" or "FAIL" with the log lines it went by:
#   1. start            the game page's main button; the console is claimed and the game runs
#   2. still running    the app is closed mid-game and opened again: "Your game is still running" is offered
#   3. go back in       ... and "Go back in" re-attaches to the same claim
#   4. save and quit it the app is closed again; "Save and quit it" saves that game and ends it
#   5. back in a start  a new start, Back the moment the console is claimed: "Back before playing"
#   6. freed            the next start claims afresh (nothing is offered as still running)
#   7. quit             the menu's "Quit without saving" ends it
#   8. no errors        no ERROR or CRASH line in the log since the script began
#
# Exit 0 when every step is ok. After a FAIL the test account may still hold a game: open the app, start that
# game, and choose "Save and quit it" or quit from its menu.
# Step 5 can pass without proving much when the console answers within a second; it says so ("too fast").
# Device names as in tv.sh (TV_SERIAL, EMU_SERIAL). Needs adb and python, like tv.sh.
here=$(cd "$(dirname "$0")" && pwd)
case "$1" in
  tv) S="${TV_SERIAL:-$ADB_SERIAL}";;
  emu) S="${EMU_SERIAL:-emulator-5554}";;
  *) S="$1";;
esac
ROM="$2"
[ -n "$S" ] && [ -n "$ROM" ] || { echo "usage: startcheck.sh <tv|emu|serial> <rom id>"; exit 2; }
export MSYS_NO_PATHCONV=1
PKG=com.yosemite.arcade
LOG=/sdcard/Android/data/$PKG/files/debug-log.txt
fails=0

key() { for k in "$@"; do adb -s "$S" shell input keyevent "KEYCODE_$k"; sleep 0.5; done; }
lines() { adb -s "$S" shell "wc -l < $LOG" 2>/dev/null | tr -d '\r '; }
# the log from line $1 on, without the once-a-second frame counts
since() { adb -s "$S" shell "tail -n +$1 $LOG" 2>/dev/null | tr -d '\r' | grep -v 'each second'; }
# waitlog <from line> <seconds> <pattern> : 0 as soon as a line since then matches
waitlog() {
  local from="$1" left="$2" pat="$3"
  while [ "$left" -gt 0 ]; do
    since "$from" | grep -qE "$pat" && return 0
    sleep 1; left=$((left - 1))
  done
  return 1
}
screen() { bash "$here/tv.sh" "$S" =w1 2>&1; }
ok() { echo "ok    $1"; }
fail() { echo "FAIL  $1"; since "$2" | tail -n 6 | cut -c1-220 | sed 's/^/        /'; fails=$((fails + 1)); }
# the game's page, with its main button (Play or Resume) focused
page() {
  adb -s "$S" shell am force-stop $PKG; sleep 1
  adb -s "$S" shell am start -n $PKG/.HomeActivity --ei rom "$ROM" >/dev/null
  sleep 9
  key DPAD_LEFT
}
# press the main button; when the app asks where to start, take what it offers first
press_start() {
  key DPAD_CENTER; sleep 4
  if screen | grep -q "WHERE DO YOU WANT TO START"; then key DPAD_CENTER; fi
}
# the menu's "Quit without saving", confirmed (the stream is in front: nothing to read, the log tells)
quit_game() { key BACK; sleep 2; key DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_RIGHT DPAD_CENTER; sleep 1; key DPAD_RIGHT DPAD_CENTER; }

adb -s "$S" shell "dumpsys package $PKG" 2>/dev/null | grep -m1 versionName | tr -d '\r ' | sed "s/^/device $S, /"
T0=$(lines); [ -n "$T0" ] || { echo "FAIL  can't read the app's event log on $S (is the app installed and was it opened once?)"; exit 1; }
T0=$((T0 + 1))

# 1. start
N=$(($(lines) + 1)); page; press_start
if waitlog "$N" 90 'Native stream: claimed ' && waitlog "$N" 90 'Native stream: game running'; then
  ok "1 start: $(since "$N" | grep -oE 'picture [0-9x]+ after [0-9]+ s' | tail -n 1)"
else fail "1 start: no 'claimed' and 'game running' within 90 s" "$N"; fi

# 2. still running, 3. go back in
N=$(($(lines) + 1)); page; key DPAD_CENTER; sleep 6
if screen | grep -q "Your game is still running" && since "$N" | grep -q 'offered your running game'; then
  ok "2 still running: offered after the app was closed mid-game"
  key DPAD_CENTER # "Go back in" has the focus
  if waitlog "$N" 30 'went back into ' && waitlog "$N" 90 'Native stream: (game running|picture )'; then ok "3 go back in"
  else fail "3 go back in: no 'went back into' and picture within 90 s" "$N"; fi
else fail "2 still running: the page did not come up (3 skipped)" "$N"; fi

# 4. save and quit it
N=$(($(lines) + 1)); page; key DPAD_CENTER; sleep 6
if screen | grep -q "Your game is still running"; then
  key DPAD_RIGHT
  screen | grep -q "FOCUS: Save and quit it" || key DPAD_DOWN
  key DPAD_CENTER
  if waitlog "$N" 90 'saved and quit your running game \((saved|no save states)'; then ok "4 save and quit it: $(since "$N" | grep -oE 'saved and quit your running game \([^;]+' | tail -n 1)"
  else fail "4 save and quit it: not ended with a save within 90 s" "$N"; fi
else fail "4 save and quit it: the running-game page did not come up" "$N"; fi

# 5. back in a start
N=$(($(lines) + 1)); page; press_start
if waitlog "$N" 60 'Native stream: claimed '; then
  key BACK
  if waitlog "$N" 20 'Native stream ended \(Back before playing'; then ok "5 back in a start: ended as 'Back before playing'"
  elif since "$N" | grep -q 'Native stream: game running'; then ok "5 back in a start: too fast to catch (the game ran before Back); quitting it"; quit_game; waitlog "$N" 30 'Native stream ended' >/dev/null
  else fail "5 back in a start: no 'Back before playing' within 20 s" "$N"; fi
else fail "5 back in a start: no claim within 60 s" "$N"; fi

# 6. freed, 7. quit
sleep 3; N=$(($(lines) + 1)); page; press_start
if waitlog "$N" 90 'Native stream: claimed ' && ! since "$N" | grep -q 'offered your running game'; then
  ok "6 freed: the next start claimed afresh"
  if waitlog "$N" 90 'Native stream: game running'; then
    quit_game
    if waitlog "$N" 30 'Native stream ended \(Quit without saving'; then ok "7 quit: ended as 'Quit without saving'"
    else fail "7 quit: no 'Quit without saving' within 30 s (a game may still be running)" "$N"; fi
  else fail "7 quit: the game did not run within 90 s (a game may still be running)" "$N"; fi
else fail "6 freed: no fresh claim (was a running game offered?); 7 skipped" "$N"; fi

# 8. no errors
bad=$(since "$T0" | grep -E '  (ERROR|CRASH)  ' | cut -c1-200)
if [ -z "$bad" ]; then ok "8 no errors in the log"; else echo "FAIL  8 errors in the log:"; echo "$bad" | sed 's/^/        /'; fails=$((fails + 1)); fi

[ "$fails" -eq 0 ] && { echo "START CHECK OK"; exit 0; }
echo "START CHECK FAILED: $fails step(s)"; exit 1
