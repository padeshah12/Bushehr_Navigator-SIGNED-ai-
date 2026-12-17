# Real Android phone test — NOT DONE (still not done after stage 4; APK to use: pre-release `street-49998618844`)

**Status: not performed.** No physical phone was available to this work; every device number in this repository
comes from an API 34 x86 emulator with software rendering, and none of it is a substitute for a phone test.
The CI emulator run (`scripts/street/emulator_check.py`) additionally taps the five bottom tabs and records the
emulator's own frame statistics; both are labelled "emulator" in `results.json`.

## Procedure for whoever holds a phone (fill in the table, attach the files)

Prerequisites: an Android 8+ phone, USB debugging on, `adb` on a computer, the debug APK from the release.

1. `adb install -r bushehr-navigator-street-debug.apk` (or open the APK on the phone and allow unknown sources).
2. Switch on Airplane Mode and disable Wi-Fi: `adb shell cmd connectivity airplane-mode enable`, `adb shell svc wifi disable`.
3. Cold start and time to the map: `adb shell am start -W -n ir.bushehrnavigator/.MainActivity` (record `TotalTime` and `WaitTime`); wait for the first launch to copy the package (about 20 s on the emulator).
4. Walk through the five tabs (map, search, explore, saved, settings); note anything that looks wrong or crashes.
5. Map: zoom to Bushehr z12, z14; pan to Kangan; switch the system theme; confirm the labels are Persian with English below.
6. Search: run a search while offline and record what is returned.
7. Frame rate: `adb shell dumpsys gfxinfo ir.bushehrnavigator reset`, pan and zoom for 30 s, then `adb shell dumpsys gfxinfo ir.bushehrnavigator` (total frames, janky frames, 50/90/95/99th percentile frame times).
8. Memory: `adb shell dumpsys meminfo ir.bushehrnavigator` after the walk-through (TOTAL PSS).
9. Crashes and map engine errors: `adb logcat -d | grep -E "FATAL EXCEPTION|Mbgl"`.
10. Force-stop, relaunch offline, and confirm the package is still installed without reinstalling.

| Item | Result | Device model / Android / date (UTC + Tehran) |
|---|---|---|
| Install | NOT TESTED | |
| Cold start (`TotalTime`) | NOT TESTED | |
| Five tabs | NOT TESTED | |
| Map display light / dark | NOT TESTED | |
| Offline search | NOT TESTED | |
| Frame rate (janky %, p95) | NOT TESTED | |
| PSS | NOT TESTED | |
| Crashes / visual problems | NOT TESTED | |
| Relaunch offline | NOT TESTED | |
