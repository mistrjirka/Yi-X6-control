# UI design and implementation notes, v0.4.0

## References reviewed
- Android Developers: Layouts and navigation patterns, https://developer.android.com/design/ui/mobile/guides/layout-and-content/layout-and-nav-patterns
- Android accessibility touch targets, https://support.google.com/accessibility/android/answer/7101858
- Android design skill by wshobson/agents (SKILL.md, details, navigation, Material3 theming): research/ui-skills/
- Anthropic frontend-design skill (visual hierarchy, typography, restraint, meaningful grouping): research/ui-skills/frontend-design.md

## Design direction
Outdoor camera utility, dark slate background, blue primary controls, red only for destructive or stop actions.
Use Android system font and readable 13–25sp type hierarchy. Centralized color and spacing tokens in Ui.java.
Primary tap targets >=48dp. Form width capped at 560dp and adapts to screen size.
The layout remains native Android Views rather than migrating to Compose; avoids replacing the working build system and preserves Android 8+ APIs.

Navigation:
Capture | Live view | Files | Camera
- Capture: recent group result, single photo and group test, schedule, advanced group/timing settings,
  auto-start and save. Persistent Start/Stop control immediately above bottom navigation.
- Live view: preview entry, dedicated video screen using LibVLC, transport retry and external VLC fallback.
- Files: one DCIM folder at a time, recycled list rows, on-demand JPEG preview, multi-select transfer and progress. Download actions stay at the bottom. No destructive actions.
- Camera: model/battery/SD state, connection details, destructive storage action with confirmation, logs.
Keep settings fields out of preview and technical logs out of the normal capture screen.

## Verification
Build and signature verification, JVM protocol simulator, source-level layout/accessibility review.
No configured Android emulator or attached OnePlus device was available for screenshot or actual playback verification.
Do not claim real-device visual or streaming tests until the user can test the APK.
