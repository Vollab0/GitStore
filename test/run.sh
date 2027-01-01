#!/usr/bin/env bash
# Tests the catalogue on a computer. Needs a JDK (17 or later); org.json comes from Android's own rendering library.
set -euo pipefail
cd "$(dirname "$0")/.."
V=17.1.1; JAR=out/layoutlib-$V.jar; mkdir -p out
[ -f "$JAR" ] || curl -fsSL -o "$JAR" "https://dl.google.com/dl/android/maven2/com/android/tools/layoutlib/layoutlib/$V/layoutlib-$V.jar"
echo "2b1b06df7dba7d448023305afcef7a97652a17dc3e0f531d61f01e652ce50bb1  $JAR" | sha256sum -c --quiet
S=src/io/github/vollab0/store
rm -rf out/test; mkdir -p out/test
javac -nowarn -Xlint:-options -encoding UTF-8 -cp "$JAR" -d out/test $S/{Notes,Item,GitHub,Catalog,Model,Pictures,Seal,SigningKey}.java test/io/github/vollab0/store/Tests.java
java -cp "out/test:$JAR" io.github.vollab0.store.Tests
