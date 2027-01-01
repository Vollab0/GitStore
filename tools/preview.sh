#!/usr/bin/env bash
# Draws the pages into out/preview without a phone. ANDROID_HOME needs cmdline-tools/latest.
# LAYOUTLIB: folder with layoutlib-*.jar, and in x/ the contents of layoutlib-runtime (and of layoutlib-resources in x/fw),
# plus layoutlib-api.jar and ninepatch.jar, all from dl.google.com/dl/android/maven2/com/android/tools. In x/fw/res, delete the values
# files with <java-symbol>, <public> or <staging-public-group>. SHOTS: folder with an icon per app (GymSession.png) and pictures/.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?}" "${LAYOUTLIB:?}" "${SHOTS:?}"
L="$ANDROID_HOME/cmdline-tools/latest/lib"
CP="$LAYOUTLIB/layoutlib-api.jar:$LAYOUTLIB/ninepatch.jar:$(ls "$LAYOUTLIB"/layoutlib-[0-9]*.jar):$(find "$L/sdk-common" "$L/layoutlib-api" "$L/common" "$L/external" "$L/annotations" -name '*.jar' ! -name 'kotlin-compiler*' | tr '\n' ':')"
rm -rf out/pv out/preview; mkdir -p out/pv out/preview
javac -nowarn -encoding UTF-8 -cp "$CP" -d out/pv src/io/github/vollab0/store/{Notes,Item,Model,Pill,Pull,Motion,Selector,Screens,GitHub,Pictures,Seal,SigningKey}.java out/apk/gen/io/github/vollab0/store/R.java tools/Preview.java
java -Djava.awt.headless=true -cp "out/pv:$CP" io.github.vollab0.store.Preview "$LAYOUTLIB/x" out/preview "$SHOTS" "${1:-updates:night:412:900,home:night:412:900,home:day:412:900,busy:night:412:900,app:night:412:900,app3:day:412:900,public:night:412:900,settings:night:412:900,signed:day:412:900,first:night:412:700,offline:day:412:700,none:night:412:600,home:night:360:900:1.3,pull:night:412:900,pulled:day:412:900,create:night:412:900,createnokey:day:412:900,created:night:412:900,createdbad:day:412:900,filmtabs:night:412:900,filmpics:night:412:900,filmopen:day:412:900,filmdone:night:412:900,filmnone:day:412:900,filmstart:night:412:900}"
