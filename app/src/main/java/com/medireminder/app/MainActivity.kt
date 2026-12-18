
package com.medireminder.app

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Looper
import org.json.JSONObject
import java.net.URL
import android.content.Intent
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.view.WindowCompat
import com.medireminder.app.reminders.ReminderScheduler
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.Paint
import android.graphics.BitmapFactory
import android.provider.CalendarContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.widget.addTextChangedListener
import java.text.SimpleDateFormat
import java.util.Locale
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout.LayoutParams
import android.view.Gravity
import android.widget.*
import android.webkit.WebView
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import androidx.room.Room
import com.medireminder.app.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import java.security.SecureRandom
import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import android.util.Base64
import java.util.ArrayDeque
import java.io.File
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executor

class MainActivity : FragmentActivity(), SensorEventListener {

    private lateinit var db: AppDatabase
    private lateinit var body: LinearLayout
    private var selectedPatientId: Long = 0
    private var activeFamilySpaceId: Long = 1L
    private var currentPageTitle: String = "Utama"
    private var currentPageKey: String = ""
    private var currentRootView: View? = null
    private val pageHistory = ArrayDeque<Triple<View, String, String>>()
    private val pageDraftWatcherTag = Any()
    private val CREATE_BACKUP = 8101
    private val RESTORE_BACKUP = 8102
    private val CREATE_REPORT_PDF = 8103
    private var pendingReportText: String = ""
    private var pendingCameraFile: File? = null
    private var stepTrackingActive = false
    private var stepCounterView: TextView? = null
    private var unlockPromptShowing = false
    private var appUnlocked = false
    private var accountAuthenticated = false
    private var previewTts: TextToSpeech? = null
    private val securityPrefs by lazy { getSharedPreferences("medi_reminder", MODE_PRIVATE) }
    

    private val themeId: String
        get() = securityPrefs.getString("app_theme", "ocean") ?: "ocean"
    private val green: Int get() = when (themeId) {
        "lavender" -> Color.rgb(130, 98, 190)
        "emerald" -> Color.rgb(28, 145, 105)
        "midnight" -> Color.rgb(75, 125, 190)
        else -> Color.rgb(0, 159, 164)
    }
    private val darkGreen: Int get() = when (themeId) {
        "lavender" -> Color.rgb(54, 39, 86)
        "emerald" -> Color.rgb(20, 66, 52)
        "midnight" -> Color.rgb(20, 31, 53)
        else -> Color.rgb(13, 35, 73)
    }
    private val ink = Color.rgb(20, 39, 76)
    private val muted = Color.rgb(103, 122, 145)
    private val canvas = Color.rgb(242, 247, 252)
    private val accent = Color.rgb(220, 246, 245)
    private val themeHeaderEnd: Int get() = green
    private val themeSoft: Int get() = when (themeId) {
        "lavender" -> Color.rgb(239, 233, 249)
        "emerald" -> Color.rgb(229, 244, 235)
        "midnight" -> Color.rgb(229, 236, 247)
        else -> Color.rgb(220, 239, 242)
    }
    private val themeBorder: Int get() = when (themeId) {
        "lavender" -> Color.rgb(220, 210, 237)
        "emerald" -> Color.rgb(204, 229, 213)
        "midnight" -> Color.rgb(204, 216, 235)
        else -> Color.rgb(213, 229, 233)
    }
    private val themeButtonStart: Int get() = when (themeId) {
        "lavender" -> Color.rgb(91, 65, 145)
        "emerald" -> Color.rgb(24, 104, 75)
        "midnight" -> Color.rgb(31, 55, 91)
        else -> Color.rgb(17, 82, 101)
    }

    private fun rounded(color: Int, radius: Float = 18f): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius; setStroke(1, Color.rgb(213, 229, 233)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep app content below Android status bar; prevent title overlapping system clock/icons.
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = darkGreen
        window.navigationBarColor = darkGreen
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            window.decorView.systemUiVisibility = 0
        }

        db = Room.databaseBuilder(
            applicationContext,
            AppDatabase::class.java,
            "medi-reminder-v2.db"
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9).build()


        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!accountAuthenticated) {
                    finish()
                    return
                }
                if (!goBack()) {
                    if (currentPageKey != "MYMEDIVIA") showHome() else finish()
                }
            }
        })
        selectedPatientId = getSharedPreferences("medi_reminder", MODE_PRIVATE).getLong("selected_patient_id", 0L)
        activeFamilySpaceId = getSharedPreferences("mymedivia_family_spaces", MODE_PRIVATE).getLong("active_family_space_id", 1L)
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 701)
        }
        lifecycleScope.launch {
            db.dao().allMedicines().forEach { ReminderScheduler.scheduleMedicine(this@MainActivity, it) }
            db.dao().allAppointments().forEach { ReminderScheduler.scheduleAppointment(this@MainActivity, it) }
            ReminderScheduler.scheduleDailyHealthTips(this@MainActivity)
            val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
            val allProfiles = db.dao().allPatients()
            val recoveredUid = prefs.getString("local_device_owner_uid", null)?.takeIf { it.isNotBlank() }
                ?: prefs.getString("owner_uid_lock", null)?.takeIf { it.isNotBlank() }
                ?: allProfiles.firstOrNull()?.ownerUid?.takeIf { it.isNotBlank() }
                ?: "device_" + UUID.randomUUID().toString()
            prefs.edit().putString("owner_uid_lock", recoveredUid)
                .putString("local_device_owner_uid", recoveredUid)
                .apply()
            if (allProfiles.any { it.ownerUid.isBlank() }) db.dao().claimUnownedPatients(recoveredUid)
            var spaces = db.dao().allFamilySpaces()
            if (spaces.isEmpty()) {
                val now = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(java.util.Date())
                db.dao().addFamilySpace(FamilySpace(name = "Keluarga Saya", createdAt = now, updatedAt = now, isDefault = true))
                spaces = db.dao().allFamilySpaces()
            }
            activeFamilySpaceId = spaces.firstOrNull { it.id == prefs.getLong("active_family_space_id", 1L) }?.id
                ?: spaces.firstOrNull { it.isDefault }?.id ?: spaces.first().id
            getSharedPreferences("mymedivia_family_spaces", MODE_PRIVATE).edit()
                .putLong("active_family_space_id", activeFamilySpaceId).apply()
            activeAccountUid = recoveredUid
            activeAccountName = "Pemilik peranti"
            accountAuthenticated = true
            appUnlocked = false
            runOnUiThread {
                if (securityPrefs.getBoolean("biometric_lock_enabled", false)) showDeviceUnlockPrompt(finishOnCancel = true) { showFamilySpaces() }
                else { appUnlocked = true; showFamilySpaces() }
            }
        }
    }



    private fun hashMasterPassword(password: CharArray, salt: ByteArray): String {
        val spec = PBEKeySpec(password, salt, 210000, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            Base64.encodeToString(bytes, Base64.NO_WRAP)
        } finally { spec.clearPassword() }
    }

    private fun showMasterAccountSetup() {
        base("Daftar Akaun Utama")
        label("AKAUN PEMILIK MYMEDIVIA")
        card("Cipta satu ID dan kata laluan utama. Akaun ini mengurus semua profil ahli keluarga dan diperlukan sebelum aplikasi boleh digunakan. Profil dan rekod kesihatan sedia ada akan dikekalkan.")
        val username = field("ID pengguna")
        val password = field("Kata laluan utama").apply { inputType = 129 }
        val confirm = field("Sahkan kata laluan").apply { inputType = 129 }
        card("Gunakan sekurang-kurangnya 8 aksara. Simpan kata laluan dengan selamat. Jika terlupa, pemulihan memerlukan proses pemulihan akaun pada peranti ini.")
        button("Daftar Akaun Utama") {
            val id = username.text.toString().trim()
            val pass = password.text.toString()
            if (id.length < 4) { username.error = "ID sekurang-kurangnya 4 aksara"; return@button }
            if (pass.length < 8) { password.error = "Kata laluan sekurang-kurangnya 8 aksara"; return@button }
            if (pass != confirm.text.toString()) { confirm.error = "Kata laluan tidak sepadan"; return@button }
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val passChars = pass.toCharArray()
            lifecycleScope.launch {
                val hash = try {
                    withContext(Dispatchers.Default) { hashMasterPassword(passChars, salt) }
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Pendaftaran akaun gagal. Sila cuba semula.", Toast.LENGTH_LONG).show()
                    return@launch
                } finally {
                    passChars.fill('\u0000')
                }
                val recoverySalt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val recoveryCode = Base64.encodeToString(
                    ByteArray(16).also { SecureRandom().nextBytes(it) },
                    Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
                )
                val recoveryChars = recoveryCode.toCharArray()
                val recoveryHash = try {
                    withContext(Dispatchers.Default) { hashMasterPassword(recoveryChars, recoverySalt) }
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Kod pemulihan gagal dijana. Sila cuba semula.", Toast.LENGTH_LONG).show()
                    return@launch
                } finally {
                    recoveryChars.fill('\u0000')
                }
                securityPrefs.edit().putString("master_user_id", id)
                    .putString("master_password_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putString("master_password_hash", hash)
                    .putString("master_recovery_salt", Base64.encodeToString(recoverySalt, Base64.NO_WRAP))
                    .putString("master_recovery_hash", recoveryHash)
                    .putBoolean("master_biometric_enabled", false)
                    .apply()
                showRecoveryCodeOnce(recoveryCode)
            }
        }
    }

    private fun showMasterLogin() {
        accountAuthenticated = false
        base("Log Masuk MYMEDIVIA")
        label("AKAUN UTAMA")
        card("Masukkan ID dan kata laluan akaun utama untuk mengakses profil keluarga. Tiada akaun berdaftar bermakna aplikasi tidak boleh digunakan.")
        val username = field("ID pengguna").apply {
            setText(securityPrefs.getString("master_user_id", "").orEmpty())
            setSingleLine(true)
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
                setAutofillHints(View.AUTOFILL_HINT_USERNAME)
            }
        }
        val password = field("Kata laluan").apply {
            inputType = 129
            setSingleLine(true)
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_YES
                setAutofillHints(View.AUTOFILL_HINT_PASSWORD)
            }
        }
        card("ID anda diisi secara automatik pada peranti ini. Untuk kata laluan, gunakan pengurus kata laluan Android jika mahu autofill yang selamat. MYMEDIVIA tidak menyimpan kata laluan dalam bentuk teks biasa.")
        button("Log Masuk") {
            val savedId = securityPrefs.getString("master_user_id", "") ?: ""
            val saltText = securityPrefs.getString("master_password_salt", "") ?: ""
            val expected = securityPrefs.getString("master_password_hash", "") ?: ""
            val enteredId = username.text.toString().trim()
            val passChars = password.text.toString().toCharArray()
            if (enteredId != savedId || savedId.isBlank() || expected.isBlank() || saltText.isBlank() || passChars.isEmpty()) {
                passChars.fill('\u0000')
                Toast.makeText(this, "ID atau kata laluan tidak sah.", Toast.LENGTH_LONG).show()
                return@button
            }
            val salt = runCatching { Base64.decode(saltText, Base64.DEFAULT) }.getOrDefault(ByteArray(0))
            if (salt.size != 16) {
                passChars.fill('\u0000')
                Toast.makeText(this, "Maklumat akaun tidak sah. Hubungi sokongan aplikasi.", Toast.LENGTH_LONG).show()
                return@button
            }
            lifecycleScope.launch {
                val valid = try {
                    val enteredHash = withContext(Dispatchers.Default) { hashMasterPassword(passChars, salt) }
                    MessageDigest.isEqual(
                        runCatching { Base64.decode(enteredHash, Base64.DEFAULT) }.getOrDefault(ByteArray(0)),
                        runCatching { Base64.decode(expected, Base64.DEFAULT) }.getOrDefault(ByteArray(0))
                    )
                } catch (_: Exception) {
                    false
                } finally {
                    passChars.fill('\u0000')
                }
                if (!valid) {
                    Toast.makeText(this@MainActivity, "ID atau kata laluan tidak sah.", Toast.LENGTH_LONG).show()
                } else {
                    accountAuthenticated = true
                    appUnlocked = true
                    if (android.os.Build.VERSION.SDK_INT >= 26) {
                        getSystemService(android.view.autofill.AutofillManager::class.java)?.commit()
                    }
                    continueAfterMasterLogin()
                }
            }
        }
        val biometricAvailable = BiometricManager.from(this).canAuthenticate(biometricAuthenticators()) == BiometricManager.BIOMETRIC_SUCCESS
        if (biometricAvailable && securityPrefs.getBoolean("master_biometric_enabled", false)) {
            button("Log Masuk dengan Biometrik Telefon (Cap Jari / Wajah)") {
                showDeviceUnlockPrompt(finishOnCancel = false) {
                    accountAuthenticated = true
                    continueAfterMasterLogin()
                }
            }
        }
        if (!securityPrefs.getString("master_recovery_hash", null).isNullOrBlank() ||
            (biometricAvailable && securityPrefs.getBoolean("master_biometric_enabled", false))) {
            button("Terlupa kata laluan? Pulihkan akaun") { showMasterRecoveryOptions() }
        }
    }

    private fun showRecoveryCodeOnce(code: String) {
        val message = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 12, 36, 8)
            addView(TextView(this@MainActivity).apply {
                text = "Simpan kod ini di tempat peribadi yang selamat. Kod hanya dipaparkan sekali dan tidak boleh dilihat semula. Jangan kongsi dengan sesiapa."
                textSize = 15f
            })
            addView(TextView(this@MainActivity).apply {
                text = code.chunked(4).joinToString("-")
                textSize = 22f
                typeface = Typeface.MONOSPACE
                setTextIsSelectable(true)
                setPadding(0, 24, 0, 24)
            })
        }
        AlertDialog.Builder(this)
            .setTitle("Kod Pemulihan MYMEDI")
            .setView(message)
            .setCancelable(false)
            .setPositiveButton("Saya sudah simpan") { _, _ ->
                accountAuthenticated = true
                appUnlocked = true
                continueAfterMasterLogin()
            }
            .show()
    }

    private fun createNewRecoveryCode() {
        AlertDialog.Builder(this)
            .setTitle("Jana kod pemulihan baharu?")
            .setMessage("Kod pemulihan lama akan dibatalkan. Pastikan anda bersedia menyimpan kod baharu dengan selamat.")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Teruskan") { _, _ ->
                val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val code = Base64.encodeToString(
                    ByteArray(16).also { SecureRandom().nextBytes(it) },
                    Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
                )
                val chars = code.toCharArray()
                lifecycleScope.launch {
                    val hash = try {
                        withContext(Dispatchers.Default) { hashMasterPassword(chars, salt) }
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Kod baharu gagal dijana. Kod lama masih sah.", Toast.LENGTH_LONG).show()
                        return@launch
                    } finally { chars.fill('\u0000') }
                    securityPrefs.edit()
                        .putString("master_recovery_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                        .putString("master_recovery_hash", hash)
                        .apply()
                    showRecoveryCodeOnce(code)
                }
            }
            .show()
    }

    private fun showMasterRecoveryOptions() {
        base("Pemulihan Akaun MYMEDI")
        card("Pilih pengesahan yang telah disediakan pada peranti ini. Pemulihan hanya menukar kata laluan akaun utama; profil dan rekod kesihatan tidak dipadam atau diubah.")
        val biometricAvailable = BiometricManager.from(this).canAuthenticate(biometricAuthenticators()) == BiometricManager.BIOMETRIC_SUCCESS
        if (biometricAvailable && securityPrefs.getBoolean("master_biometric_enabled", false)) {
            button("Sahkan dengan Biometrik / Kunci Telefon") {
                showDeviceUnlockPrompt(finishOnCancel = false) {
                    showSetNewMasterPassword()
                }
            }
        }
        if (!securityPrefs.getString("master_recovery_hash", null).isNullOrBlank()) {
            button("Gunakan Kod Pemulihan") { showRecoveryCodeEntry() }
        }
        button("Kembali ke Log Masuk") { showMasterLogin() }
    }

    private fun showRecoveryCodeEntry() {
        base("Masukkan Kod Pemulihan")
        card("Masukkan kod pemulihan yang disimpan semasa pendaftaran akaun. Kod disemak pada peranti ini dan tidak dihantar ke pelayan.")
        val codeField = field("Kod pemulihan")
        button("Sahkan Kod") {
            val expected = securityPrefs.getString("master_recovery_hash", null).orEmpty()
            val saltText = securityPrefs.getString("master_recovery_salt", null).orEmpty()
            val salt = runCatching { Base64.decode(saltText, Base64.DEFAULT) }.getOrDefault(ByteArray(0))
            val entered = codeField.text.toString().trim().replace("-", "").replace(" ", "")
            if (expected.isBlank() || salt.size != 16 || entered.isBlank()) {
                codeField.error = "Kod pemulihan tidak sah"
                return@button
            }
            val chars = entered.toCharArray()
            lifecycleScope.launch {
                val valid = try {
                    val actual = withContext(Dispatchers.Default) { hashMasterPassword(chars, salt) }
                    MessageDigest.isEqual(
                        runCatching { Base64.decode(actual, Base64.DEFAULT) }.getOrDefault(ByteArray(0)),
                        runCatching { Base64.decode(expected, Base64.DEFAULT) }.getOrDefault(ByteArray(0))
                    )
                } catch (_: Exception) { false } finally { chars.fill('\u0000') }
                if (valid) showSetNewMasterPassword()
                else Toast.makeText(this@MainActivity, "Kod pemulihan tidak sah.", Toast.LENGTH_LONG).show()
            }
        }
        button("Kembali") { showMasterRecoveryOptions() }
    }

    private fun showSetNewMasterPassword() {
        base("Tetapkan Kata Laluan Baharu")
        card("Kata laluan baharu akan menggantikan kata laluan lama. Semua profil dan rekod kesihatan dikekalkan.")
        val password = field("Kata laluan baharu").apply { inputType = 129 }
        val confirm = field("Sahkan kata laluan baharu").apply { inputType = 129 }
        button("Simpan Kata Laluan Baharu") {
            val pass = password.text.toString()
            if (pass.length < 8) { password.error = "Sekurang-kurangnya 8 aksara"; return@button }
            if (pass != confirm.text.toString()) { confirm.error = "Kata laluan tidak sepadan"; return@button }
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val chars = pass.toCharArray()
            lifecycleScope.launch {
                val hash = try { withContext(Dispatchers.Default) { hashMasterPassword(chars, salt) } }
                catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Tidak dapat menyimpan kata laluan. Cuba semula.", Toast.LENGTH_LONG).show()
                    return@launch
                } finally { chars.fill('\u0000') }
                securityPrefs.edit()
                    .putString("master_password_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putString("master_password_hash", hash)
                    .apply()
                accountAuthenticated = true
                appUnlocked = true
                Toast.makeText(this@MainActivity, "Kata laluan berjaya ditetapkan. Rekod sedia ada dikekalkan.", Toast.LENGTH_LONG).show()
                continueAfterMasterLogin()
            }
        }
        button("Batal") { showMasterLogin() }
    }

    private fun continueAfterMasterLogin() {
        if (!accountAuthenticated) { showMasterLogin(); return }
        lifecycleScope.launch {
            val uid = securityPrefs.getString("owner_uid_lock", null)
                ?: securityPrefs.getString("local_device_owner_uid", null)
            if (uid.isNullOrBlank()) {
                runOnUiThread { showMasterAccountSetup() }
                return@launch
            }
            activeAccountUid = uid
            val profiles = db.dao().patientsInFamilySpace(activeFamilySpaceId).first().filter { !it.archived }
            if (profiles.isEmpty()) {
                runOnUiThread { showFirstRunRegistration() }
            } else if (profiles.size > 1) {
                selectedPatientId = 0L
                securityPrefs.edit().remove("selected_patient_id").apply()
                runOnUiThread { showPatients() }
            } else {
                selectedPatientId = profiles.first().id
                securityPrefs.edit().putLong("selected_patient_id", selectedPatientId).apply()
                runOnUiThread { showHome() }
            }
        }
    }

    private fun enableMasterBiometricLogin() {
        val available = BiometricManager.from(this).canAuthenticate(biometricAuthenticators()) == BiometricManager.BIOMETRIC_SUCCESS
        if (!available) {
            card("Telefon belum menyediakan pengesahan biometrik yang disokong. Gunakan kata laluan.")
            return
        }
        button(if (securityPrefs.getBoolean("master_biometric_enabled", false)) "Matikan Login Biometrik" else "Aktifkan Login Biometrik Telefon (Cap Jari / Wajah)") {
            if (securityPrefs.getBoolean("master_biometric_enabled", false)) {
                securityPrefs.edit().putBoolean("master_biometric_enabled", false).apply()
                showSettings()
            } else {
                showDeviceUnlockPrompt {
                    securityPrefs.edit().putBoolean("master_biometric_enabled", true).apply()
                    Toast.makeText(this, "Login biometrik diaktifkan pada peranti ini.", Toast.LENGTH_LONG).show()
                    showSettings()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val deviceUnlockAvailable = BiometricManager.from(this)
            .canAuthenticate(biometricAuthenticators()) == BiometricManager.BIOMETRIC_SUCCESS
        if (::db.isInitialized && accountAuthenticated && securityPrefs.getBoolean("biometric_lock_enabled", false) &&
            !appUnlocked && !unlockPromptShowing) {
            showDeviceUnlockPrompt()
        }
        if (stepTrackingActive) {
            val sensor = (getSystemService(SENSOR_SERVICE) as SensorManager).getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
            if (sensor != null) (getSystemService(SENSOR_SERVICE) as SensorManager).registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onPause() {
        if (!unlockPromptShowing) appUnlocked = false
        if (stepTrackingActive) (getSystemService(SENSOR_SERVICE) as SensorManager).unregisterListener(this)
        super.onPause()
    }

    private fun biometricAuthenticators(): Int =
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }

    private fun isDeviceUnlockEnabled(): Boolean {
        val available = BiometricManager.from(this)
            .canAuthenticate(biometricAuthenticators()) == BiometricManager.BIOMETRIC_SUCCESS
        return securityPrefs.getBoolean("biometric_lock_enabled", false)
    }

    private fun showDeviceUnlockPrompt(finishOnCancel: Boolean = isDeviceUnlockEnabled(), onSuccess: (() -> Unit)? = null) {
        val manager = BiometricManager.from(this)
        val authenticators = biometricAuthenticators()
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            unlockPromptShowing = false
            appUnlocked = false
            Toast.makeText(this, "Pengesahan peranti tidak tersedia. MYMEDIVIA tidak dapat dibuka dengan selamat. Semak tetapan kunci skrin telefon.", Toast.LENGTH_LONG).show()
            if (finishOnCancel) finish()
            return
        }
        unlockPromptShowing = true
        val executor: Executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                unlockPromptShowing = false
                appUnlocked = true
                onSuccess?.invoke()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                unlockPromptShowing = false
                if (finishOnCancel) {
                    appUnlocked = false
                    Toast.makeText(this@MainActivity, "MYMEDIVIA dikunci. Buka semula aplikasi dan sahkan identiti.", Toast.LENGTH_LONG).show()
                    finish()
                }
            }
            override fun onAuthenticationFailed() {
                Toast.makeText(this@MainActivity, "Pengesahan tidak berjaya. Cuba sekali lagi.", Toast.LENGTH_SHORT).show()
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Buka MYMEDIVIA")
            .setSubtitle("Sahkan menggunakan biometrik atau kunci peranti")
            .setAllowedAuthenticators(authenticators)
        if (android.os.Build.VERSION.SDK_INT < 30) info.setNegativeButtonText("Batal")
        prompt.authenticate(info.build())
    }

    private fun configureBiometricLock() {
        val enabled = isDeviceUnlockEnabled()
        val manager = BiometricManager.from(this)
        val available = manager.canAuthenticate(biometricAuthenticators()) == BiometricManager.BIOMETRIC_SUCCESS
        if (!available) {
            card("Telefon belum menyediakan kaedah pengesahan yang disokong. Tetapkan cap jari/wajah atau kunci skrin telefon dahulu.")
            return
        }
        button(if (enabled) "Matikan Kunci Peranti" else "Aktifkan Kunci Peranti") {
            if (enabled) {
                securityPrefs.edit().putBoolean("biometric_lock_enabled", false).apply()
                appUnlocked = true
                showSettings()
            } else {
                showDeviceUnlockPrompt {
                    securityPrefs.edit().putBoolean("biometric_lock_enabled", true).apply()
                    appUnlocked = true
                    Toast.makeText(this, "Kunci MYMEDIVIA diaktifkan.", Toast.LENGTH_LONG).show()
                    showSettings()
                }
            }
        }
    }

    private fun base(titleText: String) {
        val displayTitle = ui(titleText)
        persistCurrentPageDraft()
        if (currentRootView != null && currentPageKey != titleText) pageHistory.addLast(Triple(currentRootView!!, currentPageTitle, currentPageKey))
        currentPageKey = titleText
        currentPageTitle = displayTitle
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(themeSoft, Color.rgb(247, 250, 252), themeSoft))
            // Explicitly reserve Android status-bar space on devices using edge-to-edge layout.
            setOnApplyWindowInsetsListener { view, insets ->
                val topInset = if (android.os.Build.VERSION.SDK_INT >= 30) {
                    insets.getInsets(WindowInsets.Type.statusBars()).top
                } else {
                    @Suppress("DEPRECATION")
                    insets.systemWindowInsetTop
                }
                view.setPadding(0, topInset, 0, 0)
                insets
            }
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(17))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(darkGreen, themeHeaderEnd)).apply {
                cornerRadii = floatArrayOf(0f,0f,0f,0f,30f,30f,30f,30f)
            }
            elevation = 5f
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = "MYMEDIVIA"
            textSize = 23f
            letterSpacing = 0.015f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        titleRow.addView(TextView(this).apply {
            text = "⚙"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = ui("Tetapan")
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = GradientDrawable().apply {
                setColor(Color.argb(45, 255, 255, 255))
                cornerRadius = dp(12).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { showSettings() }
        }, LinearLayout.LayoutParams(dp(46), dp(42)))
        if (titleText != "MYMEDIVIA") {
            titleRow.addView(TextView(this).apply {
                text = "‹"
                textSize = 30f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                contentDescription = tr("Kembali", "Back")
                isClickable = true
                isFocusable = true
                setPadding(0, 0, dp(10), 0)
                setOnClickListener { goBack() }
            }, 0, LinearLayout.LayoutParams(dp(38), dp(42)))
        }
        header.addView(titleRow)
        header.addView(TextView(this).apply {
            text = "SMART HEALTHCARE  ·  $displayTitle"
            textSize = 14f
            setTextColor(Color.rgb(220, 246, 247))
            setPadding(0, dp(5), 0, 0)
        })

        // Compact active-profile strip: only visible after successful master-account login.
        if (accountAuthenticated) {
            val profileStrip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(5), dp(8), dp(5))
                background = GradientDrawable().apply {
                    setColor(Color.argb(38, 255, 255, 255))
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(1), Color.argb(75, 255, 255, 255))
                }
            }
            val activeProfileLabel = TextView(this).apply {
                text = tr("Profil aktif: Memuatkan...", "Active profile: Loading...")
                textSize = 11f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Color.WHITE)
                setPadding(dp(3), dp(3), dp(4), dp(3))
            }
            profileStrip.addView(activeProfileLabel, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            val viewProfileButton = TextView(this).apply {
                text = tr("Lihat profil", "View profile")
                textSize = 11f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(7), dp(10), dp(7))
                background = GradientDrawable().apply {
                    setColor(Color.argb(65, 255, 255, 255))
                    cornerRadius = dp(8).toFloat()
                }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (selectedPatientId > 0L) {
                        lifecycleScope.launch {
                            val patient = db.dao().allPatientsInFamilySpace(activeFamilySpaceId).firstOrNull { it.id == selectedPatientId && !it.archived }
                            if (patient != null) runOnUiThread { showPatientMenu(patient) } else runOnUiThread { showPatients() }
                        }
                    } else showPatients()
                }
            }
            profileStrip.addView(viewProfileButton, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            header.addView(profileStrip, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(9)
            })

            lifecycleScope.launch {
                val activePatient = if (selectedPatientId > 0L) {
                    db.dao().allPatientsInFamilySpace(activeFamilySpaceId).firstOrNull { it.id == selectedPatientId && !it.archived }
                } else null
                runOnUiThread {
                    if (activePatient != null && accountAuthenticated) {
                        activeProfileLabel.text = "👤  ${tr("Profil aktif", "Active profile")}: ${activePatient.name}"
                    } else if (accountAuthenticated) {
                        selectedPatientId = 0L
                        securityPrefs.edit().remove("selected_patient_id").apply()
                        activeProfileLabel.text = tr("Profil aktif: Belum dipilih", "Active profile: None selected")
                    }
                }
            }
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(0, 0, 0, 4)
            isVerticalScrollBarEnabled = false
        }
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(16), dp(14), dp(28))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(themeSoft, Color.rgb(250, 252, 253)))
        }
        scroll.addView(body, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        root.addView(header)
        root.addView(scroll, LayoutParams(-1, 0, 1f))
        setContentView(root)
        currentRootView = root
        root.post {
            restorePageDraft(root, titleText)
            attachPageDraftAutosave(root, titleText)
        }
    }

    private fun draftPrefs() = getSharedPreferences("mymedivia_page_drafts", MODE_PRIVATE)

    private fun viewPath(root: View, target: View): String? {
        if (root === target) return ""
        if (root !is android.view.ViewGroup) return null
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            val nested = viewPath(child, target)
            if (nested != null) return if (nested.isEmpty()) i.toString() else "$i/$nested"
        }
        return null
    }

    private fun findViewAtPath(root: View, path: String): View? {
        if (path.isEmpty()) return root
        var current: View = root
        for (part in path.split("/")) {
            val group = current as? android.view.ViewGroup ?: return null
            val index = part.toIntOrNull() ?: return null
            if (index !in 0 until group.childCount) return null
            current = group.getChildAt(index)
        }
        return current
    }

    private fun isSensitiveInput(edit: EditText): Boolean {
        val variation = edit.inputType and android.text.InputType.TYPE_MASK_VARIATION
        return variation == android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD ||
            variation == android.text.InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            variation == android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    private fun persistCurrentPageDraft() {
        val root = currentRootView ?: return
        val key = currentPageKey.takeIf { it.isNotBlank() } ?: return
        val values = JSONObject()
        fun walk(view: View) {
            val path = viewPath(root, view) ?: return
            when (view) {
                is EditText -> if (!isSensitiveInput(view)) values.put(path, JSONObject().put("type", "text").put("value", view.text?.toString().orEmpty()))
                is Spinner -> values.put(path, JSONObject().put("type", "spinner").put("value", view.selectedItemPosition))
                is CheckBox -> values.put(path, JSONObject().put("type", "check").put("value", view.isChecked))
                is RadioGroup -> values.put(path, JSONObject().put("type", "radio").put("value", view.checkedRadioButtonId))
            }
            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(root)
        var scrollY = 0
        fun findScroll(view: View) {
            if (view is ScrollView) scrollY = view.scrollY
            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) findScroll(view.getChildAt(i))
        }
        findScroll(root)
        draftPrefs().edit().putString("draft_$key", values.toString()).putInt("scroll_$key", scrollY).apply()
    }

    private fun restorePageDraft(root: View, key: String) {
        val raw = draftPrefs().getString("draft_$key", null) ?: return
        val values = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val iterator = values.keys()
        while (iterator.hasNext()) {
            val path = iterator.next()
            val item = values.optJSONObject(path) ?: continue
            val view = findViewAtPath(root, path) ?: continue
            when (item.optString("type")) {
                "text" -> if (view is EditText && !isSensitiveInput(view)) {
                    val saved = item.optString("value")
                    if (view.text?.toString() != saved) view.setText(saved)
                }
                "spinner" -> if (view is Spinner) {
                    val position = item.optInt("value", -1)
                    if (position in 0 until (view.adapter?.count ?: 0)) view.setSelection(position)
                }
                "check" -> if (view is CheckBox) view.isChecked = item.optBoolean("value")
                "radio" -> if (view is RadioGroup) {
                    val id = item.optInt("value", -1)
                    if (id != -1 && view.findViewById<android.widget.RadioButton>(id) != null) view.check(id)
                }
            }
        }
        fun restoreScroll(view: View) {
            if (view is ScrollView) view.post { view.scrollTo(0, draftPrefs().getInt("scroll_$key", 0)) }
            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) restoreScroll(view.getChildAt(i))
        }
        restoreScroll(root)
    }

    private fun attachPageDraftAutosave(root: View, key: String) {
        fun walk(view: View) {
            when (view) {
                is EditText -> if (!isSensitiveInput(view) && view.getTag() !== pageDraftWatcherTag) {
                    view.setTag(pageDraftWatcherTag)
                    view.addTextChangedListener { persistCurrentPageDraft() }
                }
                is Spinner -> if (view.getTag() !== pageDraftWatcherTag) {
                    view.setTag(pageDraftWatcherTag)
                    view.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                        override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, position: Int, id: Long) { persistCurrentPageDraft() }
                        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
                    }
                }
                is CheckBox -> if (view.getTag() !== pageDraftWatcherTag) {
                    view.setTag(pageDraftWatcherTag)
                    view.setOnCheckedChangeListener { _, _ -> persistCurrentPageDraft() }
                }
                is RadioGroup -> if (view.getTag() !== pageDraftWatcherTag) {
                    view.setTag(pageDraftWatcherTag)
                    view.setOnCheckedChangeListener { _, _ -> persistCurrentPageDraft() }
                }
            }
            if (view is android.view.ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(root)
    }

    override fun onStop() {
        persistCurrentPageDraft()
        super.onStop()
    }

    private fun goBack(): Boolean {
        persistCurrentPageDraft()
        if (pageHistory.isEmpty()) return false
        val previous = pageHistory.removeLast()
        currentRootView = previous.first
        currentPageTitle = previous.second
        currentPageKey = previous.third
        setContentView(previous.first)
        return true
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun label(text: String) {
        val displayText = ui(text)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(13), dp(2), dp(9))
        }
        val title = TextView(this).apply {
            this.text = displayText.uppercase()
            textSize = 13f
            letterSpacing = 0.06f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(darkGreen)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(themeSoft)
                cornerRadius = dp(10).toFloat()
            }
        }
        wrap.addView(title)
        body.addView(wrap, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
    }

    private fun button(text: String, action: () -> Unit) {
        val displayText = ui(text)
        val b = TextView(this).apply {
            this.text = displayText
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(15), dp(18), dp(15))
            minHeight = dp(56)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(themeButtonStart, green)).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), green)
            }
            elevation = dp(2).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        body.addView(b, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })
    }

    private fun menuButton(icon: String, title: String, subtitle: String, action: () -> Unit) {
        val displayTitle = ui(title)
        val displaySubtitle = ui(subtitle)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(13), dp(11), dp(13))
            minimumHeight = dp(82)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), themeBorder)
            }
            elevation = dp(2).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        val iconView = TextView(this).apply {
            text = icon
            textSize = 25f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(themeSoft)
                cornerRadius = dp(15).toFloat()
            }
        }
        container.addView(iconView, LinearLayout.LayoutParams(dp(52), dp(52)).apply {
            rightMargin = dp(12)
        })
        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        textColumn.addView(TextView(this).apply {
            text = displayTitle
            textSize = 17f
            maxLines = 2
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(darkGreen)
        })
        textColumn.addView(TextView(this).apply {
            text = displaySubtitle
            textSize = 12f
            maxLines = 2
            setTextColor(muted)
            setPadding(0, dp(3), 0, 0)
        })
        container.addView(textColumn, LinearLayout.LayoutParams(0, -2, 1f))
        container.addView(TextView(this).apply {
            text = "›"
            textSize = 28f
            setTextColor(green)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(dp(24), -1))
        body.addView(container, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(11)
        })
    }

    private fun field(hint: String): EditText {
        val displayHint = ui(hint)
        val edit = EditText(this).apply {
            this.hint = displayHint
            textSize = 16f
            setTextColor(ink)
            setHintTextColor(muted)
            minHeight = dp(54)
            setPadding(dp(15), dp(11), dp(15), dp(11))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), themeBorder)
            }
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                elevation = dp(1).toFloat()
            }
        }
        body.addView(edit, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })
        return edit
    }

    private fun card(text: String) {
        val displayText = ui(text)
        body.addView(TextView(this).apply {
            this.text = displayText
            textSize = 15f
            setTextColor(ink)
            setLineSpacing(dp(4).toFloat(), 1.04f)
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), themeBorder)
            }
            elevation = dp(1).toFloat()
        }, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(11)
        })
    }

        private var activeAccountUid: String? = null
    private var activeAccountName: String = ""

                            private suspend fun ensureOfflineProfile(uid: String, name: String): Patient? {
        val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
        val key = "offline_profile_patient_id_$uid"
        val patients = db.dao().patientsInFamilySpace(activeFamilySpaceId).first()
        val savedId = prefs.getLong(key, 0L)
        val profile = patients.firstOrNull { it.id == savedId && !it.archived }
            ?: patients.firstOrNull { !it.archived }
            ?: run {
                val id = db.dao().addPatient(Patient(name = name.ifBlank { "Profil Saya" }, ownerUid = uid, familySpaceId = activeFamilySpaceId))
                db.dao().patientsInFamilySpace(activeFamilySpaceId).first().firstOrNull { it.id == id && !it.archived }
            }
        if (profile != null) {
            selectedPatientId = profile.id
            prefs.edit().putLong(key, profile.id).putLong("selected_patient_id", profile.id).apply()
        }
        return profile
    }

    private fun currentLanguage(): String =
        getSharedPreferences("medi_reminder", MODE_PRIVATE).getString("app_language", "ms") ?: "ms"

    private val perakUi = mapOf(
        "Selamat datang ke MYMEDIVIA" to "Haa, selamat datang ke MYMEDIVIA!",
        "Urus profil keluarga, ubat, peringatan, temu janji dan rekod kesihatan dalam satu aplikasi." to "Kome boleh urus profil keluarga, ubat, peringatan, temu janji dan rekod kesihatan dalam satu aplikasi.",
        "Pilih atau tambah profil ahli keluarga" to "Pilih atau tambah profil ahli keluarga kome",
        "Senarai ubat, waktu pengambilan, stok dan temu janji" to "Senarai ubat, waktu makan, stok dengan temu janji",
        "Bacaan kesihatan, trend dan laporan" to "Bacaan kesihatan, perubahan dengan laporan",
        "Kembali ke Utama" to "Balik ke Utama",
        "Cuaca Semasa" to "Cuaca Sekarang",
        "Tanya Ubat & Kesihatan" to "Tanya Pasal Ubat & Kesihatan",
        "Pilih kategori rekod dahulu." to "Pilih kategori rekod dulu, kome.",
        "Masukkan bacaan" to "Masukkan bacaan dulu",
        "Nama diperlukan" to "Nama kena isi dulu",
        "Belum ada ubat." to "Belum ada ubat lagi.",
        "Belum ada temu janji." to "Belum ada temu janji lagi.",
        "Belum ada rekod kesihatan." to "Belum ada rekod kesihatan lagi.",
        "Sila daftar atau pilih profil pesakit dahulu." to "Daftar atau pilih profil pesakit dulu, kome.",
        "Sila semak tarikh dan masa temu janji." to "Cuba semak tarikh dengan masa temu janji tu.",
        "Peringatan mesra. Sudah tiba masa untuk mengambil ubat anda." to "Hoi kome! Dah sampai masa makan ubat. Jangan dok lupa pulak.",
        "Peringatan ubat." to "Hoi kome, ni peringatan ubat.",
        "Peringatan temu janji." to "Hoi kome, jangan lupa temu janji.",
"PROFIL KELUARGA" to "PROFIL ORANG RUMAH",
"KATEGORI FUNGSI" to "BAHAGIAN YANG ADA",
"Urus Profil Keluarga" to "Urus Profil Orang Rumah",
"Senarai Ubat" to "Senarai Ubat Kome",
"Rekod & Pemantauan" to "Rekod & Pantauan",
"Stok & Luput Ubat" to "Stok & Tarikh Luput Ubat",
"Aktiviti & Langkah" to "Aktiviti & Kiraan Langkah",
"Rekod Vaksinasi" to "Rekod Vaksin",
"Backup / Pulihkan" to "Simpan Salinan / Pulihkan Data",
"Cuaca Semasa" to "Cuaca Sekarang",
"Kembali" to "Undur",
"Kembali ke Utama" to "Balik ke Menu Utama",
"Belum ada profil pesakit." to "Belum ada profil pesakit lagi, kome.",
"Belum ada ubat." to "Belum ada ubat lagi, kome.",
"Belum ada temu janji." to "Belum ada temu janji lagi, kome.",
"Belum ada rekod kesihatan." to "Belum ada rekod kesihatan lagi, kome.",
"Kamera tidak dapat dibuka. Sila cuba pilih gambar dari galeri." to "Kamera tak dapat dibuka. Cuba pilih gambar dari galeri pulak.",
"Gagal menyimpan gambar dokumen." to "Gambar dokumen tu tak berjaya disimpan.",
"Nama diperlukan." to "Nama kena isi dulu, kome.",
"Ubat disimpan" to "Ubat dah disimpan.",
"Temu janji direkodkan" to "Temu janji dah dicatat.",
"Sila semak tarikh dan masa temu janji." to "Cuba periksa tarikh dengan masa temu janji tu.",
    )

    private fun tr(ms: String, en: String): String = when (currentLanguage()) {
        "en" -> en
        "ms_perak" -> perakUi[ms] ?: perakize(ms)
        else -> ms
    }

    private fun perakize(text: String): String {
        var value = text
        val replacements = listOf(
            "Sila " to "Tolong ",
            " dahulu" to " dulu",
            " anda" to " kome",
            " Anda" to " Kome",
            " tidak " to " tak ",
            "Tidak " to "Tak ",
            "Lihat " to "Tengok ",
            "Semak " to "Periksa ",
            "Jangan lupa" to "Jangan dok lupa",
            "Sudah tiba masa" to "Dah sampai masa"
        )
        for ((from, to) in replacements) value = value.replace(from, to)
        return value
    }
    private val englishUi = mapOf(
        "Pendaftaran Profil Pertama" to "First Profile Registration",
        "PROFIL PEMILIK" to "OWNER PROFILE",
        "Daftar profil pertama untuk mula menggunakan MYMEDIVIA. Tiada login, ID atau kata laluan diperlukan." to "Create the first profile to start using MYMEDIVIA. No login, ID or password is required.",
        "Nama penuh" to "Full name",
        "Nombor telefon (pilihan)" to "Phone number (optional)",
        "Klinik kesihatan (pilihan)" to "Healthcare clinic (optional)",
        "Alamat atau maklumat tambahan (pilihan)" to "Address or additional information (optional)",
        "Simpan Profil & Mula" to "Save Profile & Start",
        "Nama diperlukan" to "Name is required",
        "Soal Jawab Kesihatan" to "Health Q&A",
        "Taip soalan ubat atau kesihatan…" to "Type a medicine or health question…",
        "Hantar soalan" to "Send question",
        "Taip soalan dahulu" to "Type a question first",
        "Anda" to "You",
        "Kembali ke Utama" to "Back to Home",
        "Belum ada ubat direkodkan untuk profil aktif." to "No medicines have been recorded for the active profile.",
        "Ubat yang direkodkan:" to "Recorded medicines:",
        "Waktu peringatan:" to "Reminder time:",
        "Belum ditetapkan" to "Not set",
        "Arahan:" to "Instructions:",
        "Tiada catatan" to "No notes",
        "Sila padankan maklumat ini dengan label atau preskripsi terkini." to "Please compare this information with the current label or prescription.",
        "Gula darah" to "Blood glucose",
        "Tekanan darah" to "Blood pressure",
        "Kolesterol" to "Cholesterol",
        "Asid urik" to "Uric acid",
        "Belum ada rekod kesihatan untuk profil aktif." to "No health records are available for the active profile.",
        "Rekod terkini:" to "Latest records:",
        "Selamat datang ke MYMEDIVIA" to "Welcome to MYMEDIVIA",
        "Urus profil keluarga, ubat, peringatan, temu janji dan rekod kesihatan dalam satu aplikasi." to "Manage family profiles, medicines, reminders, appointments, and health records in one app.",
        "PROFIL KELUARGA" to "FAMILY PROFILES",
        "Urus Profil Pesakit" to "Manage Patient Profiles",
        "Tambah atau pilih profil ahli keluarga" to "Add or select a family member profile",
        "Tanya Ubat & Kesihatan" to "Ask About Medicines & Health",
        "Soal jawab panduan umum secara offline" to "Offline general guidance Q&A",
        "PENGURUSAN KESIHATAN" to "HEALTH MANAGEMENT",
        "Senarai Ubat" to "Medicine List",
        "Ubat dan peringatan" to "Medicines and reminders",
        "Temu Janji" to "Appointments",
        "Jadual klinik dan peringatan" to "Clinic schedule and reminders",
        "Rekod Kesihatan" to "Health Records",
        "Bacaan kesihatan dan sejarah" to "Health readings and history",
        "Laporan Kesihatan" to "Health Report",
        "Ringkasan rekod kesihatan" to "Health record summary",
        "SOKONGAN & BACKUP" to "SUPPORT & BACKUP",
        "Backup / Pulihkan" to "Backup / Restore",
        "Simpan atau pulihkan salinan rekod" to "Save or restore a copy of your records",
        "Draf Senarai Ubat" to "Medicine List Draft",
        "Susun maklumat ubat untuk disemak" to "Organise medicine information for review",
        "Profil Keluarga" to "Family Profiles",
        "SENARAI PROFIL" to "PROFILE LIST",
        "Semua profil keluarga disimpan pada telefon ini. Pilih profil untuk melihat rekod kesihatan ahli keluarga tersebut." to "All family profiles are stored on this phone. Select a profile to view that family member's health records.",
        "Profil pemilik belum tersedia. Lengkapkan pendaftaran profil pertama dahulu." to "The owner profile is not available. Complete the first profile registration first.",
        "Daftar Profil Pertama" to "Register First Profile",
        "Belum ada profil pesakit." to "No patient profiles yet.",
        "＋ Tambah Profil Ahli Keluarga" to "＋ Add Family Member Profile",
        "Klinik (pilihan)" to "Clinic (optional)",
        "Alamat / catatan (pilihan)" to "Address / notes (optional)",
        "Tambah profil keluarga" to "Add family profile",
        "Edit profil pesakit" to "Edit patient profile",
        "Pilih pesakit ini" to "Select this patient",
        "Arkibkan profil" to "Archive profile",
        "Sila daftar atau pilih profil pesakit dahulu." to "Please register or select a patient profile first.",
        "Nama ubat" to "Medicine name",
        "Dos seperti pada label/preskripsi" to "Dose as shown on the label/prescription",
        "Arahan / catatan" to "Instructions / notes",
        "Simpan ubat" to "Save medicine",
        "Masukkan nama ubat" to "Enter medicine name",
        "Ubat disimpan" to "Medicine saved",
        "Ubat direkodkan" to "RECORDED MEDICINES",
        "Belum ada ubat." to "No medicines yet.",
        "Tujuan / klinik" to "Purpose / clinic",
        "Tarikh (YYYY-MM-DD)" to "Date (YYYY-MM-DD)",
        "Masa (HH:MM)" to "Time (HH:MM)",
        "Lokasi" to "Location",
        "Catatan" to "Notes",
        "Simpan temu janji" to "Save appointment",
        "Isi tujuan dan tarikh" to "Enter the purpose and date",
        "Temu janji direkodkan" to "Appointment saved",
        "Belum ada temu janji." to "No appointments yet.",
        "Tambah ke Kalendar Telefon" to "Add to Phone Calendar",
        "Edit temu janji" to "Edit appointment",
        "Padam temu janji" to "Delete appointment",
        "Padam temu janji?" to "Delete appointment?",
        "Padam" to "Delete",
        "PILIH KATEGORI REKOD" to "SELECT RECORD CATEGORY",
        "Berat badan" to "Weight",
        "Tinggi" to "Height",
        "Suhu badan" to "Body temperature",
        "Oksigen darah (SpO₂)" to "Blood oxygen (SpO₂)",
        "Kadar pernafasan" to "Respiratory rate",
        "Fungsi buah pinggang" to "Kidney function",
        "Fungsi hati" to "Liver function",
        "Hemoglobin (Hb)" to "Haemoglobin (Hb)",
        "Lain-lain" to "Other",
        "Nyatakan kategori lain" to "Specify another category",
        "Bacaan" to "Reading",
        "Unit" to "Unit",
        "Nadi (bpm) — diisi bersama tekanan darah" to "Pulse (bpm) — entered with blood pressure",
        "Tarikh dan masa" to "Date and time",
        "Simpan rekod" to "Save record",
        "Pilih kategori rekod dahulu." to "Select a record category first.",
        "Masukkan bacaan" to "Enter a reading",
        "Sejarah rekod" to "Record history",
        "Belum ada rekod kesihatan." to "No health records yet.",
        "Edit rekod" to "Edit record",
        "Padam rekod" to "Delete record",
        "Padam rekod?" to "Delete record?",
        "Belum ada rekod untuk pesakit ini." to "No records for this patient yet.",
        "Semua bacaan" to "All readings",
        "Pilih laporan yang hendak dilihat" to "Choose the report to view",
        "SEJARAH BACAAN" to "READING HISTORY",
        "Tukar pilihan laporan" to "Change report selection",
        "Kongsi laporan ini" to "Share this report",
        "Kongsi laporan kesihatan" to "Share health report",
        "Cetak / Simpan PDF bacaan ini" to "Print / Save readings as PDF",
        "Sila semak tarikh dan masa temu janji." to "Please check the appointment date and time.",
        "Aplikasi kalendar tidak ditemui pada telefon." to "No calendar app was found on this phone.",
        "Kata laluan backup (minimum 10 aksara)" to "Backup password (at least 10 characters)",
        "Teruskan" to "Continue",
        "Kata laluan mesti sekurang-kurangnya 10 aksara." to "The password must be at least 10 characters.",
        "Backup & Pulihkan Data" to "Backup & Restore Data",
        "Eksport / Simpan Backup Tersulit" to "Export / Save Encrypted Backup",
        "Tetapkan kata laluan backup" to "Set backup password",
        "Pulihkan daripada Backup" to "Restore from Backup",
        "Masukkan kata laluan backup" to "Enter backup password",
        "Laporan PDF berjaya disimpan." to "PDF report saved successfully.",
        "Backup tersulit berjaya disimpan." to "Encrypted backup saved successfully.",
        "Data backup berjaya digabungkan. Data sedia ada tidak dipadam." to "Backup data merged successfully. Existing data was not deleted.",
        "Tampal semua maklumat ubat di sini — susunan bebas" to "Paste all medicine information here — any format",
        "Susun ubat satu per satu" to "Organise medicines one by one",
        "Tampal maklumat ubat dahulu" to "Paste the medicine information first",
        "SEMAK SETIAP UBAT SEBELUM SIMPAN" to "REVIEW EACH MEDICINE BEFORE SAVING",
        "Dos & kekerapan seperti sumber" to "Dose & frequency as provided",
        "Waktu makan (contoh: selepas makan)" to "Meal timing (e.g. after food)",
        "Kegunaan seperti dinyatakan" to "Use as stated",
        "Catatan tambahan" to "Additional notes",
        "Nama pesakit" to "Patient name",
        "Nombor telefon" to "Phone number",
        "Klinik" to "Clinic",
        "Edit ubat" to "Edit medicine",
        "Dos pada label/preskripsi" to "Dose on label/prescription",
        "Tujuan/klinik" to "Purpose/clinic",
        "Edit rekod kesihatan" to "Edit health record",
        "Tetapan" to "Settings",
        "Profil aktif: Memuatkan..." to "Active profile: Loading...",
        "PROFIL AKTIF: BELUM DIPILIH  ·  Tekan untuk pilih" to "ACTIVE PROFILE: NONE SELECTED · Tap to choose",
        "Kunci peranti aktif. Pengesahan diperlukan apabila aplikasi dibuka semula." to "Device lock is active. Authentication is required whenever the app is reopened.",
        "Kunci peranti pilihan. Tiada akaun atau kata laluan MYMEDIVIA diperlukan." to "Device lock is optional. No MYMEDIVIA account or password is required.",
        "Pengesahan peranti tidak tersedia. MYMEDIVIA tidak dapat dibuka dengan selamat. Semak tetapan kunci skrin telefon." to "Device authentication is unavailable. MYMEDIVIA cannot be opened securely. Check your phone's screen-lock settings.",
        "MYMEDIVIA dikunci. Buka semula aplikasi dan sahkan identiti." to "MYMEDIVIA is locked. Reopen the app and verify your identity.",
        "Pengesahan tidak berjaya. Cuba sekali lagi." to "Authentication failed. Please try again.",
        "Buka MYMEDIVIA" to "Unlock MYMEDIVIA",
        "Sahkan menggunakan biometrik atau kunci peranti" to "Authenticate using biometrics or your device lock",
        "Telefon belum menyediakan kaedah pengesahan yang disokong. Tetapkan cap jari/wajah atau kunci skrin telefon dahulu." to "This phone has no supported authentication method configured. Set up fingerprint, face, or a screen lock first.",
        "Matikan Kunci Peranti" to "Turn Off Device Lock",
        "Aktifkan Kunci Peranti" to "Enable Device Lock",
        "Kunci MYMEDIVIA diaktifkan." to "MYMEDIVIA device lock enabled.",
        "Contoh soalan: “Apa ubat yang direkodkan?”, “Apa maksud bacaan tekanan darah?”, atau “Apa perlu dibuat jika terlupa ubat?”" to "Example questions: “Which medicines are recorded?”, “What does this blood pressure reading mean?”, or “What should I do if I forget a dose?”",
        "Nota keselamatan: jangan ubah dos, hentikan ubat atau gandakan dos berdasarkan chat ini. Untuk arahan khusus, semak label/preskripsi dan hubungi doktor atau ahli farmasi. Jika mengalami gejala kecemasan, dapatkan bantuan perubatan segera." to "Safety note: do not change, stop, or double a dose based on this chat. For specific instructions, check the label/prescription and contact a doctor or pharmacist. Seek urgent medical help for emergency symptoms.",
        "Pilih kategori rekod dahulu." to "Select a record category first.",
        "Masukkan bacaan nadi bersama tekanan darah" to "Enter the pulse reading with blood pressure",
        "Direkodkan bersama bacaan tekanan darah." to "Recorded together with the blood pressure reading.",
        "Belum ada rekod kesihatan." to "No health records yet.",
        "Kembali" to "Back",
        "Simpan" to "Save",
        "PROFIL KELUARGA" to "FAMILY PROFILES",
        "KATEGORI FUNGSI" to "FEATURE CATEGORIES",
        "Urus Profil Keluarga" to "Manage Family Profiles",
        "Pilih atau tambah profil ahli keluarga" to "Select or add a family member profile",
        "Ubat & Rawatan" to "Medicines & Treatment",
        "Senarai ubat, waktu pengambilan, stok dan temu janji" to "Medicine list, dosage times, stock and appointments",
        "Rekod & Pemantauan" to "Records & Monitoring",
        "Bacaan kesihatan, trend dan laporan" to "Health readings, trends and reports",
        "Maklumat & Keselamatan Pesakit" to "Patient Information & Safety",
        "Kad kecemasan, alahan, sejarah dan vaksinasi" to "Emergency card, allergies, medical history and vaccinations",
        "Bantuan Kesihatan & Data" to "Health Support & Data",
        "Panduan offline dan backup/pulihkan data" to "Offline guidance and data backup/restore",
        "Stok & Luput Ubat" to "Medicine Stock & Expiry",
        "Semak kuantiti dan tarikh luput" to "Check quantities and expiry dates",
        "Daftar ubat dan tetapkan waktu peringatan" to "Record medicines and set reminder times",
        "Masukkan bacaan kesihatan" to "Enter health readings",
        "Trend Kesihatan" to "Health Trends",
        "Lihat perubahan berdasarkan rekod tersimpan" to "View changes based on saved records",
        "Aktiviti & Langkah" to "Activity & Steps",
        "Bacaan langkah daripada sensor telefon semasa skrin ini dibuka" to "Step count from the phone sensor while this screen is open",
        "Kad Kecemasan" to "Emergency Card",
        "Maklumat penting dan waris untuk dihubungi" to "Important information and emergency contact",
        "Alahan" to "Allergies",
        "Rekod alahan ubat dan makanan" to "Record medicine and food allergies",
        "Sejarah Perubatan" to "Medical History",
        "Keadaan kesihatan dan sejarah rawatan" to "Health conditions and treatment history",
        "Rekod Vaksinasi" to "Vaccination Records",
        "Vaksin, tarikh dan dos" to "Vaccines, dates and doses",
        "Tanya Ubat & Kesihatan" to "Ask About Medicines & Health",
        "Soal jawab panduan umum secara offline" to "Offline general guidance Q&A",
        "Cuaca Semasa" to "Current Weather",
        "Semak cuaca sekitar lokasi apabila diminta" to "Check local weather when requested",
        "Dokumen Kesihatan" to "Health Documents",
        "Imbas dan simpan dokumen klinik secara setempat" to "Scan and store clinic documents locally",
        "Backup / Pulihkan" to "Backup / Restore",
        "Simpan atau pulihkan salinan rekod" to "Save or restore a copy of your records",
        "Dengar Contoh Suara" to "Play Voice Sample",
        "Matikan Suara Peringatan" to "Turn Off Voice Reminders",
        "Aktifkan Suara Peringatan" to "Enable Voice Reminders",
        "Loghat Perak – Mod Ceria" to "Perak Dialect – Cheerful Mode",
        "Semak cuaca di lokasi saya" to "Check the weather at my location",
        "Semak semula" to "Refresh",
        "LOKASI SEMASA" to "CURRENT LOCATION",
        "KEADAAN CUACA" to "WEATHER CONDITIONS",
        "SENARAI PROFIL" to "PROFILE LIST",
        "PILIH WAKTU PANTAS" to "QUICK TIME OPTIONS",
        "PILIH WAKTU YANG TELAH DIAMBIL" to "SELECT THE TIME MEDICINE WAS TAKEN",
        "SEJARAH PENGAMBILAN" to "INTAKE HISTORY",
        "SEJARAH REKOD" to "RECORD HISTORY",
        "Nama: " to "Name: ",
        "Jenis darah: " to "Blood type: ",
        "Waris: " to "Emergency contact: ",
        "Telefon waris: " to "Emergency contact phone: ",
        "Kemaskini Maklumat Kecemasan" to "Update Emergency Information",
        "Pilih tarikh mula" to "Select start date",
        "Pilih masa lain" to "Choose another time",
        "Rekod pengambilan: " to "Record intake: ",
        "Edit ubat: " to "Edit medicine: ",
        "Nyahaktif ubat: " to "Deactivate medicine: ",
        "Saya telah mengambil ubat · " to "I have taken my medicine · ",
        "Tambah rekod stok" to "Add stock record",
        "Tambah ke Kalendar Telefon" to "Add to Phone Calendar",
        "Kongsi laporan ini" to "Share this report",
        "Cetak / Simpan PDF bacaan ini" to "Print / Save readings as PDF",
        "Eksport / Simpan Backup Tersulit" to "Export / Save Encrypted Backup",
        "Pulihkan daripada Backup" to "Restore from Backup",
        "Peringatan mesra. Sudah tiba masa untuk mengambil ubat anda." to "Friendly reminder. It is time to take your medicine.",
        "Peringatan ubat." to "Medication reminder.",
        "Peringatan temu janji." to "Appointment reminder.",
        "Batal" to "Cancel",
        "Lihat profil" to "View Profile",
        "Profil aktif" to "Active profile",
        "Profil aktif: Belum dipilih" to "Active profile: None selected",
        "Keselamatan & Profil" to "Security & Profiles",
        "Akaun utama, kunci telefon dan ahli keluarga" to "Master account, device lock and family members",
        "Paparan & Bahasa" to "Display & Language",
        "Bahasa aplikasi dan tema warna" to "App language and colour theme",
        "Peringatan" to "Reminders",
        "Peringatan kesihatan dan suara" to "Health and voice reminders",
        "Maklumat Aplikasi & Akaun" to "App Information & Account",
        "Versi, privasi dan sesi akaun" to "Version, privacy and account session",
        "Bahasa Melayu" to "Malay",
        "Gunakan Bahasa Melayu Malaysia" to "Use Malaysian Malay",
        "English (UK)" to "English (UK)",
        "Display the app in English" to "Display the app in English",
        "Loghat Perak" to "Perak Dialect",
        "Pilihan gaya bahasa santai" to "Casual language style",
        "Login biometrik telefon" to "Phone Biometric Login",
        "Aktifkan atau matikan pengesahan peranti" to "Enable or disable device authentication",
        "Kod pemulihan akaun" to "Account Recovery Code",
        "Jana atau gantikan kod pemulihan" to "Generate or replace the recovery code",
        "Kunci aplikasi" to "App Lock",
        "Gunakan cap jari, wajah atau kunci skrin telefon" to "Use fingerprint, face or your phone screen lock",
        "Urus profil pesakit" to "Manage Patient Profiles",
        "Tambah, pilih atau kemas kini profil keluarga" to "Add, select or update family profiles",
        "Tentang MYMEDIVIA" to "About MYMEDIVIA",
        "Versi, privasi dan maklumat aplikasi" to "Version, privacy and app information",
        "Log keluar akaun utama" to "Log Out of Master Account",
        "Tamatkan sesi pada peranti ini" to "End the session on this device",
        "Kembali ke Tetapan" to "Back to Settings",
        "Kembali ke Utama" to "Back to Home",
        "Profil aktif: Memuatkan..." to "Active profile: Loading...",
        "PROFIL AKTIF: BELUM DIPILIH  ·  Pilih profil" to "ACTIVE PROFILE: NONE SELECTED · Select a profile",
        "Pilih profil" to "Select profile",
        "Tetapan disusun mengikut kategori. Tekan satu kategori untuk melihat pilihan; kategori lain akan tertutup secara automatik." to "Settings are grouped by category. Tap a category to expand it; other categories close automatically."
    )

    private fun ui(text: String): String = when (currentLanguage()) {
        "en" -> englishUi[text] ?: text
        "ms_perak" -> perakUi[text] ?: perakize(text)
        else -> text
    }

    private fun showSettings() {
        base(tr("Tetapan", "Settings"))
        card(tr("Tetapan disusun mengikut kategori. Tekan satu kategori untuk melihat pilihan; kategori lain akan tertutup secara automatik.", "Settings are grouped by category. Tap one category to expand it; other categories close automatically."))

        var expandedSection: LinearLayout? = null

        fun actionItem(parent: LinearLayout, icon: String, title: String, subtitle: String, selected: Boolean = false, action: () -> Unit) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), themeBorder)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            }
            item.addView(TextView(this).apply {
                text = icon
                textSize = 22f
                gravity = Gravity.CENTER
                background = rounded(themeSoft, dp(12).toFloat())
            }, LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(11) })
            val copy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            copy.addView(TextView(this).apply {
                text = when (title) {
                    "Login biometrik telefon" -> tr("Login biometrik telefon", "Phone Biometric Login")
                    "Kod pemulihan akaun" -> tr("Kod pemulihan akaun", "Account Recovery Code")
                    "Kunci aplikasi" -> tr("Kunci aplikasi", "App Lock")
                    "Urus profil pesakit" -> tr("Urus profil pesakit", "Manage Patient Profiles")
                    "Tentang MYMEDIVIA" -> tr("Tentang MYMEDIVIA", "About MYMEDIVIA")
                    "Log keluar akaun utama" -> tr("Log keluar akaun utama", "Log Out of Master Account")
                    else -> ui(title)
                }; textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(darkGreen)
            })
            copy.addView(TextView(this).apply {
                text = when (subtitle) {
                    "Aktifkan atau matikan pengesahan peranti" -> tr("Aktifkan atau matikan pengesahan peranti", "Enable or disable device authentication")
                    "Jana atau gantikan kod pemulihan" -> tr("Jana atau gantikan kod pemulihan", "Generate or replace the recovery code")
                    "Gunakan cap jari, wajah atau kunci skrin telefon" -> tr("Gunakan cap jari, wajah atau kunci skrin telefon", "Use fingerprint, face or your phone screen lock")
                    "Tambah, pilih atau kemas kini profil keluarga" -> tr("Tambah, pilih atau kemas kini profil keluarga", "Add, select or update family profiles")
                    "Bahasa aplikasi dan tema warna" -> tr("Bahasa aplikasi dan tema warna", "App language and colour theme")
                    "Peringatan kesihatan dan suara" -> tr("Peringatan kesihatan dan suara", "Health and voice reminders")
                    "Versi, privasi dan sesi akaun" -> tr("Versi, privasi dan sesi akaun", "Version, privacy and account session")
                    else -> ui(subtitle)
                }; textSize = 12f; setTextColor(muted)
                setPadding(0, dp(3), 0, 0)
            })
            item.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
            item.addView(TextView(this).apply {
                text = if (selected) "✓" else "›"; textSize = if (selected) 20f else 25f; setTextColor(if (selected) Color.rgb(20, 145, 92) else green)
            })
            parent.addView(item, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            })
        }

        fun section(title: String, subtitle: String, icon: String, content: (LinearLayout) -> Unit) {
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(14), dp(14), dp(14))
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), themeBorder)
                }
                isClickable = true
                isFocusable = true
            }
            header.addView(TextView(this).apply {
                text = icon; textSize = 22f; gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(dp(40), dp(42)))
            val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            titles.addView(TextView(this).apply {
                text = when (title) {
                    "Keselamatan & Profil" -> tr("Keselamatan & Profil", "Security & Profiles")
                    "Paparan & Bahasa" -> tr("Paparan & Bahasa", "Display & Language")
                    "Peringatan" -> tr("Peringatan", "Reminders")
                    "Maklumat Aplikasi & Akaun" -> tr("Maklumat Aplikasi & Akaun", "App Information & Account")
                    else -> ui(title)
                }; textSize = 16f
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(darkGreen)
            })
            titles.addView(TextView(this).apply {
                text = when (subtitle) {
                    "Akaun utama, kunci telefon dan ahli keluarga" -> tr("Akaun utama, kunci telefon dan ahli keluarga", "Master account, device lock and family members")
                    "Bahasa aplikasi dan tema warna" -> tr("Bahasa aplikasi dan tema warna", "App language and colour theme")
                    "Peringatan kesihatan dan suara" -> tr("Peringatan kesihatan dan suara", "Health and voice reminders")
                    "Versi, privasi dan sesi akaun" -> tr("Versi, privasi dan sesi akaun", "Version, privacy and account session")
                    else -> ui(subtitle)
                }; textSize = 12f; setTextColor(muted)
            })
            header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
            val arrow = TextView(this).apply {
                text = "⌄"; textSize = 22f; setTextColor(green)
            }
            header.addView(arrow)
            body.addView(header, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(7)
            })
            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(9), dp(9), dp(9), dp(3))
                visibility = View.GONE
                background = rounded(themeSoft, dp(16).toFloat())
            }
            content(panel)
            body.addView(panel, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            })
            header.setOnClickListener {
                val opening = panel.visibility != View.VISIBLE
                expandedSection?.let { if (it !== panel) it.visibility = View.GONE }
                expandedSection = if (opening) panel else null
                panel.visibility = if (opening) View.VISIBLE else View.GONE
                arrow.text = if (opening) "⌃" else "⌄"
            }
        }

        section("Keselamatan & Profil", "Kunci aplikasi dan urus profil keluarga", "🛡️") { panel ->
            actionItem(panel, "📱", "Kunci aplikasi", "Gunakan cap jari, wajah atau kunci skrin telefon") { base("Kunci Aplikasi"); configureBiometricLock(); button("Kembali ke Tetapan") { showSettings() } }
            actionItem(panel, "👥", "Urus profil pesakit", "Tambah, pilih atau kemas kini profil keluarga") { showPatients() }
            val status = if (isDeviceUnlockEnabled()) "Kunci biometrik aktif." else "Kunci biometrik tidak aktif. Anda boleh membuka aplikasi tanpa pengesahan biometrik."
            panel.addView(TextView(this).apply {
                text = ui(status); textSize = 12f; setTextColor(muted)
                setPadding(dp(5), dp(3), dp(5), dp(9))
            })
        }

        section("Bahasa", "Pilih bahasa untuk keseluruhan aplikasi", "🌐") { panel ->
            val language = currentLanguage()
            actionItem(panel, "🇲🇾", "Bahasa Melayu", "Gunakan Bahasa Melayu Malaysia", selected = language == "ms") {
                securityPrefs.edit().putString("app_language", "ms").apply()
                ReminderScheduler.scheduleDailyHealthTips(this); showSettings()
            }
            actionItem(panel, "🇬🇧", "English (UK)", "Display the app in English", selected = language == "en") {
                securityPrefs.edit().putString("app_language", "en").apply()
                ReminderScheduler.scheduleDailyHealthTips(this); showSettings()
            }
            actionItem(panel, "🗣️", "Loghat Perak", "Pilihan gaya bahasa santai", selected = language == "ms_perak") {
                securityPrefs.edit().putString("app_language", "ms_perak").apply()
                ReminderScheduler.scheduleDailyHealthTips(this); showSettings()
            }
        }

        section("Paparan & Tema", "Pilih tema warna aplikasi", "🎨") { panel ->
            listOf(
                Triple("ocean", "Biru Laut", "🌊"),
                Triple("lavender", "Lavender", "🪻"),
                Triple("midnight", "Biru Malam", "🌌"),
                Triple("emerald", "Hijau Zamrud", "🌿")
            ).forEach { (key, name, symbol) ->
                actionItem(panel, symbol, name,
                    if (themeId == key) "Tema sedang digunakan" else "Tekan untuk gunakan tema ini",
                    selected = themeId == key) {
                    securityPrefs.edit().putString("app_theme", key).apply()
                    window.statusBarColor = darkGreen
                    window.navigationBarColor = darkGreen
                    showSettings()
                }
            }
        }

        section("Peringatan", "Peringatan kesihatan dan suara", "🔔") { panel ->
            val tipsOn = securityPrefs.getBoolean("health_tips_enabled", true)
            actionItem(panel, "💡", if (tipsOn) "Tips kesihatan: Aktif" else "Tips kesihatan: Tidak aktif",
                "Peringatan harian pada 7:00, 12:30, 18:00 dan 21:00", selected = tipsOn) {
                val enabled = !securityPrefs.getBoolean("health_tips_enabled", true)
                securityPrefs.edit().putBoolean("health_tips_enabled", enabled).apply()
                if (enabled) ReminderScheduler.scheduleDailyHealthTips(this) else ReminderScheduler.cancelDailyHealthTips(this)
                showSettings()
            }
            val voiceOn = securityPrefs.getBoolean("voice_reminders_enabled", false)
            actionItem(panel, "🔊", if (voiceOn) "Suara peringatan: Aktif" else "Suara peringatan: Tidak aktif",
                "Bacaan suara untuk peringatan ubat", selected = voiceOn) {
                securityPrefs.edit().putBoolean("voice_reminders_enabled", !voiceOn).apply()
                showSettings()
            }
            actionItem(panel, "▶️", "Dengar contoh suara", "Uji suara peringatan pada telefon") { playVoicePreview() }
        }

        section("Maklumat Aplikasi", "Versi dan privasi", "ℹ️") { panel ->
            actionItem(panel, "📘", "Tentang MYMEDIVIA", "Versi, privasi dan maklumat aplikasi") { showAboutApp() }
        }
        button(tr("Kembali ke Utama", "Back to Home")) { showHome() }
    }

    private fun playVoicePreview() {
        previewTts?.stop()
        previewTts?.shutdown()
        previewTts = TextToSpeech(this) { status ->
            if (status != TextToSpeech.SUCCESS) {
                Toast.makeText(this, "Enjin suara tidak dapat dimulakan. Semak tetapan Text-to-Speech telefon.", Toast.LENGTH_LONG).show()
                return@TextToSpeech
            }
            val engine = previewTts ?: return@TextToSpeech
            val languageCode = if (currentLanguage() == "en") "en" else "ms"
            val locale = if (languageCode == "en") Locale.UK else Locale("ms", "MY")
            val languageStatus = engine.setLanguage(locale)
            val offlineVoice = engine.voices
                ?.filter { it.locale.language == languageCode && !it.isNetworkConnectionRequired }
                ?.maxByOrNull { it.quality }
            if (offlineVoice != null) engine.voice = offlineVoice
            if (languageStatus == TextToSpeech.LANG_MISSING_DATA ||
                languageStatus == TextToSpeech.LANG_NOT_SUPPORTED) {
                Toast.makeText(this, if (languageCode == "en") "English voice data is not available offline on this phone. Install English (UK) voice data in Text-to-Speech settings." else "Suara Bahasa Melayu belum tersedia secara luar talian pada telefon ini. Pasang data suara Bahasa Melayu dalam tetapan Text-to-Speech.", Toast.LENGTH_LONG).show()
                return@TextToSpeech
            }
            engine.setSpeechRate(0.92f)
            val phrase = when (currentLanguage()) {
                "en" -> "Friendly reminder. It is time to take your medicine."
                "ms_perak" -> "Hoi kome! Dah sampai masa makan ubat. Jangan dok tangguh pulak!"
                else -> "Peringatan mesra. Sudah tiba masa untuk mengambil ubat anda."
            }
            engine.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "mymedivia_voice_preview")
        }
    }

    private fun showAboutApp() {
        base(tr("Tentang MYMEDIVIA", "About MYMEDIVIA"))
        val packageInfo = if (android.os.Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        val versionName = packageInfo.versionName?.takeIf { it.isNotBlank() } ?: "Tidak diketahui"
        val versionCode = if (android.os.Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else {
            @Suppress("DEPRECATION")
            packageInfo.versionCode.toLong()
        }
        label("MYMEDIVIA")
        card(tr(
            "Aplikasi Pengurusan Ubat & Kesihatan. MYMEDIVIA membantu menyimpan profil pesakit, mengurus peringatan ubat dan temu janji serta merekod maklumat kesihatan pada peranti.",
            "Medicine & Health Management. MYMEDIVIA helps store patient profiles, manage medicine and appointment reminders, and record health information on this device."
        ))
        label(tr("VERSI APLIKASI", "APP VERSION"))
        card("MYMEDIVIA $versionName\nBuild $versionCode\nAndroid")
        label(tr("PRIVASI & KESELAMATAN", "PRIVACY & SAFETY"))
        card(tr(
            "Rekod pesakit disimpan secara setempat pada peranti. Jangan kongsi telefon atau fail backup dengan pihak yang tidak dipercayai. Ciri panduan kesihatan adalah untuk maklumat umum sahaja dan bukan diagnosis atau pengganti nasihat doktor atau ahli farmasi.",
            "Patient records are stored locally on this device. Do not share the phone or backup files with untrusted parties. Health guidance is for general information only and is not a diagnosis or a substitute for advice from a doctor or pharmacist."
        ))
        card("© 2026 MYMEDIVIA")
        button(tr("Kembali ke Tetapan", "Back to Settings")) { showSettings() }
    }

    private fun showFirstRunRegistration() {
        base("Pendaftaran Profil Pertama")
        label("PROFIL PEMILIK")
        card("Daftar profil pertama pada peranti ini. Anda boleh menambah dan mengurus profil keluarga kemudian.")
        val name = field("Nama penuh")
        val phone = field("Nombor telefon (pilihan)")
        val clinic = field("Klinik kesihatan (pilihan)")
        val notes = field("Alamat atau maklumat tambahan (pilihan)")
        val bloodGroup = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Tidak dinyatakan", "A+", "A−", "B+", "B−", "AB+", "AB−", "O+", "O−", "Tidak pasti"))
        }
        label("JENIS DARAH (TIDAK WAJIB)")
        body.addView(bloodGroup, LayoutParams(-1, dp(52)))
        button("Simpan Profil & Mula") {
            val fullName = name.text.toString().trim()
            if (fullName.isBlank()) { name.error = "Nama diperlukan"; return@button }
            lifecycleScope.launch {
                val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
                val uid = prefs.getString("owner_uid_lock", null)?.takeIf { it.isNotBlank() }
                    ?: "local_" + UUID.randomUUID().toString()
                prefs.edit().putString("owner_uid_lock", uid)
                    .putString("local_device_owner_uid", uid).apply()
                db.dao().claimUnownedPatients(uid)
                val existing = db.dao().patientsInFamilySpace(activeFamilySpaceId).first().firstOrNull { !it.archived }
                val patientId = if (existing != null) {
                    db.dao().updatePatient(existing.copy(name=fullName, phone=phone.text.toString().trim(),
                        clinic=clinic.text.toString().trim(), notes=notes.text.toString().trim(), bloodGroup=(bloodGroup.selectedItem as? String ?: "").takeUnless { it == "Tidak dinyatakan" } ?: ""))
                    existing.id
                } else {
                    db.dao().addPatient(Patient(name=fullName, phone=phone.text.toString().trim(),
                        clinic=clinic.text.toString().trim(), notes=notes.text.toString().trim(), ownerUid=uid, bloodGroup=(bloodGroup.selectedItem as? String ?: "").takeUnless { it == "Tidak dinyatakan" } ?: "", familySpaceId=activeFamilySpaceId))
                }
                activeAccountUid = uid
                activeAccountName = fullName
                selectedPatientId = patientId
                prefs.edit().putLong("selected_patient_id", patientId)
                    .putLong("offline_profile_patient_id_$uid", patientId).apply()
                runOnUiThread { showHome() }
            }
        }
    }

    private fun showHealthChat() {
        base("Soal Jawab Kesihatan")
        card("Pembantu panduan offline MYMEDIVIA. Taip soalan tentang ubat atau rekod kesihatan. Jawapan berdasarkan panduan umum dan data yang tersimpan pada profil ini; ia bukan diagnosis atau pengganti nasihat doktor/farmasi.")
        val conversation = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(conversation, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        fun addMessage(who: String, message: String, fromUser: Boolean) {
            val bubble = TextView(this).apply {
                text = "${ui(who)}\n${ui(message)}"
                textSize = 14f
                setTextColor(if (fromUser) Color.WHITE else ink)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                setLineSpacing(dp(3).toFloat(), 1.02f)
                background = GradientDrawable().apply {
                    setColor(if (fromUser) Color.rgb(17, 82, 101) else Color.WHITE)
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), if (fromUser) Color.rgb(17, 82, 101) else Color.rgb(213, 229, 233))
                }
            }
            val params = LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
                leftMargin = if (fromUser) dp(34) else 0
                rightMargin = if (fromUser) 0 else dp(34)
            }
            conversation.addView(bubble, params)
        }
        addMessage("MYMEDIVIA", "Contoh soalan: “Apa ubat yang direkodkan?”, “Apa maksud bacaan tekanan darah?”, atau “Apa perlu dibuat jika terlupa ubat?”", false)
        val question = field("Taip soalan ubat atau kesihatan…").apply {
            minLines = 2
            maxLines = 4
        }
        button("Hantar soalan") {
            val q = question.text.toString().trim()
            if (q.isBlank()) {
                question.error = "Taip soalan dahulu"
                return@button
            }
            addMessage("Anda", q, true)
            question.setText("")
            lifecycleScope.launch {
                val reply = answerOfflineHealthQuestion(q)
                runOnUiThread { addMessage("MYMEDIVIA", reply, false) }
            }
        }
        card("Nota keselamatan: jangan ubah dos, hentikan ubat atau gandakan dos berdasarkan chat ini. Untuk arahan khusus, semak label/preskripsi dan hubungi doktor atau ahli farmasi. Jika mengalami gejala kecemasan, dapatkan bantuan perubatan segera.")
        button("Kembali ke Utama") { showHome() }
    }

    private suspend fun answerOfflineHealthQuestion(question: String): String {
        val q = question.lowercase(Locale.ROOT)
        val medicines = if (selectedPatientId > 0L) db.dao().medicines(selectedPatientId).first() else emptyList()
        val records = if (selectedPatientId > 0L) db.dao().records(selectedPatientId).first() else emptyList()
        return when {
            listOf("senarai ubat", "ubat saya", "ubat apa", "ubat yang", "ubat direkod").any { q.contains(it) } -> {
                if (medicines.isEmpty()) "Belum ada ubat direkodkan untuk profil aktif."
                else "Ubat yang direkodkan:\n" + medicines.joinToString("\n\n") { "• ${it.name} — ${it.dose}\nWaktu peringatan: ${it.time.ifBlank { "Belum ditetapkan" }}\nArahan: ${it.instructions.ifBlank { "Tiada catatan" }}" } +
                    "\n\nSila padankan maklumat ini dengan label atau preskripsi terkini."
            }
            listOf("terlupa", "lupa makan", "terlepas dos", "miss dose").any { q.contains(it) } ->
                "Jika terlupa dos, semak risalah ubat atau hubungi ahli farmasi/doktor untuk arahan bagi ubat tersebut. Jangan gandakan dos untuk menggantikan dos yang tertinggal kecuali diarahkan oleh profesional kesihatan."
            listOf("terlebih", "terambil lebih", "overdose", "terlebih dos").any { q.contains(it) } ->
                "Jika mungkin mengambil ubat melebihi arahan, dapatkan nasihat perubatan segera atau hubungi perkhidmatan kecemasan/pusat racun. Jangan tunggu sehingga gejala muncul dan sediakan bekas ubat untuk ditunjukkan."
            listOf("kesan sampingan", "side effect", "kesan ubat").any { q.contains(it) } ->
                "Kesan sampingan bergantung pada jenis ubat dan individu. Semak risalah ubat dan bincang dengan doktor atau ahli farmasi. Jika ada kesukaran bernafas, bengkak muka/tekak, pengsan atau gejala serius, dapatkan rawatan kecemasan."
            listOf("gula", "glukosa", "hba1c", "diabetes").any { q.contains(it) } ->
                healthRecordSummary(records, listOf("gula darah", "hba1c"), "Gula darah")
            listOf("tekanan darah", "darah tinggi", "nadi", "denyutan").any { q.contains(it) } ->
                healthRecordSummary(records, listOf("tekanan darah"), "Tekanan darah")
            listOf("kolesterol", "lipid").any { q.contains(it) } ->
                healthRecordSummary(records, listOf("kolesterol"), "Kolesterol")
            listOf("asid urik", "gout").any { q.contains(it) } ->
                healthRecordSummary(records, listOf("asid urik"), "Asid urik")
            listOf("rekod kesihatan", "bacaan saya", "rekod saya").any { q.contains(it) } ->
                if (records.isEmpty()) "Belum ada rekod kesihatan untuk profil aktif."
                else "Rekod terkini:\n" + records.take(8).joinToString("\n") { "• ${it.category}: ${it.value} ${it.unit} (${it.recordedAt})" } +
                    "\n\nPerubahan bacaan perlu ditafsir mengikut julat rujukan makmal, keadaan kesihatan dan nasihat klinikal."
            else -> "Saya belum dapat menjawab soalan itu secara khusus dalam mod offline. Cuba tanya tentang senarai ubat atau rekod gula darah, tekanan darah, kolesterol dan asid urik. Untuk keputusan rawatan atau dos, rujuk doktor/ahli farmasi."
        }
    }

    private fun healthRecordSummary(records: List<HealthRecord>, categories: List<String>, displayName: String): String {
        val matches = records.filter { record -> categories.any { record.category.contains(it, ignoreCase = true) } }
        if (matches.isEmpty()) return "Belum ada rekod $displayName untuk profil aktif."
        return "Rekod $displayName terkini:\n" + matches.take(5).joinToString("\n") { "• ${it.value} ${it.unit} — ${it.recordedAt}" } +
            "\n\nSaya hanya memaparkan rekod tersimpan, bukan membuat diagnosis. Tafsiran bacaan bergantung pada keadaan individu dan julat rujukan klinikal."
    }

    private fun showHome() {
        val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
        val uid = activeAccountUid
        if (uid.isNullOrBlank()) {
            lifecycleScope.launch {
                val firstProfile = db.dao().allPatientsInFamilySpace(activeFamilySpaceId).firstOrNull()
                if (firstProfile == null) {
                    runOnUiThread { showFirstRunRegistration() }
                } else {
                    val recoveredUid = prefs.getString("owner_uid_lock", null)
                        ?.takeIf { it.isNotBlank() }
                        ?: firstProfile.ownerUid.takeIf { it.isNotBlank() }
                        ?: "local_" + UUID.randomUUID().toString()
                    prefs.edit().putString("owner_uid_lock", recoveredUid)
                        .putString("local_device_owner_uid", recoveredUid).apply()
                    if (firstProfile.ownerUid.isBlank()) db.dao().claimUnownedPatients(recoveredUid)
                    activeAccountUid = recoveredUid
                    activeAccountName = firstProfile.name
                    ensureOfflineProfile(recoveredUid, activeAccountName)
                    runOnUiThread { showHome() }
                }
            }
            return
        }
        base("MYMEDIVIA")
        val welcome = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(17), dp(18), dp(17))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(220, 246, 245), Color.WHITE)).apply {
                cornerRadius = 20f
                setStroke(1, Color.rgb(190, 224, 229))
            }
            elevation = 1.5f
        }
        welcome.addView(TextView(this).apply {
            text = "💠  ${ui("Selamat datang ke MYMEDIVIA")}"
            textSize = 19f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(darkGreen)
        })
        welcome.addView(TextView(this).apply {
            text = ui("Urus profil keluarga, ubat, peringatan, temu janji dan rekod kesihatan dalam satu aplikasi.")
            textSize = 14f
            setTextColor(ink)
            setLineSpacing(4f, 1f)
            setPadding(0, 7, 0, 0)
        })
        body.addView(welcome, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(16) })
        label("KATEGORI FUNGSI")
        menuButton("👨‍👩‍👧‍👦", "Ruang Keluarga", "Urus dan tukar ruang data keluarga yang berasingan") { showFamilySpaces() }
        menuButton("💊", "Ubat & Rawatan", "Senarai ubat, waktu pengambilan, stok dan temu janji") { showMedicationHub() }
        menuButton("🩺", "Rekod & Pemantauan", "Bacaan kesihatan, trend dan laporan") { showHealthHub() }
        menuButton("🛡️", "Maklumat & Keselamatan Pesakit", "Kad kecemasan, alahan, sejarah dan vaksinasi") { showPatientSafetyHub() }
        menuButton("💡", "Bantuan Kesihatan & Data", "Panduan offline dan backup/pulihkan data") { showSupportHub() }
    }


    private fun showFamilySpaces() {
        base("Ruang Keluarga")
        label("PENGURUSAN RUANG")
        card("Ruang keluarga ialah tempat penyimpanan. Profil kesihatan ahli keluarga diurus secara berasingan di dalam setiap ruang. Pilih satu ruang untuk melihat profil di dalamnya.")

        lifecycleScope.launch {
            val spaces = db.dao().allFamilySpaces()
            val profilesBySpace = spaces.associate { space ->
                space.id to db.dao().allPatientsInFamilySpace(space.id).filter { !it.archived }
            }
            val activeProfiles = profilesBySpace[activeFamilySpaceId].orEmpty()
            val selectedProfile = activeProfiles.firstOrNull { it.id == selectedPatientId }

            runOnUiThread {
                label("RUANG KELUARGA AKTIF")
                val activeSpace = spaces.firstOrNull { it.id == activeFamilySpaceId }
                if (activeSpace != null) {
                    card("RUANG AKTIF\n${activeSpace.name}\n${activeProfiles.size} profil ahli keluarga")
                } else {
                    card("Tiada ruang keluarga aktif. Sila pilih atau cipta ruang keluarga.")
                }

                label("PROFIL KESIHATAN DIPILIH")
                card(
                    if (selectedProfile != null) "Profil yang sedang dibuka: ${selectedProfile.name}"
                    else "Belum ada profil kesihatan dipilih. Pilih profil ahli keluarga selepas membuka ruang."
                )
                button("Lihat / Urus Profil Ahli Keluarga") {
                    selectedPatientId = 0L
                    securityPrefs.edit().remove("selected_patient_id").apply()
                    showPatients()
                }

                label("SEMUA RUANG KELUARGA")
                if (spaces.isEmpty()) {
                    card("Tiada ruang keluarga ditemui.")
                } else {
                    spaces.forEach { space ->
                        val members = profilesBySpace[space.id].orEmpty()
                        val isActive = space.id == activeFamilySpaceId
                        menuButton(
                            if (isActive) "✓" else "⌂",
                            space.name,
                            "${members.size} profil ahli keluarga" + if (isActive) " · Ruang aktif" else " · Tekan untuk tukar ruang"
                        ) {
                            activeFamilySpaceId = space.id
                            selectedPatientId = 0L
                            securityPrefs.edit()
                                .putLong("active_family_space_id", space.id)
                                .remove("selected_patient_id")
                                .apply()
                            showPatients()
                        }

                        if (!space.isDefault) {
                            button("🗑️ Padam Ruang ${space.name}") {
                                if (members.isNotEmpty()) {
                                    AlertDialog.Builder(this@MainActivity)
                                        .setTitle(ui("Ruang masih mempunyai profil"))
                                        .setMessage(ui("Ruang ini mempunyai ${members.size} profil ahli keluarga. Untuk keselamatan, padam atau pindahkan semua profil tersebut dahulu. Ruang ini belum dipadam."))
                                        .setPositiveButton(ui("Faham"), null)
                                        .show()
                                } else {
                                    AlertDialog.Builder(this@MainActivity)
                                        .setTitle(ui("Padam ruang keluarga?"))
                                        .setMessage(ui("Ruang '${space.name}' kosong dan akan dipadam secara kekal. Tindakan ini tidak boleh dibuat asal. Ruang Keluarga Saya yang asal dilindungi dan tidak boleh dipadam."))
                                        .setNegativeButton(ui("Batal"), null)
                                        .setPositiveButton(ui("Padam")) { _, _ ->
                                            lifecycleScope.launch {
                                                try {
                                                    db.dao().deleteFamilySpace(space)
                                                    val remaining = db.dao().allFamilySpaces()
                                                    if (activeFamilySpaceId == space.id) {
                                                        val fallback = remaining.firstOrNull { it.isDefault } ?: remaining.firstOrNull()
                                                        if (fallback != null) {
                                                            activeFamilySpaceId = fallback.id
                                                            selectedPatientId = 0L
                                                            securityPrefs.edit()
                                                                .putLong("active_family_space_id", fallback.id)
                                                                .remove("selected_patient_id")
                                                                .apply()
                                                        }
                                                    }
                                                    runOnUiThread {
                                                        Toast.makeText(this@MainActivity, ui("Ruang keluarga telah dipadam."), Toast.LENGTH_LONG).show()
                                                        showFamilySpaces()
                                                    }
                                                } catch (_: Exception) {
                                                    runOnUiThread {
                                                        Toast.makeText(this@MainActivity, ui("Ruang tidak dapat dipadam. Tiada data diubah."), Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            }
                                        }
                                        .show()
                                }
                            }
                        }
                    }
                }

                button("+ Cipta Ruang Keluarga") {
                    val name = EditText(this@MainActivity).apply {
                        hint = ui("Nama ruang keluarga")
                        textSize = 16f
                        setSingleLine(true)
                    }
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(ui("Cipta Ruang Keluarga"))
                        .setView(name)
                        .setNegativeButton(ui("Batal"), null)
                        .setPositiveButton(ui("Simpan")) { _, _ ->
                            val value = name.text.toString().trim()
                            if (value.isBlank()) {
                                Toast.makeText(this@MainActivity, ui("Nama ruang diperlukan."), Toast.LENGTH_LONG).show()
                            } else lifecycleScope.launch {
                                val now = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(java.util.Date())
                                val id = runCatching {
                                    db.dao().addFamilySpace(FamilySpace(name = value, createdAt = now, updatedAt = now))
                                }.getOrDefault(-1L)
                                runOnUiThread {
                                    if (id > 0) {
                                        activeFamilySpaceId = id
                                        selectedPatientId = 0L
                                        securityPrefs.edit()
                                            .putLong("active_family_space_id", id)
                                            .remove("selected_patient_id")
                                            .apply()
                                        showPatients()
                                    } else {
                                        Toast.makeText(this@MainActivity, ui("Nama ruang sudah digunakan atau tidak dapat disimpan."), Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                        .show()
                }
                button("Kembali ke Utama") { showHome() }
            }
        }
    }

    private fun showMedicationHub() {
        base("Ubat & Rawatan")
        menuButton("💊", "Senarai Ubat", "Daftar ubat dan tetapkan waktu peringatan") { showMedicines() }
        menuButton("📦", "Stok & Luput Ubat", "Semak kuantiti dan tarikh luput") { showMedicineStock() }
        menuButton("📅", "Temu Janji", "Jadual klinik dan peringatan") { showAppointments() }
        menuButton("📝", "Draf Senarai Ubat", "Susun maklumat ubat untuk disemak") { aiMedicationDraft() }
        button("Kembali ke Utama") { showHome() }
    }

    private fun showHealthHub() {
        base("Rekod & Pemantauan")
        menuButton("🩺", "Rekod Kesihatan", "Masukkan bacaan kesihatan") { showRecords() }
        menuButton("📈", "Trend Kesihatan", "Lihat perubahan berdasarkan rekod tersimpan") { showHealthTrends() }
        menuButton("👟", "Aktiviti & Langkah", "Bacaan langkah daripada sensor telefon semasa skrin ini dibuka") { showActivity() }
        menuButton("📊", "Laporan Kesihatan", "Ringkasan rekod kesihatan") { showHealthReport() }
        button("Kembali ke Utama") { showHome() }
    }

    private fun showPatientSafetyHub() {
        base("Maklumat & Keselamatan Pesakit")
        menuButton("🆘", "Kad Kecemasan", "Maklumat penting dan waris untuk dihubungi") { showEmergencyCard() }
        menuButton("⚠️", "Alahan", "Rekod alahan ubat dan makanan") { showAllergies() }
        menuButton("📋", "Sejarah Perubatan", "Keadaan kesihatan dan sejarah rawatan") { showMedicalHistory() }
        menuButton("💉", "Rekod Vaksinasi", "Vaksin, tarikh dan dos") { showVaccinations() }
        button("Kembali ke Utama") { showHome() }
    }

    private fun showSupportHub() {
        base("Bantuan Kesihatan & Data")
        menuButton("💬", "Tanya Ubat & Kesihatan", "Soal jawab panduan umum secara offline") { showHealthChat() }
        menuButton("🌦️", "Cuaca Semasa", "Semak cuaca sekitar lokasi apabila diminta") { showWeather() }
        menuButton("📄", "Dokumen Kesihatan", "Imbas dan simpan dokumen klinik secara setempat") { showHealthDocuments() }
        menuButton("☁️", "Backup / Pulihkan", "Simpan atau pulihkan salinan rekod") { backupInfo() }
        button("Kembali ke Utama") { showHome() }
    }

            override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 745) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) showActivity()
            else Toast.makeText(this, "Kebenaran aktiviti tidak diberi.", Toast.LENGTH_LONG).show()
        }
        if (requestCode == 744) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) showWeather()
            else Toast.makeText(this, "Kebenaran lokasi tidak diberi. Cuaca sekitar tidak dapat disemak.", Toast.LENGTH_LONG).show()
        }
        if (requestCode == 746) {
            if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) displayActivityLocation()
            else Toast.makeText(this, "Kebenaran lokasi tidak diberi.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showWeather() {
        base("Cuaca Semasa")
        card("Lokasi hanya digunakan apabila anda menekan semak cuaca. Aplikasi tidak menjejak lokasi secara berterusan. Sambungan internet diperlukan untuk mendapatkan ramalan.")
        button("Semak cuaca di lokasi saya") {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 744)
                return@button
            }
            val manager = getSystemService(LOCATION_SERVICE) as LocationManager
            val last = runCatching { manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
                ?: runCatching { manager.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
            if (last != null) {
                fetchWeather(last)
            } else {
                card("Sedang mendapatkan lokasi anggaran daripada telefon…")
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        runCatching { manager.removeUpdates(this) }
                        fetchWeather(location)
                    }
                    @Deprecated("Deprecated by Android")
                    override fun onStatusChanged(provider: String?, status: Int, extras: android.os.Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                }
                runCatching {
                    manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0L, 0f, listener, Looper.getMainLooper())
                }.onFailure {
                    Toast.makeText(this, "Tidak dapat mendapatkan lokasi. Semak tetapan lokasi telefon.", Toast.LENGTH_LONG).show()
                }
            }
        }
        button("Kembali") { goBack() }
    }

    private fun fetchWeather(location: Location) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${location.latitude}&longitude=${location.longitude}&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,weather_code,wind_speed_10m&daily=precipitation_probability_max&timezone=auto")
                    val connection = url.openConnection() as java.net.HttpURLConnection
                    connection.connectTimeout = 12000
                    connection.readTimeout = 12000
                    try {
                        val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                        val current = json.getJSONObject("current")
                        val temp = current.optDouble("temperature_2m")
                        val feels = current.optDouble("apparent_temperature")
                        val humidity = current.optInt("relative_humidity_2m")
                        val rain = current.optDouble("precipitation")
                        val wind = current.optDouble("wind_speed_10m")
                        val code = current.optInt("weather_code")
                        val rainChance = json.optJSONObject("daily")?.optJSONArray("precipitation_probability_max")?.optInt(0)
                        val description = when (code) {
                            0 -> "Cerah"
                            1,2 -> "Cerah berawan"
                            3 -> "Mendung"
                            45,48 -> "Berkabus"
                            51,53,55,56,57 -> "Renyai"
                            61,63,65,66,67,80,81,82 -> "Hujan"
                            71,73,75,77,85,86 -> "Salji"
                            95,96,99 -> "Ribut petir"
                            else -> "Keadaan berubah-ubah"
                        }
                        listOf(description, String.format(Locale.getDefault(), "%.1f", temp), String.format(Locale.getDefault(), "%.1f", feels), humidity.toString(), String.format(Locale.getDefault(), "%.1f", rain), String.format(Locale.getDefault(), "%.1f", wind), (rainChance?.toString() ?: "—"))
                    } finally { connection.disconnect() }
                }.getOrNull()
            }
            if (result == null) {
                card("Maklumat cuaca tidak dapat diperoleh. Semak sambungan internet dan cuba lagi.")
            } else {
                base("Cuaca Semasa")
                label("LOKASI SEMASA")
                card(String.format(Locale.getDefault(), "Koordinat anggaran: %.3f, %.3f", location.latitude, location.longitude))
                label("KEADAAN CUACA")
                card("${result[0]}\nSuhu: ${result[1]} °C\nTerasa seperti: ${result[2]} °C\nKelembapan: ${result[3]}%\nHujan semasa: ${result[4]} mm\nAngin: ${result[5]} km/j\nKebarangkalian hujan maksimum hari ini: ${result[6]}%")
                card("Sumber: Open-Meteo. Data ramalan boleh berubah dan bukan amaran rasmi cuaca.")
                button("Semak semula") { fetchWeather(location) }
                button("Kembali") { goBack() }
            }
        }
    }

    private fun showHealthDocuments() {
        if (!requirePatient()) return
        base("Nota & Arkib Dokumen Kesihatan")
        card("Simpan gambar arahan doktor, surat klinik, keputusan makmal dan nota kesihatan. Gambar asal serta maklumat lawatan disimpan pada telefon untuk rujukan kemudian.")
        button("📷 Ambil Gambar Dengan Kamera") { captureHealthDocument() }
        button("＋ Pilih Gambar Dari Galeri") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivityForResult(intent, 8111)
        }
        val search = EditText(this).apply { hint = "Cari tajuk, klinik, kategori atau nota"; textSize = 14f }
        body.addView(search, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        val listArea = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(listArea, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        var allDocs: List<HealthDocument> = emptyList()
        fun renderDocs(query: String = "") {
            listArea.removeAllViews()
            val q = query.trim().lowercase(Locale.ROOT)
            val filtered = allDocs.filter { doc ->
                q.isBlank() || listOf(doc.title, doc.category, doc.facility, doc.clinician, doc.notes, doc.extractedText, doc.visitDate, doc.visitTime)
                    .any { it.lowercase(Locale.ROOT).contains(q) }
            }
            if (filtered.isEmpty()) {
                val empty = TextView(this).apply {
                    text = if (allDocs.isEmpty()) "Belum ada dokumen disimpan." else "Tiada dokumen sepadan dengan carian."
                    textSize = 14f; setTextColor(muted); setPadding(0, dp(12), 0, dp(12))
                }
                listArea.addView(empty)
            }
            filtered.forEach { doc ->
                val summary = buildString {
                    append(doc.category)
                    if (doc.visitDate.isNotBlank()) append("\nTarikh lawatan: ${doc.visitDate}")
                    if (doc.visitTime.isNotBlank()) append("  •  ${doc.visitTime}")
                    if (doc.facility.isNotBlank()) append("\nTempat: ${doc.facility}")
                }
                card("${doc.title}\n$summary")
                button("Lihat nota & dokumen") { showHealthDocumentDetail(doc) }
                button("Padam dokumen") {
                    AlertDialog.Builder(this@MainActivity).setTitle("Padam dokumen?")
                        .setMessage("Gambar asal dan nota dokumen ini akan dipadam daripada telefon.")
                        .setNegativeButton("Batal", null)
                        .setPositiveButton("Padam") { _, _ ->
                            lifecycleScope.launch {
                                runCatching { if (doc.filePath.isNotBlank()) File(doc.filePath).delete() }
                                db.dao().deleteHealthDocument(doc)
                                runOnUiThread { showHealthDocuments() }
                            }
                        }.show()
                }
            }
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderDocs(s?.toString().orEmpty())
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        lifecycleScope.launch {
            allDocs = db.dao().healthDocuments(selectedPatientId).first()
            runOnUiThread { renderDocs(search.text.toString()) }
        }
        button("Kembali") { goBack() }
    }

    private fun captureHealthDocument() {
        runCatching {
            val folder = File(cacheDir, "camera_capture").apply { mkdirs() }
            val file = File(folder, "health_doc_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                clipData = android.content.ClipData.newUri(contentResolver, "Health document photo", uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            pendingCameraFile = file
            startActivityForResult(intent, 8112)
        }.onFailure {
            pendingCameraFile = null
            Toast.makeText(this, "Kamera tidak dapat dibuka. Sila cuba pilih gambar dari galeri.", Toast.LENGTH_LONG).show()
        }
    }

    private fun processHealthDocument(uri: Uri) {
        lifecycleScope.launch {
            val localFile = withContext(Dispatchers.IO) {
                runCatching {
                    val folder = File(filesDir, "health_documents").apply { mkdirs() }
                    val target = File(folder, "doc_${System.currentTimeMillis()}.jpg")
                    contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                        ?: error("Tidak dapat membaca gambar.")
                    target
                }.getOrNull()
            }
            if (localFile == null) {
                Toast.makeText(this@MainActivity, "Gagal menyimpan gambar dokumen.", Toast.LENGTH_LONG).show()
                return@launch
            }
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val image = InputImage.fromFilePath(this@MainActivity, Uri.fromFile(localFile))
                recognizer.process(image)
                    .addOnSuccessListener { result ->
                        showHealthDocumentReview(localFile, result.text)
                        recognizer.close()
                    }
                    .addOnFailureListener {
                        showHealthDocumentReview(localFile, "")
                        recognizer.close()
                        Toast.makeText(this@MainActivity, "Teks tidak dapat dibaca dengan jelas. Anda masih boleh isi teks secara manual.", Toast.LENGTH_LONG).show()
                    }
            } catch (e: Exception) {
                recognizer.close()
                showHealthDocumentReview(localFile, "")
            }
        }
    }

    private fun showHealthDocumentReview(file: File, extracted: String) {
        val categories = listOf("Arahan doktor", "Buku temu janji", "Keputusan makmal", "Preskripsi / ubat", "Surat klinik / hospital", "Lain-lain")
        val category = Spinner(this).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, categories) }
        val title = EditText(this).apply { hint = "Tajuk dokumen"; setText(categories[0]) }
        val visitDate = EditText(this).apply { hint = "Tarikh lawatan (YYYY-MM-DD)"; setText(SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())) }
        val visitTime = EditText(this).apply { hint = "Masa lawatan (contoh 10:30 pagi)" }
        val facility = EditText(this).apply { hint = "Nama klinik / hospital" }
        val clinician = EditText(this).apply { hint = "Nama doktor (jika diketahui)" }
        val importantTime = EditText(this).apply { hint = "Waktu penting dalam arahan (jika ada)" }
        val followUpDate = EditText(this).apply { hint = "Tarikh susulan (jika dinyatakan)" }
        val notes = EditText(this).apply { hint = "Nota / ringkasan arahan doktor"; minLines = 3; gravity = Gravity.TOP }
        val textField = EditText(this).apply {
            hint = "Teks yang dibaca — sila semak dan betulkan"
            setText(extracted)
            minLines = 6
            maxLines = 14
            gravity = Gravity.TOP
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), 0)
            listOf(category, title, visitDate, visitTime, facility, clinician, importantTime, followUpDate, notes).forEach {
                addView(it, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
            }
            addView(textField, LayoutParams(-1, dp(190)))
        }
        AlertDialog.Builder(this).setTitle("Semak nota & simpan dokumen").setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Batal") { _, _ -> file.delete() }
            .setPositiveButton("Simpan") { _, _ ->
                val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date())
                lifecycleScope.launch {
                    db.dao().addHealthDocument(HealthDocument(
                        patientId=selectedPatientId,
                        category=category.selectedItem.toString(),
                        title=title.text.toString().trim().ifBlank { "Dokumen kesihatan" },
                        filePath=file.absolutePath,
                        extractedText=textField.text.toString(),
                        createdAt=now,
                        visitDate=visitDate.text.toString().trim(),
                        visitTime=visitTime.text.toString().trim(),
                        facility=facility.text.toString().trim(),
                        clinician=clinician.text.toString().trim(),
                        importantTime=importantTime.text.toString().trim(),
                        followUpDate=followUpDate.text.toString().trim(),
                        notes=notes.text.toString().trim()
                    ))
                    runOnUiThread { Toast.makeText(this@MainActivity, "Dokumen dan nota disimpan pada telefon.", Toast.LENGTH_SHORT).show(); showHealthDocuments() }
                }
            }.show()
    }

    private fun showHealthDocumentDetail(doc: HealthDocument) {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        if (doc.filePath.isNotBlank()) {
            val image = ImageView(this).apply {
                adjustViewBounds = true
                val options = BitmapFactory.Options().apply { inSampleSize = 3 }
                setImageBitmap(BitmapFactory.decodeFile(doc.filePath, options))
            }
            layout.addView(image, LayoutParams(-1, dp(220)))
        }
        val metadata = buildString {
            append("Kategori: ${doc.category}\n")
            if (doc.visitDate.isNotBlank()) append("Tarikh lawatan: ${doc.visitDate}\n")
            if (doc.visitTime.isNotBlank()) append("Masa lawatan: ${doc.visitTime}\n")
            if (doc.facility.isNotBlank()) append("Klinik / hospital: ${doc.facility}\n")
            if (doc.clinician.isNotBlank()) append("Doktor: ${doc.clinician}\n")
            if (doc.importantTime.isNotBlank()) append("\nWAKTU PENTING: ${doc.importantTime}\n")
            if (doc.followUpDate.isNotBlank()) append("TARIKH SUSULAN: ${doc.followUpDate}\n")
            if (doc.notes.isNotBlank()) append("\nNota: ${doc.notes}\n")
            append("\nTeks dokumen:\n")
            append(doc.extractedText.ifBlank { "Tiada teks berjaya dibaca." })
        }
        val textView = TextView(this).apply { text = metadata; textSize = 14f; setTextIsSelectable(true); setPadding(0, dp(10), 0, 0) }
        layout.addView(textView)
        AlertDialog.Builder(this).setTitle(doc.title).setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Tutup", null).show()
    }

    private fun showPatients() {
        base("Profil Keluarga")
        label("SENARAI PROFIL")
        card("Semua profil keluarga disimpan pada telefon ini. Pilih profil untuk melihat rekod kesihatan ahli keluarga tersebut.")
        val uid = activeAccountUid
        if (uid.isNullOrBlank()) {
            card("Profil pemilik belum tersedia. Lengkapkan pendaftaran profil pertama dahulu.")
            button("Daftar Profil Pertama") { showFirstRunRegistration() }
            return
        }
        lifecycleScope.launch {
            val profiles = db.dao().patientsInFamilySpace(activeFamilySpaceId).first().filter { !it.archived }
            runOnUiThread {
                if (profiles.isEmpty()) {
                    card("Belum ada profil pesakit.")
                } else {
                    profiles.forEach { patient ->
                        menuButton("👤", patient.name,
                            listOf(patient.phone, patient.clinic).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Profil keluarga" }) {
                            selectedPatientId = patient.id
                            getSharedPreferences("medi_reminder", MODE_PRIVATE).edit()
                                .putLong("selected_patient_id", patient.id).apply()
                            showPatientMenu(patient)
                        }
                    }
                }
                button("＋ Tambah Profil Ahli Keluarga") {
                    val name = EditText(this@MainActivity).apply { hint = "Nama penuh"; textSize = 16f }
                    val phone = EditText(this@MainActivity).apply { hint = "Nombor telefon (pilihan)"; textSize = 16f }
                    val clinic = EditText(this@MainActivity).apply { hint = "Klinik (pilihan)"; textSize = 16f }
                    val notes = EditText(this@MainActivity).apply { hint = "Alamat / catatan (pilihan)"; textSize = 16f }
                    val bloodGroup = Spinner(this@MainActivity).apply { adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, listOf("Tidak dinyatakan", "A+", "A−", "B+", "B−", "AB+", "AB−", "O+", "O−", "Tidak pasti")) }
                    val layout = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(20), dp(8), dp(20), 0)
                        listOf(name, phone, clinic, notes, bloodGroup).forEach { addView(it, LayoutParams(-1, LayoutParams.WRAP_CONTENT)) }
                    }
                    AlertDialog.Builder(this@MainActivity).setTitle("Tambah profil keluarga").setView(layout)
                        .setNegativeButton("Batal", null)
                        .setPositiveButton("Simpan") { _, _ ->
                            val fullName = name.text.toString().trim()
                            if (fullName.isBlank()) {
                                Toast.makeText(this@MainActivity, "Nama diperlukan.", Toast.LENGTH_LONG).show()
                            } else lifecycleScope.launch {
                                db.dao().addPatient(Patient(name=fullName, phone=phone.text.toString().trim(),
                                    clinic=clinic.text.toString().trim(), notes=notes.text.toString().trim(), ownerUid=uid, bloodGroup=(bloodGroup.selectedItem as? String ?: "").takeUnless { it == "Tidak dinyatakan" } ?: ""))
                                runOnUiThread { showPatients() }
                            }
                        }.show()
                }
            }
        }
        button("Kembali ke Utama") { showHome() }
    }
        private fun showPatientMenu(patient: Patient) {
        base("Butiran Profil Pesakit")

        card(
            "${patient.name}\n" +
            "${patient.phone}\n" +
            "${patient.clinic}\n" +
            (if (patient.bloodGroup.isNotBlank()) "Jenis darah: ${patient.bloodGroup}\n" else "Jenis darah: Belum diisytiharkan\n") +
            patient.notes
        )

        button("Edit profil pesakit") { editPatientDialog(patient) }

        button("Pilih pesakit ini") {
            selectedPatientId = patient.id
            getSharedPreferences("medi_reminder", MODE_PRIVATE).edit().putLong("selected_patient_id", patient.id).apply()
            showHome()
        }

        button("Arkibkan profil") {
            lifecycleScope.launch {
                db.dao().archivePatient(patient.id)
                runOnUiThread { showPatients() }
            }
        }


        button("🗑️ Padam Profil Secara Kekal") {
            confirmPermanentProfileDeletion(patient)
        }

        button("Kembali") { goBack() }
    }

    private fun confirmPermanentProfileDeletion(patient: Patient) {
        AlertDialog.Builder(this)
            .setTitle(ui("Pengesahan 1 daripada 3"))
            .setMessage(ui("Anda memilih untuk memadam profil ${patient.name}. Tindakan ini berbeza daripada arkib dan tidak boleh dibuat asal. Teruskan?"))
            .setNegativeButton(ui("Batal"), null)
            .setPositiveButton(ui("Teruskan")) { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle(ui("Pengesahan 2 daripada 3"))
                    .setMessage(ui("Semua data milik ${patient.name} akan dipadam bersama profil ini: ubat, peringatan, log pengambilan, stok, temu janji, rekod kesihatan, alahan, sejarah perubatan, vaksinasi, dokumen dan kebenaran penjaga. Profil ahli keluarga lain tidak akan disentuh."))
                    .setNegativeButton(ui("Batal"), null)
                    .setPositiveButton(ui("Saya faham")) { _, _ ->
                        val confirmation = EditText(this).apply {
                            hint = ui("Taip nama profil tepat: ${patient.name}")
                            setSingleLine(true)
                            textSize = 16f
                        }
                        AlertDialog.Builder(this)
                            .setTitle(ui("Pengesahan 3 daripada 3"))
                            .setMessage(ui("Untuk mengelakkan pemadaman tersilap, taip nama profil ini dengan tepat."))
                            .setView(confirmation)
                            .setNegativeButton(ui("Batal"), null)
                            .setPositiveButton(ui("PADAM SECARA KEKAL")) { _, _ ->
                                if (confirmation.text.toString().trim() != patient.name.trim()) {
                                    Toast.makeText(this, ui("Nama tidak sepadan. Profil tidak dipadam."), Toast.LENGTH_LONG).show()
                                    return@setPositiveButton
                                }
                                lifecycleScope.launch {
                                    try {
                                        val medicines = db.dao().allMedicines().filter { it.patientId == patient.id }
                                        val appointments = db.dao().allAppointments().filter { it.patientId == patient.id }
                                        val documents = db.dao().allHealthDocuments().filter { it.patientId == patient.id }
                                        medicines.forEach { ReminderScheduler.cancelMedicine(this@MainActivity, it.id) }
                                        appointments.forEach { ReminderScheduler.cancelAppointment(this@MainActivity, it.id) }
                                        db.dao().permanentlyDeletePatient(patient.id)
                                        withContext(Dispatchers.IO) {
                                            documents.forEach { doc ->
                                                if (doc.filePath.isNotBlank()) runCatching { File(doc.filePath).delete() }
                                            }
                                        }
                                        if (selectedPatientId == patient.id) {
                                            selectedPatientId = 0L
                                            getSharedPreferences("medi_reminder", MODE_PRIVATE).edit()
                                                .remove("selected_patient_id")
                                                .apply()
                                        }
                                        runOnUiThread {
                                            Toast.makeText(this@MainActivity, ui("Profil ${patient.name} dan data berkaitannya telah dipadam."), Toast.LENGTH_LONG).show()
                                            showPatients()
                                        }
                                    } catch (_: Exception) {
                                        runOnUiThread {
                                            Toast.makeText(this@MainActivity, ui("Pemadaman gagal. Data mungkin masih ada. Sila cuba lagi atau semak backup."), Toast.LENGTH_LONG).show()
                                        }
                                    }
                                }
                            }
                            .show()
                    }
                    .show()
            }
            .show()
    }

    private fun requirePatient(): Boolean {
        if (selectedPatientId <= 0L) {
            Toast.makeText(this, "Sila daftar atau pilih profil pesakit dahulu.", Toast.LENGTH_LONG).show()
            showPatients()
            return false
        }
        return true
    }

    private fun showEmergencyCard() {
        if (!requirePatient()) return
        base("Kad Kecemasan")
        lifecycleScope.launch {
            val p = db.dao().allPatientsInFamilySpace(activeFamilySpaceId).firstOrNull { it.id == selectedPatientId } ?: return@launch
            runOnUiThread {
                card("Nama: " + p.name + "\nJenis darah: " + p.bloodGroup.ifBlank { "Belum dinyatakan" } + " (isytihar pengguna; belum disahkan)\nWaris: " + p.emergencyContactName.ifBlank { "Belum diisi" } + "\nTelefon waris: " + p.emergencyContactPhone.ifBlank { "Belum diisi" })
                button("Kemaskini Maklumat Kecemasan") {
                    val n = EditText(this@MainActivity).apply { hint = "Nama waris"; setText(p.emergencyContactName) }
                    val t = EditText(this@MainActivity).apply { hint = "Telefon waris"; setText(p.emergencyContactPhone); inputType = android.text.InputType.TYPE_CLASS_PHONE }
                    val box = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(24,8,24,0); addView(n); addView(t) }
                    AlertDialog.Builder(this@MainActivity).setTitle("Maklumat waris").setView(box).setNegativeButton("Batal",null).setPositiveButton("Simpan") { _,_ ->
                        lifecycleScope.launch { db.dao().updatePatient(p.copy(emergencyContactName=n.text.toString().trim(), emergencyContactPhone=t.text.toString().trim())); runOnUiThread { showEmergencyCard() } }
                    }.show()
                }
            }
        }
        button("Kembali") { goBack() }
    }

    private fun showAllergies() {
        if (!requirePatient()) return
        base("Rekod Alahan")
        lifecycleScope.launch {
            val items = db.dao().allAllergies().filter { it.patientId == selectedPatientId }
            runOnUiThread {
                if (items.isEmpty()) card("Belum ada alahan direkodkan. Rekodkan alahan yang diketahui; jangan anggap kosong sebagai tiada alahan.")
                items.forEach { a -> card(a.allergen + "\nReaksi: " + a.reaction.ifBlank { "Tidak dinyatakan" } + "\nTahap: " + a.severity.ifBlank { "Tidak dinyatakan" } + "\n" + a.notes) }
                button("＋ Tambah Alahan") {
                    val es = listOf("Alahan (ubat/makanan/bahan)","Reaksi","Tahap (ringan/sederhana/teruk/tidak pasti)","Catatan").map { EditText(this@MainActivity).apply { hint=it } }
                    val box = LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL; setPadding(24,8,24,0); es.forEach { addView(it) } }
                    AlertDialog.Builder(this@MainActivity).setTitle("Tambah alahan").setView(box).setNegativeButton("Batal",null).setPositiveButton("Simpan") { _,_ ->
                        val v = es.map { it.text.toString().trim() }
                        if (v[0].isNotBlank()) lifecycleScope.launch { db.dao().addAllergy(AllergyRecord(patientId=selectedPatientId,allergen=v[0],reaction=v[1],severity=v[2],notes=v[3])); runOnUiThread { showAllergies() } }
                    }.show()
                }
            }
        }
        button("Kembali") { goBack() }
    }

    private fun showMedicalHistory() {
        if (!requirePatient()) return
        base("Sejarah Perubatan")
        lifecycleScope.launch {
            val items = db.dao().medicalHistory(selectedPatientId).first()
            runOnUiThread {
                if (items.isEmpty()) card("Belum ada sejarah perubatan direkodkan.")
                items.forEach { a -> card(a.condition + "\nTarikh: " + a.diagnosedAt.ifBlank { "Tidak dinyatakan" } + "\n" + a.notes) }
                button("＋ Tambah Sejarah") {
                    val es = listOf("Keadaan/penyakit","Tarikh diagnosis (pilihan)","Catatan").map { EditText(this@MainActivity).apply { hint=it } }
                    val box = LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL; setPadding(24,8,24,0); es.forEach { addView(it) } }
                    AlertDialog.Builder(this@MainActivity).setTitle("Tambah sejarah perubatan").setView(box).setNegativeButton("Batal",null).setPositiveButton("Simpan") { _,_ ->
                        val v = es.map { it.text.toString().trim() }
                        if (v[0].isNotBlank()) lifecycleScope.launch { db.dao().addMedicalHistory(MedicalHistoryRecord(patientId=selectedPatientId,condition=v[0],diagnosedAt=v[1],notes=v[2])); runOnUiThread { showMedicalHistory() } }
                    }.show()
                }
            }
        }
        button("Kembali") { goBack() }
    }

    private fun showVaccinations() {
        if (!requirePatient()) return
        base("Rekod Vaksinasi")
        lifecycleScope.launch {
            val items = db.dao().vaccinations(selectedPatientId).first()
            runOnUiThread {
                if (items.isEmpty()) card("Belum ada rekod vaksinasi.")
                items.forEach { a -> card(a.vaccineName + "\nTarikh: " + a.dateGiven + " · Dos: " + a.dose.ifBlank { "Tidak dinyatakan" } + "\nDos seterusnya: " + a.nextDue.ifBlank { "Tidak dinyatakan" } + "\n" + a.notes) }
                button("＋ Tambah Vaksin") {
                    val es = listOf("Nama vaksin","Tarikh diberi","Dos (pilihan)","Tarikh dos seterusnya (pilihan)","Catatan").map { EditText(this@MainActivity).apply { hint=it } }
                    val box = LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL; setPadding(24,8,24,0); es.forEach { addView(it) } }
                    AlertDialog.Builder(this@MainActivity).setTitle("Tambah vaksinasi").setView(box).setNegativeButton("Batal",null).setPositiveButton("Simpan") { _,_ ->
                        val v = es.map { it.text.toString().trim() }
                        if (v[0].isNotBlank() && v[1].isNotBlank()) lifecycleScope.launch { db.dao().addVaccination(VaccinationRecord(patientId=selectedPatientId,vaccineName=v[0],dateGiven=v[1],dose=v[2],nextDue=v[3],notes=v[4])); runOnUiThread { showVaccinations() } }
                    }.show()
                }
            }
        }
        button("Kembali") { goBack() }
    }

    private fun showMedicines() {
        if (!requirePatient()) return
        base("Senarai Ubat")

        val name = field("Nama ubat")
        val dose = field("Dos seperti pada label/preskripsi")
        var startDate = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        val dateLabel = TextView(this).apply {
            text = "Tarikh mula: " + java.text.SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(java.util.Date())
            textSize = 15f
            setTextColor(darkGreen)
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        body.addView(dateLabel, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        button("Pilih tarikh mula") {
            val cal = java.util.Calendar.getInstance()
            DatePickerDialog(this, { _, year, month, day ->
                startDate = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)
                dateLabel.text = "Tarikh mula: " + String.format(Locale.getDefault(), "%02d/%02d/%04d", day, month + 1, year)
            }, cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH), cal.get(java.util.Calendar.DAY_OF_MONTH)).show()
        }

        val selectedTimes = linkedSetOf<String>()
        val timeLabel = TextView(this).apply {
            text = "Waktu dipilih: Belum ditetapkan"
            textSize = 15f
            setTextColor(darkGreen)
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        body.addView(timeLabel, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        fun refreshTimes() {
            timeLabel.text = "Waktu dipilih: " + if (selectedTimes.isEmpty()) "Belum ditetapkan" else selectedTimes.sorted().joinToString(", ")
        }
        label("PILIH WAKTU PANTAS")
        val quickTimes = listOf("Pagi" to "08:00", "Tengah hari" to "12:00", "Petang" to "18:00", "Malam" to "21:00")
        quickTimes.chunked(2).forEach { group ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            group.forEach { (caption, value) ->
                val chip = TextView(this).apply {
                    text = "$caption\n$value"
                    gravity = Gravity.CENTER
                    textSize = 14f
                    setTextColor(darkGreen)
                    setPadding(dp(8), dp(12), dp(8), dp(12))
                    background = rounded(Color.WHITE, dp(12).toFloat())
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        if (value in selectedTimes) selectedTimes.remove(value) else if (selectedTimes.size < 8) selectedTimes.add(value)
                        refreshTimes()
                    }
                }
                row.addView(chip, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6); bottomMargin = dp(6) })
            }
            body.addView(row, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        }
        button("Pilih masa lain") {
            val now = java.util.Calendar.getInstance()
            TimePickerDialog(this, { _, hour, minute ->
                if (selectedTimes.size < 8) selectedTimes.add(String.format(Locale.US, "%02d:%02d", hour, minute))
                refreshTimes()
            }, now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE), true).show()
        }
        val instructions = field("Arahan makan (contoh: sebelum makan / selepas makan) dan catatan")

        button("Simpan ubat") {
            if (name.text.isBlank()) {
                name.error = "Masukkan nama ubat"
                return@button
            }
            if (selectedTimes.isEmpty()) {
                Toast.makeText(this, "Pilih sekurang-kurangnya satu waktu peringatan.", Toast.LENGTH_LONG).show()
                return@button
            }
            lifecycleScope.launch {
                val newMedicine = Medicine(
                    patientId = selectedPatientId,
                    name = name.text.toString().trim(),
                    dose = dose.text.toString().trim(),
                    time = selectedTimes.sorted().joinToString(","),
                    instructions = instructions.text.toString().trim(),
                    startDate = startDate
                )
                val newId = db.dao().addMedicine(newMedicine)
                ReminderScheduler.scheduleMedicine(this@MainActivity, newMedicine.copy(id = newId))
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "Ubat disimpan", Toast.LENGTH_SHORT).show()
                    showMedicines()
                }
            }
        }

        label("Ubat direkodkan")
        lifecycleScope.launch {
            val list = db.dao().medicines(selectedPatientId).first()
            runOnUiThread {
                if (list.isEmpty()) card("Belum ada ubat.")
                list.forEach { medicine ->
                    val shownDate = medicine.startDate.ifBlank { "Tarikh mula: tidak ditetapkan (rekod lama)" }
                    card("${medicine.name}\n${medicine.dose}\nTarikh mula: ${shownDate}\nWaktu: ${medicine.time}\n${medicine.instructions}")
                    button("Rekod pengambilan: ${medicine.name}") { showMedicineIntake(medicine) }
                    button("Edit ubat: ${medicine.name}") { editMedicineDialog(medicine) }
                    button("Nyahaktif ubat: ${medicine.name}") {
                        lifecycleScope.launch {
                            db.dao().archiveMedicine(medicine.id)
                            ReminderScheduler.cancelMedicine(this@MainActivity, medicine.id)
                            runOnUiThread { showMedicines() }
                        }
                    }
                }
            }
        }
        button("Kembali") { goBack() }
    }

    private fun showActivity() {
        base("Aktiviti & Langkah")
        card("Kiraan langkah menggunakan sensor telefon semasa paparan aktiviti dibuka. Aplikasi tidak menjejak aktiviti di latar belakang. Rekod harian boleh disemak melalui sejarah.")
        stepCounterView = TextView(this).apply {
            text = "Sedang menunggu sensor langkah…"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(darkGreen)
            setPadding(dp(16), dp(22), dp(16), dp(22))
            background = rounded(Color.WHITE, dp(16).toFloat())
        }
        body.addView(stepCounterView, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        if (android.os.Build.VERSION.SDK_INT >= 29 && ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED) {
            button("Benarkan akses aktiviti") { ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), 745) }
        } else { startStepTracking() }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        val todaySteps = getSharedPreferences("medi_reminder_steps", MODE_PRIVATE).getLong("steps_$today", 0L)
        card("📅  $today\\n📏  Anggaran jarak: %.2f km\\n🔥  Anggaran tenaga: %.0f kcal".format(Locale.getDefault(), todaySteps * 0.0007, todaySteps * 0.04))
        button("🏃  Jogging Tracker GPS") { showJoggingTracker() }
        button("📅  Sejarah Langkah Harian") { showStepHistory() }
        button("📍  Peta, Lokasi & Cuaca") { showActivityLocation() }
        button("Kembali") { stopStepTracking(); goBack() }
    }

    private fun showActivityLocation() {
        base("MYMEDI Maps & Aktiviti")
        card("Peta dipaparkan terus dalam MYMEDI. Lokasi hanya diminta apabila anda menekan butang. Peta dan cuaca dalam talian memerlukan internet.")
        val mapStatus = TextView(this).apply { text = "Tekan Dapatkan Lokasi untuk memaparkan kedudukan semasa."; textSize = 14f; setTextColor(muted); setPadding(dp(12), dp(12), dp(12), dp(12)) }
        body.addView(mapStatus, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        button("📍 Dapatkan lokasi semasa & buka peta") {
            val fineGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val coarseGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!fineGranted && !coarseGranted) ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 746)
            else { mapStatus.text = "Sedang mendapatkan lokasi telefon…"; displayActivityLocation() }
        }
        button("☀️ Semak cuaca di lokasi saya") {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!granted) ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 744)
            else {
                val manager = getSystemService(LOCATION_SERVICE) as LocationManager
                val last = runCatching { manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull() ?: runCatching { manager.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
                if (last != null) fetchWeather(last) else Toast.makeText(this, "Lokasi belum tersedia. Cuba dapatkan lokasi dahulu.", Toast.LENGTH_LONG).show()
            }
        }
        button("📅 Sejarah langkah & aktiviti") { showStepHistory() }
        button("Kembali") { goBack() }
    }

    private fun displayActivityLocation() {
        val manager = getSystemService(LOCATION_SERVICE) as LocationManager
        val location = runCatching { manager.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull() ?: runCatching { manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
        if (location != null) { renderActivityMap(location); return }
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) { runCatching { manager.removeUpdates(this) }; renderActivityMap(location) }
            @Deprecated("Deprecated by Android") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        val provider = when {
            runCatching { manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false) -> LocationManager.NETWORK_PROVIDER
            runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) -> LocationManager.GPS_PROVIDER
            else -> null
        }
        if (provider == null) { card("Perkhidmatan lokasi telefon dimatikan. Hidupkan Lokasi dan cuba semula."); return }
        try {
            manager.requestLocationUpdates(provider, 1000L, 0f, listener, Looper.getMainLooper())
            body.postDelayed({ runCatching { manager.removeUpdates(listener) } }, 15000L)
            card("Sedang mencari isyarat lokasi. Pastikan tetapan Lokasi telefon dihidupkan.")
        } catch (_: SecurityException) { card("Kebenaran lokasi diperlukan untuk memaparkan peta.") }
        catch (_: Exception) { card("Lokasi belum dapat diperoleh. Cuba lagi di kawasan yang mempunyai isyarat GPS.") }
    }

    private fun renderActivityMap(location: Location) {
        val stamp = SimpleDateFormat("dd MMM yyyy, HH:mm:ss", Locale.getDefault()).format(java.util.Date(location.time))
        val speed = if (location.hasSpeed()) String.format(Locale.getDefault(), "%.1f km/j", location.speed * 3.6f) else "Belum tersedia"
        val accuracy = if (location.hasAccuracy()) "${location.accuracy.toInt()} m" else "Tidak diketahui"
        card("Tarikh & masa: $stamp\nKoordinat: %.6f, %.6f\nKetepatan GPS: $accuracy\nKelajuan: $speed".format(Locale.US, location.latitude, location.longitude))
        val map = android.webkit.WebView(this).apply {
            layoutParams = LayoutParams(-1, dp(330))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            // Identify this Android app to OSM tile servers; retain the WebView's
            // normal browser tokens and add a stable application identifier.
            val baseUserAgent = settings.userAgentString.orEmpty()
            settings.userAgentString = "$baseUserAgent MYMEDIVIA/2.0 (Android app)"
            // Keep the WebView's normal HTTP cache behaviour for repeat map views.
            settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
            setBackgroundColor(Color.WHITE)
        }
        body.addView(map, LayoutParams(-1, dp(330)))
        val lat = location.latitude
        val lon = location.longitude
        val radius = if (location.hasAccuracy()) location.accuracy.toInt().coerceAtLeast(10) else 30
        val html = """
            <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
            <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
            <style>html,body,#map{height:100%;width:100%;margin:0;padding:0}#map-error{display:none;position:absolute;z-index:1000;top:8px;left:8px;right:8px;background:#fff3cd;color:#664d03;padding:8px;border-radius:8px;font:14px sans-serif}</style>
            <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script></head>
            <body><div id="map"></div><div id="map-error">Peta tidak dapat dimuat. Semak sambungan internet dan cuba segarkan peta.</div><script>
            var map=L.map('map').setView([$lat,$lon],16);
            var tiles=L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{
              maxZoom:19,
              attribution:'&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</a>'
            }).addTo(map);
            tiles.on('tileerror',function(){
              var note=document.getElementById('map-error');
              if(note){note.style.display='block';}
            });
            L.marker([$lat,$lon]).addTo(map).bindPopup('Lokasi semasa').openPopup();
            L.circle([$lat,$lon],{radius:$radius,color:'#168b91',fillOpacity:0.08}).addTo(map);
            </script></body></html>
        """.trimIndent()
        map.loadDataWithBaseURL("https://www.openstreetmap.org", html, "text/html", "UTF-8", null)
        label("AKTIVITI HARI INI")
        val prefs = getSharedPreferences("medi_reminder_steps", MODE_PRIVATE)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        val steps = prefs.getLong("steps_$today", 0L)
        card("Tarikh: $today\nLangkah: $steps\nAnggaran jarak: %.2f km\nAnggaran kalori: %.0f kcal".format(Locale.getDefault(), steps * 0.0007, steps * 0.04))
        button("Semak cuaca di lokasi ini") { fetchWeather(location) }
        button("Segarkan lokasi") { displayActivityLocation() }
    }
    private fun showStepHistory() {
        base("Sejarah Langkah")
        val prefs = getSharedPreferences("medi_reminder_steps", MODE_PRIVATE)
        val entries = prefs.all.entries.mapNotNull { entry ->
            if (entry.key.startsWith("steps_") && entry.value is Long) entry.key.removePrefix("steps_") to (entry.value as Long) else null
        }.sortedByDescending { it.first }
        if (entries.isEmpty()) card("Belum ada rekod langkah harian. Buka Aktiviti & Langkah dan benarkan sensor untuk mula merekod.")
        entries.take(60).forEach { (date, count) ->
            val distanceMeters = prefs.getLong("distance_m_$date", (count * 0.7).toLong())
            val caloriesKcal = prefs.getLong("calories_kcal_$date", (count * 0.04).toLong())
            card("📅  $date\\n👟  $count langkah\\n📏  Anggaran jarak: %.2f km\\n🔥  Anggaran tenaga: %d kcal".format(Locale.getDefault(), distanceMeters / 1000.0, caloriesKcal))
        }
        button("Kembali") { goBack() }
    }

    private fun showJoggingTracker() {
        base("Jogging Tracker")
        card("Aktifkan sesi sebelum mula jogging. Laluan GPS direkod dalam sesi yang boleh disemak semula. Benarkan lokasi tepat dan kekalkan notifikasi aktiviti semasa rakaman.")
        val status = TextView(this).apply {
            text = "Sedia untuk memulakan aktiviti"
            textSize = 16f
            setTextColor(darkGreen)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        body.addView(status, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        button("▶  Mulakan Jogging") {
            val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (!fine && !coarse) {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 746)
            } else startJoggingSession()
        }
        button("📚  Sejarah Jogging") { showJoggingHistory() }
        button("Kembali") { goBack() }
    }

    private fun startJoggingSession() {
        lifecycleScope.launch {
            val now = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(java.util.Date())
            val session = JoggingSession(familySpaceId = activeFamilySpaceId, startedAt = now, status = "IN_PROGRESS")
            val id = db.dao().addJoggingSession(session)
            runOnUiThread {
                val serviceIntent = Intent(this@MainActivity, JoggingTrackingService::class.java)
                    .putExtra(JoggingTrackingService.EXTRA_SESSION_ID, id)
                    .putExtra(JoggingTrackingService.EXTRA_FAMILY_SPACE_ID, activeFamilySpaceId)
                try {
                    if (android.os.Build.VERSION.SDK_INT >= 26) androidx.core.content.ContextCompat.startForegroundService(this@MainActivity, serviceIntent)
                    else startService(serviceIntent)
                    showActiveJogging(id)
                } catch (e: Exception) {
                    lifecycleScope.launch { db.dao().joggingSession(id, activeFamilySpaceId)?.let { db.dao().updateJoggingSession(it.copy(status = "INTERRUPTED")) } }
                    Toast.makeText(this@MainActivity, "Tidak dapat memulakan GPS tracker: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showActiveJogging(sessionId: Long) {
        base("Jogging Sedang Berjalan")
        card("GPS sedang merekod laluan. Rakaman diteruskan melalui notifikasi apabila anda bertukar aplikasi atau mematikan skrin. Ketepatan bergantung pada isyarat GPS.")
        val summary = TextView(this).apply {
            text = "Mengumpul lokasi GPS…"
            textSize = 18f
            setTextColor(darkGreen)
            setPadding(dp(14), dp(18), dp(14), dp(18))
        }
        body.addView(summary, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        lifecycleScope.launch {
            val session = db.dao().joggingSession(sessionId, activeFamilySpaceId)
            val points = db.dao().joggingTrackPoints(sessionId)
            runOnUiThread {
                if (session != null) summary.text = "Jarak: %.2f km\nTempoh: %d minit\nTitik GPS: %d\nKelajuan purata: %.1f km/j".format(Locale.getDefault(), session.distanceMeters / 1000.0, session.durationSeconds / 60, points.size, session.averageSpeedKmh)
            }
        }
        button("■  Tamatkan & Simpan Sesi") {
            lifecycleScope.launch {
                val session = db.dao().joggingSession(sessionId, activeFamilySpaceId)
                if (session != null) {
                    val ended = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(java.util.Date())
                    db.dao().updateJoggingSession(session.copy(endedAt = ended, status = "COMPLETED"))
                }
                stopService(Intent(this@MainActivity, JoggingTrackingService::class.java))
                runOnUiThread { showJoggingDetail(sessionId) }
            }
        }
        button("Segarkan statistik") { showActiveJogging(sessionId) }
    }

    private fun showJoggingHistory() {
        base("Sejarah Jogging")
        lifecycleScope.launch {
            val sessions = db.dao().joggingSessions(activeFamilySpaceId).first()
            runOnUiThread {
                if (sessions.isEmpty()) card("Belum ada sesi jogging. Tekan Mulakan Jogging untuk merekod laluan pertama.")
                sessions.forEach { session ->
                    val date = session.startedAt.replace('T', ' ')
                    button("🏃  $date · %.2f km · %d min".format(Locale.getDefault(), session.distanceMeters / 1000.0, session.durationSeconds / 60)) { showJoggingDetail(session.id) }
                }
                button("Kembali") { goBack() }
            }
        }
    }

    private fun showJoggingDetail(sessionId: Long) {
        base("Butiran Sesi Jogging")
        lifecycleScope.launch {
            val session = db.dao().joggingSession(sessionId, activeFamilySpaceId) ?: return@launch
            val points = db.dao().joggingTrackPoints(sessionId)
            runOnUiThread {
                card("Tarikh & masa mula: ${session.startedAt}\nTamat: ${session.endedAt.ifBlank { "Belum tamat" }}\nTempat: ${session.placeName.ifBlank { "Lokasi GPS" }}\nJarak: %.2f km\nTempoh: %d minit\nKelajuan purata: %.1f km/j\nKelajuan maksimum: %.1f km/j\nSuhu: ${session.temperatureC?.let { "%.1f°C".format(Locale.getDefault(), it) } ?: "Tiada data"}\nAnggaran kalori: %.0f kcal\nTitik laluan: %d".format(Locale.getDefault(), session.distanceMeters / 1000.0, session.durationSeconds / 60, session.averageSpeedKmh, session.maxSpeedKmh, session.caloriesKcalEstimate, points.size))
                if (points.isNotEmpty()) {
                    val coords = points.joinToString(",") { "[${it.latitude},${it.longitude}]" }
                    val html = "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'><link rel='stylesheet' href='https://unpkg.com/leaflet@1.9.4/dist/leaflet.css'><style>html,body,#map{height:100%;margin:0}</style><script src='https://unpkg.com/leaflet@1.9.4/dist/leaflet.js'></script></head><body><div id='map'></div><script>var p=[$coords];var m=L.map('map').fitBounds(p);L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'&copy; OpenStreetMap contributors'}).addTo(m);L.polyline(p,{color:'#168b70',weight:5}).addTo(m);L.marker(p[0]).addTo(m).bindPopup('Mula');L.marker(p[p.length-1]).addTo(m).bindPopup('Tamat');</script></body></html>"
                    val web = android.webkit.WebView(this@MainActivity).apply { settings.javaScriptEnabled = true; settings.domStorageEnabled = true; layoutParams = LayoutParams(-1, dp(300)) }
                    body.addView(web, LayoutParams(-1, dp(300)))
                    web.loadDataWithBaseURL("https://www.openstreetmap.org", html, "text/html", "UTF-8", null)
                }
                button("Kembali ke sejarah") { showJoggingHistory() }
            }
        }
    }

    private fun startStepTracking() {
        val manager = getSystemService(SENSOR_SERVICE) as SensorManager
        val sensor = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        if (sensor == null) { stepCounterView?.text = "Telefon ini tidak mempunyai sensor kiraan langkah."; return }
        stepTrackingActive = true
        manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    private fun stopStepTracking() {
        stepTrackingActive = false
        (getSystemService(SENSOR_SERVICE) as SensorManager).unregisterListener(this)
        stepCounterView = null
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (!stepTrackingActive || event?.sensor?.type != Sensor.TYPE_STEP_COUNTER) return
        val totalSinceBoot = event.values.firstOrNull()?.toLong() ?: return
        val prefs = getSharedPreferences("medi_reminder_steps", MODE_PRIVATE)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        var baseline = prefs.getLong("baseline_$today", -1L)
        if (baseline < 0 || totalSinceBoot < baseline) { baseline = totalSinceBoot; prefs.edit().putLong("baseline_$today", baseline).apply() }
        val dailySteps = (totalSinceBoot - baseline).coerceAtLeast(0)
        val estimatedDistanceMeters = (dailySteps * 0.7).toLong()
        val estimatedCaloriesKcal = (dailySteps * 0.04).toLong()
        prefs.edit()
            .putLong("steps_$today", dailySteps)
            .putLong("distance_m_$today", estimatedDistanceMeters)
            .putLong("calories_kcal_$today", estimatedCaloriesKcal)
            .apply()
        stepCounterView?.text = "👟  $dailySteps langkah hari ini"
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun showHealthTrends() {
        if (!requirePatient()) return
        base("Trend Kesihatan")
        card("Paparan ini hanya menunjukkan rekod yang dimasukkan. Ia bukan diagnosis dan tidak mengubah rawatan.")
        lifecycleScope.launch {
            val records = db.dao().records(selectedPatientId).first()
            runOnUiThread {
                if (records.isEmpty()) card("Belum ada rekod untuk membina trend.")
                records.groupBy { it.category }.toSortedMap().forEach { (category, values) ->
                    label(category)
                    values.sortedBy { it.recordedAt }.takeLast(12).forEach { record ->
                        card("${record.recordedAt}: ${record.value} ${record.unit}")
                    }
                    val numeric = values.mapNotNull { it.value.replace(',', '.').toDoubleOrNull() }
                    if (numeric.size >= 2) {
                        val change = numeric.last() - numeric.first()
                        card("Perubahan antara rekod terawal dan terkini: " + String.format(Locale.getDefault(), "%.2f", change) + " (unit ikut rekod).")
                    }
                }
            }
        }
        button("Kembali") { goBack() }
    }

    private fun showMedicineStock() {
        if (!requirePatient()) return
        base("Stok & Luput Ubat")
        lifecycleScope.launch {
            val medicines = db.dao().medicines(selectedPatientId).first()
            val batchesByMedicine = medicines.associate { medicine ->
                medicine.id to db.dao().stockBatches(medicine.id)
            }
            runOnUiThread {
                if (medicines.isEmpty()) card("Daftarkan ubat dahulu.")
                medicines.forEach { medicine ->
                    label(medicine.name)
                    button("Tambah rekod stok") {
                        val qty = EditText(this@MainActivity).apply { hint = "Kuantiti diterima"; inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL }
                        val unit = EditText(this@MainActivity).apply { hint = "Unit (contoh: tablet)" }
                        val batch = EditText(this@MainActivity).apply { hint = "Nombor kelompok (pilihan)" }
                        var expiry = ""
                        val expiryLabel = TextView(this@MainActivity).apply { text = "Tarikh luput: belum dipilih"; setPadding(8,12,8,12) }
                     val layout = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; addView(qty); addView(unit); addView(batch); addView(expiryLabel) }
                        val dialog = AlertDialog.Builder(this@MainActivity).setTitle("Stok ${medicine.name}").setView(layout)
                            .setNegativeButton("Batal", null).setPositiveButton("Simpan", null).create()
                        expiryLabel.setOnClickListener {
                            val cal = java.util.Calendar.getInstance()
                            DatePickerDialog(this@MainActivity, { _, y, m, d ->
                                expiry = String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d)
                                expiryLabel.text = "Tarikh luput: " + expiry
                            }, cal.get(1), cal.get(2), cal.get(5)).show()
                        }
                        dialog.setOnShowListener {
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                                val amount = qty.text.toString().toDoubleOrNull()
                                if (amount == null || amount <= 0 || unit.text.isBlank() || expiry.isBlank()) {
                                    Toast.makeText(this@MainActivity, "Isi kuantiti, unit dan tarikh luput.", Toast.LENGTH_LONG).show()
                                    return@setOnClickListener
                                }
                                lifecycleScope.launch {
                                    db.dao().addStockBatch(MedicineStockBatch(medicineId=medicine.id,batchNumber=batch.text.toString(),expiryDate=expiry,quantityRemaining=amount,unit=unit.text.toString(),receivedAt=SimpleDateFormat("yyyy-MM-dd",Locale.US).format(java.util.Date())))
                                    runOnUiThread { dialog.dismiss(); showMedicineStock() }
                                }
                            }
                        }
                        dialog.show()
                    }
                    val batches = batchesByMedicine[medicine.id].orEmpty()
                    if (batches.isEmpty()) card("Tiada rekod stok.")
                    batches.forEach { b ->
                        val warning = if (b.expiryDate < SimpleDateFormat("yyyy-MM-dd",Locale.US).format(java.util.Date())) " · SUDAH LUPUT" else ""
                        card("${b.quantityRemaining} ${b.unit} · Luput: ${b.expiryDate}${warning}\nKelompok: ${b.batchNumber}")
                    }
                }
            }
        }
        button("Kembali") { goBack() }
    }

    private fun showMedicineIntake(medicine: Medicine) {
        base("Pengambilan Ubat")
        card("${medicine.name}\nDos: ${medicine.dose}\nWaktu berjadual: ${medicine.time}")
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        val times = medicine.time.split(',', ';').map { it.trim() }.filter { it.matches(Regex("""(?:[01]\d|2[0-3]):[0-5]\d""")) }
        label("PILIH WAKTU YANG TELAH DIAMBIL")
        times.forEach { timeValue ->
            button("Saya telah mengambil ubat · $timeValue") {
                val key = "${medicine.id}_${today}_${timeValue}"
                lifecycleScope.launch {
                    val exists = db.dao().intakeLogs(medicine.id).any { it.occurrenceKey == key }
                    if (exists) {
                        runOnUiThread { Toast.makeText(this@MainActivity, "Pengambilan waktu ini telah direkodkan.", Toast.LENGTH_LONG).show() }
                    } else {
                        val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date())
                        db.dao().addIntakeLog(MedicationIntakeLog(
                            medicineId=medicine.id, occurrenceKey=key,
                            scheduledAt="$today $timeValue", confirmedAt=now,
                            status="CONFIRMED", quantity=1.0
                        ))
                        runOnUiThread { Toast.makeText(this@MainActivity, "Pengambilan direkodkan.", Toast.LENGTH_SHORT).show(); showMedicineIntake(medicine) }
                    }
                }
            }
        }
        label("SEJARAH PENGAMBILAN")
        lifecycleScope.launch {
            val logs = db.dao().intakeLogs(medicine.id)
            runOnUiThread {
                if (logs.isEmpty()) card("Belum ada pengambilan disahkan.")
                logs.forEach { log -> card("${log.scheduledAt}\nStatus: ${log.status}\nDirekod pada: ${log.confirmedAt}") }
            }
        }
        button("Kembali ke Senarai Ubat") { showMedicines() }
    }

    private fun showAppointments() {
        if (!requirePatient()) return

        base("Temu Janji")

        val title = field("Tujuan / klinik")
        val date = field("Tarikh (YYYY-MM-DD)")
        val time = field("Masa (HH:MM)")
        val location = field("Lokasi")
        val notes = field("Catatan")

        button("Simpan temu janji") {
            if (title.text.isBlank() || date.text.isBlank()) {
                title.error = "Isi tujuan dan tarikh"
                return@button
            }

            lifecycleScope.launch {
                val newAppointment = Appointment(
                        patientId = selectedPatientId,
                        title = title.text.toString(),
                        date = date.text.toString(),
                        time = time.text.toString(),
                        location = location.text.toString(),
                        notes = notes.text.toString()
                    )
                val newId = db.dao().addAppointment(newAppointment)
                ReminderScheduler.scheduleAppointment(this@MainActivity, newAppointment.copy(id = newId))

                runOnUiThread { showAppointments() }
            }
        }

        label("Temu janji direkodkan")

        lifecycleScope.launch {
            val list = db.dao().appointments(selectedPatientId).first()

            runOnUiThread {
                if (list.isEmpty()) card("Belum ada temu janji.")

                list.forEach { appointment ->
                    card(
                        "${appointment.title}\n" +
                        "${appointment.date} ${appointment.time}\n" +
                        "${appointment.location}\n" +
                        appointment.notes
                    )
                    button("Tambah ke Kalendar Telefon") { addAppointmentToCalendar(appointment) }
                    button("Edit temu janji") { editAppointmentDialog(appointment) }
                    button("Padam temu janji") { AlertDialog.Builder(this@MainActivity).setTitle("Padam temu janji?").setNegativeButton("Batal", null).setPositiveButton("Padam") { _, _ -> lifecycleScope.launch { db.dao().deleteAppointment(appointment); ReminderScheduler.cancelAppointment(this@MainActivity, appointment.id); runOnUiThread { showAppointments() } } }.show() }
                }
            }
        }

        button("Kembali") { goBack() }
    }

    private fun showRecords() {
        if (!requirePatient()) return

        base("Rekod Kesihatan")
        label("PILIH KATEGORI REKOD")

        var selectedCategory = ""
        val categories = listOf(
            "Gula darah", "Tekanan darah",
            "Kolesterol", "Asid urik", "Berat badan",
            "Tinggi", "Suhu badan", "Oksigen darah (SpO₂)",
            "Kadar pernafasan", "HbA1c", "Fungsi buah pinggang",
            "Fungsi hati", "Hemoglobin (Hb)", "Lain-lain"
        )
        val categoryRows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val categoryButtons = mutableMapOf<String, TextView>()
        lateinit var otherCategory: EditText

        fun refreshCategoryButtons() {
            categoryButtons.forEach { (name, chip) ->
                val selected = name == selectedCategory
                chip.setTextColor(if (selected) Color.WHITE else darkGreen)
                chip.background = GradientDrawable().apply {
                    setColor(if (selected) Color.rgb(15, 118, 130) else Color.WHITE)
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), if (selected) Color.rgb(15, 118, 130) else Color.rgb(207, 226, 233))
                }
            }
        }

        categories.chunked(2).forEach { rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(8))
            }
            rowItems.forEach { categoryName ->
                val chip = TextView(this).apply {
                    text = categoryName
                    textSize = 14f
                    typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(10), dp(14), dp(10), dp(14))
                    minHeight = dp(50)
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        selectedCategory = categoryName
                        otherCategory.visibility = if (categoryName == "Lain-lain") View.VISIBLE else View.GONE
                        refreshCategoryButtons()
                    }
                }
                categoryButtons[categoryName] = chip
                row.addView(chip, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(7)
                })
            }
            if (rowItems.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, dp(50), 1f))
            categoryRows.addView(row, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        }
        body.addView(categoryRows)
        otherCategory = field("Nyatakan kategori lain").apply { visibility = View.GONE }
        refreshCategoryButtons()

        val value = field("Bacaan")
        val unit = field("Unit")
        val pulseValue = field("Nadi (bpm) — diisi bersama tekanan darah").apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            visibility = View.GONE
        }
        val date = field("Tarikh dan masa")
        val notes = field("Catatan")
        val updatePulseVisibility = {
            pulseValue.visibility = if (selectedCategory == "Tekanan darah") View.VISIBLE else View.GONE
            if (selectedCategory == "Tekanan darah") value.hint = "Bacaan tekanan darah (contoh: 120/80)"
            else value.hint = "Bacaan"
        }
        categoryButtons.values.forEach { chip ->
            chip.setOnClickListener {
                selectedCategory = chip.text.toString()
                otherCategory.visibility = if (selectedCategory == "Lain-lain") View.VISIBLE else View.GONE
                updatePulseVisibility()
                refreshCategoryButtons()
            }
        }

        button("Simpan rekod") {
            val categoryToSave = if (selectedCategory == "Lain-lain") otherCategory.text.toString().trim() else selectedCategory
            if (categoryToSave.isBlank() || value.text.isBlank()) {
                if (selectedCategory.isBlank()) Toast.makeText(this, "Pilih kategori rekod dahulu.", Toast.LENGTH_SHORT).show()
                if (value.text.isBlank()) value.error = "Masukkan bacaan"
                return@button
            }
            if (categoryToSave == "Tekanan darah" && pulseValue.text.isBlank()) {
                pulseValue.error = "Masukkan bacaan nadi bersama tekanan darah"
                return@button
            }

            lifecycleScope.launch {
                val recordedAt = date.text.toString().ifBlank {
                    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(java.util.Date())
                }
                db.dao().addRecord(
                    HealthRecord(
                        patientId = selectedPatientId,
                        category = categoryToSave,
                        value = value.text.toString().trim(),
                        unit = unit.text.toString().trim(),
                        recordedAt = recordedAt,
                        notes = notes.text.toString().trim()
                    )
                )
                if (categoryToSave == "Tekanan darah") {
                    db.dao().addRecord(
                        HealthRecord(
                            patientId = selectedPatientId,
                            category = "Nadi",
                            value = pulseValue.text.toString().trim(),
                            unit = "bpm",
                            recordedAt = recordedAt,
                            notes = "Direkodkan bersama bacaan tekanan darah."
                        )
                    )
                }
                runOnUiThread { showRecords() }
            }
        }

        label("Sejarah rekod")
        lifecycleScope.launch {
            val list = db.dao().records(selectedPatientId).first()
            runOnUiThread {
                if (list.isEmpty()) card("Belum ada rekod kesihatan.")
                list.forEach { record ->
                    card(
                        "${record.category}: ${record.value} ${record.unit}\n" +
                        "${record.recordedAt}\n" + record.notes
                    )
                    button("Edit rekod") { editRecordDialog(record) }
                    button("Padam rekod") {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Padam rekod?")
                            .setNegativeButton("Batal", null)
                            .setPositiveButton("Padam") { _, _ ->
                                lifecycleScope.launch {
                                    db.dao().deleteRecord(record)
                                    runOnUiThread { showRecords() }
                                }
                            }.show()
                    }
                }
            }
        }
        button("Kembali") { goBack() }
    }

    private fun showHealthReport() {
        if (!requirePatient()) return
        val uid = activeAccountUid ?: return
        lifecycleScope.launch {
            val patients = db.dao().patientsInFamilySpace(activeFamilySpaceId).first()
            val patient = patients.firstOrNull { it.id == selectedPatientId }
            val records = db.dao().records(selectedPatientId).first()
            val categories = records.map { it.category }.distinct().sorted()
            runOnUiThread {
                if (records.isEmpty()) {
                    base("Laporan Kesihatan")
                    card("Belum ada rekod untuk pesakit ini.")
                    button("Kembali") { goBack() }
                    return@runOnUiThread
                }
                val choices = listOf("Semua bacaan") + categories
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Pilih laporan yang hendak dilihat")
                    .setItems(choices.toTypedArray()) { _, which ->
                        val selected = choices[which]
                        renderHealthReport(patient, records, if (selected == "Semua bacaan") null else selected)
                    }
                    .setNegativeButton("Batal") { _, _ -> showHome() }
                    .show()
            }
        }
    }

    private fun renderHealthReport(patient: Patient?, records: List<HealthRecord>, selectedCategory: String?) {
        base("Laporan Kesihatan")
        val filtered = records.filter { selectedCategory == null || it.category.equals(selectedCategory, ignoreCase = true) }
            .sortedByDescending { it.recordedAt }
        val reportTitle = selectedCategory ?: "Semua bacaan"
        card("Jenis laporan: $reportTitle\nPesakit: ${patient?.name ?: "Tidak diketahui"}\nKlinik: ${patient?.clinic?.ifBlank { "Tidak dinyatakan" } ?: "Tidak dinyatakan"}\nJumlah rekod: ${filtered.size}")
        label("SEJARAH BACAAN")
        filtered.forEach { record ->
            card("${record.category}: ${record.value} ${record.unit}\n${record.recordedAt}" +
                if (record.notes.isBlank()) "" else "\n${record.notes}")
        }
        val reportText = buildString {
            appendLine("SMART MEDICAL REMINDER — LAPORAN KESIHATAN")
            appendLine("Jenis laporan: $reportTitle")
            appendLine("Pesakit: ${patient?.name ?: "Tidak diketahui"}")
            appendLine("Klinik: ${patient?.clinic ?: "Tidak dinyatakan"}")
            appendLine("Jumlah rekod: ${filtered.size}")
            appendLine()
            filtered.forEach { appendLine("${it.recordedAt} — ${it.category}: ${it.value} ${it.unit} ${it.notes}") }
            appendLine()
            appendLine("Nota: Ringkasan rekod sahaja; bukan diagnosis atau pengganti nasihat profesional kesihatan.")
        }
        button("Tukar pilihan laporan") { showHealthReport() }
        button("Kongsi laporan ini") {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Laporan $reportTitle — ${patient?.name ?: "Pesakit"}")
                putExtra(Intent.EXTRA_TEXT, reportText)
            }
            startActivity(Intent.createChooser(intent, "Kongsi laporan kesihatan"))
        }
        button("Cetak / Simpan PDF bacaan ini") {
            pendingReportText = reportText
            val safeName = reportTitle.replace(Regex("[^A-Za-z0-9_-]"), "-")
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/pdf"
                putExtra(Intent.EXTRA_TITLE, "Laporan-$safeName.pdf")
            }
            startActivityForResult(intent, CREATE_REPORT_PDF)
        }
        button("Kembali") { goBack() }
    }

    private fun addAppointmentToCalendar(item: Appointment) {
        val start = try {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }
                .parse("${item.date} ${item.time}")?.time
        } catch (_: Exception) { null }
        if (start == null) {
            Toast.makeText(this, "Sila semak tarikh dan masa temu janji.", Toast.LENGTH_LONG).show()
            return
        }
        val intent = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI).apply {
            putExtra(CalendarContract.Events.TITLE, item.title)
            putExtra(CalendarContract.Events.EVENT_LOCATION, item.location)
            putExtra(CalendarContract.Events.DESCRIPTION, item.notes)
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 60 * 60 * 1000L)
        }
        try { startActivity(intent) }
        catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(this, "Aplikasi kalendar tidak ditemui pada telefon.", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveReportPdf(uri: Uri, report: String) {
        val document = PdfDocument()
        val paint = Paint().apply { color = Color.BLACK; textSize = 11f; isAntiAlias = true }
        val pageWidth = 595
        val pageHeight = 842
        val left = 40f
        val maxWidth = pageWidth - 80f
        val lineHeight = 17f
        val lines = mutableListOf<String>()
        report.lines().forEach { paragraph ->
            if (paragraph.isBlank()) { lines.add(""); return@forEach }
            var current = ""
            paragraph.split(Regex("\\s+")).forEach { word ->
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (paint.measureText(candidate) > maxWidth && current.isNotEmpty()) {
                    lines.add(current)
                    current = word
                } else current = candidate
            }
            if (current.isNotEmpty()) lines.add(current)
        }
        var pageNumber = 1
        var page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
        var y = 52f
        lines.forEach { line ->
            if (y > pageHeight - 48f) {
                document.finishPage(page)
                pageNumber++
                page = document.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                y = 52f
            }
            page.canvas.drawText(line, left, y, paint)
            y += lineHeight
        }
        document.finishPage(page)
        try {
            contentResolver.openOutputStream(uri)?.use { document.writeTo(it) }
                ?: error("Tidak dapat membuka lokasi simpanan.")
        } finally { document.close() }
    }

    private fun backupInfo() {
        base("Backup & Pulihkan Data")
        card("Backup merangkumi profil, ubat, jadual, temu janji, rekod kesihatan, stok, log pengambilan, dokumen kesihatan dan audit. Fail boleh dipindahkan ke telefon lain dan dipulihkan tanpa kata laluan. Pemulihan menggabungkan rekod sedia ada dan tidak memadam data pada telefon ini.")
        card("AMARAN PRIVASI: Fail backup tanpa kata laluan tidak disulitkan. Sesiapa yang memiliki fail itu mungkin boleh membaca maklumat kesihatan di dalamnya. Simpan di lokasi peribadi dan jangan kongsi melalui saluran awam.")
        button("Eksport / Simpan Backup") {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "mymedivia-backup.json")
            }
            startActivityForResult(intent, CREATE_BACKUP)
        }
        button("Pulihkan daripada Backup") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivityForResult(intent, RESTORE_BACKUP)
        }
        button("Kembali") { goBack() }
    }

    @Deprecated("Use of Activity Result API can be added in a later UI refactor")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 8112) {
            val captured = pendingCameraFile
            pendingCameraFile = null
            if (resultCode == RESULT_OK && captured != null && captured.exists() && captured.length() > 0L) {
                val capturedUri = FileProvider.getUriForFile(this, "$packageName.fileprovider", captured)
                processHealthDocument(capturedUri)
            } else {
                captured?.delete()
                if (resultCode == RESULT_OK) Toast.makeText(this, "Gambar kamera tidak berjaya disimpan.", Toast.LENGTH_LONG).show()
            }
            return
        }
        if (resultCode != RESULT_OK) return
        val uri: Uri? = data?.data
        val safeUri = uri ?: return
        if (requestCode == 8111) { processHealthDocument(safeUri); return }
        if (requestCode == CREATE_REPORT_PDF) {
            try {
                saveReportPdf(safeUri, pendingReportText)
                Toast.makeText(this, "Laporan PDF berjaya disimpan.", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Gagal menyimpan PDF: ${e.message}", Toast.LENGTH_LONG).show()
            }
            return
        }
        lifecycleScope.launch {
            try {
                if (requestCode == CREATE_BACKUP) {
                    BackupRestore.export(this@MainActivity, safeUri, db)
                    runOnUiThread { Toast.makeText(this@MainActivity, "Backup tanpa kata laluan berjaya disimpan. Simpan fail dengan selamat.", Toast.LENGTH_LONG).show() }
                } else if (requestCode == RESTORE_BACKUP) {
                    BackupRestore.restore(this@MainActivity, safeUri, db)
                    db.dao().allMedicines().forEach { ReminderScheduler.scheduleMedicine(this@MainActivity, it) }
                    db.dao().allAppointments().forEach { ReminderScheduler.scheduleAppointment(this@MainActivity, it) }
                    runOnUiThread { Toast.makeText(this@MainActivity, "Data backup berjaya digabungkan. Data sedia ada tidak dipadam.", Toast.LENGTH_LONG).show() }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this@MainActivity, "Gagal: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }


    // AI only prepares a draft. The user must confirm each item before it is saved.
    private fun aiMedicationDraft() {
        if (!requirePatient()) return
        base("Draf Senarai Ubat")
        card("Tampal teks dalam apa-apa susunan, termasuk jadual berpalang (|), senarai atau nota bercampur. Sistem akan cuba mengasingkan setiap ubat dan memadankan nama, dos/kekerapan, waktu makan serta kegunaan. Semak setiap ruangan dengan label atau preskripsi. Sistem tidak mengesahkan kesesuaian dos.")
        val sourceField = field("Tampal semua maklumat ubat di sini — susunan bebas")
        sourceField.minLines = 8
        button("Susun ubat satu per satu") {
            val source = sourceField.text.toString().trim()
            if (source.isBlank()) {
                sourceField.error = "Tampal maklumat ubat dahulu"
                return@button
            }
            data class Draft(val name: String, val dose: String = "", val meal: String = "", val use: String = "", val reminderTime: String = "", val note: String = "")
            val drafts = mutableListOf<Draft>()
            val rawLines = source.lines().map { it.trim() }.filter { it.isNotBlank() }
            val tableLines = rawLines.filter { it.contains("|") }
            val headerLine = tableLines.firstOrNull { line ->
                val h = line.lowercase()
                h.contains("nama") && (h.contains("ubat") || h.contains("medicine"))
            }
            if (headerLine != null) {
                fun cells(line: String) = line.trim().trim('|').split("|").map { it.trim().removeSurrounding("**") }
                val headers = cells(headerLine).map { it.lowercase() }
                fun column(vararg keys: String): Int = headers.indexOfFirst { h -> keys.any { h.contains(it) } }
                val nameCol = column("nama", "medicine")
                val doseCol = column("dos", "dose", "kekerapan", "frequency")
                val mealCol = column("waktu makan", "masa makan", "meal", "pengambilan")
                val useCol = column("kegunaan", "indikasi", "tujuan", "use")
                tableLines.dropWhile { it != headerLine }.drop(1).forEach { line ->
                    if (line.matches(Regex("""[\s|:\-]+"""))) return@forEach
                    val values = cells(line)
                    fun value(index: Int) = if (index >= 0 && index < values.size) values[index].trim() else ""
                    val medName = value(nameCol)
                    if (medName.isNotBlank() && !medName.startsWith("---")) drafts.add(Draft(medName, value(doseCol), value(mealCol), value(useCol)))
                }
            }
            if (drafts.isEmpty()) {
                var name = ""
                var dose = ""
                var meal = ""
                var use = ""
                var reminderTime = ""
                var note = ""
                fun flush() {
                    if (name.isNotBlank()) drafts.add(Draft(name, dose, meal, use, reminderTime, note))
                    name = ""; dose = ""; meal = ""; use = ""; reminderTime = ""; note = ""
                }
                val medicineHint = Regex("""(?i).*\b\d+(?:\.\d+)?\s*(?:mg|mcg|g|ml|iu)\b.*""")
                for (raw in rawLines) {
                    val line = raw.removePrefix("-").removePrefix("•").trim()
                    val lower = line.lowercase()
                    fun after(vararg keys: String): String? {
                        val key = keys.firstOrNull { lower.startsWith(it) } ?: return null
                        return line.substring(key.length).trim().trimStart(':', '-', ' ')
                    }
                    val n = after("nama ubat", "nama", "ubat")
                    val d = after("dos & kekerapan", "dos dan kekerapan", "dos", "dose", "kekerapan", "frekuensi", "frequency")
                    val m = after("waktu makan", "masa makan", "meal timing", "pengambilan")
                    val u = after("kegunaan", "indikasi", "tujuan", "use")
                    val t = after("waktu peringatan", "masa peringatan", "reminder time")
                    val nt = after("arahan", "catatan", "nota", "instructions")
                    when {
                        n != null -> { flush(); name = n }
                        d != null -> dose = d
                        m != null -> meal = m
                        u != null -> use = u
                        t != null -> reminderTime = t
                        nt != null -> note = nt
                        line.contains("|") || line.matches(Regex("""[\s|:\-]+""")) -> Unit
                        name.isBlank() -> name = line
                        medicineHint.matches(line) -> { flush(); name = line }
                        else -> note = listOf(note, line).filter { it.isNotBlank() }.joinToString(" ")
                    }
                }
                flush()
            }
            if (drafts.isEmpty()) {
                card("Tiada ubat dapat diasingkan. Cuba tampal jadual dengan tajuk Nama Ubat, Dos & Kekerapan, Waktu Makan dan Kegunaan.")
                return@button
            }
            label("SEMAK SETIAP UBAT SEBELUM SIMPAN")
            drafts.forEachIndexed { index, draft ->
                card("UBAT ${index + 1} DARIPADA ${drafts.size}")
                val nameEdit = field("Nama ubat").apply { setText(draft.name) }
                val doseEdit = field("Dos & kekerapan seperti sumber").apply { setText(draft.dose) }
                val mealEdit = field("Waktu makan (contoh: selepas makan)").apply { setText(draft.meal) }
                val useEdit = field("Kegunaan seperti dinyatakan").apply { setText(draft.use) }
                val reminderEdit = field("Waktu peringatan tepat HH:MM (pilihan; bukan waktu makan)").apply { setText(draft.reminderTime) }
                val noteEdit = field("Catatan tambahan").apply { setText(draft.note) }
                button("Sahkan & simpan ubat ${index + 1}") {
                    val medName = nameEdit.text.toString().trim()
                    if (medName.isBlank()) {
                        nameEdit.error = "Nama ubat diperlukan"
                        return@button
                    }
                    val clock = reminderEdit.text.toString().trim()
                    if (clock.isNotBlank() && !clock.matches(Regex("""(?:[01]\d|2[0-3]):[0-5]\d"""))) {
                        reminderEdit.error = "Gunakan format HH:MM atau kosongkan"
                        return@button
                    }
                    val instructionParts = listOf(
                        if (mealEdit.text.isNotBlank()) "Waktu makan: \${mealEdit.text.toString().trim()}" else "",
                        if (useEdit.text.isNotBlank()) "Kegunaan: \${useEdit.text.toString().trim()}" else "",
                        noteEdit.text.toString().trim()
                    ).filter { it.isNotBlank() }
                    val confirmedMedicine = Medicine(
                        patientId = selectedPatientId,
                        name = medName,
                        dose = doseEdit.text.toString().trim(),
                        time = clock,
                        instructions = instructionParts.joinToString("\n")
                    )
                    lifecycleScope.launch {
                        val newId = db.dao().addMedicine(confirmedMedicine)
                        if (clock.isNotBlank()) ReminderScheduler.scheduleMedicine(this@MainActivity, confirmedMedicine.copy(id = newId))
                        runOnUiThread {
                            Toast.makeText(this@MainActivity, "Ubat ${index + 1} disimpan. Semak rekod ubat.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            card("Waktu makan seperti 'sebelum makan' atau 'selepas makan' disimpan sebagai arahan, bukan dianggap waktu jam. Peringatan hanya dijadualkan jika anda mengisi waktu tepat HH:MM secara berasingan. Semak semua butiran berdasarkan label/preskripsi.")
        }
        button("Kembali ke Utama") { showHome() }
    }

    

    

    private fun editPatientDialog(item: Patient) {
        val fields = listOf("Nama pesakit" to item.name, "Nombor telefon" to item.phone, "Klinik" to item.clinic, "Catatan" to item.notes, "Jenis darah (pilihan)" to item.bloodGroup)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val inputs = fields.map { (hint, value) ->
            EditText(this).apply { this.hint = ui(hint); setText(value); textSize = 16f; layout.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 }) }
        }
        AlertDialog.Builder(this).setTitle("Edit profil pesakit").setView(layout)
            .setNegativeButton("Batal", null).setPositiveButton("Simpan") { _, _ ->
                val v = inputs.map { it.text.toString().trim() }
                if (v[0].isNotBlank()) lifecycleScope.launch {
                    db.dao().updatePatient(item.copy(name=v[0], phone=v[1], clinic=v[2], notes=v[3], bloodGroup=v.getOrElse(4) { "" }.takeUnless { it == "Tidak dinyatakan" } ?: ""))
                    runOnUiThread { showPatients() }
                }
            }.show()
    }



    private fun editFields(title: String, fields: List<Pair<String, String>>, save: (List<String>) -> Unit) {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val inputs = fields.map { (hint, value) ->
            EditText(this).apply { this.hint = hint; setText(value); textSize = 16f; layout.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 }) }
        }
        AlertDialog.Builder(this).setTitle(ui(title)).setView(layout)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan") { _, _ -> save(inputs.map { it.text.toString().trim() }) }.show()
    }

    private fun editMedicineDialog(item: Medicine) = editFields("Edit ubat", listOf(
        "Nama ubat" to item.name, "Dos pada label/preskripsi" to item.dose,
        "Waktu peringatan (HH:MM; berbilang waktu dipisahkan koma)" to item.time, "Tarikh mula (YYYY-MM-DD)" to item.startDate, "Arahan/catatan" to item.instructions
    )) { v ->
        val reminderTimes = v[2].split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (reminderTimes.size > 8 || reminderTimes.any { !it.matches(Regex("""(?:[01]\d|2[0-3]):[0-5]\d""")) }) {
            Toast.makeText(this, "Gunakan format HH:MM yang sah, maksimum 8 waktu.", Toast.LENGTH_LONG).show()
            return@editFields
        }
        if (v[0].isNotBlank()) lifecycleScope.launch {
            val updated = item.copy(name=v[0], dose=v[1], time=v[2], startDate=v[3], instructions=v[4])
            db.dao().updateMedicine(updated)
            ReminderScheduler.cancelMedicine(this@MainActivity, item.id)
            ReminderScheduler.scheduleMedicine(this@MainActivity, updated)
            runOnUiThread { showMedicines() }
        }
    }

    private fun editAppointmentDialog(item: Appointment) = editFields("Edit temu janji", listOf(
        "Tujuan/klinik" to item.title, "Tarikh YYYY-MM-DD" to item.date,
        "Masa HH:MM" to item.time, "Lokasi" to item.location, "Catatan" to item.notes
    )) { v ->
        if (v[0].isNotBlank() && v[1].isNotBlank()) lifecycleScope.launch {
            val updated = item.copy(title=v[0], date=v[1], time=v[2], location=v[3], notes=v[4])
            db.dao().updateAppointment(updated)
            ReminderScheduler.cancelAppointment(this@MainActivity, item.id)
            ReminderScheduler.scheduleAppointment(this@MainActivity, updated)
            runOnUiThread { showAppointments() }
        }
    }

    private fun editRecordDialog(item: HealthRecord) = editFields("Edit rekod kesihatan", listOf(
        "Kategori" to item.category, "Bacaan" to item.value, "Unit" to item.unit,
        "Tarikh dan masa" to item.recordedAt, "Catatan" to item.notes
    )) { v ->
        if (v[0].isNotBlank() && v[1].isNotBlank()) lifecycleScope.launch {
            db.dao().updateRecord(item.copy(category=v[0], value=v[1], unit=v[2], recordedAt=v[3], notes=v[4]))
            runOnUiThread { showRecords() }
        }
    }


    override fun onDestroy() {
        previewTts?.stop()
        previewTts?.shutdown()
        previewTts = null
        super.onDestroy()
    }
}
