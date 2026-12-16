
package com.medireminder.app

import android.os.Bundle
import android.content.Intent
import android.app.AlertDialog
import android.net.Uri
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.view.WindowCompat
import com.medireminder.app.reminders.ReminderScheduler
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.Paint
import android.provider.CalendarContract
import java.text.SimpleDateFormat
import java.util.Locale
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout.LayoutParams
import android.view.Gravity
import android.widget.*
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
import java.util.concurrent.Executor

class MainActivity : FragmentActivity() {

    private lateinit var db: AppDatabase
    private lateinit var body: LinearLayout
    private var selectedPatientId: Long = 0
    private var currentPageTitle: String = "Utama"
    private val CREATE_BACKUP = 8101
    private val RESTORE_BACKUP = 8102
    private val CREATE_REPORT_PDF = 8103
    private val WIFI_SEND_PICK = 8104
    private val WIFI_RECEIVE_SAVE = 8105
    private var pendingWifiHost = ""
    private var pendingWifiPort = 0
    private var pendingWifiCode = ""
    private var wifiTransferSession: LocalWifiBackupTransfer.Session? = null
    private val CALENDAR_PERMISSION_REQUEST = 704
    private var pendingReportText: String = ""
    private var pendingBackupPassword: CharArray? = null
    private var unlockPromptShowing = false
    private var appUnlocked = false
    private val securityPrefs by lazy { getSharedPreferences("medi_reminder", MODE_PRIVATE) }
    

    private val green = Color.rgb(0, 159, 164)
    private val darkGreen = Color.rgb(13, 35, 73)
    private val ink = Color.rgb(20, 39, 76)
    private val muted = Color.rgb(103, 122, 145)
    private val canvas = Color.rgb(242, 247, 252)
    private val accent = Color.rgb(220, 246, 245)

    override fun onDestroy() {
        wifiTransferSession?.close()
        wifiTransferSession = null
        super.onDestroy()
    }

    private fun rounded(color: Int, radius: Float = 18f): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius; setStroke(1, Color.rgb(213, 229, 233)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep app content below Android status bar; prevent title overlapping system clock/icons.
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = Color.rgb(13, 35, 73)
        window.navigationBarColor = Color.rgb(13, 35, 73)
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            window.decorView.systemUiVisibility = 0
        }

        db = Room.databaseBuilder(
            applicationContext,
            AppDatabase::class.java,
            "medi-reminder-v2.db"
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build()


        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (currentPageTitle) {
                    "Profil Pesakit", "Tetapan", "Settings" -> showHome()
                    "Senarai Ubat", "Temu Janji", "Rekod Kesihatan", "Laporan Kesihatan", "Backup & Pulihkan Data", "Draf Senarai Ubat" -> showHome()
                    "Butiran Profil Pesakit" -> showPatients()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })
        selectedPatientId = getSharedPreferences("medi_reminder", MODE_PRIVATE).getLong("selected_patient_id", 0L)
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 701)
        }
        lifecycleScope.launch {
            db.dao().allMedicines().forEach { ReminderScheduler.scheduleMedicine(this@MainActivity, it) }
            db.dao().allAppointments().forEach { ReminderScheduler.scheduleAppointment(this@MainActivity, it) }
            val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
            val allProfiles = db.dao().allPatients()
            val recoveredUid = prefs.getString("owner_uid_lock", null)?.takeIf { it.isNotBlank() }
                ?: allProfiles.firstOrNull()?.ownerUid?.takeIf { it.isNotBlank() }
                ?: prefs.getString("local_device_owner_uid", null)?.takeIf { it.isNotBlank() }
            if (recoveredUid != null) {
                prefs.edit().putString("owner_uid_lock", recoveredUid)
                    .putString("local_device_owner_uid", recoveredUid).apply()
                if (allProfiles.any { it.ownerUid.isBlank() }) db.dao().claimUnownedPatients(recoveredUid)
                activeAccountUid = recoveredUid
                activeAccountName = allProfiles.firstOrNull { it.ownerUid == recoveredUid }?.name ?: "Profil keluarga"
                val active = ensureOfflineProfile(recoveredUid, activeAccountName)
                if (active == null) showFirstRunRegistration() else showHome()
            } else if (allProfiles.isEmpty()) {
                showFirstRunRegistration()
            } else {
                showHome()
            }
        }
    }



    override fun onResume() {
        super.onResume()
        if (::db.isInitialized && securityPrefs.getBoolean("biometric_lock_enabled", false) &&
            !appUnlocked && !unlockPromptShowing) {
            showDeviceUnlockPrompt()
        }
    }

    override fun onPause() {
        if (!unlockPromptShowing) appUnlocked = false
        super.onPause()
    }

    private fun biometricAuthenticators(): Int =
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }

    private fun showDeviceUnlockPrompt(onSuccess: (() -> Unit)? = null) {
        val manager = BiometricManager.from(this)
        val authenticators = biometricAuthenticators()
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            unlockPromptShowing = false
            appUnlocked = false
            Toast.makeText(this, "Pengesahan peranti tidak tersedia. MYMEDIVIA tidak dapat dibuka dengan selamat. Semak tetapan kunci skrin telefon.", Toast.LENGTH_LONG).show()
            if (securityPrefs.getBoolean("biometric_lock_enabled", false)) finish()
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
                if (securityPrefs.getBoolean("biometric_lock_enabled", false)) {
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
        val enabled = securityPrefs.getBoolean("biometric_lock_enabled", false)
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
        currentPageTitle = titleText
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(228, 242, 246), Color.rgb(247, 250, 252), Color.rgb(231, 243, 246)))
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
                intArrayOf(Color.rgb(13, 35, 73), Color.rgb(0, 159, 164))).apply {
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
            contentDescription = displayText("Tetapan")
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = GradientDrawable().apply {
                setColor(Color.argb(45, 255, 255, 255))
                cornerRadius = dp(12).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { showSettings() }
        }, LinearLayout.LayoutParams(dp(46), dp(42)))
        header.addView(titleRow)
        header.addView(TextView(this).apply {
            text = "SMART HEALTHCARE  ·  ${displayText(titleText)}"
            textSize = 14f
            setTextColor(Color.rgb(220, 246, 247))
            setPadding(0, dp(5), 0, 0)
        })

        val activeProfileLabel = TextView(this).apply {
            text = "👤  ${displayText("Profil aktif: Memuatkan...")}"
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.argb(55, 255, 255, 255))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.argb(100, 255, 255, 255))
            }
            isClickable = false
            isFocusable = false
        }
        header.addView(activeProfileLabel, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        lifecycleScope.launch {
            val activePatient = if (selectedPatientId > 0L) {
                db.dao().allPatients().firstOrNull { it.id == selectedPatientId && !it.archived }
            } else null

            runOnUiThread {
                if (activePatient != null) {
                    activeProfileLabel.text = "👤  ${displayText("PROFIL AKTIF:")} ${activePatient.name}"
                } else {
                    selectedPatientId = 0L
                    getSharedPreferences("medi_reminder", MODE_PRIVATE)
                        .edit().remove("selected_patient_id").apply()
                    activeProfileLabel.text = "👤  ${displayText("PROFIL AKTIF: BELUM DIPILIH  ·  Tekan untuk pilih")}"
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
                intArrayOf(Color.rgb(240, 247, 250), Color.rgb(250, 252, 253)))
        }
        scroll.addView(body, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        root.addView(header)
        root.addView(scroll, LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun label(text: String) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(13), dp(2), dp(9))
        }
        val title = TextView(this).apply {
            this.text = displayText(text).uppercase()
            textSize = 13f
            letterSpacing = 0.06f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(darkGreen)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.rgb(220, 239, 242))
                cornerRadius = dp(10).toFloat()
            }
        }
        wrap.addView(title)
        body.addView(wrap, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
    }

    private fun button(text: String, action: () -> Unit) {
        val b = TextView(this).apply {
            this.text = displayText(text)
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(15), dp(18), dp(15))
            minHeight = dp(56)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(17, 82, 101), Color.rgb(18, 139, 145))).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.rgb(15, 118, 130))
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
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(13), dp(13), dp(11), dp(13))
            minimumHeight = dp(82)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.rgb(207, 226, 233))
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
                setColor(Color.rgb(225, 241, 245))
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
            text = displayText(title)
            textSize = 17f
            maxLines = 2
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(darkGreen)
        })
        textColumn.addView(TextView(this).apply {
            text = displayText(subtitle)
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
        val edit = EditText(this).apply {
            this.hint = displayText(hint)
            textSize = 16f
            setTextColor(ink)
            setHintTextColor(muted)
            minHeight = dp(54)
            setPadding(dp(15), dp(11), dp(15), dp(11))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), Color.rgb(207, 226, 233))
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
        body.addView(TextView(this).apply {
            this.text = displayText(text)
            textSize = 15f
            setTextColor(ink)
            setLineSpacing(dp(4).toFloat(), 1.04f)
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.rgb(213, 229, 233))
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
        val patients = db.dao().patients(uid).first()
        val savedId = prefs.getLong(key, 0L)
        val profile = patients.firstOrNull { it.id == savedId && !it.archived }
            ?: patients.firstOrNull { !it.archived }
            ?: run {
                val id = db.dao().addPatient(Patient(name = name.ifBlank { "Profil Saya" }, ownerUid = uid))
                db.dao().patients(uid).first().firstOrNull { it.id == id && !it.archived }
            }
        if (profile != null) {
            selectedPatientId = profile.id
            prefs.edit().putLong(key, profile.id).putLong("selected_patient_id", profile.id).apply()
        }
        return profile
    }

    private fun currentLanguage(): String =
        getSharedPreferences("medi_reminder", MODE_PRIVATE).getString("app_language", "ms") ?: "ms"

    private fun tr(ms: String, en: String): String = if (currentLanguage() == "en") en else ms

    // Central UI translation layer. The selected language is read from persistent
    // SharedPreferences every time a screen is rendered.
    private val uiTranslations: Map<String, String> by lazy {
        mapOf(
            "Tetapan" to "Settings",
            "KESELAMATAN" to "SECURITY",
            "BAHASA & PAPARAN" to "LANGUAGE & DISPLAY",
            "DATA & PRIVASI" to "DATA & PRIVACY",
            "Profil Keluarga" to "Family Profiles",
            "Urus atau tukar profil ahli keluarga" to "Manage or switch family profiles",
            "Panduan Kesihatan Offline" to "Offline Health Guide",
            "Soal jawab maklumat umum berdasarkan rekod" to "General health questions based on saved records",
            "PENGURUSAN KESIHATAN" to "HEALTH MANAGEMENT",
            "Ubat & Peringatan" to "Medicines & Reminders",
            "Senarai ubat, arahan dan jadual peringatan" to "Medicine list, instructions and reminder schedule",
            "Temu Janji" to "Appointments",
            "Jadual klinik dan peringatan" to "Clinic schedule and reminders",
            "Rekod Kesihatan" to "Health Records",
            "Masukkan dan semak bacaan kesihatan" to "Enter and review health readings",
            "Laporan Kesihatan" to "Health Reports",
            "Ringkasan dan eksport PDF" to "Summary and PDF export",
            "SEJARAH & PENGURUSAN" to "HISTORY & MANAGEMENT",
            "Sejarah Aktiviti" to "Activity History",
            "Lihat rekod dan perubahan terdahulu" to "View previous records and changes",
            "Status Sistem" to "System Status",
            "Semak modul yang tersedia dan dalam perancangan" to "Check available modules and planned features",
            "Status & Kemajuan" to "Status & Progress",
            "Lihat fungsi tersedia dan enam fasa pembangunan" to "View available features and the six development phases",
            "Draf Senarai Ubat" to "Medicine List Draft",
            "Susun maklumat ubat untuk disemak sebelum simpan" to "Organise medicine details for review before saving",
            "DATA & TETAPAN" to "DATA & SETTINGS",
            "Backup Setempat" to "Local Backup",
            "Eksport atau pulihkan fail backup tersulit" to "Export or restore an encrypted backup file",
            "Tetapan" to "Settings",
            "Keselamatan, bahasa dan privasi" to "Security, language and privacy",
            "Kembali ke Utama" to "Back to Home",
            "Tetapan MYMEDIVIA disusun mengikut kategori supaya lebih mudah dicari." to "MYMEDIVIA settings are organised into categories for easier navigation.",
            "Pilih bahasa aplikasi. Tetapan ini disimpan pada telefon." to "Choose the app language. This preference is saved on this phone.",
            "Status: Kunci peranti AKTIF. Pengesahan diperlukan apabila aplikasi dibuka semula." to "Status: Device lock is ON. Authentication is required when the app is reopened.",
            "Status: Kunci peranti belum diaktifkan. Tiada akaun atau kata laluan MYMEDIVIA diperlukan." to "Status: Device lock is not enabled. No MYMEDIVIA account or password is required.",
            "Sedang digunakan ✓" to "Currently selected ✓",
            "Tukar kepada Bahasa Melayu" to "Switch to Malay",
            "Currently selected ✓" to "Currently selected ✓",
            "Switch to English" to "Switch to English",
            "Rekod kesihatan disimpan dalam pangkalan data setempat pada telefon. Tiada login Google atau backup Google Drive digunakan. Eksport backup manual yang disulitkan hanya dilakukan apabila anda memilihnya." to "Health records are stored locally on this phone. Google sign-in and Google Drive backup are not used. Encrypted manual backups are created only when you choose to export them.",
            "Selamat datang ke MYMEDIVIA" to "Welcome to MYMEDIVIA",
            "Urus profil keluarga, ubat, peringatan, temu janji dan rekod kesihatan dalam satu aplikasi." to "Manage family profiles, medicines, reminders, appointments and health records in one app.",
            "RINGKASAN PROFIL AKTIF" to "ACTIVE PROFILE SUMMARY",
            "Pilih profil keluarga untuk melihat ringkasan ubat, temu janji dan rekod kesihatan." to "Select a family profile to view its medicine, appointment and health record summary.",
            "PROFIL & BANTUAN" to "PROFILES & HELP",
            "Profil aktif: Memuatkan..." to "Active profile: Loading...",
            "PROFIL AKTIF: BELUM DIPILIH  ·  Tekan untuk pilih" to "ACTIVE PROFILE: NONE SELECTED · Tap to choose",
            "PROFIL AKTIF:" to "ACTIVE PROFILE:"
        )
    }

    private fun displayText(value: String): String {
        if (currentLanguage() != "en") return value
        var translated = value
        uiTranslations.entries
            .sortedByDescending { it.key.length }
            .forEach { (ms, en) -> translated = translated.replace(ms, en) }
        return translated
    }

    private fun showSettings() {
        base(tr("Tetapan", "Settings"))
        card("Tetapan MYMEDIVIA disusun mengikut kategori supaya lebih mudah dicari.")
        label("KESELAMATAN")
        configureBiometricLock()
        card(if (securityPrefs.getBoolean("biometric_lock_enabled", false))
            "Status: Kunci peranti AKTIF. Pengesahan diperlukan apabila aplikasi dibuka semula."
        else "Status: Kunci peranti belum diaktifkan. Tiada akaun atau kata laluan MYMEDIVIA diperlukan.")
        label("BAHASA & PAPARAN")
        card("Pilih bahasa aplikasi. Tetapan ini disimpan pada telefon.")
        menuButton("🇲🇾", "Bahasa Melayu", if (currentLanguage() == "ms") "Sedang digunakan ✓" else "Tukar kepada Bahasa Melayu") {
            getSharedPreferences("medi_reminder", MODE_PRIVATE).edit().putString("app_language", "ms").commit()
            showSettings()
        }
        menuButton("🇬🇧", "English (UK)", if (currentLanguage() == "en") "Currently selected ✓" else "Switch to English") {
            getSharedPreferences("medi_reminder", MODE_PRIVATE).edit().putString("app_language", "en").commit()
            showSettings()
        }
        label("DATA & PRIVASI")
        card("Rekod kesihatan disimpan dalam pangkalan data setempat pada telefon. Tiada login Google atau backup Google Drive digunakan. Eksport backup manual yang disulitkan hanya dilakukan apabila anda memilihnya.")
        menuButton("📦", "Backup Setempat", "Eksport atau pulihkan fail backup tersulit") { backupInfo() }
        menuButton("🕘", "Sejarah Aktiviti", "Lihat rekod kesihatan dan perubahan yang direkodkan") { showActivityHistory() }
        menuButton("ℹ️", "Status & Kemajuan", "Lihat fungsi tersedia dan enam fasa pembangunan") { showSystemStatus() }
        menuButton("ⓘ", "Tentang MYMEDIVIA", "Maklumat aplikasi, versi dan privasi") { showAbout() }
        button("Kembali ke Utama") { showHome() }
    }

    private fun showAbout() {
        base("Tentang MYMEDIVIA")
        val packageInfo = if (android.os.Build.VERSION.SDK_INT >= 33) {
            packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, 0)
        }
        val version = packageInfo.versionName ?: "Tidak diketahui"
        val buildNumber = if (android.os.Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else {
            @Suppress("DEPRECATION")
            packageInfo.versionCode.toLong()
        }
        card("MYMEDIVIA")
        card("Aplikasi pengurusan ubat, peringatan, temu janji dan rekod kesihatan keluarga.")
        label("VERSI APLIKASI")
        card("Versi: $version\nBuild: $buildNumber\nPlatform: Android")
        label("PRIVASI & SIMPANAN DATA")
        card("Data utama disimpan secara setempat pada telefon. Aplikasi ini tidak memerlukan login Google dan tidak menggunakan backup Google Drive. Backup manual disulitkan apabila pengguna memilih untuk mengeksportnya.")
        label("PENAFIAN")
        card("MYMEDIVIA ialah alat rekod dan peringatan. Maklumat serta perbandingan bacaan bukan diagnosis atau pengganti nasihat profesional kesihatan. Jangan ubah ubat atau rawatan berdasarkan aplikasi ini.")
        button("Kembali ke Tetapan") { showSettings() }
    }

    private fun showFirstRunRegistration() {
        base("Pendaftaran Profil Pertama")
        label("PROFIL PEMILIK")
        card("Daftar profil pertama untuk mula menggunakan MYMEDIVIA. Tiada login, ID atau kata laluan diperlukan.")
        val name = field("Nama penuh")
        val phone = field("Nombor telefon (pilihan)")
        val clinic = field("Klinik kesihatan (pilihan)")
        val notes = field("Alamat atau maklumat tambahan (pilihan)")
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
                val existing = db.dao().patients(uid).first().firstOrNull { !it.archived }
                val patientId = if (existing != null) {
                    db.dao().updatePatient(existing.copy(name=fullName, phone=phone.text.toString().trim(),
                        clinic=clinic.text.toString().trim(), notes=notes.text.toString().trim()))
                    logAudit("PATIENT", existing.id, "UPDATE", existing.name, fullName, "patientId=${existing.id}")
                    existing.id
                } else {
                    val newPatientId = db.dao().addPatient(Patient(name=fullName, phone=phone.text.toString().trim(),
                        clinic=clinic.text.toString().trim(), notes=notes.text.toString().trim(), ownerUid=uid))
                    logAudit("PATIENT", newPatientId, "CREATE", "", fullName, "patientId=$newPatientId")
                    newPatientId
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
        card("Pembantu panduan offline MYMEDIVIA. Taip soalan tentang ubat atau rekod kesihatan. Jawapan menggunakan panduan umum dan rekod profil aktif apabila berkaitan. Ini bukan diagnosis atau pengganti nasihat doktor/farmasi.")
        val profileId = selectedPatientId
        val messages = OfflineChatStore.load(this, profileId).toMutableList()
        val conversation = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(conversation, LayoutParams(-1, LayoutParams.WRAP_CONTENT))

        fun renderMessage(who: String, message: String, fromUser: Boolean) {
            val bubble = TextView(this).apply {
                text = "$who\\n$message"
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
            conversation.addView(bubble, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
                leftMargin = if (fromUser) dp(34) else 0
                rightMargin = if (fromUser) 0 else dp(34)
            })
        }

        if (messages.isEmpty()) {
            renderMessage("MYMEDIVIA", "Contoh soalan: “Apa ubat yang direkodkan?”, “Apa maksud bacaan tekanan darah?”, atau “Apa perlu dibuat jika terlupa ubat?”", false)
        } else {
            messages.forEach { renderMessage(it.role, it.message, it.role == "Anda") }
        }

        fun persistChat() {
            if (profileId <= 0L) return
            runCatching { OfflineChatStore.save(this, profileId, messages) }
                .onFailure { Toast.makeText(this, "Sejarah chat tidak dapat disimpan dengan selamat.", Toast.LENGTH_LONG).show() }
        }

        if (profileId > 0L) {
            menuButton("🗑️", "Padam Sejarah Chat", "Padam perbualan tersimpan untuk profil ini") {
                AlertDialog.Builder(this)
                    .setTitle("Padam sejarah chat?")
                    .setMessage("Perbualan offline untuk profil aktif akan dipadam daripada telefon ini.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Padam") { _, _ ->
                        runCatching { OfflineChatStore.clear(this, profileId) }
                            .onSuccess {
                                messages.clear()
                                showHealthChat()
                            }
                            .onFailure { Toast.makeText(this, "Sejarah chat tidak dapat dipadam.", Toast.LENGTH_LONG).show() }
                    }.show()
            }
            card("Sejarah chat profil ini disimpan secara setempat dalam bentuk tersulit menggunakan Android Keystore. Maksimum 100 mesej terkini.")
        } else {
            card("Pilih profil keluarga untuk menyimpan sejarah perbualan. Tanpa profil aktif, perbualan ini tidak disimpan.")
        }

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
            messages.add(OfflineChatMessage("Anda", q, System.currentTimeMillis()))
            renderMessage("Anda", q, true)
            persistChat()
            question.setText("")
            lifecycleScope.launch {
                val reply = answerOfflineHealthQuestion(q)
                runOnUiThread {
                    messages.add(OfflineChatMessage("MYMEDIVIA", reply, System.currentTimeMillis()))
                    while (messages.size > 100) messages.removeAt(0)
                    renderMessage("MYMEDIVIA", reply, false)
                    persistChat()
                }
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
                val firstProfile = db.dao().allPatients().firstOrNull()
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
            text = "💠  Selamat datang ke MYMEDIVIA"
            textSize = 19f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(darkGreen)
        })
        welcome.addView(TextView(this).apply {
            text = "Urus profil keluarga, ubat, peringatan, temu janji dan rekod kesihatan dalam satu aplikasi."
            textSize = 14f
            setTextColor(ink)
            setLineSpacing(4f, 1f)
            setPadding(0, 7, 0, 0)
        })
        body.addView(welcome, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(14) })
        lifecycleScope.launch {
            val activeId = selectedPatientId
            if (activeId > 0L) {
                val medicines = db.dao().medicines(activeId).first()
                val appointments = db.dao().appointments(activeId).first()
                val records = db.dao().records(activeId).first()
                runOnUiThread {
                    if (currentPageTitle == "MYMEDIVIA") {
                        label("RINGKASAN PROFIL AKTIF")
                        card("💊  ${medicines.size} ubat aktif     📅  ${appointments.size} temu janji     🩺  ${records.size} rekod kesihatan")
                    }
                }
            } else {
                runOnUiThread {
                    if (currentPageTitle == "MYMEDIVIA") card("Pilih profil keluarga untuk melihat ringkasan ubat, temu janji dan rekod kesihatan.")
                }
            }
        }
        label("PROFIL & BANTUAN")
        menuButton("👥", "Profil Keluarga", "Urus atau tukar profil ahli keluarga") { showPatients() }
        menuButton("💬", "Panduan Kesihatan Offline", "Soal jawab maklumat umum berdasarkan rekod") { showHealthChat() }
        label("PENGURUSAN KESIHATAN")
        menuButton("💊", "Ubat & Peringatan", "Senarai ubat, arahan dan jadual peringatan") { showMedicines() }
        menuButton("📅", "Temu Janji", "Jadual klinik dan peringatan") { showAppointments() }
        menuButton("🩺", "Rekod Kesihatan", "Masukkan dan semak bacaan kesihatan") { showRecords() }
        menuButton("📊", "Laporan Kesihatan", "Ringkasan dan eksport PDF") { showHealthReport() }
        label("SEJARAH & PENGURUSAN")
        menuButton("🕘", "Sejarah Aktiviti", "Lihat rekod dan perubahan terdahulu") { showActivityHistory() }
        menuButton("📈", "Status Sistem", "Semak modul yang tersedia dan dalam perancangan") { showSystemStatus() }
        menuButton("📝", "Draf Senarai Ubat", "Susun maklumat ubat untuk disemak sebelum simpan") { aiMedicationDraft() }
        label("DATA & TETAPAN")
        menuButton("📦", "Backup Setempat", "Eksport atau pulihkan fail backup tersulit") { backupInfo() }
        menuButton("⚙️", "Tetapan", "Keselamatan, bahasa dan privasi") { showSettings() }
    }


            private fun showActivityHistory() {
        if (!requirePatient()) return
        base("Sejarah Aktiviti")
        card("Paparan ini menggabungkan rekod kesihatan, temu janji, ubat aktif dan log audit yang memang tersimpan. Ia tidak mereka-reka aktiviti yang tidak direkodkan.")
        lifecycleScope.launch {
            val medicines = db.dao().medicines(selectedPatientId).first()
            val appointments = db.dao().appointments(selectedPatientId).first()
            val records = db.dao().records(selectedPatientId).first()
            val audit = db.dao().allAuditLogs().filter { log ->
                log.reason.substringAfter("patientId=", "").takeWhile { it.isDigit() }.toLongOrNull() == selectedPatientId
            }.sortedByDescending { it.changedAt }.take(50)
            runOnUiThread {
                label("REKOD KESIHATAN TERKINI")
                if (records.isEmpty()) card("Belum ada rekod kesihatan untuk profil ini.")
                else records.take(15).forEach { item ->
                    card("🩺  ${item.category}\n${item.value} ${item.unit}\n${item.recordedAt}" +
                        if (item.notes.isBlank()) "" else "\nCatatan: ${item.notes}")
                }
                label("TEMU JANJI")
                if (appointments.isEmpty()) card("Belum ada temu janji direkodkan.")
                else appointments.forEach { item ->
                    card("📅  ${item.title}\n${item.date} ${item.time}\n${item.location}")
                }
                label("UBAT AKTIF")
                if (medicines.isEmpty()) card("Belum ada ubat aktif direkodkan.")
                else medicines.forEach { item ->
                    card("💊  ${item.name}\n${item.dose}\nPeringatan: ${item.time.ifBlank { "Belum ditetapkan" }}")
                }
                label("LOG PERUBAHAN SISTEM")
                if (audit.isEmpty()) card("Belum ada log audit tersimpan. Log akan dipaparkan apabila tindakan direkodkan oleh modul berkaitan.")
                else audit.forEach { item ->
                    card("${item.entityType} · ${item.action}\n${item.changedAt}" +
                        if (item.reason.isBlank()) "" else "\nSebab: ${item.reason}")
                }
            }
        }
        button("Kembali ke Utama") { showHome() }
    }

    private fun showSystemStatus() {
        base("Status Sistem")
        card("Papan status ini membezakan fungsi yang sudah wujud dalam kod semasa daripada fungsi yang masih memerlukan pembangunan dan ujian peranti.")
        label("FUNGSI TERSEDIA DALAM VERSI SEMASA")
        listOf(
            "✓ Profil keluarga berbilang pengguna pada satu telefon",
            "✓ Simpanan rekod setempat menggunakan Room / SQLite",
            "✓ Senarai ubat dan suntingan rekod ubat",
            "✓ Peringatan ubat dan temu janji melalui Android",
            "✓ Rekod kesihatan dan laporan PDF",
            "✓ Kunci aplikasi menggunakan pengesahan peranti",
            "✓ Eksport dan pemulihan backup setempat tersulit"
        ).forEach { card(it) }
        label("FUNGSI TAMBAHAN YANG TELAH DIBANGUNKAN")
        listOf(
            "✓ Pemindahan fail backup tersulit antara dua telefon melalui Wi-Fi setempat dengan kod padanan sekali guna.",
            "✓ Import acara kalendar telefon ke dalam temu janji MYMEDIVIA; eksport temu janji melalui kalendar Android.",
            "✓ Sejarah chat AI Offline disimpan secara setempat dalam bentuk tersulit bagi setiap profil (maksimum 100 mesej).",
            "✓ Pembantu kesihatan offline berasaskan peraturan/kata kunci; bukan model AI generatif penuh dan jawapan terhad kepada topik yang disokong.",
            "✓ Log audit untuk penambahan, suntingan dan pemadaman utama profil, ubat, temu janji serta rekod kesihatan."
        ).forEach { card(it) }
        label("MASIH PERLU PENGESAHAN")
        listOf(
            "• Pemindahan Wi-Fi memerlukan kedua-dua telefon pada rangkaian sama; perlu diuji pada telefon sebenar.",
            "• Integrasi kalendar ialah import/eksport manual, bukan sync automatik masa nyata.",
            "• Komen klinikal automatik tidak diaktifkan; perbandingan bacaan hanya menunjukkan perubahan angka.",
            "• Ujian notifikasi, alarm, bateri, aksesibiliti, sandaran dan pemulihan perlu dibuat pada telefon sebenar.",
            "• Semakan keselamatan akhir diperlukan sebelum keluaran awam."
        ).forEach { card(it) }
        card("Status ini ialah ringkasan pembangunan, bukan pengesahan klinikal atau jaminan semua fungsi telah diuji pada setiap peranti.")
        button("Kembali ke Tetapan") { showSettings() }
        button("Kembali ke Utama") { showHome() }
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
            val profiles = db.dao().patients(uid).first().filter { !it.archived }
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
                    val layout = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(20), dp(8), dp(20), 0)
                        listOf(name, phone, clinic, notes).forEach { addView(it, LayoutParams(-1, LayoutParams.WRAP_CONTENT)) }
                    }
                    AlertDialog.Builder(this@MainActivity).setTitle("Tambah profil keluarga").setView(layout)
                        .setNegativeButton("Batal", null)
                        .setPositiveButton("Simpan") { _, _ ->
                            val fullName = name.text.toString().trim()
                            if (fullName.isBlank()) {
                                Toast.makeText(this@MainActivity, "Nama diperlukan.", Toast.LENGTH_LONG).show()
                            } else lifecycleScope.launch {
                                val newPatientId = db.dao().addPatient(Patient(name=fullName, phone=phone.text.toString().trim(),
                                    clinic=clinic.text.toString().trim(), notes=notes.text.toString().trim(), ownerUid=uid))
                                logAudit("PATIENT", newPatientId, "CREATE", "", fullName, "patientId=$newPatientId")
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
                logAudit("PATIENT", patient.id, "ARCHIVE", patient.name, "", "patientId=${patient.id}")
                runOnUiThread { showPatients() }
            }
        }

        button("Kembali") { showPatients() }
    }

    private fun requirePatient(): Boolean {
        if (selectedPatientId <= 0L) {
            Toast.makeText(this, "Sila daftar atau pilih profil pesakit dahulu.", Toast.LENGTH_LONG).show()
            showPatients()
            return false
        }
        return true
    }

    private fun showMedicines() {
        if (!requirePatient()) return

        base("Senarai Ubat")

        val name = field("Nama ubat")
        val dose = field("Dos seperti pada label/preskripsi")
        val time = field("Waktu peringatan (HH:MM; berbilang waktu dipisahkan koma, contoh 08:00, 14:00, 20:00)")
        val instructions = field("Arahan / catatan")

        button("Simpan ubat") {
            if (name.text.isBlank()) {
                name.error = "Masukkan nama ubat"
                return@button
            }

            val reminderTimes = time.text.toString().split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (reminderTimes.size > 8 || reminderTimes.any { !it.matches(Regex("""(?:[01]\d|2[0-3]):[0-5]\d""")) }) {
                time.error = "Gunakan HH:MM yang sah, maksimum 8 waktu dipisahkan koma"
                return@button
            }

            lifecycleScope.launch {
                val newMedicine = Medicine(
                        patientId = selectedPatientId,
                        name = name.text.toString(),
                        dose = dose.text.toString(),
                        time = time.text.toString(),
                        instructions = instructions.text.toString()
                    )
                val newId = db.dao().addMedicine(newMedicine)
                logAudit("MEDICINE", newId, "CREATE", "", newMedicine.name, "patientId=${selectedPatientId}")
                ReminderScheduler.scheduleMedicine(this@MainActivity, newMedicine.copy(id = newId))

                runOnUiThread {
                    Toast.makeText(
                        this@MainActivity,
                        "Ubat disimpan",
                        Toast.LENGTH_SHORT
                    ).show()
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
                    card(
                        "${medicine.name}\n" +
                        "${medicine.dose}\n" +
                        "${medicine.time}\n" +
                        medicine.instructions
                    )

                    button("Edit ubat: ${medicine.name}") { editMedicineDialog(medicine) }
                    button("Nyahaktif ubat: ${medicine.name}") {
                        lifecycleScope.launch {
                            db.dao().archiveMedicine(medicine.id)
                            logAudit("MEDICINE", medicine.id, "ARCHIVE", medicine.name, "", "patientId=${selectedPatientId}")
                            ReminderScheduler.cancelMedicine(this@MainActivity, medicine.id)
                            runOnUiThread { showMedicines() }
                        }
                    }
                }
            }
        }

        button("Kembali") { showHome() }
    }

    private fun showAppointments() {
        if (!requirePatient()) return

        base("Temu Janji")

        val title = field("Tujuan / klinik")
        val date = field("Tarikh (YYYY-MM-DD)")
        val time = field("Masa (HH:MM)")
        val location = field("Lokasi")
        val notes = field("Catatan")

        button("Import Temu Janji daripada Kalendar Telefon") { importCalendarAppointments() }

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
                logAudit("APPOINTMENT", newId, "CREATE", "", newAppointment.title, "patientId=${selectedPatientId}")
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
                    button("Padam temu janji") { AlertDialog.Builder(this@MainActivity).setTitle("Padam temu janji?").setNegativeButton("Batal", null).setPositiveButton("Padam") { _, _ -> lifecycleScope.launch { db.dao().deleteAppointment(appointment); logAudit("APPOINTMENT", appointment.id, "DELETE", appointment.title, "", "patientId=${selectedPatientId}"); ReminderScheduler.cancelAppointment(this@MainActivity, appointment.id); runOnUiThread { showAppointments() } } }.show() }
                }
            }
        }

        button("Kembali") { showHome() }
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
                logAudit("HEALTH_RECORD", selectedPatientId, "CREATE", "", "${categoryToSave}: ${value.text.toString().trim()}", "patientId=${selectedPatientId}")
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
                    logAudit("HEALTH_RECORD", selectedPatientId, "CREATE", "", "Nadi: ${pulseValue.text.toString().trim()} bpm", "patientId=${selectedPatientId}")
                }
                runOnUiThread { showRecords() }
            }
        }

        label("Sejarah rekod")
        lifecycleScope.launch {
            val list = db.dao().records(selectedPatientId).first()
            runOnUiThread {
                if (list.isEmpty()) card("Belum ada rekod kesihatan.")
                list.forEachIndexed { index, record ->
                    val previous = list.drop(index + 1).firstOrNull {
                        it.category.equals(record.category, ignoreCase = true) &&
                            it.unit.equals(record.unit, ignoreCase = true)
                    }
                    val comparison = previous?.let { recordTrend(record, it) }
                        ?: "Belum ada bacaan terdahulu untuk perbandingan."
                    card(
                        "${record.category}: ${record.value} ${record.unit}\n" +
                        "${record.recordedAt}\nPerbandingan rekod: $comparison\n" +
                        (if (record.notes.isBlank()) "" else "Catatan: ${record.notes}\n") +
                        "Perbandingan ini hanya menunjukkan perubahan berbanding rekod terdahulu, bukan diagnosis."
                    )
                    button("Edit rekod") { editRecordDialog(record) }
                    button("Padam rekod") {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Padam rekod?")
                            .setNegativeButton("Batal", null)
                            .setPositiveButton("Padam") { _, _ ->
                                lifecycleScope.launch {
                                    db.dao().deleteRecord(record)
                                    logAudit("HEALTH_RECORD", record.id, "DELETE", "${record.category}: ${record.value}", "", "patientId=${selectedPatientId}")
                                    runOnUiThread { showRecords() }
                                }
                            }.show()
                    }
                }
            }
        }
        button("Kembali") { showHome() }
    }

    private fun showHealthReport() {
        if (!requirePatient()) return
        val uid = activeAccountUid ?: return
        lifecycleScope.launch {
            val patients = db.dao().patients(uid).first()
            val patient = patients.firstOrNull { it.id == selectedPatientId }
            val records = db.dao().records(selectedPatientId).first()
            val categories = records.map { it.category }.distinct().sorted()
            runOnUiThread {
                if (records.isEmpty()) {
                    base("Laporan Kesihatan")
                    card("Belum ada rekod untuk pesakit ini.")
                    button("Kembali") { showHome() }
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
        button("Kembali") { showHome() }
    }

    private fun importCalendarAppointments() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.READ_CALENDAR), CALENDAR_PERMISSION_REQUEST)
            Toast.makeText(this, "Benarkan akses kalendar, kemudian tekan Import sekali lagi.", Toast.LENGTH_LONG).show()
            return
        }
        lifecycleScope.launch {
            try {
                val existing = db.dao().appointments(selectedPatientId).first().toMutableList()
                val now = System.currentTimeMillis()
                val startRange = now - 365L * 24 * 60 * 60 * 1000
                val endRange = now + 730L * 24 * 60 * 60 * 1000
                val projection = arrayOf(
                    CalendarContract.Events._ID, CalendarContract.Events.TITLE,
                    CalendarContract.Events.DTSTART, CalendarContract.Events.DTEND,
                    CalendarContract.Events.EVENT_LOCATION, CalendarContract.Events.DESCRIPTION
                )
                var imported = 0
                contentResolver.query(
                    CalendarContract.Events.CONTENT_URI, projection,
                    "${CalendarContract.Events.DELETED}=0 AND ${CalendarContract.Events.DTSTART}>=? AND ${CalendarContract.Events.DTSTART}<=?",
                    arrayOf(startRange.toString(), endRange.toString()),
                    "${CalendarContract.Events.DTSTART} ASC"
                )?.use { cursor ->
                    val titleCol = cursor.getColumnIndex(CalendarContract.Events.TITLE)
                    val startCol = cursor.getColumnIndex(CalendarContract.Events.DTSTART)
                    val locationCol = cursor.getColumnIndex(CalendarContract.Events.EVENT_LOCATION)
                    val descriptionCol = cursor.getColumnIndex(CalendarContract.Events.DESCRIPTION)
                    while (cursor.moveToNext()) {
                        val eventTitle = if (titleCol >= 0) cursor.getString(titleCol).orEmpty().trim() else ""
                        val start = if (startCol >= 0) cursor.getLong(startCol) else 0L
                        if (eventTitle.isBlank() || start <= 0L) continue
                        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date(start))
                        val time = SimpleDateFormat("HH:mm", Locale.US).format(java.util.Date(start))
                        val location = if (locationCol >= 0) cursor.getString(locationCol).orEmpty() else ""
                        val description = if (descriptionCol >= 0) cursor.getString(descriptionCol).orEmpty() else ""
                        val duplicate = existing.any {
                            it.title.equals(eventTitle, true) && it.date == date && it.time == time &&
                                it.location.equals(location, true)
                        }
                        if (!duplicate) {
                            val item = Appointment(
                                patientId = selectedPatientId, title = eventTitle,
                                date = date, time = time, location = location, notes = description
                            )
                            val id = db.dao().addAppointment(item)
                            logAudit("APPOINTMENT", id, "IMPORT_CALENDAR", "", eventTitle, "patientId=$selectedPatientId")
                            ReminderScheduler.scheduleAppointment(this@MainActivity, item.copy(id = id))
                            existing.add(item)
                            imported++
                        }
                    }
                }
                runOnUiThread {
                    Toast.makeText(this@MainActivity, "$imported temu janji baharu diimport. Rekod pendua dilangkau.", Toast.LENGTH_LONG).show()
                    showAppointments()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this@MainActivity, "Import kalendar gagal: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun addAppointmentToCalendar(item: Appointment) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_CALENDAR) != PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR),
                CALENDAR_PERMISSION_REQUEST
            )
            Toast.makeText(this, "Benarkan akses kalendar, kemudian tekan butang tambah sekali lagi.", Toast.LENGTH_LONG).show()
            return
        }
        val start = try {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }
                .parse("${item.date} ${item.time}")?.time
        } catch (_: Exception) { null }
        if (start == null) {
            Toast.makeText(this, "Sila semak tarikh dan masa temu janji.", Toast.LENGTH_LONG).show()
            return
        }
        lifecycleScope.launch {
            try {
                val calendarProjection = arrayOf(
                    CalendarContract.Calendars._ID,
                    CalendarContract.Calendars.IS_PRIMARY
                )
                var calendarId: Long? = null
                contentResolver.query(
                    CalendarContract.Calendars.CONTENT_URI,
                    calendarProjection,
                    "${CalendarContract.Calendars.VISIBLE}=1",
                    null,
                    "${CalendarContract.Calendars.IS_PRIMARY} DESC"
                )?.use { cursor ->
                    if (cursor.moveToFirst()) calendarId = cursor.getLong(0)
                }
                val selectedCalendar = calendarId ?: error("Tiada kalendar yang boleh digunakan pada telefon.")
                val duplicateProjection = arrayOf(CalendarContract.Events._ID)
                val duplicate = contentResolver.query(
                    CalendarContract.Events.CONTENT_URI,
                    duplicateProjection,
                    "${CalendarContract.Events.DELETED}=0 AND ${CalendarContract.Events.TITLE}=? AND ${CalendarContract.Events.DTSTART}=?",
                    arrayOf(item.title, start.toString()),
                    null
                )?.use { it.moveToFirst() } ?: false
                if (duplicate) {
                    runOnUiThread { Toast.makeText(this@MainActivity, "Acara yang sama sudah ada dalam kalendar.", Toast.LENGTH_LONG).show() }
                    return@launch
                }
                val values = android.content.ContentValues().apply {
                    put(CalendarContract.Events.CALENDAR_ID, selectedCalendar)
                    put(CalendarContract.Events.TITLE, item.title)
                    put(CalendarContract.Events.DTSTART, start)
                    put(CalendarContract.Events.DTEND, start + 60 * 60 * 1000L)
                    put(CalendarContract.Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().id)
                    put(CalendarContract.Events.EVENT_LOCATION, item.location)
                    put(CalendarContract.Events.DESCRIPTION, item.notes)
                }
                val inserted = contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                    ?: error("Telefon tidak dapat menyimpan acara kalendar.")
                logAudit("APPOINTMENT", item.id, "EXPORT_CALENDAR", "", inserted.toString(), "patientId=${item.patientId}")
                runOnUiThread { Toast.makeText(this@MainActivity, "Temu janji berjaya ditambah ke kalendar telefon.", Toast.LENGTH_LONG).show() }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this@MainActivity, "Tambah ke kalendar gagal: ${e.message}", Toast.LENGTH_LONG).show() }
            }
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

    private fun requestBackupPassword(title: String, onAccepted: (CharArray) -> Unit) {
        val input = EditText(this).apply {
            hint = "Kata laluan backup (minimum 10 aksara)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage("Gunakan kata laluan yang kuat dan simpan di tempat selamat. Kata laluan ini tidak boleh dipulihkan oleh aplikasi.")
            .setView(input)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Teruskan") { _, _ ->
                val value = input.text.toString()
                if (value.length < 10) {
                    Toast.makeText(this, "Kata laluan mesti sekurang-kurangnya 10 aksara.", Toast.LENGTH_LONG).show()
                } else onAccepted(value.toCharArray())
            }.show()
    }

    private fun showWifiReceiveDialog() {
        val host = EditText(this).apply { hint = "Alamat IP telefon penghantar (contoh 192.168.1.5)" }
        val port = EditText(this).apply {
            hint = "Port"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        val code = EditText(this).apply {
            hint = "Kod padanan 6 digit"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(host)
            addView(port)
            addView(code)
        }
        AlertDialog.Builder(this)
            .setTitle("Terima backup melalui Wi-Fi")
            .setMessage("Pastikan telefon ini dan telefon penghantar menggunakan rangkaian Wi-Fi yang sama. Minta alamat IP, port dan kod padanan daripada telefon penghantar.")
            .setView(layout)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Pilih lokasi simpan") { _, _ ->
                val p = port.text.toString().toIntOrNull()
                val h = host.text.toString().trim()
                val pin = code.text.toString().trim()
                if (h.isBlank() || p == null || p !in 1..65535 || !pin.matches(Regex("\\d{6}"))) {
                    Toast.makeText(this, "Semak alamat IP, port dan kod padanan.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                pendingWifiHost = h
                pendingWifiPort = p
                pendingWifiCode = pin
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_TITLE, "mymedivia-wifi-backup.mrbak")
                }
                startActivityForResult(intent, WIFI_RECEIVE_SAVE)
            }.show()
    }

    private fun backupInfo() {
        base("Backup & Pulihkan Data")
        card("Backup mengandungi profil, ubat, jadual, temu janji, rekod kesihatan, stok, log pengambilan, kebenaran penjaga dan audit. Fail baharu disulitkan dengan kata laluan. Pemulihan menggabungkan rekod dan tidak memadam data sedia ada.")
        button("Eksport / Simpan Backup Tersulit") {
            requestBackupPassword("Tetapkan kata laluan backup") { password ->
                pendingBackupPassword?.fill(0.toChar())
                pendingBackupPassword = password
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_TITLE, "medi-reminder-backup.mrbak")
                }
                startActivityForResult(intent, CREATE_BACKUP)
            }
        }
        card("Sebelum menghantar, eksport dahulu fail backup tersulit melalui butang Eksport / Simpan Backup Tersulit. Selepas itu pilih fail .mrbak tersebut di sini.")
        button("Hantar Backup melalui Wi-Fi Setempat") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivityForResult(intent, WIFI_SEND_PICK)
        }
        button("Terima Backup daripada Telefon Lain") { showWifiReceiveDialog() }
        card("Kedua-dua telefon perlu berada pada rangkaian Wi-Fi yang sama. Hantar hanya fail .mrbak tersulit yang dibuat oleh MYMEDIVIA. Kod padanan diperlukan dan fail kekal disulitkan dengan kata laluan backup.")
        button("Pulihkan daripada Backup") {
            requestBackupPassword("Masukkan kata laluan backup") { password ->
                pendingBackupPassword?.fill(0.toChar())
                pendingBackupPassword = password
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivityForResult(intent, RESTORE_BACKUP)
            }
        }
        button("Kembali") { showHome() }
    }

    @Deprecated("Use of Activity Result API can be added in a later UI refactor")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri? = data?.data
        val safeUri = uri ?: return
        if (requestCode == WIFI_SEND_PICK) {
            wifiTransferSession?.close()
            try {
                wifiTransferSession = LocalWifiBackupTransfer.startServer(
                    this, safeUri,
                    onReady = { session ->
                        val addresses = session.hostAddresses.joinToString("\n").ifBlank { "Alamat IP tidak dikesan. Pastikan Wi-Fi aktif." }
                        AlertDialog.Builder(this)
                            .setTitle("Sedia untuk dihantar melalui Wi-Fi")
                            .setMessage("Pada telefon penerima, masukkan:\nAlamat IP:\n$addresses\nPort: ${session.port}\nKod padanan: ${session.pairingCode}\n\nBiarkan skrin ini terbuka sementara telefon penerima menyambung. Sesi tamat selepas 5 minit atau satu pemindahan.")
                            .setPositiveButton("Baik", null)
                            .setOnCancelListener { }
                            .show()
                    },
                    onFinished = { result ->
                        wifiTransferSession?.close()
                        wifiTransferSession = null
                        Toast.makeText(this, if (result.isSuccess) "Fail backup berjaya dihantar." else "Pemindahan gagal: ${result.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                    }
                )
            } catch (e: Exception) {
                Toast.makeText(this, "Tidak dapat memulakan penghantaran: ${e.message}", Toast.LENGTH_LONG).show()
            }
            return
        }
        if (requestCode == WIFI_RECEIVE_SAVE) {
            val host = pendingWifiHost
            val port = pendingWifiPort
            val code = pendingWifiCode
            lifecycleScope.launch {
                try {
                    val size = LocalWifiBackupTransfer.receive(this@MainActivity, host, port, code, safeUri)
                    runOnUiThread {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Backup diterima")
                            .setMessage("Fail tersulit diterima (${size / 1024} KB) dan disimpan. Mahu pulihkan data ke telefon ini sekarang? Data sedia ada akan dikekalkan.")
                            .setNegativeButton("Kemudian", null)
                            .setPositiveButton("Pulihkan") { _, _ ->
                                requestBackupPassword("Kata laluan fail backup") { password ->
                                    lifecycleScope.launch {
                                        try {
                                            BackupRestore.restore(this@MainActivity, safeUri, db, password)
                                            db.dao().allMedicines().forEach { ReminderScheduler.scheduleMedicine(this@MainActivity, it) }
                                            db.dao().allAppointments().forEach { ReminderScheduler.scheduleAppointment(this@MainActivity, it) }
                                            logAudit("BACKUP", selectedPatientId, "RESTORE_WIFI", "", "Pemulihan backup melalui Wi-Fi", "patientId=${selectedPatientId}")
                                            runOnUiThread { Toast.makeText(this@MainActivity, "Backup berjaya dipulihkan. Data sedia ada tidak dipadam.", Toast.LENGTH_LONG).show(); showHome() }
                                        } catch (e: Exception) {
                                            runOnUiThread { Toast.makeText(this@MainActivity, "Pemulihan gagal: ${e.message}", Toast.LENGTH_LONG).show() }
                                        } finally { password.fill(0.toChar()) }
                                    }
                                }
                            }.show()
                    }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this@MainActivity, "Penerimaan gagal: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }
            return
        }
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
                    val password = pendingBackupPassword ?: error("Kata laluan backup tiada.")
                    try {
                        BackupRestore.export(this@MainActivity, safeUri, db, password)
                    } finally {
                        password.fill(0.toChar())
                        pendingBackupPassword = null
                    }
                    runOnUiThread { Toast.makeText(this@MainActivity, "Backup tersulit berjaya disimpan.", Toast.LENGTH_LONG).show() }
                } else if (requestCode == RESTORE_BACKUP) {
                    val password = pendingBackupPassword ?: error("Kata laluan backup tiada.")
                    try {
                        BackupRestore.restore(this@MainActivity, safeUri, db, password)
                    } finally {
                        password.fill(0.toChar())
                        pendingBackupPassword = null
                    }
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
                        if (mealEdit.text.isNotBlank()) "Waktu makan: ${mealEdit.text.toString().trim()}" else "",
                        if (useEdit.text.isNotBlank()) "Kegunaan: ${useEdit.text.toString().trim()}" else "",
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
                        logAudit("MEDICINE", newId, "CREATE_DRAFT_CONFIRMED", "", confirmedMedicine.name, "patientId=${selectedPatientId}")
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

    

    

    /**
     * Compares a reading only with the previous saved reading of the same category/unit.
     * This is a neutral history comparison, not a clinical interpretation.
     */
    private suspend fun logAudit(
        entityType: String, entityId: Long, action: String,
        oldValue: String = "", newValue: String = "", reason: String = ""
    ) {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(java.util.Date())
        db.dao().addAuditLog(AuditLog(
            entityType = entityType, entityId = entityId, action = action,
            oldValue = oldValue, newValue = newValue, reason = reason, changedAt = timestamp
        ))
    }

    private fun recordTrend(current: HealthRecord, previous: HealthRecord): String {
        if (current.category.equals("Tekanan darah", ignoreCase = true)) {
            val pattern = Regex("""(\d+(?:[.,]\d+)?)\s*/\s*(\d+(?:[.,]\d+)?)""")
            val now = pattern.find(current.value)
            val before = pattern.find(previous.value)
            if (now != null && before != null) {
                fun number(value: String) = value.replace(',', '.').toDoubleOrNull()
                val nowSys = number(now.groupValues[1])
                val oldSys = number(before.groupValues[1])
                val nowDia = number(now.groupValues[2])
                val oldDia = number(before.groupValues[2])
                if (nowSys != null && oldSys != null && nowDia != null && oldDia != null) {
                    fun direction(a: Double, b: Double) = when {
                        a > b -> "lebih tinggi"
                        a < b -> "lebih rendah"
                        else -> "tidak berubah"
                    }
                    return "sistolik ${direction(nowSys, oldSys)}; diastolik ${direction(nowDia, oldDia)} berbanding ${previous.recordedAt}."
                }
            }
        }
        val numeric = Regex("""-?\d+(?:[.,]\d+)?""")
        val now = numeric.find(current.value)?.value?.replace(',', '.')?.toDoubleOrNull()
        val before = numeric.find(previous.value)?.value?.replace(',', '.')?.toDoubleOrNull()
        if (now == null || before == null) return "Rekod terdahulu: ${previous.value} ${previous.unit} pada ${previous.recordedAt}."
        val direction = when {
            now > before -> "lebih tinggi"
            now < before -> "lebih rendah"
            else -> "tidak berubah"
        }
        return "bacaan $direction berbanding rekod ${previous.recordedAt} (${previous.value} ${previous.unit})."
    }

    private fun editPatientDialog(item: Patient) {
        val fields = listOf("Nama pesakit" to item.name, "Nombor telefon" to item.phone, "Klinik" to item.clinic, "Catatan" to item.notes)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val inputs = fields.map { (hint, value) ->
            EditText(this).apply { this.hint = hint; setText(value); textSize = 16f; layout.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 }) }
        }
        AlertDialog.Builder(this).setTitle("Edit profil pesakit").setView(layout)
            .setNegativeButton("Batal", null).setPositiveButton("Simpan") { _, _ ->
                val v = inputs.map { it.text.toString().trim() }
                if (v[0].isNotBlank()) lifecycleScope.launch {
                    db.dao().updatePatient(item.copy(name=v[0], phone=v[1], clinic=v[2], notes=v[3]))
                    logAudit("PATIENT", item.id, "UPDATE", item.name, v[0], "patientId=${item.id}")
                    runOnUiThread { showPatients() }
                }
            }.show()
    }



    private fun editFields(title: String, fields: List<Pair<String, String>>, save: (List<String>) -> Unit) {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val inputs = fields.map { (hint, value) ->
            EditText(this).apply { this.hint = hint; setText(value); textSize = 16f; layout.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 }) }
        }
        AlertDialog.Builder(this).setTitle(title).setView(layout)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan") { _, _ -> save(inputs.map { it.text.toString().trim() }) }.show()
    }

    private fun editMedicineDialog(item: Medicine) = editFields("Edit ubat", listOf(
        "Nama ubat" to item.name, "Dos pada label/preskripsi" to item.dose,
        "Waktu peringatan (HH:MM; berbilang waktu dipisahkan koma)" to item.time, "Arahan/catatan" to item.instructions
    )) { v ->
        val reminderTimes = v[2].split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (reminderTimes.size > 8 || reminderTimes.any { !it.matches(Regex("""(?:[01]\d|2[0-3]):[0-5]\d""")) }) {
            Toast.makeText(this, "Gunakan format HH:MM yang sah, maksimum 8 waktu.", Toast.LENGTH_LONG).show()
            return@editFields
        }
        if (v[0].isNotBlank()) lifecycleScope.launch {
            val updated = item.copy(name=v[0], dose=v[1], time=v[2], instructions=v[3])
            db.dao().updateMedicine(updated)
            logAudit("MEDICINE", item.id, "UPDATE", item.name, updated.name, "patientId=${item.patientId}")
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
            logAudit("APPOINTMENT", item.id, "UPDATE", item.title, updated.title, "patientId=${item.patientId}")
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
            logAudit("HEALTH_RECORD", item.id, "UPDATE", "${item.category}: ${item.value}", "${v[0]}: ${v[1]}", "patientId=${item.patientId}")
            runOnUiThread { showRecords() }
        }
    }


}
