#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
SDK_ROOT="${ANDROID_SDK_ROOT:-$PWD/tools/sdk}"
ANDROID_JAR="${ANDROID_JAR:-$(find "$SDK_ROOT" -name android.jar -print -quit)}"
AAPT2="${AAPT2:-$(find "$SDK_ROOT" -name aapt2 -print -quit)}"
BT="$(dirname "$AAPT2")"
test -f "$ANDROID_JAR" && test -x "$AAPT2" || { echo "Install Android SDK platform 36 and build-tools 36 in tools/sdk, or set ANDROID_SDK_ROOT."; exit 1; }
VLC="$PWD/tools/libvlc"
test -f "$VLC/classes.jar" || { echo "LibVLC 3.6.5 is missing";exit 1; }
python3 scripts/check_release_inputs.py
rm -rf build/classes build/dex build/generated build/native
mkdir -p build/classes build/dex build/generated build/native/lib/arm64-v8a
"$AAPT2" compile --dir "$VLC/res" -o build/vlc-res.zip
rm -f build/base.apk build/aligned.apk build/action-camera-control.apk
"$AAPT2" link -I "$ANDROID_JAR" --manifest AndroidManifest.xml --java build/generated \
  --extra-packages org.videolan -A assets -R build/vlc-res.zip --auto-add-overlay -o build/base.apk
CP="$ANDROID_JAR:$VLC/classes.jar"
for f in "$VLC"/deps/*.jar; do CP="$CP:$f"; done
javac --release 8 -cp "$CP" -d build/classes $(find src/core src/android build/generated -name '*.java' ! -name Cli.java)
jar cf build/classes.jar -C build/classes .
"$BT/d8" --min-api 26 --lib "$ANDROID_JAR" --output build/dex build/classes.jar "$VLC/classes.jar" "$VLC"/deps/*.jar
(cd build/dex && zip -q -j ../base.apk classes*.dex)
cp "$VLC"/jni/arm64-v8a/*.so build/native/lib/arm64-v8a/
if command -v llvm-strip >/dev/null; then llvm-strip --strip-debug build/native/lib/arm64-v8a/*.so; fi
(cd build/native && zip -q -9 -r ../base.apk lib)
"$BT/zipalign" -f -p 4 build/base.apk build/aligned.apk
if [ ! -f tools/local-signing.p12 ]; then
    (umask 077; keytool -genkeypair -keystore tools/local-signing.p12 -storetype PKCS12 -storepass changeit -keypass changeit -alias actioncam -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Action Camera Control local build")
fi
"$BT/apksigner" sign --ks tools/local-signing.p12 --ks-pass pass:changeit --out build/action-camera-control.apk build/aligned.apk
"$BT/apksigner" verify --verbose build/action-camera-control.apk
python3 scripts/check_release_inputs.py build/action-camera-control.apk
"$AAPT2" dump badging build/action-camera-control.apk | sed -n '1,8p'
sha256sum build/action-camera-control.apk
