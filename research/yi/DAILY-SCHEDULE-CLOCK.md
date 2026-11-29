# Daily camera-side schedules: clock retention and fallback

## Established evidence
- Original Yi API reads camera_clock using msg_id 1 with type camera_clock, or via the settings list (3); sets it with msg_id 2, type camera_clock, param YYYY-MM-DD HH:mm:ss.
- The existing original-Yi desktop controller sets this value to the host's local time. The original Yi Linux boot script examples use date +%s for elapsed time, but this does not prove that the Linux clock and camera/RTOS clock agree after reboot.
- Yi's official FAQ identifies 2008-01-01 as an incorrect timestamp scenario. Original-camera owners also report resets to 2007 or 2008 after removing the battery. Exact retention behavior of YDXJ_v26L / firmware 1.5.6 remains untested.
- A public attempt at an inline time-of-day conditional in autoexec.ash via lu_util exec reported a beep loop. Do not copy inline shell conditionals into the production boot script without verifying the actual interpreter.
- Lamax X6 has documented autonomous continuous photo time-lapse. No verified camera-side daily scheduling or startup mechanism.

## Proposed behavior (not installed)
- Synchronize camera_clock explicitly at installation and verify readback. Record the trusted local time, timezone or fixed offset, program ID and a persistent checkpoint on SD.
- Before enabling daily windows, verify the on-camera scheduler can read a reliable clock and command native capture. Prefer a separate bounded helper rather than complex inline shell in autoexec.ash. Verify Linux time against camera time; do not assume they are identical.
- A valid date must not precede the verified installation time or most recent trusted checkpoint beyond a small defined tolerance. Invalid syntax, missing/corrupt clock record, read failure, reset to an old year, regression or a stalled clock select fallback. A plausible wrong date cannot always be detected; do not claim perfect validation.
- Use a monotonic timer for intervals and group length, wall clock only for choosing the daily window. Handle midnight-crossing windows. Use fixed local offset for the initial version (explicitly disclose no automatic DST handling).
- Fallback is the configured baseline photo program all day, not the fastest possible shutter rate. Default: same group size, spacing and repeat interval as the normal daytime program. Log fallback reason on SD; do not invent a current date or reset the hardware clock to the last saved timestamp.
- Recheck clock health during operation. After a confirmed resynchronization, restore daily scheduling. Preserve evidence of fallback and last successful capture on SD. Persist trusted checkpoints periodically with bounded writes and atomic replacement where supported.
- Schedule UI: Clock last checked / synchronized; daily windows; Clock invalid -> capture all day; estimated storage under normal and fallback rates. Distinguish evidence from live state.
- Without a functioning RTC or external time reference, exact elapsed time during a full power outage cannot be reconstructed from SD timestamps.

## Real hardware acceptance
1. Read camera_clock and Linux date before changing anything. Set camera_clock from phone and verify both clocks agree within a few seconds. Record time before restart.
2. Keep the charged main battery inserted. Power off for 10 minutes, then power on. Read both clocks before any auto-sync. Repeat after a longer off period. Compare the elapsed wall time, not just the calendar date.
3. On a spare SD card, validate the boot/helper interface with a clock-only script before enabling conditional capture. Confirm the baseline autonomous capture actually works with the phone disconnected.
4. Deliberately set an old date during a controlled test, power-cycle, disconnect phone. Confirm all-day fallback at the configured interval; verify saved JPEG counts and log. Restore correct time afterward.
5. Test transitions at day boundaries, midnight, invalid reads, backwards clock, correct clock recovery, long runtime and SD exhaustion. No unattended deployment until real-device checks pass.
6. If the Lamax cannot support autonomous scheduling, retain its native time-lapse. Do not use a phone-controlled fallback.

## References
https://www.xiaoyi.com/en/support/action/
https://gist.github.com/pbaja/f57e6cff7fa14601f6b256926aa33437
https://github.com/deltaflyer4747/Xiaomi_Yi/blob/master/CC.pyw
https://github.com/luckylz2git/XiaoYiCamera
https://dashcamtalk.com/forum/threads/xiaomi-yi-share-your-scripts-and-settings.12707/page-10
https://4pda.to/forum/index.php?showtopic=660291
https://www.manualslib.com/manual/1311180/Lamax-Action-X6.html

Camera TCP 192.168.42.1:7878 timed out from grammetry during investigation. No real camera clock tests were performed. APK and installed programs are unchanged.
