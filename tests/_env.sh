# Shared by build.sh and tests/ci.sh: finds the JDK, the Android SDK, the NDK and the libraries (the bash twin of
# tests\_env.ps1). Source it with $root set to the checkout:   . "$root/tests/_env.sh"
# (need_bundle=1 first: the bundle tool too)
# Sets JAVAC JAR JAVA JARSIGNER, SDK BT AAPT2 D8 ZIPALIGN APKSIGNER ANDROID_JAR (android-34), NDK (empty when none),
# LIBS, and from libs.txt: APP_JARS and COMPILE_JARS (arrays), BUNDLETOOL (need_bundle=1), BUILD_CP (android.jar
# and those: exactly what the build compiles against). Runs tests/libs.sh first: the libraries are fetched and
# checked. Exits with a plain reason when something is missing.
#
# Env (all optional): JAVA_HOME; ANDROID_HOME / ANDROID_SDK_ROOT (else ~/Android/Sdk, ~/Library/Android/sdk);
#   ANDROID_NDK (else the newest under the SDK's ndk/); LIBS_DIR (else ./libs).
# Also runs in Git Bash on Windows (tools there end in .exe / .bat / .cmd; paths handed to them inside a file or
# after @ are written the Windows way).

_die() { echo "$1" >&2; exit 1; }
# the tool's own file: name, name.exe, name.bat or name.cmd
_tool() { local x; for x in "$1" "$1.exe" "$1.bat" "$1.cmd"; do [ -f "$x" ] && { printf '%s' "$x"; return 0; }; done; return 1; }
if command -v cygpath >/dev/null 2>&1; then
  SEP=';'; np() { cygpath -m "$1"; }; nplist() { cygpath -m -f -; }
else
  SEP=':'; np() { printf '%s' "$1"; }; nplist() { cat; }
fi

# ---- JDK 17+ ---------------------------------------------------------------------------------------------
if [ -n "${JAVA_HOME:-}" ] && _tool "$JAVA_HOME/bin/javac" >/dev/null; then _jbin="$JAVA_HOME/bin"
else _jbin="$(dirname "$(command -v javac || echo /nonexistent/javac)")"; fi
JAVAC="$(_tool "$_jbin/javac")" || _die "JDK 17+ not found (set JAVA_HOME)"
JAR="$(_tool "$_jbin/jar")"; JAVA="$(_tool "$_jbin/java")"; JARSIGNER="$(_tool "$_jbin/jarsigner")"

# ---- Android SDK: the first with BOTH build-tools 35+ (34's d8 crashes on androidx.webkit 1.18) and android-34 --
_bt_in() { # newest build-tools 35+ with aapt2 and d8 under SDK $1
  local d v best=""
  while IFS= read -r d; do
    v="$(basename "$d")"; v="${v%%.*}"
    case "$v" in ''|*[!0-9]*) continue ;; esac
    if [ "$v" -ge 35 ] && _tool "$d/aapt2" >/dev/null && _tool "$d/d8" >/dev/null; then best="$d"; fi
  done < <(ls -d "$1"/build-tools/* 2>/dev/null | sort -V)
  [ -n "$best" ] && printf '%s' "$best"
}
SDK=""; BT=""
for _s in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk" "$HOME/Library/Android/sdk" \
          ${LOCALAPPDATA:+"$(cygpath -u "$LOCALAPPDATA" 2>/dev/null)/Android/Sdk"} /c/Android; do
  [ -n "$_s" ] && [ -d "$_s" ] || continue
  if _b="$(_bt_in "$_s")" && [ -f "$_s/platforms/android-34/android.jar" ]; then SDK="$_s"; BT="$_b"; break; fi
done
[ -n "$SDK" ] || _die 'No Android SDK has both build-tools 35+ and platforms;android-34 (set ANDROID_HOME; sdkmanager "build-tools;35.0.0" "platforms;android-34")'
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
AAPT2="$(_tool "$BT/aapt2")"; D8="$(_tool "$BT/d8")"; ZIPALIGN="$(_tool "$BT/zipalign")"; APKSIGNER="$(_tool "$BT/apksigner")"

# ---- NDK (optional: only the native sound library needs it) ----------------------------------------------
NDK="${ANDROID_NDK:-}"
[ -n "$NDK" ] && [ -d "$NDK/toolchains/llvm" ] || NDK="$(ls -d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -1 || true)"

# ---- libraries (libs.txt) ---------------------------------------------------------------------------------
LIBS="${LIBS_DIR:-$root/libs}"
if [ "${need_bundle:-0}" = 1 ]; then _what=(--bundle "$LIBS"); else _what=("$LIBS"); fi
bash "$root/tests/libs.sh" "${_what[@]}" || _die "The libraries in libs.txt couldn't be fetched or checked (see above)."
APP_JARS=(); COMPILE_JARS=(); BUNDLETOOL=""
while read -r _f _use _rest; do
  case "$_f" in ''|'#'*) continue ;; esac
  case "$_use" in
    app) APP_JARS+=("$LIBS/$_f") ;;
    compile) COMPILE_JARS+=("$LIBS/$_f") ;;
    bundle) BUNDLETOOL="$LIBS/$_f" ;;
  esac
done < <(tr -d '\r' < "$root/libs.txt")
BUILD_CP="$(np "$ANDROID_JAR")"
for _j in "${COMPILE_JARS[@]}" "${APP_JARS[@]}"; do BUILD_CP="$BUILD_CP$SEP$(np "$_j")"; done
