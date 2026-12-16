#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" \
    jpo/sdxEcrEcoCreateService_mxJPO.java jpo/sdxEcCommon_mxJPO.java jpo/sdxEcCreateFromSource_mxJPO.java \
    tests/CreateFromSourceTest.java tests/EcCommonTest.java $(find tests/stubs -name '*.java')
java -ea -cp "$out" CreateFromSourceTest
java -ea -cp "$out" EcCommonTest
