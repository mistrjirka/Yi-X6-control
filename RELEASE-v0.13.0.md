# 0.13.0: Two capture modes and camera sounds

## Capture settings

The Schedule screen starts with two choices:

| Mode | Behavior |
| --- | --- |
| Scheduled | Start photo groups during the chosen working hours, repeated every day |
| Continuous | Repeat the same photo cadence all day, including overnight |

Photos per group and repeat interval in minutes are the main settings. Photo spacing, resolution, single-photo capture, and native burst are under Advanced. Storage assumptions and the one-photo storage test are collapsed separately. The camera's current program remains distinct from the phone draft, and the Apply action describes the selected mode.

Existing draft cadence is preserved to the second, including values such as 61 seconds. Decimal minute input rounds to the nearest whole second. Working hours survive switching to Continuous and reopening the app. A blank storage estimate no longer prevents saving capture settings.

The underlying capture engine is unchanged. Scheduled hours repeat every day, including weekends. Groups already started may finish after the end time. The existing all-day fallback for an invalid camera clock remains visible. Installation still uses the Yi SD startup program and begins on the next power-on. Replacing an installed program retains the existing power-off and startup-file removal workflow.

## Camera sounds

Settings has a dedicated **Camera sounds** entry:

| Display | Yi value |
| --- | --- |
| Muted | `mute` |
| Quiet | `low` |
| Loud | `high` |

The app displays only advertised writable options. It sends a change only after Apply and verifies the returned value. Dedicated sound reads and writes do not access the SD card, inspect startup files, stop capture, or change capture settings. They can run while a camera-resident capture program is installed. Firmware rejection or failed readback remains an unverified state.

This controls the camera beeper, independently of microphone recording. Actual shutter, startup, and error tones on the user's v26L 1.5.6 camera still need a physical test. Lamax sounds remain controlled through its own menu because its sound-write protocol is unverified.

Primary protocol references:

- [Original Yi protocol observations](https://gist.github.com/pbaja/f57e6cff7fa14601f6b256926aa33437)
- [Original Yi desktop client protocol source](https://github.com/deltaflyer4747/Xiaomi_Yi/blob/master/CC.pyw)

## Verified

- Full `./scripts/test.sh` suite passed, including the existing daily-script execution fixtures and camera protocol regressions.
- 38 cadence-input checks passed, including exact round trips for all 86,399 valid whole-second values.
- 10 sound-protocol cases passed, covering read-only options, legacy option discovery, active capture, rejected writes, ignored writes, and readback verification. The fixtures reject SD/program commands and unrelated setting queries.
- 10 optional Android 16 UI tests passed at normal and 1.5-times font size. They exercise actual View layout, draft persistence, sound actions, and failed-readback presentation. See `tests/ui/README.md` for the test-only progress-animation workaround and simulated camera state.
- Android build, dependency/asset checks, APK contents, and APK signature verification passed.
- The APK signing certificate matches v0.12.0, allowing an in-place update.

Physical camera exposure timing, exact group count, boot-script execution, and sound behavior have not been tested for this release. Android UI validation used Robolectric, not the user's OnePlus device.

## APK

- Version: 0.13.0, code 14
- Architecture: ARM64
- Minimum Android: 8 / API 26
- Target Android: 16 / API 36
- Bytes: 21,460,098
- SHA-256: `1123c57d6e1650756325e6323b18342d6ef0ace3b1b92c7cb8215c412de95b2b`
