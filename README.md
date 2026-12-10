# Yi-X6 Control

Native Android app for Xiaomi Yi and Lamax Action X6, implemented independently using their camera protocols. No cloud account, proprietary camera SDK, copied vendor app code or firmware binaries.

**Current version: 0.15.0.** [Download APK](https://github.com/mistrjirka/Yi-X6-control/releases/latest). ARM64, Android 8 (API 26) or later. Physical X6 testing is still required.

## Use

1. Select the camera model in Settings and connect to its Wi-Fi hotspot in Android Wi-Fi settings. Accept Android's no-internet warning.
2. Camera: live view, with single-photo capture where the firmware advertises it.
3. Schedule: choose **Scheduled** (working hours, repeated every day) or **Continuous** (all day). Set photos per group and repeat interval in minutes. Both modes use the same cadence. Photo spacing, resolution and other photo patterns are under Advanced. Drafts save on the phone. Use Apply to install on the camera.
4. Settings -> Camera sounds: choose **Muted**, **Quiet** or **Loud**, then Apply. The app reads available values and verifies the result. It can change the beeper while a capture program is installed, without stopping capture. Startup and error tones still need a physical-camera test.
5. Photos: browse, preview, select and download. Thumbnails load in the background. On Xiaomi Yi, Delete selected and Delete all media require confirmation and an idle camera. Deletion preserves the installed startup program. Refresh clears stale media and thumbnails. Each media tile shows its relative age from the camera timestamp, updated every second while the gallery is visible. The exact timestamp remains available in the preview. Accuracy depends on the camera clock.

**Yi:** the experimental SD startup script supports repeated photo groups or continuous time-lapse. Install and verify readback before powering the camera off and on. To remove an existing program, power off and back up/remove its startup file using an SD-card reader. Exact camera-side timing and reboot behavior are not verified on real hardware. Experimental daily time windows synchronize the camera clock at installation and fall back to all-day capture when the generated clock helper detects invalid time. Test the actual camera before unattended use.

**Lamax:** when the device advertises native still time-lapse, a compatible interval and unlimited duration, Schedule offers explicit Start and Stop. Start writes and verifies the camera settings, then enters native still time-lapse mode. No repeating shutter commands are sent by the phone. Check that the camera continues saving photos after disconnecting. Automatic capture after power-on is not supported by the known photo API. Use the camera's native shutter/time-lapse menu if remote control is unavailable.

Both drivers attempt read-only file access during capture. They do not automatically stop an autonomous program. A camera may reject read requests or require a file server that is unavailable while capturing. Downloads validate file identity and size before publishing to Android's MediaStore. On Lamax, files are grouped into virtual batches of 48 PTP objects for bounded metadata reads; order is by handle, not guaranteed chronological order.

## Build and tests

Install Java 17+ (javac), Python 3, zip, and the Android SDK platform 36 / build-tools 36.0.0. For a fresh checkout:

```sh
sdkmanager "platforms;android-36" "build-tools;36.0.0"
export ANDROID_SDK_ROOT=/path/to/android-sdk
python3 scripts/fetch_runtime.py
./scripts/test.sh
./build.sh
```

The dependency fetcher downloads LibVLC 3.6.5, AndroidX and a JVM-only JSON test library from their upstream repositories. All packaged inputs are checked against SHA-256 pins. The build produces a locally signed `build/action-camera-control.apk`. `tools/` contains local SDK/dependency artifacts and a private signing key and is excluded from Git. Preserve your existing signing key to upgrade an installed app. The Android SDK can also be installed under `tools/sdk`.

The core test suite uses original JVM fixtures and mock camera sockets. Optional `./tests/ui/run.sh` validates Android 16 View layout and behavior with Robolectric at normal and larger font sizes. See `tests/ui/README.md` for setup and limits. These tests do not certify physical camera timing, shutter sounds, boot behavior, OxygenOS styling or RTSP playback.

## Structure

- `src/core/cz/actioncam/PtpIpClient.java`, `PtpProperty.java`, `LamaxCamera.java`: PTP/IP transport, checked property values and camera-native capture.
- `MediaAccess.java`, `PtpMediaAccess.java`, Android `YiMediaAccess.java`: camera-specific file sessions behind a shared media interface.
- Android `CaptureService.java`: one foreground worker owns camera requests and network sessions.
- Android `FileTransfers.java`: shared transfer validation, bounded image decoding and MediaStore publishing.
- Android `LivePanel.java`: LibVLC worker and lifecycle-scoped UI attachment.
- `ProgramRepository.java`, `ProgramOverview.java`: immutable camera observations and testable presentation policy. Phone drafts are separate.
- `tests/`: JVM and loopback regressions.
- `THIRD_PARTY_POLICY.md`: no proprietary code or vendor assets; dependency pins and release audit.
- `research/`: interface notes only, no vendor binaries or decompiled source.

See `RELEASE-v0.13.0.md` and `REQUIREMENTS.md` for current implementation and validation limits.
