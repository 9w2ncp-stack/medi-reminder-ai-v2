# MYMEDIVIA — Android health and medication companion

Package: `com.medireminder.app`  
Current source version: `2.0`  
Database: Room / SQLite, schema version 3.

## Available in the current source
- Offline family/patient profiles stored locally on the phone.
- Medicine records with editable name, dose, instructions and up to eight daily reminder times.
- Android alarm/notification scheduling for medicine reminders and one-time appointment reminders; reminders are rescheduled after device reboot or time/time-zone changes.
- Appointment records, editing, deletion and hand-off to the phone calendar app.
- Health records including blood glucose, blood pressure, pulse and other configurable categories.
- Health history and PDF report export/share.
- Device biometric/device-credential app lock.
- Password-encrypted local backup export and additive restore.
- Dashboard, settings, activity history and system-status navigation.

## Important gaps before a production release
- Cross-phone Wi-Fi local transfer is not implemented or verified.
- Calendar integration currently opens the Android calendar insert screen; it is not a two-way automatic calendar sync.
- Reminder delivery, exact-alarm behavior, notification permission and battery-optimization behavior require testing on real devices, including TECNO devices.
- Audit history coverage is partial; not every edit/delete operation currently writes an audit event.
- Health comments are informational only and must not be treated as diagnosis or treatment instructions.
- Full accessibility, input validation, data recovery, security review and end-to-end device testing remain required.

## Data safety
The app uses a local Room database. Do not uninstall the app or clear its storage before exporting and verifying a backup. Encrypted backups require the password chosen during export; the app cannot recover a forgotten backup password.

Medication details must be checked against the current medicine label or prescription and confirmed with a qualified healthcare professional. The app is not clinically validated and does not replace professional care.

## Build and test
Use the GitHub Actions workflow **Build MEDI-REMINDER AI V2.0 APK**. A successful APK build alone does not mean instrumentation tests or real-device testing have passed.
