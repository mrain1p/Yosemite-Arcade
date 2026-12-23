#!/bin/bash
# Builds cal/.build/lagcal.apk, the calibration screen (needs a JDK and the Android SDK; signs with a throwaway key
# made here, never the app's own).
set -e
cd "$(dirname "$0")"; mkdir -p .build/cls
SDK="$(cygpath -m "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$LOCALAPPDATA/Android/Sdk}}")"; BT="$SDK/build-tools/35.0.0"; AJ="$SDK/platforms/android-34/android.jar"
"$BT/aapt2" link -o .build/base.apk --manifest AndroidManifest.xml -I "$AJ"
javac --release 8 -nowarn -cp "$AJ" -d .build/cls src/com/yosemite/lagcal/Cal.java
cmd //c "$(cygpath -w "$BT/d8.bat")" --min-api 24 --lib "$(cygpath -w "$AJ")" --output .build .build/cls/com/yosemite/lagcal/Cal.class
( cd .build && python -c "
import zipfile; z=zipfile.ZipFile('base.apk','a',zipfile.ZIP_DEFLATED); z.write('classes.dex'); z.close()" )
"$BT/zipalign" -f 4 .build/base.apk .build/aligned.apk
[ -f .build/cal.keystore ] || keytool -genkeypair -keystore .build/cal.keystore -storepass calcal -keypass calcal -alias cal -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=lagcal" >/dev/null 2>&1
cmd //c "$(cygpath -w "$BT/apksigner.bat")" sign --ks .build/cal.keystore --ks-pass pass:calcal --out .build/lagcal.apk .build/aligned.apk
