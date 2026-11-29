#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p tools build/cli
JSON=tools/json-20240303.jar
test -f "$JSON" || curl -fLsS --max-time 60 https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar -o "$JSON"
javac --release 8 -cp "$JSON" -d build/cli $(find src/core -name '*.java')
exec java -cp "build/cli:$JSON" cz.actioncam.Cli "$@"
