#!/usr/bin/env bash
# Gradle-free build: aapt2 -> javac -> d8 -> zipalign -> apksigner
# Usage: ./build.sh [install]
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-/c/Program Files/JetBrains/IntelliJ IDEA 2026.2.3/jbr}"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_HOME:-$HOME/AndroidSdk}"
BT="$SDK/build-tools/37.0.0"
PLAT="$SDK/platforms/android-37.0/android.jar"
ADB="${ADB:-$HOME/Desktop/scrcpy-win64-v4.1/adb.exe}"
OUT=build

rm -rf "$OUT"
mkdir -p "$OUT/res" "$OUT/classes" "$OUT/dex"

echo "[1/5] resources"
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link -I "$PLAT" --manifest AndroidManifest.xml -o "$OUT/base.apk" "$OUT/res.zip" \
  --min-sdk-version 29 --target-sdk-version 37 --version-code 1 --version-name 1.0 --auto-add-overlay

echo "[2/5] javac"
javac --release 17 -encoding UTF-8 -nowarn -Xlint:-options -classpath "$PLAT" -d "$OUT/classes" $(find src -name '*.java')

echo "[3/5] d8"
"$BT/d8.bat" --release --min-api 29 --lib "$PLAT" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

echo "[4/5] package"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
python -c "import zipfile,sys; z=zipfile.ZipFile(sys.argv[1],'a',zipfile.ZIP_DEFLATED); z.write(sys.argv[2],'classes.dex'); z.close()" "$OUT/unsigned.apk" "$OUT/dex/classes.dex"
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "[5/5] sign"
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias echo \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Echo Debug" >/dev/null 2>&1
fi
"$BT/apksigner.bat" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --out echo.apk "$OUT/aligned.apk"
ls -la echo.apk

if [ "${1:-}" = "install" ]; then
  "$ADB" install -r echo.apk
  "$ADB" shell am start -n app.echosonar/.MainActivity
fi
