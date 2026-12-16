# Shared by build.sh and tests/ci.sh: finds the JDK, the Android SDK, the NDK and the libraries (the bash twin of
# tests\_env.ps1). Source it with $root set to the checkout:   . "$root/tests/_env.sh"
# (need_bundle=1 first: the bundle tool too)
# Sets JAVAC JAR JAVA JARSIGNER, SDK BT AAPT2 D8 ZIPALIGN APKSIGNER ANDROID_JAR (the pinned platform), NDK (empty when none), JDK_VERSION,
# LIBS, and from libs.txt: APP_JARS and COMPILE_JARS (arrays), BUNDLETOOL (need_bundle=1), BUILD_CP (android.jar
# and those: exactly what the build compiles against). Runs tests/libs.sh first: the libraries are fetched and
# checked. Exits with a plain reason when something is missing.
#
# Env (all optional): JAVA_HOME; ANDROID_HOME / ANDROID_SDK_ROOT (else ~/Android/Sdk, ~/Library/Android/sdk);
#   ANDROID_NDK (else the pinned one under the SDK's ndk/); LIBS_DIR (else ./libs).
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

# ---- the pinned versions (tools/versions.txt): every tool below must be exactly these --------------------
_pin() { awk -v k="$1" '$1 == k { print $2; exit }' "$root/tools/versions.txt" | tr -d '\r'; }
PIN_BT="$(_pin build-tools)"; PIN_PLATFORM="$(_pin platform)"; PIN_NDK="$(_pin ndk)"; PIN_JDK="$(_pin jdk)"
[ -n "$PIN_BT" ] && [ -n "$PIN_PLATFORM" ] && [ -n "$PIN_NDK" ] && [ -n "$PIN_JDK" ] || _die "tools/versions.txt does not name build-tools, platform, ndk and jdk"
# what a tool's folder says it is (source.properties), not what the folder is called
_rev() { sed -n 's/^Pkg\.Revision *= *//p' "$1/source.properties" 2>/dev/null | head -1 | tr -d '\r'; }

# ---- JDK: the pinned major version ------------------------------------------------------------------------
if [ -n "${JAVA_HOME:-}" ] && _tool "$JAVA_HOME/bin/javac" >/dev/null; then _jbin="$JAVA_HOME/bin"
else _jbin="$(dirname "$(command -v javac || echo /nonexistent/javac)")"; fi
JAVAC="$(_tool "$_jbin/javac")" || _die "JDK $PIN_JDK not found (set JAVA_HOME)"
JAR="$(_tool "$_jbin/jar")"; JAVA="$(_tool "$_jbin/java")"; JARSIGNER="$(_tool "$_jbin/jarsigner")"
JDK_VERSION="$("$JAVAC" -version 2>&1 | sed -n 's/^javac //p' | head -1 | tr -d '\r')"
[ "${JDK_VERSION%%.*}" = "$PIN_JDK" ] || _die "The JDK is $JDK_VERSION, and this app is built with JDK $PIN_JDK (tools/versions.txt): point JAVA_HOME at a JDK $PIN_JDK."

# ---- Android SDK: the first with BOTH the pinned build-tools and the pinned platform ----------------------
SDK=""; BT=""
for _s in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Android/Sdk" "$HOME/Library/Android/sdk" \
          ${LOCALAPPDATA:+"$(cygpath -u "$LOCALAPPDATA" 2>/dev/null)/Android/Sdk"} /c/Android; do
  [ -n "$_s" ] && [ -d "$_s" ] || continue
  _b="$_s/build-tools/$PIN_BT"
  if _tool "$_b/aapt2" >/dev/null && _tool "$_b/d8" >/dev/null && [ -f "$_s/platforms/$PIN_PLATFORM/android.jar" ]; then SDK="$_s"; BT="$_b"; break; fi
done
[ -n "$SDK" ] || _die "No Android SDK has both build-tools $PIN_BT and platforms;$PIN_PLATFORM, the versions in tools/versions.txt (set ANDROID_HOME; sdkmanager \"build-tools;$PIN_BT\" \"platforms;$PIN_PLATFORM\")"
[ "$(_rev "$BT")" = "$PIN_BT" ] || _die "$BT says it is build-tools $(_rev "$BT"), not $PIN_BT (tools/versions.txt): install it again."
ANDROID_JAR="$SDK/platforms/$PIN_PLATFORM/android.jar"
AAPT2="$(_tool "$BT/aapt2")"; D8="$(_tool "$BT/d8")"; ZIPALIGN="$(_tool "$BT/zipalign")"; APKSIGNER="$(_tool "$BT/apksigner")"

# ---- NDK (optional on a PC: only the native sound library needs it): the pinned one or none ---------------
# ANDROID_NDK when it is set, else the pinned version in the SDK. Another version is refused, not used quietly:
# the sound library in a release must come from the compiler the checks ran with.
NDK="${ANDROID_NDK:-}"
if [ -n "$NDK" ] && [ -d "$NDK/toolchains/llvm" ]; then
  [ "$(_rev "$NDK")" = "$PIN_NDK" ] || _die "ANDROID_NDK is NDK $(_rev "$NDK"), and this app is built with $PIN_NDK (tools/versions.txt): sdkmanager \"ndk;$PIN_NDK\""
elif [ -d "$SDK/ndk/$PIN_NDK/toolchains/llvm" ] && [ "$(_rev "$SDK/ndk/$PIN_NDK")" = "$PIN_NDK" ]; then NDK="$SDK/ndk/$PIN_NDK"
else NDK=""; fi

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
