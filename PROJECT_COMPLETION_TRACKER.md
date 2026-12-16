# MYMEDIVIA — Completion Tracker

This file is the project-level progress record for the agreed completion scope. Update the checklist when code, CI, or device verification actually changes the status. A source-code change is not the same as a tested feature.

## Product decisions (locked)
- Android application, package `com.medireminder.app`.
- Offline-first Room/SQLite storage; keep existing records and Room schema history.
- No Google login, no MYMEDIVIA account login, and no Google Drive backup.
- Multiple family profiles on one device; first-use profile registration only.
- App lock uses Android device authentication.
- Manual password-encrypted backup and local Wi-Fi transfer of encrypted backup files; not live database sync.
- Manual Android Calendar import/export; not real-time sync.
- Do not change medication doses from historical chat context; use the current prescription/label.
- Freemium, Premium, subscriptions, billing and monetization are paused and out of scope until the user explicitly reopens them.

## Workstreams

### 1. Stability, security and data protection
- [x] Preserve Room schema v1/v2/v3 in CI.
- [x] Keep CI schema verification read-only; no automatic checkout/push to another branch.
- [x] Keep app data local and disable Android automatic app backup.
- [ ] Review all backup/restore code paths and malformed-file handling.
- [ ] Review Wi-Fi pairing, connection lifecycle, partial transfers and local-network exposure.
- [ ] Verify app lock behavior after background/foreground, process death and reboot.
- [ ] Complete security and privacy review.

### 2. Whole-app UI/UX
- [x] Dashboard navigation groups and profile summary exist in the integration branch.
- [x] Settings categories and About/version screen are available in the integration branch.
- [ ] Review every screen for consistent spacing, typography, iconography, accessibility and small-screen layout.
- [ ] Verify Malay/English labels and back-navigation behavior across all screens.

### 3. Health and medication modules
- [x] Existing profile, medicine, reminder, appointment and health-record modules retained.
- [x] Existing PDF report export retained.
- [x] Activity history view and audit events exist.
- [ ] Verify create/edit/archive/delete and audit coverage for every entity.
- [ ] Verify reminders after reboot, time-zone changes, notification permission denial and battery restrictions.
- [ ] Verify report accuracy and profile isolation.

### 4. Offline assistant and supporting functions
- [x] Offline health Q&A screen exists and uses profile medicine/record context for supported topics.
- [x] Offline chat history is stored per profile using AES-GCM with an Android Keystore key; capped at 100 messages.
- [x] User can clear the saved chat history.
- [x] About/version screen added.
- [x] Manual calendar import/export and encrypted local Wi-Fi backup transfer exist in the integration branch.
- [ ] Test chat encryption, key invalidation and profile isolation on real Android devices.
- [ ] Test calendar permissions, duplicates and date/time handling.
- [ ] Test Wi-Fi transfer on two physical phones and confirm incomplete files are not restored.
- [ ] The offline assistant is currently rule/keyword-based, not a general-purpose generative AI model. Do not market it as a full LLM.

### 5. Commercial features
- [ ] Paused by user. Do not implement Freemium/Premium, billing, subscriptions or monetization unless explicitly requested again.

### 6. CI, device verification and release
- [x] Build #268 was a previously successful baseline.
- [x] Build #269 produced Debug and signed Release APKs and verified signatures; instrumentation test job was cancelled, so it is not a complete pass.
- [ ] Run a fresh full CI build after the latest integration changes.
- [ ] Require Room migration instrumentation tests to pass.
- [ ] Install and test on TECNO POVA 6 Pro 5G.
- [ ] Test backup export/restore before any app uninstall or data clearing.
- [ ] Confirm stable release signing identity and archive the keystore securely.
- [ ] Complete release checklist before publishing.

## Verification log
| Build | Result | Notes |
|---|---|---|
| #268 | Success (baseline) | Earlier confirmed successful CI run. |
| #269 | Partial | Debug and signed Release build and signature verification succeeded; instrumentation tests were cancelled. |
| #270+ | Pending | Re-run after the latest source changes; record exact result here. |

## Release gate
Do not mark MYMEDIVIA production-ready until the latest source passes CI and migration tests, the APK is installed and exercised on the target TECNO device, and backup/restore, alarms, notifications, app lock, calendar and Wi-Fi transfer have been verified. A green APK build alone is insufficient.
