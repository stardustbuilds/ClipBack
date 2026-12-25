#!/bin/bash
# Builds ClipBack without Gradle: aapt2 -> kotlinc -> d8 -> zipalign -> apksigner.
# Usage: build.sh [release|test]. Needs ANDROID_SDK, KOTLIN (kotlinc's folder), KEYSTORE and KEYPASS.
set -euo pipefail
cd "$(dirname "$0")"
KIND=${1:-release}; BT=$ANDROID_SDK/build-tools/37.0.0; JAR=$ANDROID_SDK/platforms/android-37.0/android.jar
OUT=out/$KIND; rm -rf "$OUT"; mkdir -p "$OUT"/{gen,classes,dex,stage}
SRC="src/main/kotlin"; ABI=arm64-v8a; LIBS=src/main/jniLibs; FLAGS=""
SOURCES=$(find $SRC -name '*.kt')
if [ "$KIND" = test ]; then  # Emulator build: x86_64 libraries and a file instead of the microphone.
  ABI=x86_64; LIBS=${TEST_LIBS:?}; FLAGS="--debug-mode"
  SOURCES="$(echo "$SOURCES" | grep -v audio/Inputs.kt) $(find src/emulator/kotlin -name '*.kt')"
fi
sed 's/<manifest /<manifest package="app.clipback" /' src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"
"$BT/aapt2" compile --dir src/main/res -o "$OUT/res.zip"
"$BT/aapt2" link -I "$JAR" --manifest "$OUT/AndroidManifest.xml" --java "$OUT/gen" --min-sdk-version 29 --target-sdk-version 37 \
  --version-code 1 --version-name 1.0 $FLAGS -A src/main/assets -o "$OUT/base.apk" "$OUT/res.zip" --auto-add-overlay
javac -nowarn -d "$OUT/classes" -cp "$JAR" $(find "$OUT/gen" -name '*.java')
"$KOTLIN/bin/kotlinc" -nowarn -no-jdk -no-reflect -jvm-target 17 -cp "$JAR:$OUT/classes" -d "$OUT/classes" $SOURCES
"$BT/d8" --release --min-api 29 --lib "$JAR" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class') "$KOTLIN/lib/kotlin-stdlib.jar"
mkdir -p "$OUT/stage/lib/$ABI"; cp $LIBS/$ABI/*.so "$OUT/stage/lib/$ABI/"; cp "$OUT"/dex/*.dex "$OUT/stage/"
cp "$OUT/base.apk" "$OUT/raw.apk"; (cd "$OUT/stage" && zip -q ../raw.apk *.dex && zip -q -0 ../raw.apk lib/$ABI/*.so)
"$BT/zipalign" -f -P 16 4 "$OUT/raw.apk" "$OUT/aligned.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass env:KEYPASS --out "$OUT/ClipBack.apk" "$OUT/aligned.apk"
"$BT/apksigner" verify "$OUT/ClipBack.apk"; ls -la "$OUT/ClipBack.apk"
