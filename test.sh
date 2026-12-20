#!/bin/bash
set -eu
export PATH="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}/bin:$PATH"
mkdir -p build/tests
javac -cp build/jsoup.jar -d build/tests Test.java src/app/booky/{Book,Pages,Jacket,VoiceCatalog,PlaybackClock,WordMotion}.java
java -ea -cp build/tests:build/jsoup.jar app.booky.Test assets/alice.epub
