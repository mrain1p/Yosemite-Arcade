#!/bin/bash
# calrun.sh <adb serial> <label> : how far the kit's reading is from the screen's own frame times, on one device.
# Installs the calibration screen (white; a key press flips it black / white with one frame), runs lag.sh on it and
# compares each press with the time the device says that frame was shown (SurfaceFlinger's frame times; on a
# phone that gives none, gfxinfo's DisplayPresentTime). See README.md, "What the number is".
#   BUSY=1   a strip changes on every frame, as a game stream does (frame times are then polled during the run)
#   HZ=120   ask the screen for that rate      LAG_SIZE / CROP as for lag.sh (CROP: any part of the lower four fifths)
#   POLL=gfx with BUSY on a phone without SurfaceFlinger frame times
export MSYS_NO_PATHCONV=1
D="$1"; L="$2"; MODE=key; HERE="$(cd "$(dirname "$0")" && (pwd -W 2>/dev/null || pwd))"; KIT="$(dirname "$HERE")"
[ -f "$HERE/.build/lagcal.apk" ] || env -u MSYS_NO_PATHCONV bash "$HERE/build.sh"
adb -s $D install -r "$HERE/.build/lagcal.apk" >/dev/null 2>&1
adb -s $D shell "am force-stop com.yosemite.lagcal; am start -n com.yosemite.lagcal/.Cal ${HZ:+--ef hz $HZ} ${BUSY:+--ez busy true} >/dev/null 2>&1"; sleep 4
adb -s $D logcat -c; adb -s $D shell "dumpsys gfxinfo com.yosemite.lagcal reset" >/dev/null 2>&1; adb -s $D shell "dumpsys SurfaceFlinger --latency-clear" >/dev/null 2>&1
ARGS="20 19"
mkdir -p "$HERE/.build/poll-$L"; rm -f "$HERE/.build/poll-$L"/*
if [ -n "$BUSY" ]; then ( LY=$(adb -s $D shell "dumpsys SurfaceFlinger --list" < /dev/null | tr -d '\r' | grep -o -E 'com\.yosemite\.lagcal/com\.yosemite\.lagcal\.Cal(#[0-9]+)?' | sort -u | tail -1); j=0; while [ ! -f "$HERE/.build/poll-$L/stop" ]; do j=$((j+1)); if [ "${POLL:-sf}" = sf ]; then adb -s $D shell "dumpsys SurfaceFlinger --latency '$LY'" < /dev/null | tr -d '\r' > "$HERE/.build/poll-$L/sf-$j.txt"; sleep 1.7; else adb -s $D shell "dumpsys gfxinfo com.yosemite.lagcal framestats" < /dev/null | tr -d '\r' > "$HERE/.build/poll-$L/gfx-$j.txt"; sleep ${POLLGAP:-0.6}; fi; done ) & fi
LAG_SIZE="${LAG_SIZE:-480x270}" LAG_DIR="$HERE/.build/runs" bash "$KIT/lag.sh" $D "$L" $MODE "$ARGS" 40 ${CROP:-150:76:164:150} 2>&1 | tail -3 > "$HERE/.build/runs-$L.txt"
touch "$HERE/.build/poll-$L/stop"; wait; cp "$HERE/.build/poll-$L"/sf-*.txt "$HERE/.build/poll-$L"/gfx-*.txt "$HERE/.build/runs/$L/" 2>/dev/null
adb -s $D logcat -d -s LagCal | grep "press " > "$HERE/.build/runs/$L/cal.txt"
i=0; for ly in $(adb -s $D shell "dumpsys SurfaceFlinger --list" < /dev/null | tr -d '\r' | grep -o -E 'com\.yosemite\.lagcal/com\.yosemite\.lagcal\.Cal(#[0-9]+)?' | sort -u); do i=$((i+1)); adb -s $D shell "dumpsys SurfaceFlinger --latency '$ly'" < /dev/null | tr -d '\r' > "$HERE/.build/runs/$L/sf-$i.txt"; done
adb -s $D shell "dumpsys gfxinfo com.yosemite.lagcal framestats" < /dev/null | tr -d '\r' > "$HERE/.build/runs/$L/gfx.txt"
python "$HERE/calread.py" "$HERE/.build/runs/$L" "$HERE/.build/runs-$L.txt" $BUSY
adb -s $D shell "am force-stop com.yosemite.lagcal" < /dev/null; adb -s $D uninstall com.yosemite.lagcal >/dev/null
