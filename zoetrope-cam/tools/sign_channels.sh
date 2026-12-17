#!/usr/bin/env bash
# 给 myapp / play 变体重签。
#
# 为什么需要这一步：
#   app/build.gradle 里 buildTypes.debug 显式写了 signingConfig = debug，
#   而 AGP 的合并优先级是「buildType 的显式值 > productFlavor 的显式值」。
#   于是 assembleMyappDebug / assemblePlayDebug 出来的包签名全都是调试密钥，
#   与线上 v1.x（myapp=Zoetrope App Signing / play=Zoetrope Upload）不一致，
#   已安装用户会直接撞上 INSTALL_FAILED_UPDATE_INCOMPATIBLE。
#   这里在构建之后用 apksigner 按渠道重签，和 v1.25 之前的做法一致。
#
# 用法：
#   JAVA_HOME=... ./tools/sign_channels.sh
set -euo pipefail

cd "$(dirname "$0")/.."
ROOT="$(pwd)"

# Android SDK 位置：优先 ANDROID_SDK_ROOT / ANDROID_HOME，其次 Windows 默认安装路径
if [ -z "${ANDROID_SDK_ROOT:-}" ]; then
  ANDROID_SDK_ROOT="${ANDROID_HOME:-${LOCALAPPDATA:-$HOME/AppData/Local}/Android/Sdk}"
fi
SDK="$ANDROID_SDK_ROOT"
BUILD_TOOLS="$SDK/build-tools/36.0.0"
APKSIGNER="$BUILD_TOOLS/apksigner.bat"

OUT="$ROOT/app/build/outputs/apk"
DIST="$ROOT/../"

KS_PROPS="$ROOT/keystore.properties"
[ -f "$KS_PROPS" ] || { echo "缺少 keystore.properties"; exit 1; }
get_prop() { grep -E "^$1=" "$KS_PROPS" | head -1 | cut -d= -f2-; }

APP_KS="$ROOT/$(get_prop storeFile)"
APP_ALIAS="$(get_prop keyAlias)"
APP_PASS="$(get_prop storePassword)"

UPLOAD_KS="$ROOT/$(get_prop uploadStoreFile)"
UPLOAD_ALIAS="$(get_prop uploadKeyAlias)"
UPLOAD_PASS="$(get_prop uploadStorePassword)"

sign() { # $1=in $2=out $3=ks $4=alias $5=pass
  echo "  重签 -> $(basename "$2")"
  "$APKSIGNER" sign \
    --ks "$3" --ks-key-alias "$4" \
    --ks-pass "pass:$5" --key-pass "pass:$5" \
    --out "$2" "$1"
  "$APKSIGNER" verify --print-certs "$2" | grep -m1 "certificate DN"
}

echo "[1/2] myapp 变体（应用签名密钥）"
sign "$OUT/myapp/debug/app-myapp-debug.apk" \
     "$OUT/myapp/debug/app-myapp-signed.apk" \
     "$APP_KS" "$APP_ALIAS" "$APP_PASS"
cp -f "$OUT/myapp/debug/app-myapp-signed.apk" "$DIST/画胶相机_v2.5_myapp.apk"

echo "[2/2] play 变体（上传密钥）"
sign "$OUT/play/debug/app-play-debug.apk" \
     "$OUT/play/debug/app-play-signed.apk" \
     "$UPLOAD_KS" "$UPLOAD_ALIAS" "$UPLOAD_PASS"
cp -f "$OUT/play/debug/app-play-signed.apk" "$DIST/画胶相机_v2.5_play_测试安装.apk"

echo "完成。"
