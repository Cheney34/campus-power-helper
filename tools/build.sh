#!/usr/bin/env bash
#
# 不依赖 Gradle 的构建脚本：aapt2 -> javac -> d8 -> zip -> zipalign -> apksigner
#
# 用法：
#   ANDROID_HOME=~/Android/Sdk ./tools/build.sh
#   或显式指定：
#   ANDROID_JAR=/path/android.jar BT_DIR=/path/build-tools/34.0.0 ./tools/build.sh
#
# 产物：build/web-power-widget.apk
#
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

APP=app/src/main
OUT=build
mkdir -p "$OUT"

# ---------- 找 SDK ----------
if [ -z "${ANDROID_JAR:-}" ] || [ -z "${BT_DIR:-}" ]; then
    SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
    if [ -d "$SDK/build-tools" ]; then
        BT_DIR="${BT_DIR:-$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1)}"
        PLATFORM="$(ls -d "$SDK"/platforms/android-* 2>/dev/null | sort -V | tail -1)"
        ANDROID_JAR="${ANDROID_JAR:-$PLATFORM/android.jar}"
    fi
fi

if [ -z "${ANDROID_JAR:-}" ] || [ -z "${BT_DIR:-}" ] || [ ! -f "$ANDROID_JAR" ]; then
    echo "找不到 Android SDK（需要 build-tools 与 platforms/android-XX/android.jar）。"
    echo
    echo "  ANDROID_HOME=~/Android/Sdk $0"
    echo "  ANDROID_JAR=/path/to/android.jar BT_DIR=/path/to/build-tools/34.0.0 $0"
    exit 1
fi

# ---------- 签名 ----------
# 仓库不带私钥，按顺序取：
#   1. signing/keystore.properties（本地固定签名，signing/ 已在 .gitignore）
#   2. build/key.jks（沿用旧签名，覆盖安装用）
#   3. 生成一次性 build/debug.jks（只适合全新安装）
# 想临时换 key：KS=/path/to.jks KS_PASS=... KEY_PASS=... ALIAS=... ./tools/build.sh
KS_PROPS="$ROOT/signing/keystore.properties"
if [ -f "$KS_PROPS" ]; then
    prop() { sed -n "s/^$1=//p" "$KS_PROPS" | tr -d '\r'; }
    KS="${KS:-$ROOT/signing/$(prop storeFile)}"
    KS_PASS="${KS_PASS:-$(prop storePassword)}"
    KEY_PASS="${KEY_PASS:-$(prop keyPassword)}"
    ALIAS="${ALIAS:-$(prop keyAlias)}"
else
    KS="${KS:-$OUT/key.jks}"
    ALIAS="${ALIAS:-pw}"
fi
KS_PASS="${KS_PASS:-debugpass}"
KEY_PASS="${KEY_PASS:-$KS_PASS}"
if [ ! -f "$KS" ]; then
    KS="$OUT/debug.jks"
    if [ ! -f "$KS" ]; then
        echo "[0/6] 生成临时签名 key -> $KS"
        keytool -genkeypair -keystore "$KS" -alias "$ALIAS" -keyalg RSA -keysize 2048 \
            -validity 10000 -storepass "$KS_PASS" -keypass "$KEY_PASS" \
            -dname "CN=Web Power Widget, O=Open Source, C=CN" >/dev/null 2>&1
    fi
fi

rm -rf "$OUT/gen" "$OUT/classes" "$OUT/dex"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

echo "[1/6] aapt2 compile"
"$BT_DIR/aapt2" compile --dir "$APP/res" -o "$OUT/res.zip"

echo "[2/6] aapt2 link"
"$BT_DIR/aapt2" link -o "$OUT/base.apk" -I "$ANDROID_JAR" \
    --manifest "$APP/AndroidManifest.xml" \
    --java "$OUT/gen" --auto-add-overlay "$OUT/res.zip"

echo "[3/6] javac"
javac -source 8 -target 8 -nowarn -encoding UTF-8 -bootclasspath "$ANDROID_JAR" \
    -d "$OUT/classes" $(find "$APP/java" "$OUT/gen" -name '*.java')

echo "[4/6] d8"
"$BT_DIR/d8" --lib "$ANDROID_JAR" --min-api 23 --output "$OUT/dex" \
    $(find "$OUT/classes" -name '*.class')

echo "[5/6] zip dex"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT/dex" && zip -q ../unsigned.apk classes.dex)

echo "[6/6] align + sign"
"$BT_DIR/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
"$BT_DIR/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" \
    --ks-key-alias "$ALIAS" --key-pass "pass:$KEY_PASS" \
    --out "$OUT/web-power-widget.apk" "$OUT/aligned.apk"

ls -lh "$OUT/web-power-widget.apk"
echo "done"
