#!/usr/bin/env bash
#
# 构建 HyperGesture.apk，只用 Android SDK 自带的工具链（aapt2 / javac / d8 / zipalign / apksigner），
# 不依赖 Gradle：模块的依赖只有 android.jar 和编译期的 libxposed API 102。
#
#   ./apk/build.sh            调试签名（仓库里固定的密钥，签名可复现）
#   ./apk/build.sh --release  用 signing/release.jks 发布密钥
#   ANDROID_HOME=/path ./apk/build.sh
#
# 产物：out/HyperGesture.apk
#
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
SRC="$HERE/src"
LIBS="$HERE/libs"
LIBX="$LIBS/libxposed-api-102.jar"
RES="$SRC/resources"
OUT="$ROOT/out"
WORK="$OUT/build"
MIN_SDK=34
TARGET_SDK=36

# 版本号只有一个来源：apk/version.properties。算法见 tools/version.py。
VERSION_NAME="${HYPERGESTURE_VERSION:-$(sed -n 's/^version[[:space:]]*=[[:space:]]*//p' \
  "$HERE/version.properties" | head -1)}"
VERSION_NAME="${VERSION_NAME:-1.0.0-beta.1}"
if [ -n "${HYPERGESTURE_VERSION_CODE:-}" ]; then
  VERSION_CODE="$HYPERGESTURE_VERSION_CODE"
elif command -v python3 >/dev/null 2>&1; then
  VERSION_CODE=$(python3 "$ROOT/tools/version.py" code "$VERSION_NAME")
else
  VERSION_CODE=$(printf '%s' "$VERSION_NAME" | awk -F'[.-]' '{
    base = $1 * 10000 + $2 * 100 + $3 * 10;
    print ($4 == "beta") ? base + $5 : base + 9 }')
fi
if [ "${1:-}" = "--version" ]; then
  echo "$VERSION_NAME $VERSION_CODE"
  exit 0
fi

echo "版本  ${VERSION_NAME}（${VERSION_CODE}）"

# 调试签名的证书指纹（apk/keys/debug-cert.pem）。换密钥会直接构建失败，
# 而不是产出一个装不上去（INSTALL_FAILED_UPDATE_INCOMPATIBLE）的包。
DEBUG_CERT_SHA256="1e3a6df5faa3ab3e6addf78176a5679b750d8c4ff00a983a8a713401abdfa671"

# ---------------------------------------------------------------- 环境
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
if [ ! -d "$SDK" ]; then
  echo "找不到 Android SDK，设 ANDROID_HOME 或装到默认位置" >&2
  exit 1
fi
PLATFORM="$SDK/platforms/android-$TARGET_SDK"
[ -d "$PLATFORM" ] || PLATFORM="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)"
if [ -d "$SDK/build-tools/$TARGET_SDK.0.0" ]; then
  BT="$SDK/build-tools/$TARGET_SDK.0.0"
else
  BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
fi
AJAR="$PLATFORM/android.jar"
[ -f "$AJAR" ] || { echo "缺 android.jar：$AJAR" >&2; exit 1; }
[ -f "$LIBX" ] || { echo "缺 $LIBX（libxposed API 102，只在编译期使用）" >&2; exit 1; }

AAPT2="$BT/aapt2"
D8="$BT/d8"
ZIPALIGN="$BT/zipalign"
APKSIGNER="$BT/apksigner"

echo "SDK   $SDK"
echo "平台  $PLATFORM"
echo "工具  $BT"

# ---------------------------------------------------------------- 清理
rm -rf "$WORK"
mkdir -p "$WORK/res" "$WORK/gen" "$WORK/classes" "$WORK/dex" "$WORK/gen-src/com/mws/hypergesture/rt"

# ---------------------------------------------------------------- 1. 资源
echo "[1/5] aapt2 编译资源"
"$AAPT2" compile --dir "$SRC/res" -o "$WORK/res.zip"

echo "[2/5] aapt2 链接"
# 空目录 git 不跟踪，干净检出时 assets 可能不存在；aapt2 对不存在的 -A 目录会直接报错。
ASSETS="$SRC/assets"
if [ ! -d "$ASSETS" ]; then
  ASSETS="$WORK/assets"
  mkdir -p "$ASSETS"
fi
"$AAPT2" link \
  -o "$WORK/base.apk" \
  -I "$AJAR" \
  --manifest "$SRC/AndroidManifest.xml" \
  -R "$WORK/res.zip" \
  -A "$ASSETS" \
  --java "$WORK/gen" \
  --min-sdk-version "$MIN_SDK" \
  --target-sdk-version "$TARGET_SDK" \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  --auto-add-overlay

# ---------------------------------------------------------------- 2. Java
echo "[3/5] 编译 Java"
# 版本常量在构建时写进代码：注入进程里读不到自己的 PackageInfo（那是宿主进程的包）。
cat > "$WORK/gen-src/com/mws/hypergesture/rt/BuildInfo.java" <<EOF
package com.mws.hypergesture.rt;

/** 构建时写入，别手改（见 apk/build.sh）。 */
public final class BuildInfo {
    public static final String VERSION = "$VERSION_NAME";
    public static final int CODE = $VERSION_CODE;

    private BuildInfo() {
    }
}
EOF
find "$SRC/java" -name '*.java' -print0 > "$WORK/java.list"
printf '%s\0' "$WORK/gen-src/com/mws/hypergesture/rt/BuildInfo.java" >> "$WORK/java.list"
# aapt2 生成的 R.java（设置页引用 R.drawable.logo_* / mipmap 图标）
R_JAVA=$(find "$WORK/gen" -name 'R.java' | head -1)
[ -n "$R_JAVA" ] && printf '%s\0' "$R_JAVA" >> "$WORK/java.list"
# libxposed API 只在编译期需要，运行时由框架提供。
xargs -0 javac -nowarn --release 11 \
  -cp "$AJAR:$LIBX" \
  -d "$WORK/classes" < "$WORK/java.list"

# 防御：框架 API 与框架类绝不能被打进 APK。
if find "$WORK/classes" -path '*io/github/libxposed*' -name '*.class' 2>/dev/null | grep -q .; then
  echo "错误：libxposed API 被编进了 APK（应当是 compileOnly）" >&2
  exit 1
fi

# ---------------------------------------------------------------- 3. dex
echo "[4/5] d8"
find "$WORK/classes" -name '*.class' -print0 > "$WORK/class.list"
xargs -0 "$D8" --release --min-api "$MIN_SDK" \
  --lib "$AJAR" --lib "$LIBX" \
  --output "$WORK/dex" < "$WORK/class.list"

# ---------------------------------------------------------------- 4. 打包
echo "[5/5] 打包与签名"
UNSIGNED="$WORK/unsigned.apk"
cp "$WORK/base.apk" "$UNSIGNED"
# 固定时间戳：同样的源码打出的包逐字节相同。
find "$WORK/dex" -type f -exec touch -t 200001010000 {} + 2>/dev/null || true
(cd "$WORK/dex" && zip -q -X "$UNSIGNED" classes*.dex)
# API 102 的元数据必须落在 APK 根的 META-INF/xposed/ 下：java_init.list 是入口，
# scope.list 是作用域，module.prop 是版本与兼容性。aapt2 不认识它们，只能手动放。
if [ -d "$RES/META-INF" ]; then
  find "$RES/META-INF" -exec touch -t 200001010000 {} + 2>/dev/null || true
  (cd "$RES" && zip -q -X -r "$UNSIGNED" META-INF)
else
  echo "错误：缺 $RES/META-INF/xposed/，模块不会被框架识别" >&2
  exit 1
fi

ALIGNED="$WORK/aligned.apk"
"$ZIPALIGN" -f -p 4 "$UNSIGNED" "$ALIGNED"

SIGNED="$OUT/HyperGesture.apk"
if [ "${1:-}" = "--release" ]; then
  KS="${RELEASE_KEYSTORE:-$ROOT/signing/release.jks}"
  [ -f "$KS" ] || { echo "缺 $KS（见 signing/README.md）" >&2; exit 1; }
  PASS="${KEYSTORE_PASSWORD:-$(cat "$ROOT/signing/password" 2>/dev/null || echo changeme)}"
  ALIAS="${KEY_ALIAS:-hypergesture}"
  "$APKSIGNER" sign --ks "$KS" --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
    --ks-key-alias "$ALIAS" \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
    --out "$SIGNED" "$ALIGNED"
  echo "  发布签名（$KS）"
else
  KEY="$HERE/keys/debug-key.pk8"
  CERT="$HERE/keys/debug-cert.pem"
  [ -f "$KEY" ] && [ -f "$CERT" ] || {
    echo "缺 $KEY / $CERT —— 调试密钥必须跟着仓库走，否则签名不固定" >&2
    exit 1
  }
  if [ -f "$HERE/keys/debug-key.pem" ]; then
    A=$(openssl pkey -in "$HERE/keys/debug-key.pem" -pubout 2>/dev/null | openssl dgst -sha256 || true)
    B=$(openssl pkey -in "$KEY" -inform DER -pubout 2>/dev/null | openssl dgst -sha256 || true)
    if [ -n "$A" ] && [ -n "$B" ] && [ "$A" != "$B" ]; then
      echo "错误：apk/keys/debug-key.pem 与 debug-key.pk8 不是同一把钥匙" >&2
      exit 1
    fi
  fi
  "$APKSIGNER" sign --key "$KEY" --cert "$CERT" \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
    --out "$SIGNED" "$ALIGNED"
  echo "  调试签名（apk/keys/debug-cert.pem）"
fi

"$APKSIGNER" verify --print-certs "$SIGNED" | head -4

if [ "${1:-}" != "--release" ]; then
  GOT=$("$APKSIGNER" verify --print-certs "$SIGNED" \
        | awk '/certificate SHA-256 digest/ {print tolower($NF); exit}')
  if [ "$GOT" != "$DEBUG_CERT_SHA256" ]; then
    echo "错误：调试签名指纹与钉住的不一致" >&2
    echo "  期望 $DEBUG_CERT_SHA256" >&2
    echo "  实际 $GOT" >&2
    exit 1
  fi
  echo "  指纹已核对：$GOT"
fi

SIZE=$(du -h "$SIGNED" | cut -f1)
echo
echo "完成：${SIGNED}（${SIZE}）"
echo "装：adb install -r \"$SIGNED\""
echo "校验：$AAPT2 dump badging \"$SIGNED\" | head -3"
