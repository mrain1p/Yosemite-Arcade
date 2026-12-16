#!/usr/bin/env bash
# Android Lint on the app, without Gradle: the standalone lint of the SDK's command-line tools, given a project
# description written here (lint is made for Gradle projects and finds nothing by itself in this layout).
#
#   tests/lint.sh            # last line: "LINT OK ..." (exit 0) or "LINT FAILED: ..." (exit 1)
#   tests/lint.sh --update   # accept what it finds now as known (rewrites tests/lint-baseline.xml): read the
#                            # new entries before committing them
#
# What is already known sits in tests/lint-baseline.xml and does not fail; a NEW error does (a new warning is
# listed, and does not). tests/lint.xml switches off the checks that cannot apply to this app, with the reason.
# The lint version is pinned (tools/versions.txt, cmdline-tools): another version finds other things, and the
# known list would stop meaning anything. About a minute. Run by tests/ci.sh, not by the commit checks.
set -uo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
# shellcheck source=tests/_env.sh
. "$root/tests/_env.sh"
PIN_CLT="$(_pin cmdline-tools)"
[ -n "$PIN_CLT" ] || { echo "LINT FAILED: tools/versions.txt names no cmdline-tools"; exit 1; }
LINT=""
for d in "$SDK"/cmdline-tools/*; do
  [ "$(_rev "$d")" = "$PIN_CLT" ] && LINT="$(_tool "$d/bin/lint")" && break
done
if [ -z "$LINT" ]; then
  # (lint is not needed to build: only CI must have it)
  if [ -n "${CI:-}" ]; then echo "LINT FAILED: no cmdline-tools $PIN_CLT in the SDK (sdkmanager \"cmdline-tools;$PIN_CLT\")"; exit 1; fi
  echo "LINT skipped: no cmdline-tools $PIN_CLT in the SDK (sdkmanager \"cmdline-tools;$PIN_CLT\")"; exit 0
fi
export JAVA_HOME="$(dirname "$(dirname "$JAVAC")")"

# Every path is relative to the checkout and lint runs from it: lint.bat on Windows cuts an absolute path at its
# colon, and the known list then names the same files on every machine.
cd "$root" || exit 1
work=".lint"; rm -rf "$work"; mkdir -p "$work"
{
  echo '<?xml version="1.0" encoding="utf-8"?>'
  echo '<project>'
  echo "  <sdk dir=\"$(np "$SDK")\"/>"
  echo "  <module name=\"app\" android=\"true\" library=\"false\" compile-sdk-version=\"${PIN_PLATFORM#android-}\">"
  echo '    <manifest file="app/AndroidManifest.xml"/>'
  find app/res -type f | LC_ALL=C sort | sed 's|.*|    <resource file="&"/>|'
  find app/java -name '*.java' | LC_ALL=C sort | sed 's|.*|    <src file="&"/>|'
  for j in "${APP_JARS[@]}" "${COMPILE_JARS[@]}"; do echo "    <classpath jar=\"libs/$(basename "$j")\"/>"; done
  echo '  </module>'
  echo '</project>'
} > "$work/project.xml"
# (the libraries are read from ./libs: a worktree that takes them from elsewhere gets a copy for this run)
if [ "$(cd "$LIBS" && pwd)" != "$root/libs" ]; then mkdir -p "$work/libs"; cp "${APP_JARS[@]}" "${COMPILE_JARS[@]}" "$work/libs/"; sed -i 's|jar="libs/|jar=".lint/libs/|' "$work/project.xml"; fi

base="tests/lint-baseline.xml"
if [ "${1:-}" = "--update" ]; then rm -f "$base"; fi
"$LINT" --project "$work/project.xml" --config tests/lint.xml --baseline "$base" --baseline-omit-line-numbers \
  --text "$work/out.txt" --exitcode > "$work/run.txt" 2>&1
code=$?
if [ "${1:-}" = "--update" ]; then
  [ -f "$base" ] || { cat "$work/run.txt"; echo "LINT FAILED: lint wrote no known list"; exit 1; }
  echo "LINT: wrote $(grep -c '<issue' "$base") known findings to $base"; exit 0
fi
[ -f "$work/out.txt" ] || { tail -20 "$work/run.txt"; echo "LINT FAILED: lint did not run (see above)"; exit 1; }
sum="$(grep -E '^[0-9]+ errors?, [0-9]+ warnings?' "$work/out.txt" | tail -1)"
new_err="$(printf '%s' "$sum" | sed -n 's/^\([0-9]*\) error.*/\1/p')"
if [ "$code" -ne 0 ] || [ "${new_err:-0}" -gt 0 ]; then
  grep -v '^$' "$work/out.txt" | head -60
  echo "LINT FAILED: ${sum:-lint stopped with $code}, none of them known. Fix them, or when one is safe as it is: tests/lint.sh --update"
  exit 1
fi
# new warnings do not fail, but they are said
if [ -n "$sum" ] && [ "$sum" != "0 errors, 0 warnings" ]; then grep -v '^$' "$work/out.txt" | head -40; fi
echo "LINT OK: no new error (${sum:-0 errors, 0 warnings} beyond the $(grep -c '<issue' "$base") known)"
