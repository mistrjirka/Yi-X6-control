# Schedule UX review and redesign (0.10.0)

## Reviewed sources
- Android design skill, navigation and Material theming references in ../action-camera-control/research/ui-skills/
- Anthropic frontend-design skill in that directory
- Android Accessibility: https://developer.android.com/design/ui/mobile/guides/foundations/accessibility
- Android Architecture for Views: https://developer.android.com/topic/architecture/views/recommendations-views
- Nielsen Norman Group: https://www.nngroup.com/articles/visibility-system-status/ and https://www.nngroup.com/articles/progressive-disclosure/
- Lamax Action X6 manual, page 9: https://www.manualslib.com/manual/1311180/Lamax-Action-X6.html?page=9

## UX audit
| Previous friction | Change |
| --- | --- |
| Long mixed readback/editor/estimate form | Overview first, edit program in a separate cancelable dialog |
| Long concatenated description of installed program | Cadence, photo spacing, resolution, start method and observed capture activity have separate rows |
| Draft and installed program visually conflated | Separate sections; when they match, suppress duplicate settings |
| Unclear disabled install and unknown action results | One contextual primary action and a specific reason; read/install progress is explicit |
| Lamax appears to support the same upload/boot workflow as Yi | Manual setup guide for native time-lapse; no unsupported upload or run controls |
| Firmware details dominate the view | Technical IDs, checkpoint, failure details and raw observations are in Details |
| Repeated widget refresh every 350 ms | Render only when snapshot, connection or operation changes; hidden Schedule screen is not refreshed |
| UI owns persistence and validation | ProgramDraftStore for per-camera drafts, ProgramEditor for modal edits, pure ProgramOverview and ProgramRepository for presentation/observations |

## User workflows
Yi: Check camera -> Edit program (if needed) -> Install program -> verified readback -> Start/stop guide -> power-cycle camera -> test without phone. Installed startup file does not prove execution. The phone never repeats capture.
Lamax: Edit program -> Camera setup guide -> apply photo interval, resolution, and time-lapse settings on camera -> select self-timer/time-lapse mode -> press shutter. Camera probe remains read-only. Power-on startup is not established.
For both, storage estimates explicitly use an assumed JPEG size and available capacity; edit the estimate in the editor's secondary section.

## Implementation and limits
Native Android Views, existing palette, 48dp or larger interactive targets. Reused the current build, service, camera protocols, and signed package. No migration to Compose was undertaken in this targeted UI revision. No firmware behavior changed. The actual APK UI is not screenshot- or device-tested here because an Android emulator or attached device is not available. Exact autonomous camera capture remains hardware-unverified.
