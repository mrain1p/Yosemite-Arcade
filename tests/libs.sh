#!/usr/bin/env bash
# Fetches the libraries listed in libs.txt into ./libs (git-ignored) and checks each against its SHA-256: the same
# files, names and checks as build.ps1 on Windows (tests\_libs.ps1). build.sh and tests/ci.sh run it first. Safe to
# run again: a file already there is kept when its checksum is right, and refused when it is not.
#   tests/libs.sh [--bundle] [dir]      (--bundle: also the tool an app bundle build needs)
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
bundle=0
if [ "${1:-}" = "--bundle" ]; then bundle=1; shift; fi
dir="${1:-$root/libs}"; mkdir -p "$dir"
sha256() { if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi; }
while read -r file use sum url; do
  case "$file" in ''|'#'*) continue ;; esac
  if [ "$use" = bundle ] && [ "$bundle" = 0 ]; then continue; fi
  out="$dir/$file"
  if [ ! -s "$out" ]; then
    echo "  downloading $file"
    # to a .part name first: an interrupted download must not be taken for the library next time
    curl -fsSL --retry 4 --retry-delay 2 -o "$out.part" "$url"
    case "$url" in
      *.aar) unzip -p "$out.part" classes.jar > "$out.jar-part"; rm -f "$out.part"; mv "$out.jar-part" "$out.part" ;;
    esac
    got="$(sha256 "$out.part")"
    if [ "$got" != "$sum" ]; then
      rm -f "$out.part"
      echo "LIBS FAILED: downloaded $file is not the one listed in libs.txt (SHA-256 $got, listed $sum). Nothing was kept." >&2
      exit 1
    fi
    mv "$out.part" "$out"
  fi
  got="$(sha256 "$out")"
  if [ "$got" != "$sum" ]; then
    echo "LIBS FAILED: $out is not the one listed in libs.txt (SHA-256 $got, listed $sum). Delete it and run again." >&2
    exit 1
  fi
done < <(tr -d '\r' < "$root/libs.txt")
echo "LIBS OK -> $dir"
