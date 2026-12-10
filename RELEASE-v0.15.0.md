# 0.15.0: Photo age labels

- Every photo and video tile shows its age, such as Just now, 3 min ago, 1 h 30 min ago, or 2 d 1 h ago.
- Visible gallery labels and photo preview labels update automatically without refreshing the gallery or making camera requests.
- The preview retains the original timestamp. Ages use the timestamps supplied by the camera, with the phone's local time zone for timestamps that have no offset. Incorrect camera clocks can produce incorrect ages. Missing or invalid timestamps are marked unknown, and date-only values are identified as such.
- Includes all v0.14.0 media deletion and refresh fixes.

Validation: full core regression suite and 18 age-format tests passed. Signed APK builds and verifies. Gallery layout and timestamp accuracy still require physical-device validation.
