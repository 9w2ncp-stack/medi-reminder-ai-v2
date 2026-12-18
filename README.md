# MEDI-REMINDER AI V2.0 — Native Android source

Package: `com.medireminder.app` | Version: `2.0`

Included:
- Native Android Kotlin app shell and launcher icon (Medical Shield).
- Room/SQLite entities and DAO for patients, medicines, appointments, health records.
- Basic offline create/list/delete screens for these records.
- GitHub Actions debug APK workflow.

Not yet implemented/tested:
- Edit forms for all records, alarm scheduling and notification receiver.
- Encrypted export/restore, multi-user/caregiver permissions.
- Gemini server integration and image/PDF upload.
- Full accessibility, data validation, backup testing and device testing.

This is a functional development milestone, not a clinically validated or production-ready health app. Use dummy data during testing. Verify medicine details with the medicine label or qualified health professional.


## MYMEDIVIA FITNESS — Build 366

Build 366 introduces the local-first fitness foundation. Fitness sessions, wellness metrics, and personal goals are stored in Room and scoped to the selected family profile through `patientId`.

Initial features in this increment:
- Fitness activity dashboard and manual activity logs
- Hydration, sleep-duration, and heart-rate value logs
- Personal fitness goals
- Room database migration from version 3 to version 4
- Location permissions reserved for the GPS tracking implementation

GPS route capture, background tracking, wearable integrations, calendar reminders, and PDF fitness reports remain follow-on implementation work. Heart-rate values are manual until a supported sensor or wearable integration is added.
