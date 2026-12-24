# MYMEDIVIA — Voice Medicine Reminder

## Locked product requirements

- Apply to medication reminders only; do not alter appointment, health-tip, or ibadah reminders.
- Play a short, licensed, non-identifying police-style alert sound for approximately 1–2 seconds. Do not bundle an unlicensed recording of an actual police siren.
- Follow the alert with a real human voice recording, not Android TextToSpeech.
- Provide selectable male and female voice recordings.
- Malay message: “Waktu ubat anda sudah tiba. Sila semak dos pada notifikasi.”
- Keep the medication name and dose in the notification, not in the generic spoken prompt.
- Provide a clear “DAH AMBIL / MAKAN” notification action. On confirmation, persist the taken event against the correct medicine and patient, then dismiss the reminder notification.
- Preserve existing reminder scheduling, recurrence, reboot rescheduling, notification history, and profile isolation.
- Respect Android notification permission, notification volume, Do Not Disturb, and media/audio focus behavior. Never claim playback is guaranteed when Android settings prevent it.

## Required audio assets before final integration

The app needs a licensed alert asset and two human voice recordings (male and female) supplied with permission for in-app distribution. Suggested resource names:

- `app/src/main/res/raw/medicine_alert.mp3`
- `app/src/main/res/raw/medicine_voice_ms_male.mp3`
- `app/src/main/res/raw/medicine_voice_ms_female.mp3`

No audio asset is fabricated or represented as a real recording. Until these files are supplied and verified, the feature must not be marked complete.

## Release gate

Build and automated tests are not proof of successful playback or medication confirmation on a phone. Keep Build #600 as the stable baseline until the new APK is installed and the user confirms the siren-style alert, both voice choices, notification action, persisted confirmation, and existing reminders all work on-device.
