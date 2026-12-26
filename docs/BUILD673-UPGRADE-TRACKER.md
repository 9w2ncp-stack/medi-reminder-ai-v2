# MYMEDIVIA AI V2 — Build #673 Upgrade Tracker

## Release guardrails
- Source baseline: Build #673, commit `a4a75d59a307f3fcbe5b03587f4d53364053e114`.
- Working branch: `upgrade/build673-preserve-all`.
- Stable baseline remains Build #673 until the owner confirms installation and complete device testing.
- No Build #673 feature may be removed or simplified without explicit approval.
- CI success is not equivalent to real-device acceptance.

## Initial repair pass — implemented, CI/device validation pending
- [x] Keep Build #673 as the code base, including Firebase and App Check.
- [x] Complete the boot receiver Room migration chain through schema v11.
- [x] Use exact medication alarms when permitted by Android, with inexact fallback.
- [x] Persist the originating scheduled time in notification history.
- [x] Match intake confirmation to the originating scheduled time where available.
- [x] Parse fractional and mixed-fraction medicine quantities.
- [x] Clear stale page snapshots on patient-profile switch.
- [x] Require explicit user action before starting background step tracking.
- [x] Include medicine image data in encrypted backup and restore.
- [x] Move backup/restore work off the UI thread and clear passwords on picker cancellation.
- [x] Use Asia/Kuala_Lumpur for Ibadah reminder scheduling.
- [x] Remove ChatGPT and Gemini handoff options while retaining other providers.
- [x] Add exact-alarm permission guidance and reschedule when permission becomes available.
- [ ] Add/complete automated tests for each change above.
- [ ] Complete Debug and Release APK build verification.
- [ ] Install and test the APK on the owner's Android phone.

## Phase 1 — full Build #673 inventory and regression baseline
- [ ] Inventory every screen, menu, setting, permission, service, receiver, DAO, entity, migration and integration.
- [ ] Capture the Build #673 feature list and expected navigation paths.
- [ ] Compare all current source modules against Build #673.
- [ ] Establish regression tests for all existing user-visible functions.

## Phase 2 — preserve and restore existing functionality
- [ ] Verify profile registration, master/sub-profile management and switching.
- [ ] Verify all medicine, appointment, health-record and NCD workflows.
- [ ] Verify stock batches, expiry alerts, intake logs and stock movements.
- [ ] Verify fitness, GPS, step tracking, goals, metrics and reports.
- [ ] Verify Ibadah, prayer times, Qibla, azan, Ramadan, doa and Hijri calendar.
- [ ] Verify Smart Scan/OCR, AI assistant, offline functions and existing provider handoffs.
- [ ] Verify all existing themes, language modes and navigation behavior.
- [ ] Confirm no original feature has disappeared or been replaced with a reduced implementation.

## Phase 3 — remaining upgrades
- [ ] Review database-at-rest encryption options and migration risks.
- [ ] Complete backup coverage for required settings, notification history and model files where appropriate.
- [ ] Complete medicine stock deduction and reconciliation after confirmed intake.
- [ ] Complete health trends charts, unit validation and NCD report coverage.
- [ ] Add OCR image-size handling and storage controls.
- [ ] Complete local AI model packaging/loading and clearly distinguish rule-based fallback from model inference.
- [ ] Add GPS-session crash recovery and route-sharing privacy controls.
- [ ] Refresh Ibadah prayer times daily and re-arm the next day's alarms from fresh data.
- [ ] Complete language coverage across all screens and date/calendar labels.
- [ ] Review performance, memory use and error handling across large datasets.

## Phase 4 — integration testing
- [ ] Test profile isolation across every module.
- [ ] Test medicine reminders through reboot, timezone change, Doze and permission denied/granted cases.
- [ ] Test backup/restore with legacy backups and large image/document sets.
- [ ] Test health, NCD, medicine stock and report data consistency.
- [ ] Test fitness GPS and step tracking lifecycle.
- [ ] Test Ibadah daily refresh, audio stop controls and offline behavior.
- [ ] Test OCR/AI offline and network-restricted behavior.
- [ ] Test Malay, English and Perak dialect end-to-end.

## Phase 5 — APK build and artifact verification
- [ ] Build Debug APK.
- [ ] Build signed Release APK.
- [ ] Verify package ID, version code/name, signing and APK integrity.
- [ ] Run Room migration instrumentation tests.
- [ ] Run module-specific instrumentation/unit tests.
- [ ] Archive APKs and test diagnostics for this exact commit.

## Phase 6 — physical-device acceptance
- [ ] Install Debug/Release candidate on the owner's phone.
- [ ] Test first launch, profile registration, profile switching and app lock.
- [ ] Test medication alarms and notification actions.
- [ ] Test backup and restore with real app data.
- [ ] Test health records, NCD, reports and Smart Scan.
- [ ] Test fitness, step sensor and GPS lifecycle.
- [ ] Test Ibadah prayer times, Qibla and azan/audio controls.
- [ ] Test all languages, themes, Back navigation and Android system permissions.
- [ ] Owner confirms all functions work before baseline promotion.

## Status definitions
- **Implemented** means a code change is present, not that it has passed CI or device testing.
- **Verified** requires a passing automated test or a reproducible manual test.
- **Accepted** requires owner confirmation on the physical device.
