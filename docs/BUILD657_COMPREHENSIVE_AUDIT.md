# MYMEDIVIA AI V2 — Build #657 Comprehensive Audit

Date: 2026-12-25
Audit baseline: Build #657
Baseline commit: 53b7a897772274456e4d7f4af89ce866efb0744a
Audit branch: audit/build657-comprehensive-hardening

## Scope and safety rules

This audit covers AI features, medication information handling, OCR and health documents, voice assistant, on-device model runtime, fitness analytics, Android Calendar sync, medication reminders and notifications, profile isolation, privacy/security, reports/PDF, localization, and navigation/UI.

The app remains offline-first, supports multiple local profiles without account login, and uses Android device authentication for the optional app lock. Health features are informational only: no diagnosis, disease-risk prediction, or medication dose/treatment recommendations.

## Confirmed from source inspection

| Area | Source evidence | Static finding | Required verification |
|---|---|---|---|
| Health trend insights | HealthInsightsEngine.kt, AdvancedAiFeatures.kt | Trend summaries compare recorded values; not a clinical prediction model. | Unit consistency, date ordering, malformed values, paired measurements, empty data. |
| Medication intelligence | AdvancedAiFeatures.kt | Current checks are limited to duplicate names and missing fields; no active-ingredient interaction checker is present. | Duplicate normalization, incomplete fields, profile boundaries; keep all dose decisions with clinician/pharmacist. |
| Medical document OCR | MainActivity.kt | ML Kit Latin text recognition is used and OCR text is shown for user review. | Image rotation, low quality, multi-page/PDF input, Malay/English text, numbers/units, failed OCR, document deletion. |
| Voice assistant | MainActivity.kt | Android RecognizerIntent handoff is used with ms-MY/en-US language selection. | Availability without network, missing recognizer, permission/intent failure, language fallback, cancellation. |
| On-device AI | AiLocalEngine.kt | Runtime loads a user-selected .litertlm model from app-private storage and initializes LiteRT-LM on demand. | Real model compatibility, initialization failure, memory pressure, cancellation, repeated conversations, cleanup, model replacement/deletion. |
| Fitness | MainActivity.kt, FitnessTrackingService.kt, StepTrackingService.kt | Session/metric records are profile-scoped. Initial audit found daily step totals and sensor baselines were stored globally without a profile key; this is now changed to profile-keyed storage, including reboot restore. | Sensor permission denial, background restrictions, GPS loss, duplicate sessions, profile switching, metric units and estimates; verify legacy unscoped step history is not misattributed. |
| Calendar sync | CalendarSyncManager.kt | Two-way sync includes appointment fingerprints and conflict counting. | All-day and recurring events, time zones/DST, deleted events, duplicate import, multiple writable calendars, permission revocation, conflict resolution. |
| Medication reminders | ReminderScheduler.kt, ReminderReceiver.kt, ReminderBootReceiver.kt | AlarmManager scheduling, test alarms and boot/time-change receiver paths exist. | Android 13+ notification permission, exact-alarm access, Doze, reboot, timezone changes, recurrence, duplicate PendingIntents, app force-stop/OEM battery limits. |
| Device lock | MainActivity.kt | Android BiometricPrompt supports device credential/biometric authentication when enabled. | Cold start, background/foreground, process recreation, unavailable biometrics, credential fallback, lock bypass paths. |
| Backup | BackupRestore.kt, BackupCrypto.kt | Encrypted backup uses authenticated encryption; restore merges rather than clearing live data. | Wrong password, tampered archive, older formats, large files, interrupted restore, profile/document/fitness completeness. |
| Reports | HealthInsightsEngine.kt, MainActivity.kt | Text report and share flow exist; PDF creation paths are also present elsewhere in MainActivity. | Unicode, long reports, page breaks, units/dates, profile isolation, empty data, print/save permission flow. |
| Localization/navigation | MainActivity.kt | Malay/English locale selection and translation helpers exist. | Every screen/dialog/notification, mixed-language strings, back-stack and Android system Back behavior. |

## Fixes committed on this branch\n\n1. Trend summaries now require both the earliest comparable reading and the latest reading to be parseable; invalid latest entries are no longer skipped while calculating a direction. Unit whitespace is normalized. Regression tests cover this case in both trend engines.\n2. Step-count totals and sensor baselines are now keyed by profile ID. The foreground service receives the selected profile ID, the UI reads the selected profile's totals, and boot recovery restores the saved tracking profile. A regression test checks that storage keys do not overlap between profiles.\n\n## Risks and gaps confirmed by static inspection

1. Medication intelligence does not currently verify active-ingredient interactions or establish whether a dose is appropriate. Do not describe it as an interaction checker.
2. Predictive Health Analytics is currently descriptive trend analysis, not validated prediction. UI copy and reports must preserve that distinction.
3. OCR output can misread names, dates, values and units. User confirmation against the original document is required before saving.
4. Voice recognition is delegated to the Android speech-recognition provider. Fully offline recognition cannot be guaranteed by this app code alone.
5. A selected .litertlm file being present does not prove that the model is compatible, initializes successfully, or runs within device memory limits.
6. Calendar and alarm correctness depends on Android permissions, device settings and OEM background policies; source inspection alone cannot establish delivery reliability.
7. Existing automated tests cover selected AI helper behavior, but do not replace end-to-end device testing of the workflows above.

## Audit execution checklist

- [ ] Run unit tests and Android instrumentation tests, including the new malformed-reading and profile-key regression tests.
- [ ] Run a clean debug/release APK build on this branch.
- [ ] Inspect CI logs and APK artifacts.
- [ ] Add regression tests for each confirmed defect before changing behavior.
- [ ] Verify profile isolation across health records, medicines, documents, fitness, reports and notifications.
- [ ] Verify permission denial, device restart, process recreation and offline behavior.
- [ ] Verify Malay and English across all screens and system notifications.
- [ ] Install and test the resulting APK on the target Android phone.
- [ ] Only after user confirmation, consider promoting the new build to stable baseline.

## Change control

- This branch is based exactly on the verified Build #657 commit.
- Existing PRs #51, #52 and #53 are not merged or modified by this audit.
- Build #657 remains the stable baseline until a future APK is installed and tested by the user.
- No clinical claims or medication treatment recommendations may be added.
