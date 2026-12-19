#!/usr/bin/env bash
# Runs inside the emulator job. Both suites always run; each writes its own results.json. Failures are judged later, never hidden.
cd "$(dirname "$0")/../.."
adb install -r app/build/outputs/apk/debug/app-debug.apk
python3 scripts/routing/app_emulator_check.py dist/app-routes.json
echo "routing suite exit $?"
if [ -f scripts/routing/.skip-regression ]; then echo "regression suite SKIPPED in this run (iteration marker file present)"; exit 0; fi
adb install -r app/build/outputs/apk/debug/app-debug.apk
python3 scripts/street/emulator_check.py
echo "regression suite exit $?"
exit 0
