#!/usr/bin/env bash
# Builds YosemiteArcade.apk without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner
# (same pipeline as Wave TV's build.ps1).
#
# Env:
#   ANDROID_BT   build-tools dir   (default /opt/android/android-15, build-tools 35)
#   ANDROID_JAR  platform jar      (default /opt/android/android-34/android.jar)
#   LIBS_DIR     androidx libs dir (default /opt/libs: webkit-1.18.0/, core-1.1.0/, jspecify, annotation-1.8.1.jar)
#   ANDROID_NDK  NDK dir (optional; default: newest under $ANDROID_HOME/ndk). Builds the native sound library
#                app/jni/arcadeaudio.c (AAudio low-latency output for streams); without an NDK it's skipped
#                and the app uses Java's AudioTrack instead (more sound delay).
#   ARCADETV_KEYSTORE / ARCADETV_KEYSTORE_PASS  signing key (a local test key is created if missing)
#
#   ./build.sh --store   builds YosemiteArcade-store.apk, the copy for an app store: the same code, with the
#                        permission to install a download left out of its manifest. Without it the app never
#                        looks for or installs its own updates (Updates.own); the store does that.
set -euo pipefail
root="$(cd "$(dirname "$0")" && pwd)"
app="$root/app"; build="$root/build"
BT="${ANDROID_BT:-/opt/android/android-15}"
JAR="${ANDROID_JAR:-/opt/android/android-34/android.jar}"
LIBS="${LIBS_DIR:-/opt/libs}"
KS="${ARCADETV_KEYSTORE:-$root/arcadetv-test.keystore}"
: "${ARCADETV_KEYSTORE_PASS:?set ARCADETV_KEYSTORE_PASS}"

libjars=("$LIBS/webkit-1.18.0/classes.jar" "$LIBS/core-1.1.0/classes.jar" "$LIBS/zxing-core-3.5.3.jar")
cp_compile="$JAR:$LIBS/annotation-1.8.1.jar:$LIBS/jspecify-1.0.0.jar:$(IFS=:; echo "${libjars[*]}")"

rm -rf "$build"; mkdir -p "$build/gen" "$build/obj" "$build/dex"

echo "[1/6] aapt2 compile"
"$BT/aapt2" compile --dir "$app/res" -o "$build/res.zip"
echo "[2/6] aapt2 link"
manifest="$app/AndroidManifest.xml"; out="$root/YosemiteArcade.apk"
if [ "${1:-}" = "--store" ]; then
  grep -v -e 'REQUEST_INSTALL_PACKAGES' -e '<!-- in-app updates' "$manifest" > "$build/AndroidManifest.xml"
  manifest="$build/AndroidManifest.xml"; out="$root/YosemiteArcade-store.apk"
  echo "  store build: no install permission, no self-update"
fi
"$BT/aapt2" link -o "$build/unsigned.apk" -I "$JAR" --manifest "$manifest" \
  -R "$build/res.zip" --java "$build/gen" -A "$app/assets" --auto-add-overlay
echo "[3/6] javac"
find "$app/java" "$build/gen" -name '*.java' > "$build/sources.txt"
javac --release 8 -nowarn -Xlint:-options -encoding UTF-8 -classpath "$cp_compile" -d "$build/obj" @"$build/sources.txt"
echo "[4/6] d8"
find "$build/obj" -name '*.class' > "$build/classes.txt"
"$BT/d8" --release --min-api 24 --lib "$JAR" --classpath "$LIBS/annotation-1.8.1.jar" --classpath "$LIBS/jspecify-1.0.0.jar" \
  --output "$build/dex" @"$build/classes.txt" "${libjars[@]}"
echo "[4b] native sound library (NDK)"
NDK="${ANDROID_NDK:-$(ls -d "${ANDROID_HOME:-/nonexistent}"/ndk/* 2>/dev/null | sort -V | tail -1)}"
if [ -n "$NDK" ] && [ -d "$NDK/toolchains/llvm/prebuilt" ]; then
  cc="$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin | head -1)"
  for pair in armeabi-v7a:armv7a-linux-androideabi26 arm64-v8a:aarch64-linux-android26               x86:i686-linux-android26 x86_64:x86_64-linux-android26; do
    abi="${pair%%:*}"; triple="${pair#*:}"
    mkdir -p "$build/native/lib/$abi"
    "$cc/$triple-clang" -shared -fPIC -O2 -Wall -Werror -std=c11 -Wl,-z,max-page-size=16384       -o "$build/native/lib/$abi/libarcadeaudio.so" "$app/jni/arcadeaudio.c" -laaudio -llog
  done
  echo "  NDK $(basename "$NDK"): armeabi-v7a, arm64-v8a, x86, x86_64"
else
  echo "  WARNING: no Android NDK (set ANDROID_NDK): streams will use Java audio (higher delay)" >&2
fi
echo "[5/6] package + zipalign"
(cd "$build/dex" && zip -qj "$build/unsigned.apk" classes*.dex)
if [ -d "$build/native/lib" ]; then (cd "$build/native" && zip -qr "$build/unsigned.apk" lib); fi
"$BT/zipalign" -f -p 4 "$build/unsigned.apk" "$build/aligned.apk"
echo "[6/6] sign"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass:env ARCADETV_KEYSTORE_PASS -keypass:env ARCADETV_KEYSTORE_PASS \
    -alias arcadetv -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Yosemite Arcade" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass env:ARCADETV_KEYSTORE_PASS --ks-key-alias arcadetv \
  --out "$out" "$build/aligned.apk"
"$BT/apksigner" verify "$out" && echo "OK -> $out"
