# Stage 4: real device and offline validation (report)

**Real phone: NOT AVAILABLE, NOT TESTED.** This session runs in a cloud container with no link to any phone. Every device number below comes from the CI Android 34 emulator (x86, software rendering, 1080x2400, 420 dpi) and is NOT a phone result. Nothing here replaces the phone test; the procedure for it is in `docs/REAL_DEVICE_TEST.md`.

Final tested commit: `51242fb`. APK: pre-release `street-49998618844` (`bushehr-navigator-street-debug.apk`). The previously named `street-49893995097` contains the same tiles; the new build differs only in the style (outside-coverage mask) and the debug hook (see S4-F1, S4-F2).
`tiles.pmtiles` sha256 in both: `c3ba0862e67d0f44cce148d9492c68aeb398a025c4a3b1f1010b6cc0e1cf9d9a` (tile data unchanged, so the stage 1-3 audit results on the tiles still describe it; the audits were not re-run in stage 4).

Evidence: `docs/EVIDENCE_STAGE4.md` (UTC, Tehran, Jalali), `docs/audit-stage4/` (results.json of the final and earlier runs, screenshots).

## Test results (emulator unless noted)

| # | Test | Result | Evidence |
|---|---|---|---|
| 1 | Install APK, no crash, first launch (emulator) | PASS | run 49998618844: 85/85 checks, package ready after 21.9 s, no crash in logcat |
| 1r | Install on a real phone, permissions on first run, device model | NOT TESTED | no phone |
| 2 | Map with package, then Airplane Mode + wifi + data off, route check (IP and DNS), cold restart offline | PASS (emulator) | check names "airplane mode is on", "no route...", "package still installed after ... offline" |
| 2b | Which data is offline | Map tiles, glyphs, styles, Persian labels: from the bundled package. Search: local SQLite, but EMPTY (see S4-F3). No feature of the app uses the internet; the log has 0 remote requests |  |
| 2c | Cache caveat | The package is installed from the APK; no tile cache is involved. Tile/net lines in the log: 0 | |
| 3 | Coverage: 23 original views + 7 new views at the edges (north/Deylam, east/Hormozgan edge, south/Asaluyeh, west/Kharg sea, Kangan coast, province centre, Bushehr coast) | PASS for camera/crash/log; visual coverage reviewed by eye on a sample, see S4-F1 | `docs/audit-stage4/shots` and `ci-screenshots-street/run-49998618844` |
| 4 | Five tabs open, Persian text on every tab, tab bar right-to-left, switching keeps the search query, no crash | PASS (emulator) | checks "stage4 ..." |
| 4b | Touch targets under 48 dp | INFO: 1 element (347 x 41 dp, Explore tab) | results.json stage4.ui_per_tab |
| 4c | Visual font/size/legibility on a real phone screen | NEEDS REVIEW (emulator screenshots only) | |
| 5 | Cold start (5 runs, emulator): TotalTime 2.8-3.2 s (final run 2773, 3207, 3102, 2974, 2837 ms); first start after offline restart 5.3 s; PSS 183 MB | INFO, emulator only | results.json |
| 5b | Frame rate / jank on a phone | NOT TESTED. Emulator shows 15 of 15 janky frames, meaningless (software rendering) | |
| 6 | Search with data | NOT IMPLEMENTED: the place index is never filled; typing a query always gives "no results; real place data has not been imported" | screenshot 41, results.json search_offline |
| 6b | Search online vs offline | no difference: nothing in the app uses a network | |
| 6c | Save a place and return to it | NOT TESTABLE end to end (needs a search result). Saved tab opens and is empty | screenshot 42 |

## Findings and fixes

- **S4-F1 (medium, FIXED, commit 91ee54a)**: tiles are cut to the clip polygon, so far-from-land sea (and tile gaps) inside the camera box were drawn in the style's land colour, a map that looks like land where there is only no data. Fix: both styles get an `outside-coverage` fill layer (everything outside the clip polygon, grey) below the labels. Verified: screenshots of the Kharg view show the data area in colour and everything else grey. Cost: styles grow to 148 KB each; package 8.8 MB. Limit: the clip polygon is simplified by 0.0004 degrees (~40 m) and the hole is widened, so the mask never covers data; the exact grey look was checked on a few shots only.
- **S4-F2 (test defect, FIXED)**: the debug camera hook ran on the stale "no package" load state; the map surface then reloads the style and resets the camera to the package default (28.8, 51.1, z7). This is the root cause of the earlier camera "flake" (R15 in the stabilisation register), found because the heavier style made it fail in almost every shot (run 49992357971, FAIL, kept as evidence). The product only applies its default camera at start; no user-visible bug. Hook now waits for the real package and rechecks 3 s later. Final run: no retries needed (empty `camera_retries` for every shot).
- **S4-F3 (high for the product, NOT FIXED, declared)**: place search has no data; Explore categories and saved places depend on it. Building a place index from the package is a new feature, outside stage 4 (stage constraint: no unrelated features).
- **S4-F4 (test defect, FIXED)**: first version of my tab test pressed tabs while the keyboard covered them; it passed without leaving the search tab. Fixed (keyboard dismissed, each tab change asserted); the first result is not used as evidence.
- **S4-F5 (info)**: adb cannot type Persian, so only an ASCII query was typed; Persian input was not tested.

## Open items and residual risks
1. Real phone: install, permissions, offline behaviour, real frame rate, memory, heat, visual legibility, Persian keyboard input: NOT TESTED.
2. Search data, saved places end to end, Explore categories: not implemented.
3. ODbL legal review still open; `redistributionReviewed=false`.
4. Stage 1-3 audits were not re-run on the stage 4 commit (tiles byte-identical); the profile audit and the package audit can be re-run on request.
5. Style/mask visual quality verified only on a sample of emulator screenshots.
6. No merge, main branch untouched, no release published; PR #2 open.
