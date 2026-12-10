# Camera controller acceptance checklist

This checklist tracks the user's requested behavior. "Implemented" means the
code path exists and has passed applicable automated checks, not that physical
camera behavior is verified.

| Requirement | Implementation | Remaining verification |
| --- | --- | --- |
| Capture without phone | Yi SD startup program; Lamax native still time-lapse | Verify actual captures after Wi-Fi disconnect |
| Yi automatic power-on capture | SD startup file; exact upload/readback | Boot on v26L 1.5.6 |
| Explicit continuous vs scheduled mode | Two primary choices, shared cadence in minutes; Advanced photo controls | Android 16 simulated layout passed; physical device layout remains |
| Daily time windows | Up to six non-overlapping windows, including midnight crossing; one shared photo pattern | Camera boot/interpreter, clock agreement and capture timing |
| Synchronize clock | Yi clock set and readback at daily installation | Real device API and reboot retention |
| Detect invalid clock | Installation lower bound, persisted trusted time, clock-vs-uptime check, newest JPEG mtime comparison | Actual Linux clock, FAT timestamps and BusyBox compatibility |
| Clock-loss fallback | Generated helper preserves all-day capture action at selected cadence | Actual dispatcher and helper execution on camera |
| Number of photos and interval | Primary group count and repeat minutes; single/burst/spacing under Advanced; legacy cadence preserved | Exact native group count |
| Photo resolution | Firmware-reported options, explicit current-resolution selection | Device readback |
| Real photo-size experiment | Exactly one new JPEG; stable metadata, selected resolution, restore prior settings | Device capture and listing behavior |
| Storage estimate | Normal daily duty cycle, full-day fallback, measured or assumed JPEG size | Real free capacity units and representative JPEG sizes |
| Installed vs draft state | Separate camera snapshot and auto-saved phone draft; working hours retained across modes | Android 16 UI behavior passed; physical device verification remains |
| No misleading Lamax startup options | Daily mode visibly disabled; no unverified automatic power-on command | None claimed |
| Lamax remote start/stop | Capability-gated native unlimited photo time-lapse | Actual X6 property support and disconnected capture |
| File browsing/live view on both | Shared gallery, independent PTP/Yi transports, asynchronous VLC | Actual X6 RTSP and media behavior |
| Browse during capture | Read-only media path; no automatic stop; Yi requires existing HTTP server for transfers | Real firmware compatibility |
| Camera settings | Separate Yi Camera sounds control with verified readback, independent of SD and program inspection; LEDs, quality and date stamp remain available | Actual Yi tones and Lamax sound/settings protocol |
| Wi-Fi connection | Yi opt-in Wi-Fi profile; Lamax manual hotspot connection | Android and X6 behavior |
| Independent implementation | Pinned open-source dependencies and release audit; no proprietary vendor APK, SDK or assets | Public-release license review |

## Hardware acceptance before unattended use

- Use a spare SD card. Test one photo at the chosen resolution.
- Yi: install a short daily schedule, power-cycle with battery connected, compare
  camera and Linux clock behavior, verify captures inside/outside the window.
- Simulate a reset clock and verify all-day fallback after disconnecting phone.
  Check the actual JPEG count, not only the script checkpoint.
- Lamax: test native time-lapse start/stop, disconnect the phone for several
  intervals, then inspect files while capture continues.
- Check Android layout at normal and large font sizes and both orientations.

Daily windows repeat every day and share one cadence. The camera runs a group
that starts inside a window to completion; it does not truncate a group at a
boundary. Start times are approximate. No automatic daylight-saving adjustment.
