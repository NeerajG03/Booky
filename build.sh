#!/bin/bash
set -eu
cd "$(dirname "$0")"
export ANDROID_HOME=${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}
export PATH="$ANDROID_HOME/build-tools/36.0.0:${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}/bin:$PATH"
mkdir -p build
export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}
test -f build/jsoup.jar || curl -fsSL https://repo.maven.apache.org/maven2/org/jsoup/jsoup/1.18.3/jsoup-1.18.3.jar -o build/jsoup.jar
echo '5be1ccd3228ae5fd6eed1bd6d827bac2bc65b91c20e9957d16ea65f739f15302  build/jsoup.jar' | shasum -a 256 -c -
bash neural-deps.sh
if [[ ${1:-} == --deps-only ]]; then exit 0; fi
native-voices/gradlew -p native-voices --max-workers 5 assembleDebug
cp native-voices/build/outputs/apk/debug/Booky-debug.apk Booky.apk
apksigner verify Booky.apk
