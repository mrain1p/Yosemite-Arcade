#!/bin/bash
# gfx.sh : is a native screen smooth? Resets Android's frame statistics for the app, presses the keys you
# give (0.25 s apart), and prints how many frames were drawn, how many were janky, and the frame-time
# percentiles. Run it before and after a change with the same keys and compare.
#
#   tests/device/gfx.sh LABEL [KEY...]
#   tests/device/gfx.sh home-row DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_LEFT DPAD_LEFT DPAD_LEFT
#   tests/device/gfx.sh open-game DPAD_CENTER          keys are Android names without KEYCODE_
#
# Device: $TV_SERIAL, else $ADB_SERIAL (use TV_SERIAL=$EMU_SERIAL for the emulator, but its numbers say
# nothing about a TV: it draws through software).
#
# A healthy run prints one line:
#   home-row: frames: 142 Janky frames: 9 (6.34%) 50th: 9ms 90th: 16ms 95th: 19ms 99th: 32ms
# It measures the app's own screens only (not streams, not web pages: profile.mjs is for those), it does not
# check that the app is in front, and one slow first frame when a screen opens is normal.
export MSYS_NO_PATHCONV=1
A="${TV_SERIAL:-$ADB_SERIAL}"; P=com.yosemite.arcade
[ -n "$A" ] && [ $# -ge 1 ] || { echo "usage: gfx.sh LABEL [KEY...]   (needs TV_SERIAL or ADB_SERIAL)"; exit 2; }
lab=$1; shift
adb -s $A shell dumpsys gfxinfo $P reset >/dev/null
for k in "$@"; do adb -s $A shell input keyevent KEYCODE_$k; sleep 0.25; done
sleep 1
echo "$lab: $(adb -s $A shell dumpsys gfxinfo $P | grep -E "Total frames rendered|Janky frames:|50th percentile|90th percentile|95th percentile|99th percentile" | sed 's/Total frames rendered/frames/;s/ percentile//' | tr -d '\r' | tr '\n' ' ')"
