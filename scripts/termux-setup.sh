#!/data/data/com.termux/files/usr/bin/bash
# Setup build lokal Beresin di Termux (HP/tablet ARM64).
# Jalankan sekali dari root proyek:  bash scripts/termux-setup.sh
# Setelah itu:                       ./gradlew assembleDebug
#
# Tool build resmi Google (aapt2, NDK) cuma ada untuk x86_64, jadi di sini
# diganti build komunitas ARM64 dari github.com/lzhiyong.
set -euo pipefail

if [ -z "${TERMUX_VERSION:-}" ]; then
    echo "Skrip ini khusus Termux. Di laptop cukup pakai Android SDK biasa." >&2
    exit 1
fi
if [ "$(uname -m)" != "aarch64" ]; then
    echo "Butuh perangkat ARM64 (aarch64), ini $(uname -m)." >&2
    exit 1
fi

PROJECT_DIR="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-$HOME/android-sdk}"
DL="$SDK/.download"

CMDLINE_TOOLS_URL="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
SDK_TOOLS_URL="https://github.com/lzhiyong/android-sdk-tools/releases/download/35.0.2/android-sdk-tools-static-aarch64.zip"
NDK_URL="https://github.com/lzhiyong/termux-ndk/releases/download/android-ndk/android-ndk-r30-aarch64.tar.xz"
WRAPPER_JAR_URL="https://raw.githubusercontent.com/gradle/gradle/v8.11.1/gradle/wrapper/gradle-wrapper.jar"

step() { printf '\n==> %s\n' "$1"; }

step "Paket Termux"
pkg install -y openjdk-17 cmake ninja git curl unzip tar xz-utils

mkdir -p "$SDK" "$DL"

step "Android SDK command-line tools"
if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
    curl -fL -o "$DL/cmdline-tools.zip" "$CMDLINE_TOOLS_URL"
    rm -rf "$DL/cmdline-tools" "$SDK/cmdline-tools/latest"
    unzip -q "$DL/cmdline-tools.zip" -d "$DL"
    mkdir -p "$SDK/cmdline-tools"
    mv "$DL/cmdline-tools" "$SDK/cmdline-tools/latest"
fi

step "Platform & build-tools"
SDKMANAGER="$SDK/cmdline-tools/latest/bin/sdkmanager"
yes | "$SDKMANAGER" --sdk_root="$SDK" --licenses >/dev/null || true
"$SDKMANAGER" --sdk_root="$SDK" "platforms;android-35" "build-tools;34.0.0" "build-tools;35.0.0"

step "Build-tools ARM64 (aapt2, aidl, zipalign)"
curl -fL -o "$DL/sdk-tools.zip" "$SDK_TOOLS_URL"
rm -rf "$DL/sdk-tools"
unzip -q "$DL/sdk-tools.zip" -d "$DL/sdk-tools"
mkdir -p "$SDK/arm64-tools"
cp "$DL/sdk-tools/build-tools/"* "$SDK/arm64-tools/"
chmod +x "$SDK/arm64-tools/"*
# Timpa binary x86_64 bawaan sdkmanager supaya yang dipanggil AGP bisa jalan.
for dir in "$SDK"/build-tools/*/; do
    for tool in aapt aapt2 aidl zipalign dexdump split-select; do
        cp "$SDK/arm64-tools/$tool" "$dir$tool"
    done
done

step "NDK ARM64"
NDK="$SDK/ndk-arm64"
if [ ! -f "$NDK/source.properties" ]; then
    curl -fL -o "$DL/ndk.tar.xz" "$NDK_URL"
    rm -rf "$DL/ndk" "$NDK"
    mkdir -p "$DL/ndk"
    tar -xJf "$DL/ndk.tar.xz" -C "$DL/ndk"
    props="$(find "$DL/ndk" -maxdepth 2 -name source.properties | head -n 1)"
    if [ -z "$props" ]; then
        echo "source.properties NDK tidak ketemu, struktur arsip berubah?" >&2
        exit 1
    fi
    mv "$(dirname "$props")" "$NDK"
fi
grep Pkg.Revision "$NDK/source.properties"

step "Konfigurasi Gradle"
# Di ~/.gradle supaya tidak ikut ke-commit dan tidak mengganggu build di laptop.
mkdir -p "$HOME/.gradle"
GRADLE_PROPS="$HOME/.gradle/gradle.properties"
touch "$GRADLE_PROPS"
sed -i '/^android\.aapt2FromMavenOverride=/d' "$GRADLE_PROPS"
echo "android.aapt2FromMavenOverride=$SDK/arm64-tools/aapt2" >> "$GRADLE_PROPS"

LOCAL_PROPS="$PROJECT_DIR/local.properties"
touch "$LOCAL_PROPS"
sed -i '/^sdk\.dir=/d;/^ndk\.dir=/d' "$LOCAL_PROPS"
printf 'sdk.dir=%s\nndk.dir=%s\n' "$SDK" "$NDK" >> "$LOCAL_PROPS"

# gradle-wrapper.jar di-gitignore, jadi clone baru tidak punya.
if [ ! -f "$PROJECT_DIR/gradle/wrapper/gradle-wrapper.jar" ]; then
    curl -fL -o "$PROJECT_DIR/gradle/wrapper/gradle-wrapper.jar" "$WRAPPER_JAR_URL"
fi
chmod +x "$PROJECT_DIR/gradlew"

rm -rf "$DL"

step "Selesai"
cat <<EOF
SDK : $SDK
NDK : $NDK

Build   : ./gradlew assembleDebug
APK     : app/build/outputs/apk/debug/app-debug.apk
Install : termux-setup-storage, lalu
          cp app/build/outputs/apk/debug/app-debug.apk ~/storage/downloads/

Kalau build mati di tengah jalan (proses di-kill Android), matikan dulu
phantom process killer: Developer options > "Disable child process restrictions".
EOF
