#!/bin/sh

# Regenerates LDEV1529.jar from the java sources in this folder.
# Run from any cwd; needs javac/jar on PATH (Java 21+).

SCRIPT_DIR="$( cd "$( dirname "$0" )" >/dev/null 2>&1 && pwd )"
cd "$SCRIPT_DIR" || exit 1

# compile into build/ so the sources under lucee/ are never touched
javac --release 21 -parameters -d build lucee/test/ldev1529/*.java || exit 1
jar cf LDEV1529.jar -C build lucee || exit 1
rm -rf build
