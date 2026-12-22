#!/bin/bash
# Robolectric gate: launch (fresh + upgrade) + Phase A + B + C + D.
# Uses deps from ~/workspace/android-emulator-check/robo/deps (offline).
set -euo pipefail
cd "$(dirname "$0")/.."
JDK="$HOME/workspace/tools/jdk17"
BT="$HOME/workspace/tools/android-sdk/build-tools/34.0.0"
ANDROID_JAR="$HOME/workspace/tools/android-sdk/platforms/android-34/android.jar"
DEPS="$HOME/workspace/android-emulator-check/robo/deps"
export JAVA_HOME="$JDK" PATH="$JDK/bin:$PATH"
W=/tmp/comptoir-launch-test
rm -rf "$W" && mkdir -p "$W/gen" "$W/classes" "$W/test-classes/com/android/tools" "$W/vendor"

# vendor classes.jar from AARs + plain jars
python3 - <<'PY'
import zipfile, glob, os
for aar in sorted(glob.glob('vendor/*.aar')):
    name = os.path.basename(aar)[:-4]
    zipfile.ZipFile(aar).extract('classes.jar', '/tmp/comptoir-launch-test/vendor/' + name)
PY
VENDOR_JARS=$(ls vendor/*.jar "$W"/vendor/*/classes.jar | tr '\n' ':' | sed 's/:$//')

# test manifest: real one minus ML Kit native init (unrelated to launch);
# FileProvider stays — it is the component that crashed v1.3.
python3 - <<'PY'
import re, pathlib
s = pathlib.Path('AndroidManifest.xml').read_text()
s = s.replace('@integer/google_play_services_version', '12451000')
s = re.sub(r'<!-- ML Kit.*?-->\s*<meta-data[^>]*/>\s*<provider[^>]*MlKitInitProvider.*?</provider>\s*<service[^>]*MlKitComponentDiscoveryService.*?</service>',
           '', s, flags=re.S)
pathlib.Path('/tmp/comptoir-launch-test/AndroidManifest.xml').write_text(s)
PY

"$BT/aapt2" compile --dir res -o "$W/res.zip"
"$BT/aapt2" link -o "$W/app.apk" -I "$ANDROID_JAR" \
  --manifest "$W/AndroidManifest.xml" --custom-package dz.guelma.hanout \
  --extra-packages androidx.core:com.google.android.gms.common:com.google.android.gms.base \
  --java "$W/gen" -A assets \
  --min-sdk-version 26 --target-sdk-version 34 "$W/res.zip" 2>/dev/null || \
"$BT/aapt2" link -o "$W/app.apk" -I "$ANDROID_JAR" \
  --manifest "$W/AndroidManifest.xml" --custom-package dz.guelma.hanout \
  --java "$W/gen" -A assets \
  --min-sdk-version 26 --target-sdk-version 34 "$W/res.zip"

find src "$W/gen" -name '*.java' > "$W/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -bootclasspath "$ANDROID_JAR" -cp "$VENDOR_JARS" \
  -d "$W/classes" @"$W/sources.txt"
javac -encoding UTF-8 -cp "$W/classes:$VENDOR_JARS:$DEPS/*:$ANDROID_JAR:$HOME/workspace/tools/json-20240303.jar:$ANDROID_JAR" \
  -d "$W/test-classes" tests/LaunchTest.java tests/PhaseATest.java tests/PhaseBTest.java tests/PhaseCTest.java tests/PhaseDTest.java
cat > "$W/test-classes/com/android/tools/test_config.properties" <<EOF
android_merged_manifest=$W/AndroidManifest.xml
android_resource_apk=$W/app.apk
android_merged_assets=$PWD/assets
android_custom_package=dz.guelma.hanout
EOF
java -Drobolectric.offline=true \
  -Drobolectric.dependency.dir="$HOME/workspace/tools/m2" \
  -cp "$W/test-classes:$W/classes:$VENDOR_JARS:$DEPS/*:$HOME/workspace/tools/json-20240303.jar:$ANDROID_JAR" \
  org.junit.runner.JUnitCore dz.guelma.hanout.LaunchTest dz.guelma.hanout.PhaseATest dz.guelma.hanout.PhaseBTest dz.guelma.hanout.PhaseCTest dz.guelma.hanout.PhaseDTest
