#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/cli
javac --release 8 -cp tools/json-20240303.jar -d build/cli $(find src/core -name '*.java') tests/*.java
for probe in ProgramOverviewProbe LamaxOverviewProbe AutonomousProbe OperationPolicyProbe DiscoveryProbe WifiProfileProbe StartupProbe ThumbnailProbe; do
    java -cp build/cli:tools/json-20240303.jar cz.actioncam.$probe
done
for test in test_program_store test_ptp test_lamax_protocol test_verified test_files test_core; do
    python3 -u "tests/$test.py"
done
