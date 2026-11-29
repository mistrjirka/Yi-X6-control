# Action Camera Control (v0.6.0)

Native Android control app and Linux CLI for the original Xiaomi Yi Action Camera.
No cloud account, old vendor APK, root, or firmware modification required. Files stay on the camera SD card.

## Android

Install `build/action-camera-control.apk` (locally signed, ARM64, minimum Android 8 / API 26, target Android 16 / API 36).
Enable the camera Wi-Fi and connect to its hotspot in Android Wi-Fi settings. Accept the no-internet warning.
The usual original Yi SSID starts with YDXJ and the default camera address is 192.168.42.1:7878.
Open Action Camera Control. Tap **Test connection**, then **Take one photo**.
The default schedule is 4 photos, 500 ms apart, with the first photo of each group 60 seconds apart.
Tap **Test one group** before **Start capture schedule**. Choose a group limit or 0 to run until stopped.
Keep the phone connected to Wi-Fi, plugged into power and allow background activity (especially on OxygenOS).
Stop from the app or notification. The app attempts to restore changed camera settings and end the session.
It does not restart automatically following a connection failure or reboot.
To start on a fresh Android app launch, enable **Automatically start saved schedule on fresh app launch**
and tap **Save settings**. The saved schedule starts after a five-second cancel window.
This does not program the camera to run independently when it powers on.
Native timing requires an extra opt-in warning for auto-start.

## Card and live view

**Test connection / SD card status** reports card insertion, format flag, free capacity and camera mode.
Capture is blocked if the firmware reports a card problem. Error -27/-28 triggers a diagnostic recheck
and terminates the current group rather than repeating the rejected capture commands.
The exact vendor meaning of -28 is not verified. The reported camera model is YDXJ_v26L,
firmware YDXJv26L_1.5.6_build-20170106180320_git-cece5d0a_r17.
**Format SD card** requires confirmation and erases the entire card. It sends command 4 exactly once
and checks the resulting card readiness. A lost acknowledgement is treated as unknown, not success.
**Live view** starts an exclusive camera control session and enables the RTSP stream at
rtsp://192.168.42.1:554/live. Preview is separate from capture. The built-in player uses VideoLAN LibVLC 3.6.5 (ARM64). It tries UDP first, with TCP and software-decoding retry. External VLC remains a fallback. If needed, disable mobile data. Close live view to release the session. No camera firmware changes are performed.

## Timing

- Individual photo commands: bounded to the requested number of commands. Late commands are skipped, not replayed.
- Camera time-lapse: queries supported intervals, uses the camera's built-in clock, and sends stop midway between
  the expected final and next photo (1.75 s for the default group).
  Experimental: SD writes, camera start/stop latency and firmware may cause a different number of frames.
  A count mismatch stops further groups. A disconnect during native capture can leave it running; stop the camera manually.
- The log distinguishes accepted commands and reported saved photos. The actual SD card is the definitive count.
- Exposure timing is not proven until tested with a real camera.

The phone must remain connected for repeated groups. An autonomous camera-side scheduler is not implemented.
Storage is substantial: 5760 photos per day. At 4 MB per photo, about 23 GB/day.

## Linux

```sh
./cli.sh 192.168.42.1 probe
./cli.sh 192.168.42.1 direct-test
./cli.sh 192.168.42.1 native-test
./cli.sh 192.168.42.1 direct 7878 4 500 60000
```

Arguments: IP, action, port, frames, gap in ms, period in ms. Ctrl+C requests a graceful stop.
Connect the Linux host to the camera hotspot first.

## Build and tests

```sh
./build.sh
./cli.sh 127.0.0.1 probe # connection failure is expected without a server; compiles the core
javac --release 8 -cp build/cli:tools/json-20240303.jar -d build/cli tests/MaintenanceProbe.java
python3 tests/test_core.py
```

Build uses Google Android platform 36 and build-tools 36, Java, LibVLC Android 3.6.5 and AndroidX dependency jars under tools/libvlc. The APK contains only ARM64 native libraries.
Set ANDROID_SDK_ROOT to another SDK path if required. The signing key is local, private, and excluded from git.
The JVM test uses the standalone org.json dependency, while Android uses its platform JSON implementation.
The tests use a mock TCP camera. 19/19 scenarios passed in v0.3.0, including capture timing,
fragmented JSON, busy camera, native timing, SD format required/missing/full, error -28, mode switching,
format success/rejection, recording protection, preview commands and settings restoration.
A v0.3.0 normal loopback run measured command gaps of 499.7, 500.5 and 499.5 ms. This is not exposure timing.
The user's v0.2.0 log confirms real formatting, single-photo capture and RTSP playback in external VLC.
Individual photo commands at 500 ms saved only 1/4 photos; errors -21 and -14 followed the first accepted command.
Native timing is now the default. The native stop uses the camera's start event when it arrives promptly,
with a bounded correction. It records saved-file events and uses a read-only DCIM before/after inventory
to count new JPEGs independently; if inventory is unavailable, it falls back to saved notifications.
Incomplete groups stop the schedule. On upgrade, the old auto-start flag is disabled once because
the default timing method changed. Re-enable it after a successful group test.
Physical native timing, the redesigned Android screens and embedded VLC playback remain untested on the actual device.

## Protocol references

- Original Yi specs: https://en.xiaoyi.com/specs_en.html
- Original Yi desktop protocol reference: https://github.com/deltaflyer4747/Xiaomi_Yi/blob/master/CC.pyw
- Reverse engineering: https://gist.github.com/pbaja/f57e6cff7fa14601f6b256926aa33437
- Android foreground services: https://developer.android.com/about/versions/14/changes/fgs-types-required

Core protocol and scheduler are separated from the Android UI to enable later support for additional camera models.

## Files screen

Tap Files, Load files, then select a DCIM media folder (for example 105MEDIA).
Tap a JPEG to preview it in the app, or a video to download and open it.
Use checkboxes and Download selected for multiple files. Downloads go into
Pictures/Action Camera/<media folder> or Movies/Action Camera/<media folder>.
Android 10+ uses scoped MediaStore storage without broad storage permissions.
The preview uses a temporary JPEG and downsamples it for memory safety.
Listing uses camera commands 1283 and 1282, and transfers use the Yi HTTP server
at port 80. The app enables the viewfinder during transfer as required by some
firmware versions, then attempts to restore its original state.
A separate exclusive foreground session prevents transfers during capture or live view.
The selected filenames, size and date are revalidated before downloading.
Only complete files are published. Partial transfers are removed on failure or cancellation.
Camera files are never deleted or overwritten. A preview followed by Save transfers
the image again. Photos and videos saved to the phone remain available in Gallery/Files.
File protocol and HTTP regression tests are in tests/test_files.py; actual camera
file listing, download and Android media publication still need device verification.

See DESIGN.md for UI references, layout decisions, and verification limits.

## Automatic camera Wi-Fi (v0.6.0)

On Android 10+, open Camera > Wi-Fi auto-connect > Set up auto-connect. Enter the exact hotspot SSID and WPA2 password once, enable Reconnect when the app opens, then choose Save and connect. Grant the Android Wi-Fi permission and approve the connection. Android controls whether a previously approved exact hotspot can be rejoined without a prompt. The request searches for up to 30 seconds; if unavailable or denied, tap Connect now to retry. Android 13+ uses Nearby Wi-Fi devices permission, older supported Android versions use location permission as required by the OS. The app does not scan for location. The password is encrypted with AES-GCM using an Android Keystore key, in app-private storage; no credentials appear in logs. The local-only network request is retained during capture and released when the app is no longer visible and no capture service is active. Android 8–9 continue to use system Wi-Fi settings. No camera IP or port entry is required on the normal discovery path. Actual Android Wi-Fi joining and playback have not been verified on the user's hardware.

Discovery checks only directly attached candidate IPv4 addresses (factory address, DHCP server and gateway on an isolated Wi-Fi network), verifies Yi firmware and never scans an entire subnet. The resolved Wi-Fi network is shared by capture, files and preview.
