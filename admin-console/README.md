# MYMEDIVIA Admin Console

Console web berasingan untuk pentadbir MYMEDIVIA. Pengguna aplikasi Android biasa tidak memerlukan akaun atau log masuk.

## Fungsi konsol

- Ringkasan pemasangan yang memilih untuk berkongsi statistik, aktiviti 24 jam/7 hari/30 hari dan pecahan versi.
- Terbitkan pengumuman pembangun, keluaran baharu, penyelenggaraan, gangguan teknikal dan makluman keselamatan.
- Sasarkan pengumuman kepada semua versi atau satu versi aplikasi.
- Paparkan sejarah sehingga 50 pengumuman terkini.
- Log masuk pentadbir melalui Firebase Authentication. Hanya akaun dengan custom claim `admin: true` dibenarkan menggunakan fungsi pentadbiran.

## Konfigurasi Firebase

Projek Firebase aplikasi: `medi-reminder-7cb8f`.

1. Aktifkan Cloud Firestore, Cloud Functions dan Authentication.
2. Daftarkan Firebase Web App dalam projek yang sama.
3. Aktifkan kaedah Email/Password untuk akaun pentadbir sahaja.
4. Tetapkan custom claim `admin: true` kepada akaun pentadbir menggunakan persekitaran Admin SDK yang dipercayai. Jangan simpan service-account key dalam repositori atau APK.
5. Konfigurasikan App Check Android menggunakan Play Integrity.
6. Konfigurasikan App Check Web menggunakan reCAPTCHA v3 dan sediakan site key.
7. Deploy backend dan peraturan Firestore:
   `firebase deploy --only functions,firestore:rules`.
8. Hoskan kandungan folder `admin-console/` melalui HTTPS.
9. Buka konsol, tampal Firebase Web App config serta reCAPTCHA v3 site key, kemudian log masuk.

## Privasi dan keselamatan

- Analitik pemasangan kekal pilihan pengguna dan dimatikan secara lalai.
- Data analitik terhad kepada UUID pemasangan rawak, versi aplikasi dan Android API level.
- Nama pengguna/pesakit, profil, ubat, diagnosis, bacaan kesihatan, dokumen dan koordinat GPS tidak dihantar ke backend analitik.
- Menarik balik persetujuan analitik menghentikan heartbeat dan meminta rekod analitik pemasangan dipadamkan.
- Pengumuman pembangun diaktifkan secara lalai dalam tetapan aplikasi; pengguna boleh mematikannya. Paparan push notification tetap tertakluk kepada kebenaran notifikasi Android.
- Hanya pentadbir yang mempunyai custom claim `admin: true` boleh membaca statistik agregat, sejarah pengumuman atau menghantar siaran.
- Sejarah pengumuman dibaca melalui callable Cloud Function yang memerlukan App Check dan pengesahan pentadbir. Token FCM dan ID peranti tidak dipulangkan kepada konsol.
- Pengumuman juga disimpan dalam peti masuk aplikasi. Tiada APK dipasang secara senyap.

## Status pelaksanaan

Kod konsol dan backend berada dalam branch pembangunan. GitHub Actions yang berjaya hanya mengesahkan binaan/validasi kod; ia tidak bermaksud Firebase sudah dideploy atau konsol sudah dihoskan. Pengaktifan cloud memerlukan konfigurasi projek Firebase, akaun pentadbir dan hosting HTTPS. Selepas konfigurasi, uji pemasangan APK pada TECNO POVA 6 Pro 5G sebelum menganggap naik taraf stabil.
