# 0.11.0 — Independent Lamax control

- Native still time-lapse start/stop through PTP/IP, enabled only when the camera advertises compatible modes, settings and unlimited duration. Check SD capacity and verify property readback. A mode acknowledgement is not proof of saved photos.
- Remote single shot with a new JPEG inventory check, no automatic retry after uncertain results.
- Lamax RTSP live view using open-source LibVLC, MJPEG/H.264 compatibility candidates. Native initialization/playback/teardown run on a serialized video worker, surface attachment stays on the UI thread, stale callbacks are discarded.
- Shared media access and gallery: stable PTP object handles, bounded batches, thumbnails, temporary photo preview, selected-file download through MediaStore.
- Both camera drivers attempt read-only browsing during capture without issuing stop commands or changing mode. Yi transfers during capture require an already accessible file server. Physical firmware behavior remains unverified.
- Explicit camera state vs. phone draft, native start/stop controls and manual fallback. No photo startup after power-on on Lamax.
- Source repository contains no original vendor APK, SDK, decompiled source, credentials, signing keys or proprietary resources. Pinned upstream dependency fetch and build checks retained.

## Verification

170 JVM/mock cases passed, including 8 Lamax wire cases and 11 native UI-state cases, plus 500 mutated EXIF inputs. APK build and signing checks passed. No physical X6 or Android device/emulator was available. Remote start, disconnected capture, RTSP negotiation and concurrent capture/media access need real-device testing. Daily Yi clock-aware scheduling and clock-loss fallback are not shipped; see research/yi/DAILY-SCHEDULE-CLOCK.md.

## First X6 test

Use a spare SD card. Select Lamax, connect Wi-Fi, tap Check camera, and send the diagnostic log if a feature is unavailable. Try live view and file browsing, then native time-lapse at a 20 s interval. Verify new JPEGs, disconnect the phone for several intervals, reconnect and check again. Test read-only gallery access while capture is active. If the camera rejects any command, do not repeatedly send it; inspect the camera's state.
