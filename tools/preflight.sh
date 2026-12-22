#!/bin/sh
# What the installer workflows check first, on this computer, before a merge (12/22: fewer failed builds):
# the PC app compiles (core + desktop, as installer-exe.yml) and the engine transcript matches its golden file (as installer-apk.yml).
# The Android build itself (gradle) is left to the pull request's check.
#   sh tools/preflight.sh
set -eu
cd "$(dirname "$0")/.."
J=build/libs/jsch-0.2.16.jar
[ -f "$J" ] || { mkdir -p build/libs && curl -L --fail -s --retry 6 --retry-all-errors --retry-delay 10 -o "$J" https://repo1.maven.org/maven2/com/github/mwiede/jsch/0.2.16/jsch-0.2.16.jar; }
rm -rf build/preflight && mkdir -p build/preflight
find installer/core/src/main/java/com/evo6/minihud/core installer/desktop/src/main/java/com/evo6/minihud/desktop -name '*.java' > build/preflight/sources.txt
javac --release 17 -encoding UTF-8 -nowarn -cp "$J" -d build/preflight @build/preflight/sources.txt
tools/qa/engine-transcript.sh "$J"
echo "preflight: ok (PC compile + engine transcript)"
