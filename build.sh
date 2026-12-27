#!/usr/bin/env bash
# 简译 APK 构建：纯 Java + Android SDK build-tools，不用 Gradle/AndroidX，包体最小。
set -euo pipefail
cd "$(dirname "$0")"
# 本地构建用 tools/ 下自带的 JDK；CI（GitHub Actions）用环境自带的 JAVA_HOME
if [ -d "$PWD/tools/jdk" ]; then
  export JAVA_HOME="$PWD/tools/jdk"
  export PATH="$JAVA_HOME/bin:$PATH"
fi

# 本地用 tools/sdk；CI 用 ANDROID_HOME / ANDROID_SDK_ROOT
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$PWD/tools/sdk}}"
BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
BUILD="$PWD/build"
OUT="$PWD/jianyi.apk"

rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$BUILD/dex"

echo "== 编译资源 =="
"$BT/aapt2" compile --dir res -o "$BUILD/res.zip"
"$BT/aapt2" link \
  -o "$BUILD/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --min-sdk-version 29 \
  --target-sdk-version 34 \
  --version-code 4 \
  --version-name 1.0.3 \
  "$BUILD/res.zip"

echo "== 编译 Java =="
javac -encoding UTF-8 -source 8 -target 8 -Xlint:all,-options -Werror \
  -classpath "$ANDROID_JAR" \
  -d "$BUILD/classes" \
  src/com/xu/jianyi/MainActivity.java

echo "== 转 dex =="
"$BT/d8" --lib "$ANDROID_JAR" --min-api 29 \
  --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name '*.class')

cd "$BUILD/dex"
zip -q -j "$BUILD/unsigned.apk" classes.dex
cd - >/dev/null

echo "== 对齐 + 签名 =="
"$BT/zipalign" -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

KEYSTORE="${KEYSTORE:-$PWD/tools/debug.keystore}"
mkdir -p "$(dirname "$KEYSTORE")"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=JianYi, O=Personal, C=CN" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android \
  --key-pass pass:android --out "$OUT" "$BUILD/aligned.apk"

"$BT/apksigner" verify --verbose "$OUT" | head -5 || true
"$BT/aapt2" dump badging "$OUT" | head -8 || true
ls -lh "$OUT"
