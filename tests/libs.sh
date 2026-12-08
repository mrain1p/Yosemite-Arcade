#!/usr/bin/env bash
# Fetches the app's five libraries into ./libs (git-ignored), laid out as build.sh and tests/check.sh expect.
# The same files build.ps1 downloads on Windows. Safe to run again: what is already there is kept.
#   tests/libs.sh [dir]
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
dir="${1:-$root/libs}"; mkdir -p "$dir"
G=https://dl.google.com/android/maven2; C=https://repo1.maven.org/maven2
get() { # url, file
  [ -s "$dir/$2" ] && return 0
  echo "  downloading $2"
  curl -fsSL --retry 4 --retry-delay 2 -o "$dir/$2.part" "$1"; mv "$dir/$2.part" "$dir/$2"
}
aar() { # url, name: an .aar is a zip; the build wants its classes.jar under <name>/
  [ -s "$dir/$2/classes.jar" ] && return 0
  get "$1" "$2.aar"; mkdir -p "$dir/$2"; unzip -qo "$dir/$2.aar" classes.jar -d "$dir/$2"
}
aar "$G/androidx/webkit/webkit/1.18.0/webkit-1.18.0.aar" webkit-1.18.0
aar "$G/androidx/core/core/1.1.0/core-1.1.0.aar" core-1.1.0
get "$G/androidx/annotation/annotation-jvm/1.8.1/annotation-jvm-1.8.1.jar" annotation-1.8.1.jar
get "$C/org/jspecify/jspecify/1.0.0/jspecify-1.0.0.jar" jspecify-1.0.0.jar
get "$C/com/google/zxing/core/3.5.3/core-3.5.3.jar" zxing-core-3.5.3.jar
echo "LIBS OK -> $dir"
