# MYMEDIVIA Admin & Communication System

This console is separate from the Android app. Ordinary MYMEDIVIA users do not need an account or login.

## Firebase project

The Android app configuration in `app/google-services.json` identifies project `medi-reminder-7cb8f`.

Before cloud features can work:

1. Enable Cloud Firestore and Cloud Functions in the Firebase project.
2. Register a **Web App** in the same Firebase project.
3. Configure Firebase App Check for the Android app with Play Integrity.
4. Configure App Check for the Web App with reCAPTCHA v3 and copy its site key.
5. Enable Email/Password sign-in for the admin console only.
6. Set the custom claim `admin: true` on approved administrator accounts using a trusted Admin SDK environment. Never put a service-account key in this repository or APK.
7. Deploy the functions and Firestore rules with the Firebase CLI from a trusted development environment:
   `firebase deploy --only functions,firestore:rules`.
8. Serve `admin-console/` over HTTPS. Paste the Web App config and App Check site key into the console to connect.

## Privacy model

- Analytics is off by default and requires an explicit in-app opt-in.
- The app sends only a random installation UUID, app version and Android API level.
- No patient names, profile data, medicines, diagnoses, measurements, documents or GPS coordinates are sent.
- Withdrawing consent stops future heartbeats and requests deletion of the installation analytics record. If offline, deletion is retried on a later app launch.
- Notification opt-in is separate from analytics consent. Turning notifications off unregisters the FCM token.
- Only administrators with the Firebase custom claim `admin: true` can read aggregate analytics or send broadcasts.
- Broadcasts are stored in the in-app inbox and delivered by FCM to devices that opted in to developer announcements.
- App updates are announcements only; the app never silently installs an APK.

## Important release gate

A successful GitHub Actions build does not prove Firebase services are deployed or that the APK works on a physical phone. Configure the Firebase services, deploy the backend, then install and test the APK on the TECNO POVA 6 Pro 5G before considering this upgrade stable.
