#!/bin/bash
# Press to sound (and to picture, same presses) for any app on an Android 11+ device. The device is silent meanwhile.
#   sound.sh <adb serial> <label> <mode> "<args>" <presses> <crop> [gap s]     as lag.sh; the scene must make a sound per press
set -e
export MSYS_NO_PATHCONV=1
W() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }
HERE="$(W "$(cd "$(dirname "$0")" && pwd)")"; D="$1"; L="$2"; N="$5"; GAP="${7:-1.0}"
SDK="$(W "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$LOCALAPPDATA/Android/Sdk}}")"; E="$HERE/.build/ear"
if [ ! -f "$E/classes.dex" ] || [ "$HERE/Ear.java" -nt "$E/classes.dex" ]; then
  mkdir -p "$E"; javac --release 8 -nowarn -cp "$SDK/platforms/android-34/android.jar" -d "$E" "$HERE/Ear.java"
  D8="$SDK/build-tools/35.0.0/d8"; [ -f "$D8.bat" ] && D8="cmd /c $(cygpath -w "$D8.bat")"
  $D8 --min-api 24 --lib "$SDK/platforms/android-34/android.jar" --output "$E" "$E"/Ear*.class
fi
adb -s "$D" push "$E/classes.dex" /data/local/tmp/ear.dex >/dev/null
export LAG_DIR="$(W "${LAG_DIR:-${TMPDIR:-/tmp}/arcade-lag}")"
SECS=$(python -c "print(int($N*($GAP+0.05)+22))")
adb -s "$D" shell "CLASSPATH=/data/local/tmp/ear.dex app_process / Ear $SECS /sdcard/ear.pcm /sdcard/ear.txt" & EAR=$!
sleep 3   # the app moves its sound over to the recorder
bash "$HERE/lag.sh" "$@" || true
wait $EAR
for f in ear.pcm ear.txt; do adb -s "$D" pull /sdcard/$f "$LAG_DIR/$L/$f" >/dev/null; adb -s "$D" shell rm -f /sdcard/$f; done
python "$HERE/soundread.py" "$LAG_DIR/$L" | tee "$LAG_DIR/$L/sound.txt"
echo "$(date +%F) $L: $(tail -1 "$LAG_DIR/$L/sound.txt" | tr -d '\r')" >> "$HERE/results.txt"
