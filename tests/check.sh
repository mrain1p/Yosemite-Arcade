#!/usr/bin/env bash
# The app's checks on Linux, in one script: what tests\precommit.ps1 runs on Windows, for CI and for a Linux
# checkout. No device, no server, no keystore.
#
#   tests/check.sh                 # version, compile, old-Android (API 25), native library, unit tests
#   tests/check.sh --update-api25  # accept the current list of guarded newer-API uses as known
#
# Env:
#   ANDROID_HOME  SDK with build-tools 35+, platforms;android-34 and platforms;android-25
#   LIBS_DIR      the libraries, laid out as build.sh expects (default: ./libs, which tests/libs.sh fills)
#   ANDROID_NDK   optional: the NDK (default: newest under $ANDROID_HOME/ndk)
# Last line is "CHECKS OK" (exit 0) or "... FAILED: ..." (exit 1).
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
app="$root/app"
: "${ANDROID_HOME:?set ANDROID_HOME to the Android SDK}"
BT="${ANDROID_BT:-$(ls -d "$ANDROID_HOME"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)}"
JAR="${ANDROID_JAR:-$ANDROID_HOME/platforms/android-34/android.jar}"
OLD="$ANDROID_HOME/platforms/android-25/android.jar"
LIBS="${LIBS_DIR:-$root/libs}"
fail() { echo "$1 FAILED: $2"; exit 1; }
[ -x "$BT/aapt2" ] || fail CHECK "no build-tools under $ANDROID_HOME (sdkmanager \"build-tools;35.0.0\")"
[ -f "$JAR" ] || fail CHECK "platforms;android-34 is not installed"
[ -f "$LIBS/webkit-1.18.0/classes.jar" ] || fail CHECK "no libraries in $LIBS (run tests/libs.sh, or set LIBS_DIR)"
libs="$LIBS/webkit-1.18.0/classes.jar:$LIBS/core-1.1.0/classes.jar:$LIBS/zxing-core-3.5.3.jar:$LIBS/annotation-1.8.1.jar:$LIBS/jspecify-1.0.0.jar"
out="$(mktemp -d)"; trap 'rm -rf "$out"' EXIT
mkdir -p "$out/gen" "$out/app" "$out/old" "$out/tests" "$out/tmp"

# ---- version: the manifest and BuildInfo name the same version -------------------------------------
name="$(grep -o 'android:versionName="[^"]*"' "$app/AndroidManifest.xml" | cut -d'"' -f2)"
code="$(grep -o 'android:versionCode="[0-9]*"' "$app/AndroidManifest.xml" | cut -d'"' -f2)"
bi="$(grep -o 'VERSION *= *"[^"]*"' "$app/java/com/yosemite/arcade/BuildInfo.java" | cut -d'"' -f2)"
[ -n "$name" ] && [ -n "$code" ] || fail VERSION "no versionName or versionCode in the manifest"
[ "$name" = "$bi" ] || fail VERSION "the manifest says $name but BuildInfo.VERSION says $bi. Bump both together."
echo "VERSION OK: $name (code $code)"

# ---- compile, as the build does (API 34) ------------------------------------------------------------
"$BT/aapt2" compile --dir "$app/res" -o "$out/res.zip" || fail CHECK "aapt2 compile"
"$BT/aapt2" link -o "$out/u.apk" -I "$JAR" --manifest "$app/AndroidManifest.xml" -R "$out/res.zip" \
  --java "$out/gen" -A "$app/assets" --auto-add-overlay || fail CHECK "aapt2 link"
find "$app/java" "$out/gen" -name '*.java' > "$out/src.txt"
javac --release 8 -nowarn -Xlint:-options -encoding UTF-8 -classpath "$JAR:$libs" -d "$out/app" @"$out/src.txt" \
  2>&1 | grep -v '^Note: ' ; [ "${PIPESTATUS[0]}" -eq 0 ] || fail CHECK "javac"
echo "CHECK OK: the app compiles"

# ---- old Android: compile against API 25; every error must be a known, guarded use -----------------
# One line per error: "File.java | message | symbol | location" (no line numbers), as tests\api25.ps1 writes them,
# kept once per USE, not once per kind: a second use of the same thing in the same file is one more line, and fails.
[ -f "$OLD" ] || fail API25 'platforms;android-25 is not installed (sdkmanager "platforms;android-25")'
known="$root/tests/api25-known.txt"
javac -source 8 -target 8 -bootclasspath "$OLD" -nowarn -Xlint:-options -Xmaxerrs 100000 -encoding UTF-8 \
  -classpath "$libs" -d "$out/old" @"$out/src.txt" > "$out/old.txt" 2>&1
awk '
  function flush() { if (file != "") print file " | " msg " | " sym " | " loc "\t" file ":" line; file = "" }
  match($0, /[^\/\\]+\.java:[0-9]+: error: /) {
    flush(); head = substr($0, RSTART, RLENGTH); msg = substr($0, RSTART + RLENGTH)
    split(head, p, ":"); file = p[1]; line = p[2]; sym = ""; loc = ""
    gsub(/^[ \t]+|[ \t\r]+$/, "", msg); next }
  file != "" && /^[ \t]+symbol:[ \t]+/   { sym = $0; sub(/^[ \t]+symbol:[ \t]+/, "", sym); gsub(/[ \t\r]+$/, "", sym); next }
  file != "" && /^[ \t]+location:[ \t]+/ { loc = $0; sub(/^[ \t]+location:[ \t]+/, "", loc); gsub(/[ \t\r]+$/, "", loc); next }
  END { flush() }' "$out/old.txt" > "$out/found.tsv"
cut -f1 "$out/found.tsv" | LC_ALL=C sort > "$out/keys.txt"
if [ "${1:-}" = "--update-api25" ]; then
  { echo '# Uses of Android APIs newer than 7.1 (API 25) that are known to be safe: each sits behind an SDK_INT check'
    echo '# or is a callback old Android never calls. Written by tests\api25.ps1 -Update; review every new line'
    echo '# before accepting it. Format: File | compiler message | symbol | location'
    cat "$out/keys.txt"; } > "$known"
  echo "API25: wrote $(wc -l < "$out/keys.txt") known uses to tests/api25-known.txt"; exit 0
fi
grep -v '^#' "$known" 2>/dev/null | tr -d '\r' | grep -v '^$' | LC_ALL=C sort > "$out/known.txt"
# (comm on lists that keep repeats compares counts: three uses known, four found -> one new)
LC_ALL=C comm -23 "$out/keys.txt" "$out/known.txt" > "$out/new.txt"
gone="$(LC_ALL=C comm -13 "$out/keys.txt" "$out/known.txt" | wc -l)"
[ "$gone" -eq 0 ] || echo "API25 note: $gone known uses are no longer in the code (run with --update-api25 to prune)."
if [ -s "$out/new.txt" ]; then
  echo "API25 FAILED: $(wc -l < "$out/new.txt") use(s) of an API newer than Android 7.1 that are not known to be guarded:"
  # (every use of a key that grew is listed: the new one is among them)
  LC_ALL=C sort -u "$out/new.txt" | while IFS= read -r k; do grep -F "$k"$'\t' "$out/found.tsv" | awk -F'\t' '{ print "  " $2 "  " $1 }'; done
  echo 'Guard each with an SDK_INT check (then tests/check.sh --update-api25), or use an older API.'
  exit 1
fi
echo "API25 OK ($(wc -l < "$out/keys.txt") known guarded uses)"

# ---- native sound library: compiles for both ARM kinds with warnings as errors (skipped without an NDK) --
NDK="${ANDROID_NDK:-$(ls -d "$ANDROID_HOME"/ndk/* 2>/dev/null | sort -V | tail -1 || true)}"
if [ -n "$NDK" ] && [ -d "$NDK/toolchains/llvm/prebuilt" ]; then
  cc="$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin | head -1)"
  for triple in armv7a-linux-androideabi26 aarch64-linux-android26; do
    "$cc/$triple-clang" -shared -fPIC -O2 -Wall -Werror -std=c11 -Wl,-z,max-page-size=16384 \
      -o "$out/tmp/libarcadeaudio-$triple.so" "$app/jni/arcadeaudio.c" -laaudio -llog || fail NATIVE "app/jni/arcadeaudio.c ($triple)"
  done
  echo "NATIVE OK: the sound library compiles"
else
  echo "NATIVE skipped: no Android NDK (set ANDROID_NDK)"
fi

# ---- unit tests: the stand-ins come before android.jar, which has no code in it ---------------------
{ find "$root/tests/unit/fakes" -name '*.java'; find "$root/tests/unit" -maxdepth 1 -name '*.java'; } > "$out/tests.txt"
javac -nowarn -Xlint:-options -encoding UTF-8 -classpath "$out/app:$libs:$JAR" -d "$out/tests" @"$out/tests.txt" \
  2>&1 | grep -v '^Note: ' ; [ "${PIPESTATUS[0]}" -eq 0 ] || fail "UNIT TESTS" "javac (the tests and stand-ins)"
names="$(find "$root/tests/unit" -maxdepth 1 -name '*.java' -exec basename {} .java \; | grep -v '^T$' | LC_ALL=C sort | tr '\n' ' ')"
# shellcheck disable=SC2086
java -cp "$out/tests:$out/app:$libs:$JAR" "-Darcade.repo=$root" "-Djava.io.tmpdir=$out/tmp" com.yosemite.arcade.T $names \
  || exit 1
echo "CHECKS OK"
