# MYMEDIVIA — Master Upgrade Register

Baseline protection:
- Stable user reference build: MYMEDI-APK-build-242.zip. Do not replace or uninstall it until a newer APK is installed and verified on the user's phone.
- Current audited snapshot: commit 07f8c2e8ba5659de2b0be29c0218e1243b7337af (Build #354).
- Build #354 CI passed: debug/release build, APK verification, Room migration instrumentation, schema preservation checks. This is not device-level verification or proof that every requested feature is complete.
- Keep existing local data and database migrations intact. No destructive reset.

Status meanings:
- VERIFIED: supported by source and relevant automated test.
- PRESENT—TEST REQUIRED: implementation exists; real device or end-to-end test remains.
- PARTIAL / AUDIT: some code exists, but completeness is not established.
- GAP / FIX REQUIRED: known missing or correctness issue.
- NOT VERIFIED: no sufficient evidence yet.

## Master requirements

| Area | Requirement | Current evidence/status | Acceptance evidence required |
|---|---|---|---|
| Release safety | Preserve build 242 as rollback baseline | VERIFIED as project constraint | New APK installed alongside/over compatible package without losing data |
| Build | Build debug and release APKs | VERIFIED in #354 | Repeat on final commit |
| Database | Room migration and schema preservation | VERIFIED in #354 configured tests | Test all supported old DB versions and preserve user rows |
| Profiles | Multiple family profiles, no online account/login | PARTIAL: local owner UID and family-space flow exist; legacy master-account methods remain in MainActivity | Remove dead/active legacy account flows safely; first-run and multi-profile device tests |
| Profile fields | DOB, automatic age, gender, height, weight, BMI | NOT VERIFIED | Inspect model, forms, persistence, validation, report |
| Profile medical context | Allergies, blood group, medical/family history, emergency contact, doctor/clinic | PARTIAL: blood group/emergency fields exist; allergy/history tables exist; doctor/clinic and family history need audit | Per-profile CRUD, persistence, isolation, export |
| App lock | Android device biometric/credential lock | PRESENT—TEST REQUIRED: biometric lock preference and prompt exist | Verify enable/disable, cancellation, resume/relaunch, devices without biometric |
| Medication | Medicine entries, editable dose/instructions, before/after meal | PARTIAL—AUDIT | Verify fields, editing, per-profile association, migrations |
| Medication schedule | Multiple times/repeat days and reminders | PRESENT—TEST REQUIRED: scheduler/receivers exist | Verify Android 13+ notifications, exact alarms, reboot/timezone, battery restrictions |
| Intake history | Taken/missed/late confirmations and history | PARTIAL—AUDIT: intake log and stock entities exist | Verify complete UI, edits, profile filtering, reports |
| Stock | Medicine stock, batches, expiry and movements | PARTIAL—AUDIT: stock tables exist | Verify CRUD, expiry alerts, low-stock alerts, history |
| Appointments | Doctor/clinic appointments and reminders | PRESENT—TEST REQUIRED | Verify CRUD, reminders, Calendar export |
| Android Calendar | Add appointments/reminders to Android Calendar | NOT VERIFIED | Verify permission, event creation, no duplicate events |
| Health records | Blood glucose, BP, pulse, cholesterol, uric acid | PARTIAL—AUDIT | Verify fields, units, dates, charts and per-profile isolation |
| Additional health metrics | HbA1c and kidney function | NOT VERIFIED | Confirm whether requested/implemented; add only with safe reference ranges and units |
| Health interpretation | Simple system comments based on readings | PARTIAL—AUDIT | Validate ranges, units, wording, disclaimers, no diagnosis claims |
| PDF reports | Export/print per profile and date range | PARTIAL—AUDIT | Verify complete content, profile identity, readable PDF and share/print |
| Documents/OCR | Camera/document capture, OCR and saved health documents | PRESENT—TEST REQUIRED: ML Kit text recognition and CameraX remain | Verify offline model availability, review-before-save, image storage and restore |
| Activity history | App audit log/history and navigation/history requested | PARTIAL—AUDIT: auditLogs table exists | Verify UI, filters, retention, accurate old/new values |
| Steps | Step tracking | PARTIAL—AUDIT: sensor listener fields exist | Verify sensor availability, background behavior, persistence |
| Jogging/GPS | Route, distance, duration, speed and session history | PRESENT—TEST REQUIRED: service and entities exist | Test permission flow, foreground notification, GPS loss, pause/stop, battery and map/route display |
| Wi-Fi sharing | Offline local sharing between phones | NOT VERIFIED | Implement secure local transfer, device discovery/pairing, confirmation, conflict handling and tests |
| Backup | Offline export/import of all data | GAP / FIX REQUIRED: export is plain JSON; family spaces/familySpaceId are not preserved; restore merge and orphan-file risks need fixing; encrypted legacy restore mismatch | Round-trip tests with multiple family spaces, non-empty DB, duplicate IDs, all tables and documents; explicit UX for encryption |
| Offline | Core features usable without internet | PARTIAL—AUDIT: local Room and on-device features exist; INTERNET permission and LiteRT/ML Kit model behavior need audit | Network-disabled functional test; clearly identify any feature requiring connectivity |
| Language | Malay/English selection persists across navigation/relaunch | NOT VERIFIED: prior language/back-navigation issue reported | Test all screens, back navigation, app restart and locale persistence |
| UI/UX | Consistent polished dashboard, menus, settings and navigation | PARTIAL—AUDIT | Screen-by-screen review on phone dimensions; accessible touch targets and no clutter |
| Branding | Full MYMEDIVIA logo in header and app launcher icons | PARTIAL—AUDIT: launcher mipmap references exist; drawable ic_medical_shield exists | Inspect actual rendered launcher/header assets |
| Ads | No advertisements | NOT VERIFIED: no ad SDK visible in app Gradle dependencies inspected so far | Scan all modules/dependencies/source/manifest and confirm no ad placement |
| Google services | Remove Google Login and Google Drive backup | PARTIAL VERIFIED: Drive store and play-services-auth dependency removed; residual plugin declarations/source strings need scan | Full repository scan; confirm no login/Drive UI or runtime dependency |
| Family data isolation | Every record belongs to correct profile/family space | PARTIAL—AUDIT: many records keyed by patientId; jogging sessions use familySpaceId; foreign keys absent on some tables | Audit all DAO queries and UI paths; tests preventing cross-profile leakage |
| Free/non-commercial | Free, no ads, not commercial | REQUIREMENT RECORDED | Ensure no billing/subscription/ads; no claim of public distribution terms without review |

## Known immediate fixes
1. Audit and remove obsolete master-account setup/login/recovery/biometric methods and all call sites without deleting current device-lock preferences or changing owner UID/data.
2. Redesign BackupRestore round-trip format to preserve family spaces and every entity relationship; validate before transaction and clean up staged document files on failure. Do not silently discard duplicate/conflicting rows.
3. Audit all requested profile fields and per-profile isolation.
4. Confirm actual local Wi-Fi transfer implementation; if absent, implement only after defining safe transfer and conflict behavior.
5. Audit language persistence, history/report UI, Calendar integration, step/jogging behavior, launcher/header logo and ads.
6. Add feature-level automated tests and a single final CI workflow that runs all checks before publishing a candidate APK.

## Release gate
Do not call the project complete or replace build 242 until:
- All requirements above have an evidence-backed status.
- All GAP/FIX REQUIRED items are fixed and covered by tests.
- CI passes on the final commit.
- APK installs and upgrades on the user's actual Android phone without data loss.
- User confirms critical flows (profiles, medicine reminders, records, backup/restore, language and lock).


## Additional explicit requirements to track (not detailed enough in the initial register)

| Requirement | Why it needs a separate acceptance check | Status |
|---|---|---|
| Family Space Manager | User accepted separate family spaces without Master Account ID/password. Need create, switch, rename, archive/delete with confirmation, and ensure each space sees only its own profiles and records. | NOT VERIFIED |
| Per-space data isolation | Enforce familySpaceId for every relevant patient, medicine, appointment, health record, document, audit, stock and export/restore path; test switching spaces and cross-space access. | GAP / AUDIT |
| Device lock on every app opening | User requested phone system security (PIN/password/fingerprint/face unlock) when app is opened. Confirm lock timing, background timeout, app resume and device credential fallback—not just biometric preference. | PRESENT—TEST REQUIRED |
| No Master Account remnants | Remove legacy master username/password, recovery code, master biometric and logout paths while preserving device-lock preferences, local owner UID and family data. | GAP / FIX REQUIRED |
| First-use profile registration | First launch should register a family/patient profile without creating an online account or requiring Master Account credentials. | PARTIAL / TEST REQUIRED |
| Main-phone hub for local sharing | User described one Android phone as the main storage hub and offline Wi-Fi sharing with other phones. Define sender/receiver roles, pairing/approval, which phone owns the authoritative data, and conflict handling. | NOT VERIFIED |
| Separate family-space backup/restore | In addition to whole-app backup, verify backup/restore can target the intended family space without mixing records from other spaces. | NOT VERIFIED |
| Two-way/clear Calendar behavior | User asked for Android Calendar sync and medication alarms. Specify whether appointments are exported only or synchronized both ways, duplicate prevention, edit/delete behavior, and how medication alarms remain scheduled. | NOT VERIFIED |
| Full data carry-forward from build 242 | Test upgrade using a copy of the actual v242 database/data, including profiles, medicines, schedules, health records, documents and preferences. Generic Room schema tests alone do not prove this. | NOT VERIFIED |
| User's phone-only release workflow | APK download, install/update and backup instructions must be usable on the user's Android phone without requiring a PC. | NOT VERIFIED |
| Family profile-specific health reports | Reports must clearly identify the selected family space and patient, and must never include another profile's data. | NOT VERIFIED |

These items are explicit project constraints or necessary acceptance details derived from the user's previously agreed architecture. They are not claims that the features already exist.


## Confirmed additions from Settings review (2026-12-18)

| Requirement | Acceptance criteria | Status |
|---|---|---|
| Edit family/patient profiles | Each profile has a clear Edit action; saved changes persist and are reflected consistently across the app. | NOT VERIFIED |
| Delete family/patient profiles | Each profile has a Delete action with explicit confirmation; prevent accidental deletion and explain the effect on linked records/backups before final confirmation. Preserve data integrity and avoid deleting other profiles' data. | NOT VERIFIED |
| Complete English localization | When English is selected, every Settings heading, category, description, button, dialog, validation message and profile label shown on the Settings screen must be English. No mixed Malay/English strings. | KNOWN ISSUE — FIX REQUIRED |
| Complete Malay localization | When Bahasa Melayu is selected, all corresponding Settings UI strings must be Bahasa Melayu Malaysia consistently. | NOT VERIFIED |
| Persist language selection | Selected language remains active after Back navigation, page changes, app restart and process recreation. | KNOWN ISSUE — FIX REQUIRED |
| Localization regression test | Add UI/string tests or equivalent checks covering both languages on Settings and profile management, including navigation/back behavior. | NOT VERIFIED |

### Screenshot review note
The supplied Settings screenshot shows English selected but Malay text remains in category labels/descriptions (for example “Bahasa”, “Paparan & Tema”, “Maklumat Aplikasi”, and Malay descriptions). This is a confirmed mixed-localization defect, not an approved bilingual design.

### Profile deletion safety
Profile deletion must be scoped to the selected profile only. Before implementation, audit all linked medical records, medication reminders, appointments, attachments, reports, family-space membership and backup behavior. Do not silently cascade-delete medical history or unrelated profile data. Provide a clear confirmation and an appropriate export/backup path where needed. Do not implement destructive deletion until data relationships and migration behavior are tested.


## Family Space screen defects reported from device screenshot (2026-12-18)

| Requirement / defect | Acceptance criteria | Status |
|---|---|---|
| Prevent duplicate/accidental empty Family Spaces | Audit creation and migration logic. Do not create extra spaces automatically or on repeated taps/re-entry. Existing user spaces must remain visible and unchanged. | INVESTIGATE |
| Empty spaces should be manageable | Show clear Edit/Rename and Delete/Archive actions for each space, with confirmation and protection for the default/last space. | NOT VERIFIED |
| Profile counts must be accurate | Each Family Space count reflects only non-archived profiles belonging to that space; count must refresh immediately after create/edit/delete/move/switch. | INVESTIGATE |
| Active space vs selected profile clarity | Clearly distinguish active Family Space from selected patient profile. If no patient is selected, show a localized "No profile selected" state and a clear action to add/select a profile. | KNOWN UX ISSUE |
| Family Space list usability | Show meaningful space name, profile count, active indicator and management actions; avoid raw/cryptic labels where possible. | UX REVIEW REQUIRED |
| Language consistency on Family Spaces screen | All labels, explanatory text, buttons and empty states must follow selected app language with no mixed Malay/English. | KNOWN ISSUE — FIX REQUIRED |

### Screenshot evidence
The supplied Family Spaces screen shows three spaces ("Keluarga Saya" with 2 profiles, "MUHAMMAD NAZRIN ALIAS" with 0 profiles and active, and "mn" with 0 profiles), while the header says "Active profile: None selected". The screen itself does not establish whether the two zero-profile spaces are accidental; audit the database creation history and user flows before removing anything. Do not auto-delete or merge any Family Space or move records without explicit user confirmation and a verified backup.


## Confirmed profile hierarchy and UI redesign requirements (2026-12-18)

### Profile hierarchy
- Present the active family workspace as the container, not as if it were a patient profile.
- Inside that workspace, show exactly one clearly labelled MASTER PROFILE owner (editable and deletable only through the stronger master-deletion flow) and a separate SUB-PROFILES / FAMILY MEMBERS section containing any number of member profiles.
- Each sub-profile has its own Edit and Delete actions. Deleting a sub-profile deletes only that member and all linked data after explicit confirmation; other profiles and the master remain untouched.
- The master profile also has Edit and Delete. Master deletion requires three distinct confirmations: (1) clear warning explaining that the whole family workspace and all linked data will be deleted, (2) deliberate typed confirmation such as PADAM, and (3) device credential/biometric authentication. If any step is cancelled or fails, do not delete anything.
- Do not confuse Family Space management with patient-profile management. If multiple family workspaces remain supported, place workspace switching/management in a separate, clearly named screen/section. Never show workspace names in the patient-profile list.
- Do not automatically remove, merge or rename existing workspaces during the redesign. Audit their contents and obtain explicit confirmation before any destructive cleanup.

### Profile screen visual and usability redesign
- Replace the visually crowded mixed list with a clear hierarchy: page title; active family workspace; MASTER PROFILE card; SUB-PROFILES / FAMILY MEMBERS list; prominent Add Family Member action.
- Use distinct visual treatment and text labels for MASTER PROFILE and SUB-PROFILE. Do not rely on color or icons alone to communicate the distinction.
- Each profile row/card shows the person's name, role label and a consistent compact Edit action and Delete action. Avoid oversized full-width purple buttons for every profile.
- Make the currently selected patient explicit and distinct from the active family workspace. Use separate labels such as “Active family space” and “Selected health profile”; never show “Active profile: None selected” when a profile is actually selected.
- Put medication, health records, appointments, documents, reports and activity under the currently selected profile, with a persistent visible indication of whose records are being viewed.
- Keep navigation and Settings consistent across the app: consistent spacing, typography, icon style, button sizes, card radius, contrast and back navigation; simplify Settings categories and avoid redundant controls.
- Full Malay (Bahasa Melayu Malaysia) and English localization is required on every profile screen, dialog, button, validation/error message and empty state. No mixed-language screen. Persist the chosen language through navigation, Back, app restart and process recreation.
- Layout must be responsive on the user's Android phone, accessible, readable and usable with large touch targets. Avoid clutter and excessive decorative gradients.

### Acceptance tests
- Create multiple sub-profiles under one master; verify each can be selected, edited and independently managed.
- Verify all profile-linked modules always show the selected person's name and never mix data between members.
- Delete one sub-profile and verify only that profile and its linked data are removed; master and other members remain intact.
- Exercise all three master-deletion confirmations, cancellation at each step, failed biometric/device authentication and successful confirmation on a test copy only.
- Verify Family Space switching is separate from profile selection and that existing empty spaces are not silently removed.
- Run screenshot/UI checks for Malay and English on Profile, Family Space, Settings and linked module headers; verify no mixed strings and correct selected-profile state.
- Do not run destructive deletion tests against the user's live v242 data. Use disposable test data and retain v242 as rollback baseline.

Status: SPECIFICATION CONFIRMED BY USER; IMPLEMENTATION AND DEVICE TESTS NOT YET VERIFIED.
