#!/usr/bin/env bash
# Every check in one script, for CI (.github/workflows/check.yml) and a Linux checkout: what tests\precommit.ps1
# runs on Windows, plus a whole unsigned build. No device, no server, no keystore.
#
#   tests/ci.sh                 # compile, old Android (API 24), unit tests, the controllers, Lint, then the build (d8, native library for
#                               # all four ABIs, packaging) as build.sh --unsigned
#   tests/ci.sh --update-api24  # accept the current list of guarded newer-API uses as known
#
# Tools and libraries come from tests/_env.sh (see there for the env it reads); the SDK also needs
# platforms;android-24. The version's two places are checked by a unit test (TheManifestAndTheAppNameTheSameVersion).
# Last line is "CHECKS OK" (exit 0) or "... FAILED: ..." (exit 1).
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
app="$root/app"
fail() { echo "$1 FAILED: $2"; exit 1; }
# (it stops this script with its own reason when a tool or a library is missing)
# shellcheck source=tests/_env.sh
. "$root/tests/_env.sh"
OLD="$SDK/platforms/android-24/android.jar"
libs=""; for j in "${COMPILE_JARS[@]}" "${APP_JARS[@]}"; do libs="$libs${libs:+$SEP}$(np "$j")"; done
out="$(mktemp -d)"; trap 'rm -rf "$out"' EXIT
mkdir -p "$out/gen" "$out/app" "$out/old" "$out/tests" "$out/tmp"

# ---- compile, as the build does (API 34) ------------------------------------------------------------
"$AAPT2" compile --dir "$app/res" -o "$out/res.zip" || fail CHECK "aapt2 compile"
"$AAPT2" link -o "$out/u.apk" -I "$ANDROID_JAR" --manifest "$app/AndroidManifest.xml" -R "$out/res.zip" \
  --java "$out/gen" -A "$app/assets" --auto-add-overlay || fail CHECK "aapt2 link"
# an argument file with quotes: the project path may contain spaces
find "$app/java" "$out/gen" -name '*.java' | nplist | sed 's/.*/"&"/' > "$out/src.txt"
"$JAVAC" --release 8 -nowarn -Xlint:-options -encoding UTF-8 -classpath "$BUILD_CP" -d "$out/app" "@$(np "$out/src.txt")" \
  2>&1 | grep -v '^Note: ' ; [ "${PIPESTATUS[0]}" -eq 0 ] || fail CHECK "javac"
echo "CHECK OK: the app compiles"

# ---- old Android: compile against API 24; every error must be a known, guarded use -----------------
# One line per error: "File.java | message | symbol | location" (no line numbers), as tests\api24.ps1 writes them,
# kept once per USE, not once per kind: a second use of the same thing in the same file is one more line, and fails.
[ -f "$OLD" ] || fail API24 'platforms;android-24 is not installed (sdkmanager "platforms;android-24")'
known="$root/tests/api24-known.txt"
"$JAVAC" -source 8 -target 8 -bootclasspath "$(np "$OLD")" -nowarn -Xlint:-options -Xmaxerrs 100000 -encoding UTF-8 \
  -classpath "$libs" -d "$out/old" "@$(np "$out/src.txt")" > "$out/old.txt" 2>&1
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
if [ "${1:-}" = "--update-api24" ]; then
  { echo '# Uses of Android APIs newer than 7.0 (API 24) that are known to be safe: each sits behind an SDK_INT check'
    echo '# or is a callback old Android never calls. Written by tests\api24.ps1 -Update; review every new line'
    echo '# before accepting it. Format: File | compiler message | symbol | location'
    cat "$out/keys.txt"; } > "$known"
  echo "API24: wrote $(wc -l < "$out/keys.txt") known uses to tests/api24-known.txt"; exit 0
fi
grep -v '^#' "$known" 2>/dev/null | tr -d '\r' | grep -v '^$' | LC_ALL=C sort > "$out/known.txt"
# (comm on lists that keep repeats compares counts: three uses known, four found -> one new)
LC_ALL=C comm -23 "$out/keys.txt" "$out/known.txt" > "$out/new.txt"
gone="$(LC_ALL=C comm -13 "$out/keys.txt" "$out/known.txt" | wc -l)"
[ "$gone" -eq 0 ] || echo "API24 note: $gone known uses are no longer in the code (run with --update-api24 to prune)."
if [ -s "$out/new.txt" ]; then
  echo "API24 FAILED: $(wc -l < "$out/new.txt") use(s) of an API newer than Android 7.0 that are not known to be guarded:"
  # (every use of a key that grew is listed: the new one is among them)
  LC_ALL=C sort -u "$out/new.txt" | while IFS= read -r k; do grep -F "$k"$'\t' "$out/found.tsv" | awk -F'\t' '{ print "  " $2 "  " $1 }'; done
  echo 'Guard each with an SDK_INT check (then tests/ci.sh --update-api24), or use an older API.'
  exit 1
fi
echo "API24 OK ($(wc -l < "$out/keys.txt") known guarded uses)"

# ---- unit tests: the stand-ins come before android.jar, which has no code in it ---------------------
{ find "$root/tests/unit/fakes" -name '*.java'; find "$root/tests/unit" -maxdepth 1 -name '*.java'; } | nplist | sed 's/.*/"&"/' > "$out/tests.txt"
"$JAVAC" --release 8 -nowarn -Xlint:-options -encoding UTF-8 -classpath "$(np "$out/app")$SEP$libs$SEP$(np "$ANDROID_JAR")" \
  -d "$out/tests" "@$(np "$out/tests.txt")" 2>&1 | grep -v '^Note: ' ; [ "${PIPESTATUS[0]}" -eq 0 ] || fail "UNIT TESTS" "javac (the tests and stand-ins)"
names="$(find "$root/tests/unit" -maxdepth 1 -name '*.java' -exec basename {} .java \; | grep -v '^T$' | LC_ALL=C sort | tr '\n' ' ')"
# shellcheck disable=SC2086
"$JAVA" -cp "$(np "$out/tests")$SEP$(np "$out/app")$SEP$libs$SEP$(np "$ANDROID_JAR")" "-Darcade.repo=$(np "$root")" \
  "-Djava.io.tmpdir=$(np "$out/tmp")" com.yosemite.arcade.T $names || exit 1

# ---- the release script's rules (tests/release.ps1): PowerShell, which GitHub's runners have ----------
if command -v pwsh >/dev/null 2>&1; then
  pwsh -NoProfile -File "$root/tests/release.ps1" || exit 1
elif [ -n "${CI:-}" ]; then
  fail "RELEASE RULES" "no pwsh on CI to run tests/release.ps1"
else
  echo "RELEASE RULES skipped: no pwsh here"
fi

# ---- the pretend RomM the UI tests use still keeps the contract (tests/ui/contract.py) ------------------
# Seconds, no device: the same checks that run against real RomM in Docker (.github/workflows/contract.yml).
PY=""; for c in python3 python; do if "$c" -c "" >/dev/null 2>&1; then PY="$c"; break; fi; done   # (Windows has a python3 that is only a shop link)
if [ -n "$PY" ]; then
  "$PY" "$root/tests/ui/contract.py" | tail -1 | grep -q "^CONTRACT OK" || fail CONTRACT "the pretend RomM breaks the contract: run python tests/ui/contract.py"
  echo "CONTRACT OK: the pretend RomM answers as the app needs"
elif [ -n "${CI:-}" ]; then
  fail CONTRACT "no python on CI to run tests/ui/contract.py"
else
  echo "CONTRACT skipped: no python here"
fi

# ---- the on-screen controllers are what their generators write (tests/pads/regen.py) -------------------
# A face edited by hand, or a generator changed without writing the faces again, fails here. About 20 seconds.
if [ -n "$PY" ]; then
  "$PY" "$root/tests/pads/regen.py" | tail -4 | tee "$out/pads.txt" | grep -q "^PADS OK" || { cat "$out/pads.txt"; fail PADS "app/assets and tools/pads disagree"; }
  tail -1 "$out/pads.txt"
elif [ -n "${CI:-}" ]; then
  fail PADS "no python on CI to run tests/pads/regen.py"
else
  echo "PADS skipped: no python here"
fi

# ---- Android Lint (tests/lint.sh): no new error beyond the known list. About a minute ------------------
bash "$root/tests/lint.sh" | tail -45 | tee "$out/lint.txt"
tail -1 "$out/lint.txt" | grep -qE "^LINT (OK|skipped)" || exit 1

# ---- the whole build, unsigned: d8, the native sound library for all four ABIs, packaging ------------
bash "$root/build.sh" --unsigned || fail BUILD "build.sh --unsigned"
apk="$root/YosemiteArcade-unsigned.apk"
if [ -n "$NDK" ] && [ -d "$NDK/toolchains/llvm/prebuilt" ]; then
  listing="$(unzip -l "$apk")"
  for abi in armeabi-v7a arm64-v8a x86 x86_64; do
    grep -q "lib/$abi/libarcadeaudio.so" <<<"$listing" || fail NATIVE "the APK has no sound library for $abi"
  done
  echo "NATIVE OK: the sound library builds for armeabi-v7a, arm64-v8a, x86, x86_64"
elif [ -n "${CI:-}" ]; then
  # on CI a build without the sound library is not a build that passed: release.ps1 trusts this result
  fail NATIVE "no Android NDK on CI (the workflow sets ANDROID_NDK)"
else
  echo "NATIVE skipped: no Android NDK (set ANDROID_NDK)"
fi
grep -q "assets/third-party-notices.txt" <<<"$(unzip -l "$apk")" || fail BUILD "the APK has no assets/third-party-notices.txt"
echo "CHECKS OK"
