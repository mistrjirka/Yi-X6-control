#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/cli
javac --release 8 -cp tools/json-20240303.jar -d build/cli $(find src/core -name '*.java') tests/*.java
for probe in DailyScheduleProbe ProgramOverviewProbe LamaxOverviewProbe AutonomousProbe OperationPolicyProbe DiscoveryProbe WifiProfileProbe StartupProbe ThumbnailProbe CadenceInputProbe CameraSoundsProbe MediaAgeProbe; do
    java -cp build/cli:tools/json-20240303.jar cz.actioncam.$probe
done
for test in test_daily_schedule test_program_store test_yi_sample test_camera_sounds test_ptp test_lamax_protocol test_verified test_files test_yi_delete test_core; do
    python3 -u "tests/$test.py"
done
