# MYMEDIVIA IBADAH 2.2.2 upgrade

## Starting point
- Based on the user-verified Build #583 source commit: `dad7ad3eca144666f2923c2d4c9a6bceaf88d8e1`.
- Work is isolated on `feature/mymedivia-ibadah-upgrade-583`; Build #560 and the existing Build #583 branch are unchanged.
- Android version: 2.2.2 (versionCode 222).

## Implemented in this first increment
- Added a location auto-detection action to the prayer-zone screen.
- Requests foreground coarse/fine location permission only when the user starts detection.
- Uses the device's last-known GPS/network location and Android Geocoder locally; coordinates are not sent to a third-party geocoding service.
- Suggests a JAKIM zone only when a supported locality/district match is found. Otherwise, keeps manual zone selection available and tells the user that the zone is uncertain.
- Bidor/Tapah/Slim River locality is mapped to PRK01 as an initial district rule; user confirmation is requested before loading prayer times.

## Next implementation gates
1. Build and run the Android CI workflow; fix any compile/test failures.
2. Expand zone matching against a verified JAKIM zone-to-district reference rather than guessing from broad geographic proximity.
3. Add a searchable, categorized dua library. Each entry must include Arabic, transliteration, Malay meaning and a source reference. Do not attribute general supplications to the Prophet without evidence.
4. Add online/offline audio only after selecting stable, legally reusable recitation sources with attribution, direct media URLs and download/cache terms. Do not ship invented or unverified audio URLs.
5. Verify offline behavior, playback lifecycle, download cancellation/storage handling, and permission-denied fallback.

## Acceptance checks
- Denying location permission leaves manual zone selection functional.
- Granting permission displays the detected locality and a suggested zone before applying it.
- Unknown/ambiguous localities do not silently change the selected zone.
- Existing prayer times, reminders, qibla compass and other app modules remain intact.
- A successful CI build is not a substitute for installation and testing on the user's phone.
