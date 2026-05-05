#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
cd "$ROOT"

ANDROID_JAR="$ROOT/platform/android-34-ext12/android.jar"
JSCH_JAR="$ROOT/libs/jsch.jar"
KOTLIN_LIB="/data/data/com.termux/files/usr/opt/kotlin/lib"
KOTLIN_STDLIB="$KOTLIN_LIB/kotlin-stdlib.jar"
KOTLIN_STDLIB_JDK7="$KOTLIN_LIB/kotlin-stdlib-jdk7.jar"
KOTLIN_STDLIB_JDK8="$KOTLIN_LIB/kotlin-stdlib-jdk8.jar"

PKG="com.saintorphan.switchboard"
PKG_PATH="${PKG//.//}"
APP="app"
SRC="$APP/src/main"
OUT="$ROOT/build"
APK_OUT="$OUT/switchboard-debug.apk"

rm -rf "$OUT"
mkdir -p "$OUT/res" "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "==> [1/8] Compile resources"
aapt2 compile --dir "$SRC/res" -o "$OUT/res.zip"

echo "==> [2/8] Link resources + generate R.java"
AAPT_LINK_ARGS=(
  -o "$OUT/app-base.apk"
  -I "$ANDROID_JAR"
  --manifest "$SRC/AndroidManifest.xml"
  --java "$OUT/gen"
  --min-sdk-version 26
  --target-sdk-version 34
  --version-code 1
  --version-name 1.0
)
if [ -d "$SRC/assets" ]; then
  AAPT_LINK_ARGS+=( -A "$SRC/assets" )
fi
aapt2 link "${AAPT_LINK_ARGS[@]}" "$OUT/res.zip"

echo "==> [3/8] Compile R.java"
javac -source 17 -target 17 -d "$OUT/classes" "$OUT/gen/$PKG_PATH/R.java"

echo "==> [4/8] Compile Kotlin sources"
KOTLIN_FILES=()
while IFS= read -r f; do KOTLIN_FILES+=("$f"); done < <(find "$SRC/java" -name "*.kt")
kotlinc \
  -jvm-target 17 \
  -classpath "$ANDROID_JAR:$JSCH_JAR:$OUT/classes" \
  -d "$OUT/classes" \
  "${KOTLIN_FILES[@]}"

echo "==> [5/8] Build classes jar"
( cd "$OUT/classes" && jar cf "$OUT/app-classes.jar" . )

echo "==> [6/8] Dex (d8)"
d8 \
  --min-api 26 \
  --lib "$ANDROID_JAR" \
  --output "$OUT/dex" \
  "$OUT/app-classes.jar" \
  "$JSCH_JAR" \
  "$KOTLIN_STDLIB" \
  "$KOTLIN_STDLIB_JDK7" \
  "$KOTLIN_STDLIB_JDK8"

echo "==> [7/8] Add classes.dex to APK"
cp "$OUT/app-base.apk" "$OUT/app-unsigned.apk"
( cd "$OUT/dex" && zip -j "$OUT/app-unsigned.apk" classes*.dex )

echo "==> [7.5/8] zipalign"
zipalign -p -f 4 "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"

echo "==> [8/8] Sign"
# This signs with a debug keystore by default. For release signing
# (required for seamless user upgrades on installed apps), see docs/RELEASE.md.
KEYSTORE="$ROOT/debug.keystore"
if [ ! -f "$KEYSTORE" ]; then
    echo "  Generating debug keystore..."
    keytool -genkeypair -v \
        -keystore "$KEYSTORE" \
        -alias androiddebugkey \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -storepass android -keypass android \
        -dname "CN=Android Debug,O=Android,C=US" 2>&1 | tail -3
fi
apksigner sign \
    --ks "$KEYSTORE" \
    --ks-pass pass:android \
    --ks-key-alias androiddebugkey \
    --key-pass pass:android \
    --out "$APK_OUT" \
    "$OUT/app-aligned.apk"

echo ""
echo "✓ Build complete: $APK_OUT"
ls -lh "$APK_OUT"
