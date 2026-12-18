# MYMEDIVIA — Native Android application

Package: `com.medireminder.app` | Version: `2.0`

## Current implemented areas
- Local-first patient and family profiles with profile-scoped health records.
- Medicine records, configurable reminder times, medication intake history and stock batches.
- Appointment records with validated date/time and reminder scheduling.
- Health readings, history, reports and trend summaries.
- Fitness activity records, GPS walking/running/cycling sessions, saved route coordinates and dedicated activity/map detail screens.
- Manual workout/swimming records, fitness metrics and goals.
- English, Bahasa Melayu and Perak Malay UI options; translation coverage is still being reviewed page by page.
- Device biometric/system-lock option and local data storage.
- GitHub Actions debug/release APK build and Room migration instrumentation tests.

## Fitness map behavior
GPS routes are stored locally with the corresponding patient profile. Open Fitness & Activity, select a saved session, open its activity detail page, then choose **Open Route Map**. OpenStreetMap map tiles require an internet connection; the activity summary and locally stored route coordinates remain on-device.

## Validation status
A successful CI build does not prove installation or runtime behavior on every Android device. Validate the APK on a physical device, including notification permissions, reboot/time-change reminder restoration, location permission, GPS tracking, map rendering, profile switching, backup/restore and language coverage.

This project is not clinically validated. Use medicine details exactly as confirmed against the current medicine label/prescription and a qualified healthcare professional. The app must not be used to diagnose conditions or independently change treatment.
