# MYMEDIVIA — Android health and medication companion

Package: `com.medireminder.app`  
Source version: `2.0`  
Database: Room / SQLite, schema version 3.

## Current modules
- Offline family/patient profiles stored locally on the phone.
- Editable medicine records and up to eight daily reminder times.
- Android medicine and appointment alarms, with rescheduling after reboot and time/time-zone changes.
- Appointment records, editing, deletion and calendar import/export.
- Manual calendar import from visible Android calendars, with duplicate checks; MYMEDIVIA appointments can be inserted directly into the selected visible phone calendar after permission is granted.
- Health records, previous-reading comparisons, history and PDF report export/share.
- Audit events for major create, edit, archive and delete actions in profiles, medicines, appointments and health records.
- Device biometric/device-credential app lock.
- Password-encrypted local backup export and additive restore.
- One-time encrypted backup-file transfer between phones on the same local Wi-Fi network, protected by a six-digit pairing code. The backup remains encrypted; transfer is not a live database sync.

## Limitations and release checks
- Wi-Fi transfer sends an existing encrypted `.mrbak` file, up to 100 MB, from one phone to another. Both phones must be on the same reachable local network. Test on the actual target phones and Wi-Fi/hotspot configuration.
- Calendar integration is manual import/export, not continuous real-time synchronization. Imported calendar events become MYMEDIVIA appointments; exporting a MYMEDIVIA appointment inserts it into a visible Android calendar.
- Health comparisons describe numeric changes only; they are not clinical interpretation, diagnosis or treatment advice.
- Alarm/notification delivery, permissions, battery optimization, accessibility, small-screen layouts, backup/restore and data migration require real-device verification, including TECNO devices.
- The app has not been clinically validated and must not be used to change medicine doses or treatment.

## Data safety
The app uses a local Room database. Do not uninstall the app or clear its storage before exporting and verifying a backup. Encrypted backups require the password chosen during export; the app cannot recover a forgotten password. Restore merges records and does not intentionally clear existing local data.

Medication details must be checked against the current medicine label or prescription and confirmed with a qualified healthcare professional.

## Build and test
Use GitHub Actions workflow **Build MEDI-REMINDER AI V2.0 APK**. A successful APK build does not by itself prove all instrumentation tests or real-device behavior passed.
