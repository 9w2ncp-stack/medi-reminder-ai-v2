# MEDI-REMINDER AI V2.0 — Starter

Native Android starter project, package `com.medireminder.app`, versionName `2.0`.

## Included in this first milestone
- Native Kotlin Android application shell.
- Room/SQLite dependency and initial Patient entity/DAO/database.
- GitHub Actions workflow that builds a debug APK.
- No connection to the old Render API and no migration of old data.

## Important
This is a foundation build, not the completed health-management application.
The current screen is a starter screen. Patient UI, medication/appointment modules,
alarm scheduling, encrypted backup, and Gemini file upload are later milestones.
Do not enter real health data into this starter build.

## GitHub phone workflow
1. Create a new empty repository, e.g. `medi-reminder-ai-v2`.
2. Upload the CONTENTS of this ZIP to the repository root (including `.github`).
3. Open Actions and run `Build MEDI-REMINDER AI V2.0 APK`.
4. Download the artifact `MEDI-REMINDER-AI-V2.0-debug`.

The workflow uses Gradle 8.9 and Java 17. The package name remains
`com.medireminder.app`; Android may treat this as an update to the old app,
so uninstall the old APK first if you want a clean installation. Uninstalling
removes the old app's local data.
