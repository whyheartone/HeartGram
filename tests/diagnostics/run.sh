#!/usr/bin/env bash
# Standalone Android-independent regression tests. No network, app data or device.
set -euo pipefail
root=$(cd "$(dirname "$0")/../.." && pwd)
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
cd "$root"
mkdir -p "$tmp/classes" "$tmp/java" "$tmp/stress" "$tmp/link" "$tmp/blocked"
javac -d "$tmp/classes" TMessagesProj/src/main/java/org/telegram/messenger/DiagnosticFiles.java \
    tests/diagnostics/DiagnosticFilesTest.java
java -ea -cp "$tmp/classes" org.telegram.messenger.DiagnosticFilesTest "$tmp/java"
"${CXX:-c++}" -std=c++14 -Wall -Wextra -Werror -pthread -ITMessagesProj/jni/tgnet \
    tests/diagnostics/FileLogTest.cpp TMessagesProj/jni/tgnet/FileLog.cpp -o "$tmp/tgnet-log"
for mode in stress reopen link blocked; do
    dir=$mode; if [[ $mode == reopen ]]; then dir=stress; fi
    "$tmp/tgnet-log" "$tmp/$dir" "$mode" > /dev/null
done
echo 'Native log rotation: four filesystem scenarios passed.'
