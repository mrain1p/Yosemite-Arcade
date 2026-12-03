#!/bin/sh
# Copies the app (sources, resources, assets, manifest) with the name shown as "Yosemite Arcade", then rebuilds resources + R.
set -e
D=$(cd "$(dirname "$0")" && pwd); A=$(cd "$D/../../../../app" && pwd); C=$D/app-copy
rm -rf $C && mkdir -p $C && cp -r $A/java $A/res $A/assets $A/AndroidManifest.xml $C/
grep -rlI "Arcade TV" $C | xargs -r sed -i 's/Arcade TV/Yosemite Arcade/g'
cd $D/res-build && rm -rf gen && mkdir gen
${WORK:-..}/sdk/android-15/aapt2 compile --dir $C/res -o res.zip
${WORK:-..}/sdk/android-15/aapt2 link -o resources.ap_ -I ${WORK:-..}/sdk/android-34/android.jar --manifest $C/AndroidManifest.xml -R res.zip --java gen -A $C/assets --auto-add-overlay
rm -rf $D/src/main/java/com && mkdir -p $D/src/main/java && cp -r $C/java/com $D/src/main/java/ && cp gen/com/yosemite/arcade/R.java $D/src/main/java/com/yosemite/arcade/
# demo-only: show the seeded controllers as connected (no real input devices exist on the JVM)
J=$D/src/main/java/com/yosemite/arcade
sed -i 's/boolean on = s.device != null;/boolean on = s.device != null || Boolean.getBoolean("demo.pads");/' $J/SettingsPlayers.java
sed -i 's/int pct = battery(s.device);/int pct = s.device == null \&\& Boolean.getBoolean("demo.pads") ? new int[]{82, 64, 91, 47}[slot] : battery(s.device);/' $J/SettingsPlayers.java
sed -i 's/static int connectedControllers() {/static int connectedControllers() { if (Boolean.getBoolean("demo.pads")) return 4;/' $J/PadBridge.java
grep -c 'demo.pads' $J/SettingsPlayers.java $J/PadBridge.java
