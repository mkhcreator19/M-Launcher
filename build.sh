#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
JAVA_HOME="$(dirname "$ROOT")/.tools/jdk21/Contents/Home"
SDK="/Users/mackhanhho/Library/Android/sdk"
BUILD_TOOLS="$SDK/build-tools/35.0.0"
ANDROID_JAR="$SDK/platforms/android-35/android.jar"

export PATH="$JAVA_HOME/bin:$HOME/.cargo/bin:$PATH"

BUILD_DIR="$ROOT/build_apk"
DIST_DIR="$ROOT/dist"
KEYSTORE="$ROOT/mlauncher.keystore"
VERSION_FILE="$ROOT/version.env"

echo "==> [1/7] Running Rust unit tests..."
cd "$ROOT"
cargo test -p mlauncher-core --offline

echo "==> [2/7] Building Rust arm64-v8a native library (16 KB aligned)..."
RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384 --remap-path-prefix=$ROOT=/mlauncher" \
  cargo build --release --target aarch64-linux-android -p mlauncher-android --offline
SO_PATH="$ROOT/target/aarch64-linux-android/release/libmlauncher.so"
ls -lh "$SO_PATH"

# Load & auto-bump patch version only after Rust checks/build succeed (set NO_BUMP=1 to rebuild same patch)
if [ -f "$VERSION_FILE" ]; then
  # shellcheck disable=SC1090
  source "$VERSION_FILE"
else
  MAJOR=1
  MINOR=0
  PATCH=0
  VERSION_CODE=1
fi
if [ "${NO_BUMP:-0}" != "1" ]; then
  PATCH=$((PATCH + 1))
  VERSION_CODE=$((VERSION_CODE + 1))
fi
VERSION_NAME="${MAJOR}.${MINOR}.${PATCH}"
echo "==> Version: v${VERSION_NAME} (Build ${VERSION_CODE})"

python3 - "$ROOT/android/AndroidManifest.xml" "$VERSION_CODE" "$VERSION_NAME" <<'PYEOF'
import re, sys
path, vcode, vname = sys.argv[1], sys.argv[2], sys.argv[3]
text = open(path, "r", encoding="utf-8").read()
text = re.sub(r'android:versionCode="\d+"', f'android:versionCode="{vcode}"', text, count=1)
text = re.sub(r'android:versionName="[^"]+"', f'android:versionName="{vname}"', text, count=1)
open(path, "w", encoding="utf-8").write(text)
PYEOF

echo "==> [3/7] Compiling Android resources with aapt2..."
rm -rf "$BUILD_DIR"
mkdir -p "$BUILD_DIR/gen" "$BUILD_DIR/classes" "$BUILD_DIR/dex" "$BUILD_DIR/apk_stage/lib/arm64-v8a" "$DIST_DIR"

"$BUILD_TOOLS/aapt2" compile --dir "$ROOT/android/res" -o "$BUILD_DIR/res.zip"
"$BUILD_TOOLS/aapt2" link \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/android/AndroidManifest.xml" \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  --java "$BUILD_DIR/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 35 \
  --auto-add-overlay \
  -o "$BUILD_DIR/unsigned.apk" \
  "$BUILD_DIR/res.zip"

echo "==> [4/7] Compiling Java sources with javac 21 (--release 11)..."
JAVA_FILES=()
while IFS= read -r -d '' f; do
  JAVA_FILES+=("$f")
done < <(find "$ROOT/android/src" "$BUILD_DIR/gen" -name "*.java" -print0)
javac --release 11 -Xlint:deprecation -cp "$ANDROID_JAR" -d "$BUILD_DIR/classes" "${JAVA_FILES[@]}"

echo "==> [5/7] Converting bytecode to DEX with d8..."
CLASS_FILES=()
while IFS= read -r -d '' f; do
  CLASS_FILES+=("$f")
done < <(find "$BUILD_DIR/classes" -name "*.class" -print0)
"$BUILD_TOOLS/d8" --min-api 26 --lib "$ANDROID_JAR" --output "$BUILD_DIR/dex" "${CLASS_FILES[@]}"

echo "==> [6/7] Packaging classes.dex & uncompressed libmlauncher.so..."
cp "$BUILD_DIR/dex/classes.dex" "$BUILD_DIR/apk_stage/classes.dex"
cp "$SO_PATH" "$BUILD_DIR/apk_stage/lib/arm64-v8a/libmlauncher.so"
(
  cd "$BUILD_DIR/apk_stage"
  zip -q -u "$BUILD_DIR/unsigned.apk" classes.dex
  # Store .so UNCOMPRESSED for extractNativeLibs="false" + 16 KB page alignment
  zip -q -0 -u "$BUILD_DIR/unsigned.apk" lib/arm64-v8a/libmlauncher.so
)

echo "==> [7/7] Zipaligning (16 KB ELF page boundary) & signing APK..."
"$BUILD_TOOLS/zipalign" -P 16 -f 4 "$BUILD_DIR/unsigned.apk" "$BUILD_DIR/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v -keystore "$KEYSTORE" -storepass android -alias mlauncher \
    -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=M Launcher, OU=App, O=M Launcher, L=HCMC, S=VN, C=VN" >/dev/null 2>&1
fi

VERSIONED_APK="$DIST_DIR/M-Launcher-v${VERSION_NAME}.apk"
"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:android \
  --key-pass pass:android \
  --ks-key-alias mlauncher \
  --out "$VERSIONED_APK" \
  "$BUILD_DIR/aligned.apk"

"$BUILD_TOOLS/apksigner" verify --verbose "$VERSIONED_APK"
cp "$VERSIONED_APK" "$DIST_DIR/M-Launcher.apk"

# Persist bumped version only after signing & verification succeed
cat > "$VERSION_FILE" <<EOF
MAJOR=$MAJOR
MINOR=$MINOR
PATCH=$PATCH
VERSION_CODE=$VERSION_CODE
EOF

ls -lh "$VERSIONED_APK" "$DIST_DIR/M-Launcher.apk"
echo "==> SUCCESS: v${VERSION_NAME} (Build ${VERSION_CODE}) -> $VERSIONED_APK"
