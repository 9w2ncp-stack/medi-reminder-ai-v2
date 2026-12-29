# MYMEDIVIA IBADAH — Full Audit and Upgrade

## Baseline and change control

- Starting source: user-confirmed MYMEDIVIA IBADAH Build #676.
- Starting commit: `523b5763e0e94c2af6b68febcd219442c982916f`.
- Working branch: `upgrade/ibadah-full-audit-from-676`.
- Keep Build #676 as the stable baseline until the user installs and tests a new APK on the TECNO POVA 6 Pro 5G and confirms all functions work.
- Do not merge this work without the user's approval.
- Keep general MYMEDIVIA and DSP SMART TUNING PRO separate.

## Initial source audit

### 1. Prayer zone and GPS

- The current location resolver uses reverse geocoding and a partial hard-coded district/state mapping.
- It explicitly maps Pulau Pinang, selected Perak districts, Selangor and Kuala Lumpur/Putrajaya, but does not cover all Malaysian JAKIM zones.
- If the geocoder returns an unmapped location, the app asks the user to choose a zone manually. This is safer than silently selecting an unrelated zone, but it does not meet the full automatic-zone requirement.
- The zone catalogue is downloaded from a third-party Waktu Solat API. The app must validate the catalogue, selected zone and response shape before using them.
- The screenshot shows SBH02 selected while the app reports that GPS location is not sufficiently accurate. This is a displayed selected zone, not proof that GPS identified that zone.

### 2. Prayer-time data and scheduling

- Prayer times are fetched for the current Malaysia date and selected zone, and the source attempts to match the exact date.
- A same-day, same-zone cache exists, with an explicit warning that cached data may be stale.
- Prayer alarms are recalculated when prayer data is loaded or reminder toggles change.
- The recurring receiver stores and reuses the same hour/minute. It does not itself fetch the next day's prayer times or recalculate prayer alarms. Daily refresh and alarm rollover therefore remain an important gap.
- Do not present third-party API data as officially verified JAKIM data. Show source, date, zone and last-updated status, and retain a clear official verification path.

### 3. Azan audio

- A foreground audio service has a persistent stop action and guarded MediaPlayer release paths.
- Validate stop behavior from the notification, service lifecycle, audio completion/error, app navigation and Android background restrictions on a physical device.
- Confirm regular and Fajr audio remain independently configured and available offline.

### 4. Qibla

- The current implementation requests a fresh high-accuracy location and computes the bearing to the Kaaba with magnetic declination.
- It rejects GPS fixes worse than 100 m and requires medium/high sensor accuracy before describing the compass as reliable.
- Test device rotation, calibration, sensor absence, stale GPS, permission denial and magnetic interference. A compass reading must remain clearly marked unreliable when sensor accuracy is insufficient.

### 5. Localization and screen layout

- The screen heading and some controls use the language helper, but multiple visible labels, reminder names, buttons, status messages and content remain hard-coded in Malay.
- The supplied screenshot demonstrates mixed Malay/English content when English is selected.
- The root screen currently handles bottom navigation insets for the footer but does not explicitly apply a status-bar top inset to the header/root. The screenshot shows the title overlapping the status bar.
- Review footer height, scroll bottom padding, small-screen behavior, font scaling, touch target sizes and contrast. Ensure the final content can scroll above the persistent Back action.

### 6. Alarm receiver security and recovery

- The internal Ibadah alarm receiver is now declared `android:exported="false"`; verify boot/time/time-zone broadcasts are still delivered on supported Android versions during device acceptance tests.
- Boot/time/time-zone recovery currently restores persisted fixed-time schedules. It must be tested against the next-day prayer-time refresh requirement.
- Verify exact-alarm permission behavior and fallback behavior across supported Android versions.

## Upgrade work plan

1. Complete source inventory for IbadahActivity, receiver, audio service, manifest, app settings, calendar/Ramadan/dua flows and existing tests.
2. Correct zone selection safety and prayer-time source/date/zone validation; implement reliable daily refresh and alarm rescheduling.
3. Harden Azan, notification, Qibla, boot/time-zone recovery and receiver exposure.
4. Complete Malay/English localization and repair system-bar insets, scrolling, footer and accessibility.
5. Add automated regression tests and update the verification matrix.
6. Build APK and run emulator/CI checks; then require physical-device validation before any baseline promotion.

## Device acceptance checklist

- [ ] GPS permission granted/denied and inaccurate GPS behavior
- [ ] Correct manual and automatic JAKIM zone selection
- [ ] Today's prayer times match selected zone and date
- [ ] Next-day prayer times refresh and alarms are recalculated
- [ ] Offline cache is same-date and same-zone only
- [ ] Azan normal/Fajr audio, stop action, completion and error lifecycle
- [ ] Qibla bearing, rotation, sensor accuracy and calibration warnings
- [ ] Ramadan dashboard, Imsak and Maghrib values, categorized duas
- [ ] Hijri dates and Islamic events with official-date caveats
- [ ] Malay and English are complete on every Ibadah screen
- [ ] Status bar, navigation bar, Back action and scroll on TECNO POVA 6 Pro 5G
- [ ] Reboot, time change, time-zone change and exact-alarm permission paths
- [ ] No regression to medication, health, profile, backup or unrelated MYMEDIVIA modules

## Additional hardening — 26 December 2026

- Tightened automatic GPS zone detection from a permissive 1,000 m accuracy threshold to 150 m. If the fix is weaker or the location-to-zone mapping is ambiguous, the app asks the user to select a zone manually rather than guessing.
- Removed the previous blanket Selangor-to-SGR01 mapping; only a limited set of recognized district names can suggest SGR01. This intentionally favors manual selection for uncertain districts until a complete authoritative district-to-JAKIM-zone mapping is verified.
- Localized the remaining visible GPS status/errors, Azan audio test/save messages, Qibla warnings, compass title, and common dialog close/refresh actions for Malay/English.
- Added the full-audit branch to the APK workflow push trigger. CI must still be confirmed against the latest branch head; previous PR run #724 was still building an earlier head when last checked.
- Daily background refresh and next-day alarm rollover remain outstanding. No claim is made that this phase is complete.

## Status

This document records the first source-backed findings and work plan. It does not claim that the remediation is complete or that an APK has passed device testing.

## Progress log — 26 December 2026

- First UI remediation: status-bar and navigation-bar inset handling; primary prayer-zone, Qibla, nearby mosque, JAKIM schedule and reminder labels localized for Malay/English; Islamic Centre/Ramadan menu labels localized.
- Security remediation: internal Ibadah alarm receiver changed to `android:exported=false`.
- Build tooling: KSP Gradle plugin updated from 2.3.15 to 2.3.16 after CI run #719 failed during plugin resolution for 2.3.15. The failure occurred before Kotlin compilation; no APK was produced. A new successful build is still required.
- Still not complete: automatic mapping for all Malaysian zones, background daily prayer-time refresh and alarm rollover, full nested-screen localization, dynamic Hijri date and complete Ramadan/dua verification, and physical-device tests.

Do not mark any phase complete until its automated checks and the TECNO POVA 6 Pro 5G acceptance tests pass.
- Follow-up prayer-data hardening: validate that all five required prayer values parse successfully before caching/scheduling; interpret epoch prayer times explicitly in `Asia/Kuala_Lumpur`; on network, timeout or response errors, display only a cache matching the current Malaysia date and selected zone.
- CI #722 was observed building the earlier audit commit; it was still running at the last check. The subsequent prayer-data hardening commit requires its own CI result before acceptance.
- GPS zone resolution now calls the documented Waktu Solat API endpoint `/zones/{latitude}/{longitude}` after requiring a fresh location fix with accuracy no worse than 150 m. It validates the returned JAKIM zone code against the loaded zone catalogue and falls back to explicit manual selection on any error or unknown code. This replaces the incomplete local district heuristics for automatic selection.
- API reference used: `https://api.waktusolat.app/docs` (GPS zone lookup and complete zone catalogue).
- Daily refresh implementation started: added `IbadahPrayerRefreshWorker` using WorkManager with network constraints, first execution scheduled for 00:05 Malaysia time and a 24-hour periodic cadence. It fetches the selected zone's monthly V2 feed, accepts only an exact matching date, validates all five core prayer times, updates the same-day cache and rolls prayer/imsak/iftar alarms forward.
- The worker is enqueued when the Ibadah screen opens. It still requires a successful build and verification of the actual V2 response shape, retry behavior, boot persistence, alarm permission paths and next-day rollover on the physical device.

## Progress log — 29 December 2026

- User approved continuing the comprehensive MYMEDIVIA IBADAH audit and UI/UX improvement from the Build #676 baseline.
- Continued the existing draft PR #61 rather than opening a duplicate. General MYMEDIVIA Build #797 and the DSP projects remain untouched.
- Applied a first visual polish pass to the Ibadah screen's shared components: theme-aware rounded surfaces, improved spacing and line-height, clearer section labels, larger touch targets, elevated action cards, and improved Arabic RTL dua presentation.
- Verified the current Waktu Solat API documentation: monthly V2 endpoint is `/v2/solat/{zone}`; the monthly payload uses a `prayerTime` list with Unix timestamps and ISO date fields. The worker's accepted V2 list/date/time parsing must be tested against a live response before being considered complete.
- Important scheduling limitation: WorkManager periodic execution is best-effort and is not an exact 00:05 trigger. Prayer alarm times are scheduled separately through AlarmManager; device tests must verify exact-alarm permission and fallback behavior.
- Remaining audit items: verify live V2 payload handling on-device/CI, daily refresh retry and next-day alarm rollover, Hijri/Ramadan content correctness, complete nested-screen Malay/English localization, Azan service notification/stop lifecycle, Qibla sensor reliability, and full regression.
- The UI polish commit is not yet validated by CI. No APK is declared ready and Build #676 remains the official IBADAH baseline.
