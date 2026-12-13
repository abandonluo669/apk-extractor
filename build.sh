#!/bin/bash
set -e
TC=$HOME/workspace/android_toolchain
export JAVA_HOME=$TC/jdk17
export PATH=$JAVA_HOME/bin:$PATH
BT=$TC/sdk/build-tools/34.0.0
ANDROID_JAR=$TC/sdk/platforms/android-34/android.jar
cd $HOME/workspace/apk_extractor
rm -rf build && mkdir -p build/res build/classes build/dex
$BT/aapt2 compile --dir res -o build/res.zip
$BT/aapt2 link -o build/app-unsigned.apk -I $ANDROID_JAR --manifest AndroidManifest.xml build/res.zip --java build/gen
mkdir -p build/gen
find src build/gen -name "*.java" > build/sources.txt
$JAVA_HOME/bin/javac -encoding UTF-8 -source 8 -target 8 -classpath $ANDROID_JAR -d build/classes @build/sources.txt
$BT/d8 --lib $ANDROID_JAR --min-api 26 --output build/dex $(find build/classes -name "*.class")
cd build && zip -q app-unsigned.apk -j dex/classes.dex && cd ..
$BT/zipalign -f 4 build/app-unsigned.apk build/app-aligned.apk
if [ ! -f debug.keystore ]; then
  $JAVA_HOME/bin/keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias debug -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Debug,O=AbandonLuo,C=CN"
fi
mkdir -p $HOME/workspace/your_files
$BT/apksigner sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android --out $HOME/workspace/your_files/apk_extractor.apk build/app-aligned.apk
echo BUILD_OK
