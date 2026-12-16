#!/usr/bin/env bash
# Builds YosemiteArcade.apk without Gradle, step for step the same as build.ps1 (keep the two in step):
#   aapt2 compile -> aapt2 link -> javac -> d8 -> zipalign -> apksigner
#
# Needs (found by tests/_env.sh, which says what is missing):
#   - JDK 17           (JAVA_HOME, or javac on the PATH)
#   - Android SDK      (ANDROID_HOME / ANDROID_SDK_ROOT / ~/Android/Sdk / ~/Library/Android/sdk)
#       build-tools 35.0.0 and the rest exactly as tools/versions.txt names them
#       platforms;android-34
#   - Internet on first run: the libraries in libs.txt are downloaded into ./libs and checked (tests/libs.sh).
#   - Optional: an NDK (ANDROID_NDK, else the pinned one in the SDK) for the native sound library, app/jni/arcadeaudio.c
#     (AAudio low-latency output for streams). Without one it's skipped and the app uses Java's AudioTrack instead.
#
# Signing: ./arcadetv-test.keystore with the password from ARCADETV_KEYSTORE_PASS, else ./.keystore-pass.
# Builds must be signed with this same key to install over the copy already on the TV. Without that key the
# build refuses to start; it never makes a key of its own.
#
#   ./build.sh --store     builds YosemiteArcade-store.apk, the copy for an app store: the same code, with the
#                          permission to install a download left out of its manifest. Without it the app never
#                          looks for or installs its own updates (Updates.own); the store does that.
#   ./build.sh --bundle    builds YosemiteArcade.aab, the store copy as an app bundle: the form Google Play
#                          takes (it refuses an APK from a new app). Same steps up to d8, then bundletool and
#                          jarsigner in place of zipalign and apksigner. Signed with the same key, which Play
#                          treats as the upload key. bundletool is fetched once into ./libs like the libraries.
#   ./build.sh --unsigned  builds YosemiteArcade-unsigned.apk, not signed and needing no key: for CI, which checks
#                          that the whole pipeline (d8, the native library, packaging) still works.
#
# The store copies build in ./build-store, so they never disturb a normal build in ./build.
set -euo pipefail
store=0; bundle=0; unsigned=0
for a in "$@"; do
  case "$a" in
    --store) store=1 ;;
    --bundle) bundle=1; store=1 ;;
    --unsigned) unsigned=1 ;;
    *) echo "usage: ./build.sh [--store | --bundle | --unsigned]" >&2; exit 2 ;;
  esac
done
root="$(cd "$(dirname "$0")" && pwd)"
app="$root/app"
if [ "$store" = 1 ]; then build="$root/build-store"; else build="$root/build"; fi
# Only ever the app's own key: a build signed with any other can't install over the copy on a TV or phone
# (every installed copy would have to be uninstalled). So no key here means no build, never a fresh key.
ks="$root/arcadetv-test.keystore"
if [ "$unsigned" = 0 ] && [ ! -f "$ks" ]; then
  echo "No signing key at $ks. Builds are only signed with the app's own key: copy arcadetv-test.keystore" >&2
  echo "and .keystore-pass in unchanged from the main checkout. Never make a new key." >&2
  exit 1
fi

# ---- tools and libraries ---------------------------------------------------------------------------------
need_bundle="$bundle"
# shellcheck source=tests/_env.sh
. "$root/tests/_env.sh"
echo "JDK:        $(dirname "$(dirname "$JAVAC")")"
echo "SDK:        $SDK"
echo "BuildTools: $BT"
echo "Versions:   JDK $JDK_VERSION, build-tools $PIN_BT, $PIN_PLATFORM, NDK $([ -n "$NDK" ] && echo "$PIN_NDK" || echo none) (tools/versions.txt)"

# ---- signing password ----------------------------------------------------------------------------------
ks_pass=""
if [ "$unsigned" = 0 ]; then
  ks_pass="${ARCADETV_KEYSTORE_PASS:-}"
  if [ -z "$ks_pass" ] && [ -f "$root/.keystore-pass" ]; then ks_pass="$(tr -d '\r\n' < "$root/.keystore-pass")"; fi
  [ -n "$ks_pass" ] || { echo "No keystore password: set ARCADETV_KEYSTORE_PASS or create .keystore-pass" >&2; exit 1; }
fi
# The signers read it from the environment of their own command only, never the command line.

# ---- build -------------------------------------------------------------------------------------------------
rm -rf "$build"
# a file held open leaves old classes behind, and they would be packed into the app
[ ! -e "$build/obj" ] || { echo "Couldn't empty $build (a file in it is in use?): close what holds it and build again." >&2; exit 1; }
mkdir -p "$build/gen" "$build/obj" "$build/dex" "$build/notices"

echo; echo "[1/6] aapt2 compile"
"$AAPT2" compile --dir "$app/res" -o "$build/res.zip"

echo "[2/6] aapt2 link"
manifest="$app/AndroidManifest.xml"
if [ "$store" = 1 ]; then
  sed -E '/<!--[^\r]*in-app updates/d; /<uses-permission android:name="android\.permission\.REQUEST_INSTALL_PACKAGES" \/>/d' \
    "$manifest" > "$build/AndroidManifest.xml"
  if cmp -s "$manifest" "$build/AndroidManifest.xml" || grep -q REQUEST_INSTALL_PACKAGES "$build/AndroidManifest.xml"; then
    echo "Store build: the install permission line was not found in the manifest as expected" >&2; exit 1
  fi
  manifest="$build/AndroidManifest.xml"
  echo "  store build: no install permission, no self-update"
fi
# the libraries' licences go inside the app (Settings, Updates & about, Third-party licences reads them there)
cp "$root/THIRD-PARTY-NOTICES" "$build/notices/third-party-notices.txt"
# a bundle carries its resources and manifest as protobuf, not in the binary form an APK uses
if [ "$bundle" = 1 ]; then linked="$build/proto.apk"; form=(--proto-format); else linked="$build/unsigned.apk"; form=(); fi
"$AAPT2" link ${form[@]+"${form[@]}"} -o "$linked" -I "$ANDROID_JAR" --manifest "$manifest" \
  -R "$build/res.zip" --java "$build/gen" -A "$app/assets" -A "$build/notices" --auto-add-overlay

echo "[3/6] javac"
# an argument file with quotes: the project path may contain spaces
find "$app/java" "$build/gen" -name '*.java' | nplist | sed 's/.*/"&"/' > "$build/sources.txt"
"$JAVAC" --release 8 -nowarn -Xlint:-options -encoding UTF-8 -classpath "$BUILD_CP" -d "$build/obj" "@$(np "$build/sources.txt")"

echo "[4/6] d8"
# one jar of app classes keeps the d8 command line short
"$JAR" cf "$build/app-classes.jar" -C "$build/obj" .
d8_cp=(); for j in "${COMPILE_JARS[@]}"; do d8_cp+=(--classpath "$j"); done
"$D8" --release --min-api 24 --lib "$ANDROID_JAR" "${d8_cp[@]}" --output "$build/dex" "$build/app-classes.jar" "${APP_JARS[@]}"

echo "[4b] native sound library (NDK)"
# Built for API 26 (AAudio's first release); on older Android the app can't load it and uses Java's AudioTrack.
native=0
if [ -n "$NDK" ] && [ -d "$NDK/toolchains/llvm/prebuilt" ]; then
  cc="$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin | head -1)"
  for pair in armeabi-v7a:armv7a-linux-androideabi26 arm64-v8a:aarch64-linux-android26 \
              x86:i686-linux-android26 x86_64:x86_64-linux-android26; do
    abi="${pair%%:*}"; triple="${pair#*:}"
    mkdir -p "$build/native/lib/$abi"
    clang="$(_tool "$cc/$triple-clang")" || { echo "native build failed: no $triple-clang in $cc" >&2; exit 1; }
    "$clang" -shared -fPIC -O2 -Wall -Werror -std=c11 -Wl,-z,max-page-size=16384 \
      -o "$build/native/lib/$abi/libarcadeaudio.so" "$app/jni/arcadeaudio.c" -laaudio -llog \
      || { echo "native build failed ($abi)" >&2; exit 1; }
  done
  native=1
  echo "  NDK $(basename "$NDK"): armeabi-v7a, arm64-v8a, x86, x86_64"
else
  echo '  WARNING: no Android NDK found (sdkmanager "ndk;30.0.16248370"): streams will use Java audio (higher delay).' >&2
fi

if [ "$bundle" = 1 ]; then
  echo "[5/6] app bundle (bundletool)"
  # One module, "base": the linked output laid out the way a bundle wants it.
  stage="$build/staging"; ex="$build/extracted"
  mkdir -p "$stage/manifest" "$stage/dex" "$ex"
  (cd "$ex" && "$JAR" xf "$build/proto.apk")
  mv "$ex/AndroidManifest.xml" "$stage/manifest/AndroidManifest.xml"
  mv "$ex/resources.pb" "$stage/resources.pb"
  for d in res assets; do if [ -d "$ex/$d" ]; then mv "$ex/$d" "$stage/$d"; fi; done
  cp "$build"/dex/classes*.dex "$stage/dex/"
  if [ "$native" = 1 ]; then cp -R "$build/native/lib" "$stage/lib"; fi
  # jar, not zip: the same tool on every system, and bundletool wants forward slashes in the zip
  "$JAR" cMf "$build/base.zip" -C "$stage" .
  out="$root/YosemiteArcade.aab"
  # bundletool squeezes everything unless told otherwise, and SoundPool can only open a sound that is stored
  # as it is (aapt2 does that for an APK by itself). Without this the app stops at its first screen.
  printf '%s' '{"compression":{"uncompressedGlob":["res/raw/**"]}}' > "$build/bundle-config.json"
  "$JAVA" -jar "$(np "$BUNDLETOOL")" build-bundle "--modules=$(np "$build/base.zip")" "--output=$(np "$out")" \
    "--config=$(np "$build/bundle-config.json")" --overwrite
  "$JAVA" -jar "$(np "$BUNDLETOOL")" validate "--bundle=$(np "$out")" >/dev/null

  echo "[6/6] sign (jarsigner)"
  ARCADETV_KEYSTORE_PASS="$ks_pass" "$JARSIGNER" -keystore "$ks" -storepass:env ARCADETV_KEYSTORE_PASS \
    -keypass:env ARCADETV_KEYSTORE_PASS -digestalg SHA-256 -sigalg SHA256withRSA "$out" arcadetv >/dev/null
  # jarsigner -verify exits 0 on an unsigned file too: only "jar verified." says it is signed
  "$JARSIGNER" -verify "$out" | grep -q '^jar verified' || { echo "bundle verify failed" >&2; exit 1; }
  echo "OK -> $out"
  exit 0
fi

echo "[5/6] package + zipalign"
(cd "$build/dex" && "$JAR" uf "$build/unsigned.apk" classes*.dex)
if [ "$native" = 1 ]; then (cd "$build/native" && "$JAR" uf "$build/unsigned.apk" lib/*/libarcadeaudio.so); fi
"$ZIPALIGN" -f -p 4 "$build/unsigned.apk" "$build/aligned.apk"

if [ "$unsigned" = 1 ]; then
  out="$root/YosemiteArcade-unsigned.apk"
  cp "$build/aligned.apk" "$out"
  echo "OK -> $out (not signed)"
  exit 0
fi
echo "[6/6] sign"
if [ "$store" = 1 ]; then out="$root/YosemiteArcade-store.apk"; else out="$root/YosemiteArcade.apk"; fi
ARCADETV_KEYSTORE_PASS="$ks_pass" "$APKSIGNER" sign --ks "$ks" --ks-pass env:ARCADETV_KEYSTORE_PASS \
  --ks-key-alias arcadetv --out "$out" "$build/aligned.apk"
"$APKSIGNER" verify "$out"
echo "OK -> $out"
