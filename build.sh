#!/bin/bash
# Comptoir — clean build (no Gradle).
# aapt2 compile/link (app + vendored ML Kit AAR resources + assets) -> javac ->
# R8 shrink -> package dex + native libs -> zipalign -> apksigner v2+v3.
# Requires: JDK 17, Android build-tools 34, platform android-34.
# Signing: hanout.jks + keystore.properties (chmod 600, never printed).
set -euo pipefail
cd "$(dirname "$0")"

VERSION_CODE=7
VERSION_NAME=1.4.1

JDK="${JDK:-$HOME/workspace/tools/jdk17}"
BT="${BT:-$HOME/workspace/tools/android-sdk/build-tools/34.0.0}"
ANDROID_JAR="${ANDROID_JAR:-$HOME/workspace/tools/android-sdk/platforms/android-34/android.jar}"
R8_JAR="${R8_JAR:-$HOME/workspace/tools/r8-8.5.35.jar}"

export JAVA_HOME="$JDK"
export PATH="$JDK/bin:$PATH"
JAVAC="$JDK/bin/javac"; JAR="$JDK/bin/jar"

KS_PASS=$(grep '^storePassword=' keystore.properties | cut -d= -f2-)
KEY_ALIAS=$(grep '^keyAlias=' keystore.properties | cut -d= -f2-)

grep -q "android:versionCode=\"$VERSION_CODE\"" AndroidManifest.xml && grep -q "android:versionName=\"$VERSION_NAME\"" AndroidManifest.xml || { echo "MANIFEST VERSION MISMATCH"; exit 1; }
rm -rf build && mkdir -p build/res-compiled build/gen build/classes build/dex build/vendor build/assets build/lib

# 0) unpack vendored AARs: classes.jar + res + jni + assets + proguard.txt
python3 - <<'PY'
import zipfile, glob, os, shutil
# app assets first
for root, dirs, files in os.walk('assets'):
    for f in files:
        src = os.path.join(root, f)
        dst = os.path.join('build/assets', os.path.relpath(src, 'assets'))
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copy(src, dst)
pg = open('build/vendor-proguard.pro', 'w')
for aar in sorted(glob.glob('vendor/*.aar')):
    name = os.path.basename(aar)[:-4]
    z = zipfile.ZipFile(aar)
    z.extract('classes.jar', 'build/vendor/' + name)
    for n in z.namelist():
        if n.startswith('res/') and not n.endswith('/'):
            z.extract(n, 'build/vendor/' + name)
        elif n.startswith('assets/') and not n.endswith('/'):
            dst = os.path.join('build/assets', n[len('assets/'):])
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            open(dst, 'wb').write(z.read(n))
        elif n.startswith('jni/') and n.endswith('.so'):
            # ARM only: phones are arm64/armeabi; x86/x86_64 libs (~12MB)
            # only serve emulators, which this POS never runs on.
            abi = n[len('jni/'):].split('/')[0]
            if abi not in ('arm64-v8a', 'armeabi-v7a'):
                continue
            # jni/<abi>/lib.so -> lib/<abi>/lib.so
            dst = os.path.join('build/lib', n[len('jni/'):])
            os.makedirs(os.path.dirname(dst), exist_ok=True)
            open(dst, 'wb').write(z.read(n))
        elif n == 'proguard.txt':
            pg.write('# ' + name + '\n')
            pg.write(z.read(n).decode('utf-8', 'replace'))
            pg.write('\n')
pg.close()
PY

# 1) resources: app + library res, R classes for library packages too
"$BT/aapt2" compile --dir res -o build/res-compiled/app.zip
RES_ZIPS="build/res-compiled/app.zip"
for d in build/vendor/*/res; do
  [ -d "$d" ] || continue
  lib=$(basename "$(dirname "$d")")
  "$BT/aapt2" compile --dir "$d" -o "build/res-compiled/$lib.zip"
  RES_ZIPS="$RES_ZIPS build/res-compiled/$lib.zip"
done
"$BT/aapt2" link -o build/unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml --custom-package dz.guelma.hanout \
  --extra-packages androidx.core:com.google.android.gms.common:com.google.android.gms.base \
  --java build/gen \
  -A build/assets \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  $RES_ZIPS

# 2) Java sources (app + generated R) against vendor jars
VENDOR_JARS=$(ls vendor/*.jar build/vendor/*/classes.jar | tr '\n' ':' | sed 's/:$//')
find src build/gen -name '*.java' > build/sources.txt
"$JAVAC" -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -bootclasspath "$ANDROID_JAR" -cp "$VENDOR_JARS" \
  -d build/classes @build/sources.txt

# 3) dex: R8 shrink (no obfuscation) app + vendor jars
"$JAR" cf build/classes.jar -C build/classes .
"$JDK/bin/java" -cp "$R8_JAR" com.android.tools.r8.R8 --release --min-api 26 \
  --lib "$ANDROID_JAR" --pg-conf proguard-rules.pro --pg-conf build/vendor-proguard.pro \
  --output build/dex \
  build/classes.jar vendor/*.jar build/vendor/*/classes.jar

# 4) package dex + native libs into apk, align, sign (v2+v3)
python3 - <<'PY'
import zipfile, os
zi = zipfile.ZipFile("build/unsigned.apk")
zo = zipfile.ZipFile("build/with-dex.apk", "w", zipfile.ZIP_DEFLATED)
for it in zi.infolist():
    zo.writestr(it, zi.read(it.filename), compress_type=it.compress_type)
for root, dirs, files in os.walk("build/dex"):
    for f in files:
        p = os.path.join(root, f)
        arc = os.path.relpath(p, "build/dex")
        if arc == "META-INF/MANIFEST.MF":
            continue
        zo.write(p, arc, compress_type=zipfile.ZIP_DEFLATED)
for root, dirs, files in os.walk("build/lib"):
    for f in files:
        p = os.path.join(root, f)
        arc = "lib/" + os.path.relpath(p, "build/lib")
        # stored uncompressed so zipalign -p can page-align for direct mmap
        zo.write(p, arc, compress_type=zipfile.ZIP_STORED)
zo.close()
PY
"$BT/zipalign" -f -p 4 build/with-dex.apk build/aligned.apk
"$BT/apksigner" sign --ks hanout.jks --ks-key-alias "$KEY_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --out "build/comptoir-$VERSION_NAME.apk" build/aligned.apk
"$BT/apksigner" verify --verbose "build/comptoir-$VERSION_NAME.apk"
echo "OK build/comptoir-$VERSION_NAME.apk"
ls -lh "build/comptoir-$VERSION_NAME.apk"
