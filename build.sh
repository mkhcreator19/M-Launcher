#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

find_sdk() {
  for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
    if [ -n "$candidate" ] && [ -d "$candidate" ]; then
      echo "$candidate"
      return 0
    fi
  done
  return 1
}

find_ndk() {
  if [ -n "${ANDROID_NDK_HOME:-}" ] && [ -d "$ANDROID_NDK_HOME" ]; then
    echo "$ANDROID_NDK_HOME"
    return 0
  fi
  if [ -d "$1/ndk" ]; then
    local latest
    latest="$(ls -1 "$1/ndk" | sort -V | tail -n 1)"
    if [ -n "$latest" ] && [ -d "$1/ndk/$latest" ]; then
      echo "$1/ndk/$latest"
      return 0
    fi
  fi
  return 1
}

SDK="$(find_sdk || true)"
if [ -z "$SDK" ]; then
  echo "Android SDK not found. Set ANDROID_HOME or ANDROID_SDK_ROOT." >&2
  exit 1
fi
BUILD_TOOLS="${BUILD_TOOLS_DIR:-$SDK/build-tools/35.0.0}"
ANDROID_JAR="${ANDROID_JAR_PATH:-$SDK/platforms/android-35/android.jar}"

NDK="$(find_ndk "$SDK" || true)"
if [ -z "$NDK" ]; then
  echo "Android NDK not found. Set ANDROID_NDK_HOME or install an NDK under $SDK/ndk." >&2
  exit 1
fi
NDK_HOST=""
for host_dir in darwin-arm64 darwin-x86_64 linux-x86_64; do
  if [ -d "$NDK/toolchains/llvm/prebuilt/$host_dir/bin" ]; then
    NDK_HOST="$NDK/toolchains/llvm/prebuilt/$host_dir"
    break
  fi
done
if [ -z "$NDK_HOST" ]; then
  echo "No supported LLVM toolchain found in $NDK/toolchains/llvm/prebuilt." >&2
  exit 1
fi
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$NDK_HOST/bin/aarch64-linux-android26-clang"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_AR="$NDK_HOST/bin/llvm-ar"

if [ -z "${JAVA_HOME:-}" ] && [ -d "$(dirname "$ROOT")/.tools/jdk21/Contents/Home" ]; then
  JAVA_HOME="$(dirname "$ROOT")/.tools/jdk21/Contents/Home"
fi
if [ -n "${JAVA_HOME:-}" ]; then
  export JAVA_HOME
  export PATH="$JAVA_HOME/bin:$PATH"
fi
export PATH="$HOME/.cargo/bin:$PATH"

# Pass OFFLINE=1 to keep cargo from touching the network.
CARGO_OFFLINE=""
if [ "${OFFLINE:-0}" = "1" ]; then
  CARGO_OFFLINE="--offline"
fi

BUILD_DIR="$ROOT/build_apk"
DIST_DIR="$ROOT/dist"
KEYSTORE="$ROOT/mlauncher.keystore"
VERSION_FILE="$ROOT/version.env"

echo "==> [1/7] Running Rust unit tests..."
cd "$ROOT"
# shellcheck disable=SC2086
cargo test -p mlauncher-core $CARGO_OFFLINE

echo "==> [2/7] Building Rust arm64-v8a native library (16 KB aligned)..."
# shellcheck disable=SC2086
RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384 --remap-path-prefix=$ROOT=/mlauncher" \
  cargo build --release --target aarch64-linux-android -p mlauncher-android $CARGO_OFFLINE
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
