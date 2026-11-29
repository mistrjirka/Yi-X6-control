# iSmart DV 1.4.22 interoperability notes

Source: the user-supplied APK, package com.icatch.ismartdv2016.
Use the findings only as interface information. Do not copy or ship the APK,
its compiled SDK, decompiled source, resources or firmware.

## Interface facts from static analysis

- iCatch SDK exposes native camera time-lapse start and stop operations.
- PTP/IP properties of interest: image size 0x5003, burst count 0x5018,
  time-lapse duration 0x501A, still time-lapse interval 0x501B, operating
  mode 0xD604. Query the actual camera's advertised descriptors before
  attempting writes; neither numeric values nor capabilities can be assumed.
- Power-on auto-record (0xD722) is exposed by the original app's video
  settings, not its photo time-lapse screen. This is not evidence for
  automatic still time-lapse on the X6.
- Live streaming uses RTSP with MJPEG or H.264. Exact stream negotiation
  must be verified against the device.
- Media browsing and thumbnail retrieval use PTP/IP object operations.

## Implementation boundary

Independently implement the wire protocol in the app's existing Java driver,
with capability detection, bounded reads, and original tests. Continue using
the open-source LibVLC decoder. No proprietary SDK integration.

Static inspection establishes that the APK includes these features, not that
the older Lamax X6 implements each one. Actual remote time-lapse startup,
disconnected capture, and file browsing during capture require hardware
testing. The existing app still has only the experimental Lamax read-only
probe and manual native-time-lapse instructions.
