# 0.12.0 — Direct schedule configuration and measured storage

## Implemented

- Replaced the modal program editor with a directly editable Schedule page.
  Continuous (24 h/day) and Scheduled (daily time windows) are always visible.
  Lamax displays the scheduled option as unsupported.
- Yi daily schedules accept up to six non-overlapping windows, including
  overnight windows. One shared pattern applies in all windows: single
  photo, repeating group or native burst. A 24-hour ruler displays active
  hours. Outside windows no new groups should start.
- The sticky action footer shows the selected schedule, capture cadence,
  resolution, and whether the action installs a program or starts capture.
  A separate camera snapshot shows actual readback and execution evidence.
  Drafts save locally, not implicitly to the camera.
- Daily installation synchronizes the camera clock with phone local time,
  verifies the readback and saves an installation-date lower bound.
  The generated camera-side helper checks installation date, persistent
  trusted checkpoint, monotonic clock progression and latest JPEG file
  timestamps. On uncertain clock data it retains the normal all-day
  capture action. It records the last schedule/fallback report on SD.
  Executable companion files are verified before the boot file is uploaded.
- Test photo size takes exactly one JPEG at the selected resolution,
  verifies a newly created file and stable byte count, and restores camera
  settings. Does not delete the test image or interrupt existing capture.
  Available for idle cameras that support the required metadata and controls.
- Storage estimate uses measured JPEG bytes when applicable, otherwise an
  explicitly labeled assumption. A previous matching-resolution sample is
  retained as an estimate after reconnection. Daily and clock-fallback
  storage rates are shown separately.
- Retains the independent camera protocol drivers and release input audit.

## Verification

214 automated checks passed, including daily schedule model/overlap/overnight
checks, nine real executions of the generated POSIX helper in isolated host
fixtures, startup-file bundle verification, clock synchronization and
photo-size protocol fixtures on both models. Also 500 mutated EXIF inputs.

These tests do NOT run the Ambarella boot interpreter or physical cameras.
Daily scheduling is experimental: nested script execution, Linux/RTOS clock
agreement and camera firmware behavior need hardware testing. If those
mechanisms do not execute, the software cannot guarantee capture. Clock-loss
detection cannot detect every plausible incorrect date or recover the real
time after a complete clock-power loss. Groups may finish after a window
ends; the next start is approximate. No automatic DST adjustment. Lamax
daily schedules and automatic power-on still capture remain unsupported.
Android layout has not been tested on an actual device/emulator in this
environment. See REQUIREMENTS.md for the full acceptance checklist.
