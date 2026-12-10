# 0.14.0: Media deletion and refresh fixes

- Xiaomi Yi: delete selected photos and videos, or delete all media across camera DCIM folders. Confirmation and idle checks are required. The installed startup capture program is preserved.
- Refresh clears old entries and thumbnails and checks the actual SD-card directory. Failed or cancelled operations no longer retain stale results.
- Format reports errors when blocked by the startup program, and verifies card readiness and an empty media listing before reporting completion.
- File deletion remains unsupported on Lamax. The original Yi physical-camera behavior still needs validation. No Wi-Fi power control is included in this release.

ARM64, Android 8+. The APK is signed with the same certificate as v0.13.0 and can be installed over it. Dependency notices are included in the APK. A comprehensive third-party license review has not been performed.
