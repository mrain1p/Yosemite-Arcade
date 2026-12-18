#!/bin/bash
# One run against RomM's own stream page in a phone's Chrome. See ../README.md, "RomM's web player".
#   webrun.sh <adb serial> <label> <crop>
set -e; export MSYS_NO_PATHCONV=1
W() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
HERE="$(W "$(cd "$(dirname "$0")" && pwd)")"; D="$1"; L="$2"; CROP="$3"
OUT="$(W "${LAG_DIR:-${TMPDIR:-/tmp}/arcade-lag}")/$L"; mkdir -p "$OUT"; rm -f "$OUT"/*
adb -s "$D" forward tcp:9333 localabstract:chrome_devtools_remote >/dev/null
adb -s "$D" shell "rm -f /sdcard/lag.mp4"
adb -s "$D" shell "screenrecord --size ${LAG_SIZE:-272x640} --bugreport --time-limit 47 /sdcard/lag.mp4" & REC=$!
sleep 2
PYTHONIOENCODING=utf-8 python "$HERE/cdp.py" "$HERE/webpad.js" > "$OUT/press.txt"
wait $REC
adb -s "$D" pull /sdcard/lag.mp4 "$OUT/lag.mp4" >/dev/null
ffprobe -v error -select_streams v:0 -show_entries frame=pts_time -of csv=p=0 "$OUT/lag.mp4" > "$OUT/pts.txt"
python "$HERE/../lagread.py" "$OUT" "$CROP"
