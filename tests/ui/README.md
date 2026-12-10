# Optional Android UI validation

Run after preparing the normal Android SDK/LibVLC tools and building the app once:

```sh
./tests/ui/run.sh
```

Requirements: JDK 21 or later, Python 3.12 or later, `rg`, and network access on the first run. The script downloads pinned Maven 3.9.9 (with SHA-512 verification), Robolectric 4.18.1, JUnit 4.13.2, and their test dependencies. Dependencies, compiled test classes, and screenshots stay under the ignored `build/ui-tests/` directory. Set `ACTIONCAM_UI_WORK` to reuse another isolated test cache. The test tools do not enter the release APK.

## Checks

Ten tests construct the actual Android activities and Views using Android 16/API 36:

- A saved 61-second group interval survives opening and switching modes.
- An unsupported 120-second all-day single-photo cadence shows an error without changing the saved interval.
- Working hours survive switching to Continuous and recreating the app.
- A blank storage estimate does not block saving changed capture settings.
- Three photos at half-second spacing show an actionable validation error.
- Schedule, Continuous, and Settings render at 393 × 873 dp, normal font, and 1.5× font. Text is not clipped or ellipsized, the scroll area remains usable, and the fixed action button is accessible.
- Sound choices show Muted, Quiet, and Loud. Opening and selecting does not write. Apply sends the dedicated sound action with `mute`, then displays verification rather than success.
- A failed sound readback does not display successful muting.
- Reading sound settings uses the dedicated action, independent of SD/program inspection.

PNG files are written to `build/ui-tests/screenshots/`. The `settings-muted-*` and `sounds-dialog-*` images use simulated camera readback to show the control's states. They do not prove a physical camera was muted.

## Limits

Robolectric's API 36 progress-drawable inflation encounters a native PathInterpolator endpoint error in this environment. A test-only shadow replaces that unused animation curve with a linear curve. Production code, drawing/layout, preference behavior, and click handling are unchanged. These are static UI and behavior tests, not animation tests or physical-device tests. System bars, OxygenOS styling, keyboard occlusion, camera exposure timing, actual shutter sound, and SD boot-script execution still require hardware verification.
