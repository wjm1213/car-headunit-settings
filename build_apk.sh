#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ]; then
    for cand in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk" "/usr/local/lib/android/sdk"; do
        if [ -d "$cand" ]; then
            SDK="$cand"
            break
        fi
    done
fi
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
    echo "ERROR: Android SDK not found. Set ANDROID_HOME." >&2
    exit 1
fi
export ANDROID_HOME="$SDK"

BT="${ANDROID_BUILD_TOOLS_DIR:-$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -n 1 || true)}"
PLATFORM_JAR="${ANDROID_PLATFORM_JAR:-$(ls "$SDK"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -n 1 || true)}"
if [ -z "$BT" ] || [ ! -d "$BT" ] || [ -z "$PLATFORM_JAR" ] || [ ! -f "$PLATFORM_JAR" ]; then
    echo "ERROR: Missing build-tools or android.jar under $SDK" >&2
    exit 1
fi

if [ -z "${JAVA_HOME:-}" ]; then
    for cand in "$HOME/.gemini/antigravity/scratch/tools/jdk-17"*/Contents/Home "$HOME/.gemini/antigravity/scratch/tools/jdk-17"*; do
        if [ -x "$cand/bin/javac" ]; then
            export JAVA_HOME="$cand"
            break
        fi
    done
fi
if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
    export JAVA_HOME="$(/usr/libexec/java_home -v 17 2>/dev/null || /usr/libexec/java_home 2>/dev/null || true)"
fi
if [ -z "${JAVA_HOME:-}" ] || [ ! -x "$JAVA_HOME/bin/javac" ]; then
    echo "ERROR: JDK 17 not found." >&2
    exit 1
fi
export PATH="$JAVA_HOME/bin:$PATH"

echo "Using JAVA_HOME=$JAVA_HOME"
echo "Using ANDROID_HOME=$SDK (build-tools=$(basename "$BT"), platform=$(basename "$(dirname "$PLATFORM_JAR")"))"

BUILD="$ROOT/build_cli"
rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

# 1. Compile & link resources (including assets/home_card_mod/)
echo "[1/5] aapt2 compile & link..."
"$BT/aapt2" compile --dir "$ROOT/app/src/main/res" -o "$BUILD/res.zip"
ASSETS_ARGS=()
if [ -d "$ROOT/app/src/main/assets" ]; then
    ASSETS_ARGS=(-A "$ROOT/app/src/main/assets")
fi
"$BT/aapt2" link \
    -I "$PLATFORM_JAR" \
    --manifest "$ROOT/app/src/main/AndroidManifest.xml" \
    --min-sdk-version 21 \
    --target-sdk-version 28 \
    --version-code 70 \
    --version-name 7.0 \
    "${ASSETS_ARGS[@]}" \
    --java "$BUILD/gen" \
    -o "$BUILD/base.apk" \
    "$BUILD/res.zip"

# 2. Compile Java sources
echo "[2/5] javac..."
find "$ROOT/app/src/main/java" "$BUILD/gen" -name "*.java" > "$BUILD/sources.txt"
"$JAVA_HOME/bin/javac" \
    -source 1.8 -target 1.8 \
    -encoding UTF-8 \
    -classpath "$PLATFORM_JAR" \
    -d "$BUILD/classes" \
    @"$BUILD/sources.txt"

# 3. Dex classes with d8
echo "[3/5] d8..."
"$JAVA_HOME/bin/jar" cf "$BUILD/classes.jar" -C "$BUILD/classes" .
"$BT/d8" --min-api 21 --lib "$PLATFORM_JAR" --output "$BUILD/dex" "$BUILD/classes.jar"

# 4. Merge classes.dex into APK
echo "[4/5] Packaging classes.dex..."
python3 - "$BUILD/base.apk" "$BUILD/dex/classes.dex" "$BUILD/unaligned.apk" <<'PY'
import sys, zipfile
base_apk, dex_path, out_apk = sys.argv[1:4]
with zipfile.ZipFile(base_apk, "r") as zin, zipfile.ZipFile(out_apk, "w") as zout:
    for item in zin.infolist():
        zout.writestr(item, zin.read(item.filename))
    zout.write(dex_path, "classes.dex", compress_type=zipfile.ZIP_DEFLATED)
PY

# 5. Zipalign & sign (v1 + v2)
echo "[5/5] zipalign & apksigner..."
"$BT/zipalign" -f -p 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk"

KEYSTORE="${KEYSTORE_PATH:-$ROOT/debug.keystore}"
KEYSTORE_TYPE="${KEYSTORE_TYPE:-JKS}"
KEYSTORE_PASS="${KEYSTORE_PASS:-android}"
KEY_ALIAS="${KEY_ALIAS:-headunit}"
KEY_PASS="${KEY_PASS:-android}"
if [ ! -f "$KEYSTORE" ] && [ "$KEYSTORE" = "$ROOT/debug.keystore" ]; then
    "$JAVA_HOME/bin/keytool" -genkeypair -v \
        -keystore "$KEYSTORE" \
        -storepass "$KEYSTORE_PASS" -keypass "$KEY_PASS" \
        -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=CarHeadunitSettings, OU=Dev, O=Local, L=GZ, ST=GD, C=CN"
fi

OUT_DIR="$ROOT/app/build/outputs/apk/release"
mkdir -p "$OUT_DIR"
OUT_APK="$OUT_DIR/车机设置v7.0.apk"
"$BT/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-type "$KEYSTORE_TYPE" \
    --ks-pass "pass:$KEYSTORE_PASS" \
    --ks-key-alias "$KEY_ALIAS" \
    --key-pass "pass:$KEY_PASS" \
    --min-sdk-version 21 \
    --v1-signing-enabled true \
    --v2-signing-enabled true \
    --v3-signing-enabled false \
    --out "$OUT_APK" \
    "$BUILD/aligned.apk"

"$BT/apksigner" verify --min-sdk-version 21 --verbose "$OUT_APK"
ls -lh "$OUT_APK"
