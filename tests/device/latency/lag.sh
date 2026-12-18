#!/bin/bash
# One latency run on a TV: presses, the TV's own screen recording, and the result. See README.md.
#   lag.sh <adb serial> <label> key "<keyA> <keyB>" <presses> <crop> [gap s]   presses into the app in front (our app)
#   lag.sh <adb serial> <label> tap "<x1> <y1> <x2> <y2>" <presses> <crop> [gap s] taps on a phone's on-screen pad
#   lag.sh <adb serial> <label> udp "<host> <port>" <presses> <crop> [gap s]   presses sent to presslisten.ps1 (Moonlight, Steam Link)
#   lag.sh <adb serial> - send "<host> <port> <text>"                          one datagram (e.g. S = Start, to pause)
# LAG_SIZE sets the recording size (default 640x360; an upright phone: 360x840).
# The recording and press times go to $LAG_DIR/<label> (default: a temp folder); the result to results.txt here.
set -e
export MSYS_NO_PATHCONV=1   # keep device paths (/sdcard, /data) as they are; local paths go through W
W() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
HERE="$(W "$(cd "$(dirname "$0")" && pwd)")"
D="$1"; L="$2"; MODE="$3"; ARGS="$4"; N="$5"; CROP="$6"; GAP="${7:-1.0}"
SDK="$(W "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$LOCALAPPDATA/Android/Sdk}}")"
DEX="$HERE/.build/classes.dex"
if [ ! -f "$DEX" ] || [ "$HERE/Presser.java" -nt "$DEX" ]; then   # build the press tool (needs a JDK and the SDK)
  mkdir -p "$HERE/.build"
  javac --release 8 -nowarn -cp "$SDK/platforms/android-34/android.jar" -d "$HERE/.build" "$HERE/Presser.java"
  D8="$SDK/build-tools/35.0.0/d8"; [ -f "$D8.bat" ] && D8="cmd /c $(cygpath -w "$D8.bat")"
  $D8 --min-api 24 --lib "$SDK/platforms/android-34/android.jar" --output "$HERE/.build" "$HERE/.build/Presser.class"
fi
adb -s "$D" push "$DEX" /data/local/tmp/presser.dex >/dev/null
P="CLASSPATH=/data/local/tmp/presser.dex app_process / Presser"
if [ "$MODE" = send ]; then adb -s "$D" shell "$P send $ARGS"; exit; fi
OUT="$(W "${LAG_DIR:-${TMPDIR:-/tmp}/arcade-lag}")/$L"; mkdir -p "$OUT"; rm -f "$OUT"/*
adb -s "$D" shell "rm -f /sdcard/press.txt /sdcard/lag.mp4"
LIMIT=$(python -c "print(int($N*($GAP+0.05)+5))")
adb -s "$D" shell "screenrecord --size ${LAG_SIZE:-640x360} --bugreport --time-limit $LIMIT /sdcard/lag.mp4" & REC=$!
sleep 2
adb -s "$D" shell "$P $MODE $N $(python -c "print(int($GAP*1000))") /sdcard/press.txt $ARGS"
wait $REC
adb -s "$D" pull /sdcard/press.txt "$OUT/press.txt" >/dev/null; adb -s "$D" pull /sdcard/lag.mp4 "$OUT/lag.mp4" >/dev/null
ffprobe -v error -select_streams v:0 -show_entries frame=pts_time -of csv=p=0 "$OUT/lag.mp4" > "$OUT/pts.txt"
python "$HERE/lagread.py" "$OUT" "$CROP"
