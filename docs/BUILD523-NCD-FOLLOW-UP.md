# MYMEDIVIA Build #523 — NCD Follow-up Care

Base source: user-confirmed Build #522 commit `05578d2f70f5ad26e127e967ebf1191c6f52410b`.

## Implemented in this draft
- Add an Edit action to each NCD visit in the selected profile's history.
- Edit all recorded visit fields, including clinic, clinician, measurements, tests, notes and follow-up date.
- Validate dates as real calendar dates in `YYYY-MM-DD` format.
- Reject invalid/non-positive numeric values and require systolic/diastolic values as a pair.
- Recalculate BMI from the edited weight and height.
- Check the visit's patient ID against the active profile before updating.

## Not included yet
- Follow-up notifications or alarms.
- NCD trend charts and PDF report integration.
- Atomic batch import and dedicated NCD backup/restore tests.

## Release gate
This is a draft change only. Build #522 remains the stable baseline. Do not merge or replace it until CI passes and the APK is installed and manually tested on the user's phone.
