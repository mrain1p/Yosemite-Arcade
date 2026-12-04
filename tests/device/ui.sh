#!/bin/bash
# ui.sh : list the rows of the pop-up (or screen) in front as text, with their ticks.
# Made for the people pickers (who gets a message, who is invited): a screenshot of those shows real user
# names, so tick rows are printed as "TEST" (the test account) or "other" instead of the name.
#
#   tests/device/ui.sh [tv|emu|serial]          (default tv)
#
# Device: tv = $TV_SERIAL (else $ADB_SERIAL), emu = $EMU_SERIAL (else emulator-5554), anything else = an adb serial.
# Env TEST_USER = the test account's name (set it; without it every ticked row prints as "other"). Needs python.
#
# A healthy run prints one line per piece of text on screen:
#   Send                 TextView     checked=false focused=true selected=false
#   TEST                 CheckedTextView checked=true focused=false selected=false
#   other                CheckedTextView checked=false ...
# Nothing printed = uiautomator could not dump the window (a video surface or a web view in front).
# The "focused" it reports can be wrong while the party call's small web view is on screen: check with a
# screenshot then. tv.sh prints the whole screen with the focused item marked, but not the ticks.
case "${1:-tv}" in
  tv) S="${TV_SERIAL:-$ADB_SERIAL}";;
  emu) S="${EMU_SERIAL:-emulator-5554}";;
  *) S="$1";;
esac
[ -n "$S" ] || { echo "usage: ui.sh [tv|emu|serial]   (tv needs TV_SERIAL or ADB_SERIAL)"; exit 2; }
A="adb -s $S"
export TEST_USER="${TEST_USER:-}"
MSYS_NO_PATHCONV=1 $A shell rm -f /sdcard/ui.xml >/dev/null 2>&1; MSYS_NO_PATHCONV=1 $A shell uiautomator dump /sdcard/ui.xml >/dev/null; MSYS_NO_PATHCONV=1 $A shell cat /sdcard/ui.xml | python -c "
import sys,re,os
me=os.environ['TEST_USER']
x=sys.stdin.read()
for n in re.findall(r'<node[^>]*>',x):
    g=lambda k:(re.search(k+r'=\"([^\"]*)\"',n) or [0,''])[1]
    t=g('text')
    if t: print(('TEST ' if t==me else 'other') if 'Checked' in g('class') else t[:40], g('class').split('.')[-1], 'checked='+g('checked'), 'focused='+g('focused'), 'selected='+g('selected'))
"
