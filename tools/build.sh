#!/usr/bin/env bash
set -euo pipefail

export PATH="/data/user/0/com.agy/files/usr/bin:/data/user/0/com.agy/files/usr/lib/jvm/java-21-openjdk/bin:$PATH"
export HOME="/data/user/0/com.agy/files"

PROJ="/data/user/0/com.agy/files/.gemini/antigravity-app/scratch/VideoFetch"
APP="$PROJ/app"
DEPS="$PROJ/build-deps"
UNPACKED="$DEPS/unpacked"
ANDROID_JAR="$DEPS/sdk/android.jar"
BUILD="$PROJ/build"
EXTRA="$BUILD/extra"
OUT_APK="/storage/emulated/0/Download/SenseiDown.apk"
KEYSTORE="$PROJ/tools/videofetch.jks"

echo "=== 1. Preparing build directories ==="
rm -rf "$BUILD"
mkdir -p "$BUILD/compiled_res" "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$EXTRA/lib/arm64-v8a"
mkdir -p "$APP/res/raw"

# Bundle the latest yt-dlp (2026.12.12) if downloaded, otherwise fall back to AAR copy
if [ -f "$DEPS/ytdlp-latest" ]; then
  cp -f "$DEPS/ytdlp-latest" "$APP/res/raw/ytdlp"
else
  cp -f "$UNPACKED/library/res/raw/ytdlp" "$APP/res/raw/ytdlp"
fi

# Copy arm64-v8a native libs (Python + QuickJS + FFmpeg + FFprobe + Aria2c + SenseiSR AI Vulkan)
cp -f "$UNPACKED/library/jni/arm64-v8a/"*.so "$EXTRA/lib/arm64-v8a/"
cp -f "$UNPACKED/ffmpeg/jni/arm64-v8a/"*.so "$EXTRA/lib/arm64-v8a/"
cp -f "$UNPACKED/aria2c/jni/arm64-v8a/"*.so "$EXTRA/lib/arm64-v8a/"
cp -f "$DEPS/senseisr/arm64-v8a/libsenseisr.so" "$EXTRA/lib/arm64-v8a/"

echo "=== 2. Compiling resources with aapt2 ==="
aapt2 compile --dir "$APP/res" -o "$BUILD/compiled_res/res.zip"

echo "=== 3. Linking resources & generating R.java ==="
aapt2 link \
  -I "$ANDROID_JAR" \
  --manifest "$APP/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  --extra-packages com.yausername.youtubedl_android:com.yausername.ffmpeg:com.yausername.aria2c \
  --min-sdk-version 24 \
  --target-sdk-version 34 \
  --version-code 61 \
  --version-name "10.3.0" \
  --auto-add-overlay \
  -0 .raw \
  -o "$BUILD/base.apk" \
  "$BUILD/compiled_res/res.zip"

echo "=== 4. Compiling Java sources ==="
CP="$ANDROID_JAR"
CP="$CP:$UNPACKED/common/classes.jar"
CP="$CP:$UNPACKED/library/classes.jar"
CP="$CP:$UNPACKED/ffmpeg/classes.jar"
CP="$CP:$UNPACKED/aria2c/classes.jar"
for j in "$DEPS/jars/"*.jar; do
  CP="$CP:$j"
done

find "$BUILD/gen" "$APP/src" -name "*.java" > "$BUILD/sources.txt"
javac --release 11 -encoding UTF-8 -Xlint:deprecation -cp "$CP" -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "=== 5. Converting classes & libraries to DEX with d8 ==="
jar cf "$BUILD/app.jar" -C "$BUILD/classes" .

DEX_INPUTS=("$BUILD/app.jar" "$UNPACKED/common/classes.jar" "$UNPACKED/library/classes.jar" "$UNPACKED/ffmpeg/classes.jar" "$UNPACKED/aria2c/classes.jar")
for j in "$DEPS/jars/"*.jar; do
  DEX_INPUTS+=("$j")
done

# Note: pass --min-api 24 so modern bytecode/lambdas desugar cleanly
d8 --release --min-api 24 --lib "$ANDROID_JAR" --output "$BUILD/dex" "${DEX_INPUTS[@]}"
cp -f "$BUILD/dex/"*.dex "$EXTRA/"
ls -lh "$BUILD/dex/"

echo "=== 6. Packaging & 16KB-aligning APK ==="
mkdir -p "$BUILD/tools_cls"
javac --release 11 -d "$BUILD/tools_cls" "$PROJ/tools/AlignApk.java"
java -cp "$BUILD/tools_cls" AlignApk "$BUILD/base.apk" "$BUILD/aligned.apk" "$EXTRA"

# Load local signing credentials if present (gitignored)
if [ -f "$PROJ/tools/.keystore.env" ]; then
  # shellcheck disable=SC1091
  . "$PROJ/tools/.keystore.env"
fi
KEYSTORE_PASS="${KEYSTORE_PASS:-senseidown_local}"
KEY_PASS="${KEY_PASS:-$KEYSTORE_PASS}"
KEY_ALIAS="${KEY_ALIAS:-senseidown}"

echo "=== 7. Generating keystore (if needed) & signing APK ==="
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass "$KEYSTORE_PASS" \
    -keypass "$KEY_PASS" \
    -alias "$KEY_ALIAS" \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=SenseiDown, OU=App, O=SenseiDown, L=Local, ST=Local, C=IN"
fi

apksigner sign \
  --ks "$KEYSTORE" \
  --ks-pass "pass:$KEYSTORE_PASS" \
  --key-pass "pass:$KEY_PASS" \
  --ks-key-alias "$KEY_ALIAS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --out "$BUILD/VideoFetch-signed.apk" \
  "$BUILD/aligned.apk"

echo "=== 8. Verifying APK ==="
apksigner verify --verbose --print-certs "$BUILD/VideoFetch-signed.apk"
cp -f "$BUILD/VideoFetch-signed.apk" "$OUT_APK"
ls -lh "$OUT_APK"
echo "BUILD_SUCCESS"
