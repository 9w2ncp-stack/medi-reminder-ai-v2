
package com.medireminder.app

import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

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
import android.os.Handler
import org.json.JSONObject
import java.net.URL
import android.content.Intent
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebSettings
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.view.WindowCompat
import com.medireminder.app.reminders.ReminderScheduler
import com.medireminder.app.notifications.NotificationHistory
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
import androidx.fragment.app.FragmentActivity
import androidx.health.connect.client.PermissionController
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
import java.util.ArrayDeque
import java.io.File
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.Executor

class MainActivity : FragmentActivity(), SensorEventListener {
    private lateinit var healthConnectPermissionLauncher: androidx.activity.result.ActivityResultLauncher<Set<String>>

    private lateinit var db: AppDatabase
    private lateinit var body: LinearLayout
    private var selectedPatientId: Long = 0
    private var currentPageTitle: String = "Utama"
    private var currentPageKey: String = ""
    private var currentRootView: View? = null
    private val pageHistory = ArrayDeque<Triple<View, String, String>>()
    private val CREATE_BACKUP = 8101
    private val RESTORE_BACKUP = 8102
    private val CREATE_REPORT_PDF = 8103
    private val PICK_MEDICINE_IMAGE = 8113
    private val PICK_AI_MODEL = 8120
    private var pendingMedicineImageId: Long = 0L
    private var selectedMedicineImagePath: String = ""
    private var pendingReportText: String = ""
    private var pendingCameraFile: File? = null
    private var pendingBackupPassword: CharArray? = null
    private var stepTrackingActive = false
    private var headerClockView: TextView? = null
    private val headerClockHandler = Handler(Looper.getMainLooper())
    private val headerClockTicker = object : Runnable {
        override fun run() {
            headerClockView?.text = SimpleDateFormat("HH:mm  ·  EEE, dd MMM yyyy", displayLocale()).format(java.util.Date())
            headerClockHandler.postDelayed(this, 30_000L)
        }
    }
    private var stepCounterView: TextView? = null
    private var stepMeterView: ProgressBar? = null
    private var stepMeterStatusView: TextView? = null
    private var headerStepsView: TextView? = null
    private val stepUiHandler = Handler(Looper.getMainLooper())
    private val stepUiTicker = object : Runnable {
        override fun run() {
            if (currentPageKey != "Aktiviti & Langkah" || stepCounterView == null) return
            refreshStepCountDisplay()
            stepUiHandler.postDelayed(this, 1_000L)
        }
    }
    private var unlockPromptShowing = false
    private var appUnlocked = false
    private var previewTts: TextToSpeech? = null
    private val securityPrefs by lazy { getSharedPreferences("medi_reminder", MODE_PRIVATE) }
    

    private val themeId: String
        get() = securityPrefs.getString("app_theme", "malaysia_elegant") ?: "malaysia_elegant"
    private val green: Int get() = when (themeId) {
        "lavender" -> Color.rgb(130, 98, 190)
        "midnight" -> Color.rgb(75, 125, 190)
        else -> Color.rgb(11, 107, 79)
    }
    private val darkGreen: Int get() = when (themeId) {
        "lavender" -> Color.rgb(54, 39, 86)
        "midnight" -> Color.rgb(20, 31, 53)
        else -> Color.rgb(6, 70, 53)
    }
    private val ink = Color.rgb(23, 59, 48)
    private val muted = Color.rgb(100, 119, 110)
    private val canvas = Color.rgb(244, 248, 245)
    private val accent = Color.rgb(232, 243, 236)
    private val themeHeaderEnd: Int get() = green
    private val themeSoft: Int get() = when (themeId) {
        "lavender" -> Color.rgb(239, 233, 249)
        "midnight" -> Color.rgb(229, 236, 247)
        else -> Color.rgb(234, 244, 238)
    }
    private val themeBorder: Int get() = when (themeId) {
        "lavender" -> Color.rgb(220, 210, 237)
        "midnight" -> Color.rgb(204, 216, 235)
        else -> Color.rgb(211, 230, 218)
    }
    private val themeButtonStart: Int get() = when (themeId) {
        "lavender" -> Color.rgb(91, 65, 145)
        "midnight" -> Color.rgb(31, 55, 91)
        else -> Color.rgb(11, 107, 79)
    }

    private fun rounded(color: Int, radius: Float = 18f): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius; setStroke(1, themeBorder) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        healthConnectPermissionLauncher = registerForActivityResult(
            PermissionController.createRequestPermissionResultContract()
        ) {
            if (currentPageKey == "Aktiviti & Langkah") showActivity() else showWearableIntegration()
        }
        FirebaseApp.initializeApp(this)
        runCatching {
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                PlayIntegrityAppCheckProviderFactory.getInstance()
            )
        }
        // Keep app content below Android status bar; prevent title overlapping system clock/icons.
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = darkGreen
        window.navigationBarColor = darkGreen
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = 0
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }

        db = Room.databaseBuilder(
            applicationContext,
            AppDatabase::class.java,
            "medi-reminder-v2.db"
        ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11).build()


        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!goBack()) {
                    if (currentPageKey != "MYMEDIVIA") showHome() else finish()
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
            ReminderScheduler.scheduleDailyHealthTips(this@MainActivity)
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
        refreshStepCountDisplay()
        if (::db.isInitialized && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            val alarmManager = getSystemService(ALARM_SERVICE) as android.app.AlarmManager
            val allowed = alarmManager.canScheduleExactAlarms()
            val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
            val previous = prefs.getBoolean("exact_alarm_permission_seen", false)
            if (allowed && !previous) {
                lifecycleScope.launch {
                    db.dao().allMedicines().forEach { ReminderScheduler.scheduleMedicine(this@MainActivity, it) }
                }
            }
            prefs.edit().putBoolean("exact_alarm_permission_seen", allowed).apply()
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
        val displayTitle = ui(titleText)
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
            text = "MYMEDIVIA  🇲🇾"
            textSize = 23f
            letterSpacing = 0.015f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        titleRow.addView(TextView(this).apply {
            val unread = NotificationHistory.all(this@MainActivity, selectedPatientId).count { !it.read }
            text = if (unread > 0) "🔔 $unread" else "🔔"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            contentDescription = tr("Pusat Notifikasi", "Notification Centre")
            setPadding(dp(7), dp(5), dp(7), dp(5))
            background = GradientDrawable().apply {
                setColor(Color.argb(45, 255, 255, 255))
                cornerRadius = dp(12).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { showNotificationCentre() }
        }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(42)).apply { rightMargin = dp(6) })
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
                text = "⌂"
                textSize = 25f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                contentDescription = tr("Utama", "Home")
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    setColor(Color.argb(45, 255, 255, 255))
                    cornerRadius = dp(12).toFloat()
                }
                setOnClickListener { showHome() }
            }, 1, LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                rightMargin = dp(6)
            })
        }
        header.addView(titleRow)
        headerClockView = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.END
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.rgb(220, 246, 247))
            setPadding(0, dp(5), 0, dp(1))
            contentDescription = ui("Jam dan tarikh semasa")
        }
        header.addView(headerClockView, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        headerClockHandler.removeCallbacks(headerClockTicker)
        headerClockTicker.run()
        headerStepsView = TextView(this).apply {
            textSize = 12f
            gravity = Gravity.END
            setTextColor(Color.rgb(220, 246, 247))
            setPadding(0, dp(2), 0, dp(2))
            contentDescription = ui("Kiraan langkah hari ini")
            isClickable = true
            isFocusable = true
            setOnClickListener { showActivity() }
            val manager = getSystemService(SENSOR_SERVICE) as SensorManager
            val sensorAvailable = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null
            val permissionGranted = android.os.Build.VERSION.SDK_INT < 29 ||
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
            val steps = getSharedPreferences("medi_reminder_steps", MODE_PRIVATE).getLong(StepTrackingService.stepsKey(selectedPatientId, today), 0L)
            text = when {
                !sensorAvailable -> "👟  " + tr("Sensor langkah tidak tersedia", "Step sensor unavailable")
                !permissionGranted -> "👟  " + tr("Tekan untuk aktifkan kiraan langkah", "Tap to enable step counting")
                else -> "👟  $steps " + tr("langkah hari ini", "steps today")
            }
        }
        header.addView(headerStepsView, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        val pageMetaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        pageMetaRow.addView(TextView(this).apply {
            text = "MALAYSIA HEALTH  ·  $displayTitle"
            textSize = 13f
            maxLines = 2
            setTextColor(Color.rgb(220, 246, 247))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (titleText != "MYMEDIVIA") {
            pageMetaRow.addView(TextView(this).apply {
                text = "←  " + tr("Kembali", "Back")
                textSize = 12f
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = GradientDrawable().apply {
                    setColor(Color.argb(48, 255, 255, 255))
                    cornerRadius = dp(18).toFloat()
                    setStroke(dp(1), Color.argb(90, 255, 255, 255))
                }
                isClickable = true
                isFocusable = true
                contentDescription = tr("Kembali", "Back")
                setOnClickListener { goBack() }
            })
        }
        header.addView(pageMetaRow)

        val activeProfileLabel = TextView(this).apply {
            tag = "mymedivia_active_profile_label"
            text = "👤  Profil aktif: Memuatkan..."
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.argb(55, 255, 255, 255))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.argb(100, 255, 255, 255))
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { showPatients() }
        }
        header.addView(activeProfileLabel, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        lifecycleScope.launch {
            // Header rendering must never change or erase the user's selected profile.
            // A temporary/missing lookup is a display state, not permission to clear saved selection.
            val activePatient = if (selectedPatientId > 0L) {
                db.dao().allPatients().firstOrNull { it.id == selectedPatientId && !it.archived }
            } else null

            runOnUiThread {
                activeProfileLabel.text = when {
                    activePatient != null ->
                        "👤  ${ui("PROFIL AKTIF: ")}${activePatient.name}"
                    selectedPatientId > 0L ->
                        "👤  ${ui("PROFIL DIPILIH · SEMAKAN PROFIL")} "
                    else ->
                        "👤  ${ui("PROFIL AKTIF: BELUM DIPILIH  ·  Tekan untuk pilih")}"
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
    }

    private fun refreshActiveProfileLabel(root: View) {
        val label = root.findViewWithTag<TextView>("mymedivia_active_profile_label") ?: return
        lifecycleScope.launch {
            val activePatient = if (selectedPatientId > 0L) {
                db.dao().allPatients().firstOrNull { it.id == selectedPatientId && !it.archived }
            } else null
            runOnUiThread {
                label.text = when {
                    activePatient != null ->
                        "👤  ${ui("PROFIL AKTIF: ")}${activePatient.name}"
                    selectedPatientId > 0L ->
                        "👤  ${ui("PROFIL DIPILIH · SEMAKAN PROFIL")} "
                    else ->
                        "👤  ${ui("PROFIL AKTIF: BELUM DIPILIH  ·  Tekan untuk pilih")}"
                }
            }
        }
    }

    private fun goBack(): Boolean {
        if (pageHistory.isEmpty()) return false
        val previous = pageHistory.removeLast()
        currentRootView = previous.first
        currentPageTitle = previous.second
        currentPageKey = previous.third
        setContentView(previous.first)
        // Back restores an older view snapshot; refresh its profile indicator from the
        // current persisted selection instead of showing the profile captured earlier.
        refreshActiveProfileLabel(previous.first)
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

    private fun dangerButton(text: String, action: () -> Unit) {
        val b = TextView(this).apply {
            this.text = ui(text)
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(15), dp(18), dp(15))
            minHeight = dp(56)
            background = GradientDrawable().apply {
                setColor(Color.rgb(174, 45, 45))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.rgb(145, 32, 32))
            }
            elevation = dp(2).toFloat()
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }
        body.addView(b, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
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
        val normalized = hint.lowercase(Locale.ROOT)
        val isDate = normalized.contains("tarikh") || normalized.contains("date")
        val isTime = normalized.contains("masa") || normalized.contains("waktu") || normalized.contains("time")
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
            if (android.os.Build.VERSION.SDK_INT >= 21) elevation = dp(1).toFloat()
        }
        if (isDate || isTime) {
            edit.isFocusable = false
            edit.isClickable = true
            edit.setOnClickListener {
                fun chooseTime(after: (() -> Unit)? = null) {
                    val now = java.util.Calendar.getInstance()
                    TimePickerDialog(this, { _, hour, minute ->
                        val chosen = String.format(Locale.US, "%02d:%02d", hour, minute)
                        val current = edit.text.toString().trim()
                        edit.setText(if (isDate && current.contains(" ")) current.substringBefore(" ") + " " + chosen
                            else if (isDate && !current.isBlank()) current + " " + chosen
                            else chosen)
                        after?.invoke()
                    }, now.get(java.util.Calendar.HOUR_OF_DAY), now.get(java.util.Calendar.MINUTE), true).show()
                }
                if (isDate) {
                    val today = java.util.Calendar.getInstance()
                    DatePickerDialog(this, { _, year, month, day ->
                        val dateValue = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)
                        if (isTime) {
                            edit.setText(dateValue)
                            chooseTime()
                        } else edit.setText(dateValue)
                    }, today.get(java.util.Calendar.YEAR), today.get(java.util.Calendar.MONTH),
                        today.get(java.util.Calendar.DAY_OF_MONTH)).show()
                } else chooseTime()
            }
        }
        body.addView(edit, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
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
        // Master profile and currently selected profile are separate concepts.
        // Never force the user back to the master profile when a valid family member was selected.
        val masterKey = "offline_profile_patient_id_$uid"
        val selectedKey = "selected_patient_id_$uid"
        val patients = db.dao().patients(uid).first().filter { !it.archived }
        val masterId = prefs.getLong(masterKey, 0L)
            .takeIf { id -> id > 0L && patients.any { it.id == id } }
            ?: patients.firstOrNull()?.id
        val savedSelection = prefs.getLong(selectedKey, 0L)
            .takeIf { id -> id > 0L && patients.any { it.id == id } }
            ?: prefs.getLong("selected_patient_id", 0L)
                .takeIf { id -> id > 0L && patients.any { it.id == id } }
        val profile = patients.firstOrNull { it.id == savedSelection }
            ?: patients.firstOrNull { it.id == masterId }
            ?: run {
                val id = db.dao().addPatient(Patient(name = name.ifBlank { "Profil Saya" }, ownerUid = uid))
                db.dao().patients(uid).first().firstOrNull { it.id == id && !it.archived }
            }
        if (profile != null) {
            if (masterId == null) prefs.edit().putLong(masterKey, profile.id).apply()
            selectedPatientId = profile.id
            prefs.edit().putLong(selectedKey, profile.id).putLong("selected_patient_id", profile.id).apply()
        }
        return profile
    }

    private fun selectPatientProfile(patient: Patient) {
        // Do not let Back restore a page snapshot belonging to the previous profile.
        pageHistory.clear()
        currentRootView = null
        selectedPatientId = patient.id
        val editor = getSharedPreferences("medi_reminder", MODE_PRIVATE).edit()
            .putLong("selected_patient_id", patient.id)
        activeAccountUid?.takeIf { it.isNotBlank() }?.let { uid ->
            editor.putLong("selected_patient_id_$uid", patient.id)
        }
        editor.apply()
    }

    private fun currentLanguage(): String =
        getSharedPreferences("medi_reminder", MODE_PRIVATE).getString("app_language", "ms") ?: "ms"

    private fun displayLocale(): Locale = if (currentLanguage() == "en") Locale.UK else Locale("ms", "MY") // Perak dialect uses Malaysian Malay locale for dates and numbers.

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
        "PROFIL AKTIF: " to "ACTIVE PROFILE: ",
        "Kiraan menggunakan sensor langkah telefon. Untuk peringkat ini, bacaan dikemas kini ketika skrin aktiviti dibuka sahaja; ia bukan pemantauan latar belakang sepanjang hari. Bacaan bermula apabila pemantauan kali pertama diaktifkan pada hari tersebut." to "Step counting uses the phone's step sensor. At this stage, readings update only while the Activity screen is open; this is not all-day background monitoring. Counting begins when tracking is first enabled on that day.",
        "Sedang menunggu sensor langkah…" to "Waiting for step sensor…",
        "Tarikh lawatan" to "Visit date",
        "Nama klinik / hospital" to "Clinic / hospital name",
        "Berat (kg)" to "Weight (kg)",
        "Tinggi (cm)" to "Height (cm)",
        "Tekanan sistolik (mmHg)" to "Systolic pressure (mmHg)",
        "Tekanan diastolik (mmHg)" to "Diastolic pressure (mmHg)",
        "Nadi (bpm)" to "Pulse (bpm)",
        "Glukosa (mmol/L)" to "Glucose (mmol/L)",
        "Jenis glukosa: rawak / puasa / sebelum / selepas makan" to "Glucose type: random / fasting / before / after meal",
        "HbA1c (%)" to "HbA1c (%)",
        "Tarikh ujian HbA1c" to "HbA1c test date",
        "Lilitan pinggang (cm)" to "Waist circumference (cm)",
        "Perubahan ubat / arahan doktor" to "Medication changes / doctor's instructions",
        "Catatan klinik / keputusan ujian" to "Clinic notes / test results",
        "Tarikh susulan" to "Follow-up date",
        "Telefon ini tidak mempunyai sensor kiraan langkah." to "This phone does not have a step-counting sensor.",
        "Benarkan akses aktiviti" to "Allow activity access",
        "Kembali" to "Back",
        "Nama: " to "Name: ",
        "Jenis darah: " to "Blood type: ",
        "Belum dinyatakan" to "Not specified",
        " (isytihar pengguna; belum disahkan)" to " (user-declared; not verified)",
        "Waris: " to "Emergency contact: ",
        "Belum diisi" to "Not provided",
        "Telefon waris: " to "Emergency contact phone: ",
        "Kemaskini Maklumat Kecemasan" to "Update Emergency Information",
        "Nama waris" to "Emergency contact name",
        "Telefon waris" to "Emergency contact phone",
        "Maklumat waris" to "Emergency contact details",
        "Rekod Alahan" to "Allergy Records",
        "Belum ada alahan direkodkan. Rekodkan alahan yang diketahui; jangan anggap kosong sebagai tiada alahan." to "No allergies have been recorded. Add any known allergies; an empty list does not mean there are no allergies.",
        "Reaksi: " to "Reaction: ",
        "Tahap: " to "Severity: ",
        "Tidak dinyatakan" to "Not specified",
        "＋ Tambah Alahan" to "＋ Add Allergy",
        "Alahan (ubat/makanan/bahan)" to "Allergy (medicine/food/substance)",
        "Reaksi" to "Reaction",
        "Tahap (ringan/sederhana/teruk/tidak pasti)" to "Severity (mild/moderate/severe/unknown)",
        "Catatan" to "Notes",
        "Tambah alahan" to "Add Allergy",
        "Sejarah Perubatan" to "Medical History",
        "Belum ada sejarah perubatan direkodkan." to "No medical history has been recorded.",
        "Tarikh: " to "Date: ",
        "＋ Tambah Sejarah" to "＋ Add History",
        "Keadaan/penyakit" to "Condition/illness",
        "Tarikh diagnosis (pilihan)" to "Diagnosis date (optional)",
        "Tambah sejarah perubatan" to "Add Medical History",
        "Cuaca Semasa" to "Current Weather",
        "Lokasi hanya digunakan apabila anda menekan semak cuaca. Aplikasi tidak menjejak lokasi secara berterusan. Sambungan internet diperlukan untuk mendapatkan ramalan." to "Your location is used only when you request a weather check. The app does not track your location continuously. An internet connection is required to retrieve the forecast.",
        "Sedang mendapatkan lokasi anggaran daripada telefon…" to "Getting an approximate location from your phone…",
        "Tidak dapat mendapatkan lokasi. Semak tetapan lokasi telefon." to "Unable to get your location. Check your phone's location settings.",
        "Maklumat cuaca tidak dapat diperoleh. Semak sambungan internet dan cuba lagi." to "Weather information is unavailable. Check your internet connection and try again.",
        "Koordinat anggaran: %.3f, %.3f" to "Approximate coordinates: %.3f, %.3f",
        "Suhu: " to "Temperature: ",
        "Terasa seperti: " to "Feels like: ",
        "Kelembapan: " to "Humidity: ",
        "Hujan semasa: " to "Current precipitation: ",
        "Angin: " to "Wind: ",
        "Kebarangkalian hujan maksimum hari ini: " to "Maximum chance of rain today: ",
        "Sumber: Open-Meteo. Data ramalan boleh berubah dan bukan amaran rasmi cuaca." to "Source: Open-Meteo. Forecast data may change and is not an official weather warning.",
        "Nota & Arkib Dokumen Kesihatan" to "Health Documents & Archive",
        "Simpan gambar arahan doktor, surat klinik, keputusan makmal dan nota kesihatan. Gambar asal serta maklumat lawatan disimpan pada telefon untuk rujukan kemudian." to "Save photos of doctors' instructions, clinic letters, lab results and health notes. Original images and visit details are stored on this phone for future reference.",
        "📷 Ambil Gambar Dengan Kamera" to "📷 Take Photo with Camera",
        "＋ Pilih Gambar Dari Galeri" to "＋ Choose Image from Gallery",
        "Cari tajuk, klinik, kategori atau nota" to "Search title, clinic, category or notes",
        "Belum ada dokumen disimpan." to "No documents saved yet.",
        "Tiada dokumen sepadan dengan carian." to "No documents match your search.",
        "Tarikh lawatan: " to "Visit date: ",
        "Tempat: " to "Facility: ",
        "Lihat nota & dokumen" to "View Notes & Document",
        "Padam dokumen" to "Delete Document",
        "Padam dokumen?" to "Delete document?",
        "Gambar asal dan nota dokumen ini akan dipadam daripada telefon." to "The original image and notes for this document will be deleted from this phone.",
        "Kebenaran aktiviti tidak diberi." to "Activity permission was not granted.",
        "Kebenaran lokasi tidak diberi. Cuaca sekitar tidak dapat disemak." to "Location permission was not granted. Local weather cannot be checked.",
        "Kamera tidak dapat dibuka. Sila cuba pilih gambar dari galeri." to "The camera could not be opened. Please choose an image from the gallery instead.",
        "Gagal menyimpan gambar dokumen." to "Failed to save the document image.",
        "Sedang menunggu sensor langkah…" to "Waiting for step sensor…"
    )

    private fun ui(text: String): String = when (currentLanguage()) {
        "en" -> englishUi[text] ?: text
        "ms_perak" -> perakUi[text] ?: perakize(text)
        else -> text
    }

    private fun showNotificationCentre(categoryFilter: String? = null) {
        base(tr("Pusat Notifikasi", "Notification Centre"))
        val notifications = NotificationHistory.all(this, selectedPatientId)
        val unreadCount = notifications.count { !it.read }
        card(tr("Jumlah notifikasi: ${notifications.size} · Belum dibaca: $unreadCount", "Notifications: ${notifications.size} · Unread: $unreadCount"))
        button(tr("Tandakan semua sebagai dibaca", "Mark all as read")) {
            NotificationHistory.markAllRead(this, selectedPatientId)
            showNotificationCentre(categoryFilter)
        }
        button(tr("Kosongkan sejarah profil ini", "Clear this profile's history")) {
            AlertDialog.Builder(this)
                .setTitle(tr("Kosongkan sejarah notifikasi?", "Clear notification history?"))
                .setMessage(tr("Rekod notifikasi profil aktif akan dipadam.", "Notification history for the active profile will be deleted."))
                .setNegativeButton(tr("Batal", "Cancel"), null)
                .setPositiveButton(tr("Padam", "Delete")) { _, _ ->
                    NotificationHistory.clear(this, selectedPatientId)
                    showNotificationCentre()
                }.show()
        }
        label(tr("TAPIS KATEGORI", "FILTER CATEGORY"))
        listOf("SEMUA", "UBAT", "TEMUJANJI", "KESIHATAN", "SISTEM").forEach { category ->
            button(if (category == "SEMUA") tr("Semua", "All") else category) {
                showNotificationCentre(if (category == "SEMUA") null else category)
            }
        }
        val visible = if (categoryFilter == null) notifications else notifications.filter { it.category == categoryFilter }
        if (visible.isEmpty()) {
            card(tr("Belum ada notifikasi untuk profil ini.", "No notifications for this profile yet."))
            return
        }
        visible.forEach { item ->
            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(15), dp(13), dp(15), dp(13))
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(15).toFloat()
                    setStroke(dp(1), themeBorder)
                }
            }
            panel.addView(TextView(this).apply {
                text = item.title
                textSize = 16f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(ink)
            })
            panel.addView(TextView(this).apply {
                text = item.message
                textSize = 14f
                setTextColor(ink)
                setPadding(0, dp(6), 0, dp(5))
            })
            panel.addView(TextView(this).apply {
                text = "${NotificationHistory.dateLabel(item.timestamp)} · " +
                    if (item.read) tr("Dibaca", "Read") else tr("Belum dibaca", "Unread")
                textSize = 12f
                setTextColor(muted)
            })
            if (item.category == "UBAT" && item.title.startsWith("Peringatan ubat:", ignoreCase = true)) {
                panel.addView(TextView(this).apply {
                    text = tr("✓  DAH AMBIL / MAKAN", "✓  TAKEN")
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    background = rounded(green, dp(12).toFloat())
                    setOnClickListener {
                        lifecycleScope.launch {
                            val medicineName = item.title.substringAfter(":", "").trim()
                            val medicines = db.dao().medicines(selectedPatientId).first()
                            val medicine = medicines.firstOrNull {
                                medicineName.contains(it.name, ignoreCase = true) ||
                                    it.name.contains(medicineName, ignoreCase = true)
                            }
                            val availableTimes = medicine?.time?.split(',', ';', '\n')?.map { it.trim() }
                                ?.filter { it.matches(Regex("""(?:[01]\d|2[0-3]):[0-5]\d""")) }.orEmpty()
                            val scheduledTime = item.scheduledTime.takeIf { it in availableTimes }
                                ?: availableTimes.minByOrNull { time ->
                                    val parts = time.split(':').map { it.toInt() }
                                    val eventTime = SimpleDateFormat("HH:mm", Locale.US).format(java.util.Date(item.timestamp))
                                    val eventParts = eventTime.split(':').map { it.toInt() }
                                    val scheduledMinutes = parts[0] * 60 + parts[1]
                                    val eventMinutes = eventParts[0] * 60 + eventParts[1]
                                    val difference = kotlin.math.abs(scheduledMinutes - eventMinutes)
                                    minOf(difference, 1440 - difference)
                                }
                            if (medicine == null || scheduledTime == null) {
                                runOnUiThread {
                                    Toast.makeText(this@MainActivity, tr("Ubat atau waktu tidak dapat dipadankan. Sila semak senarai ubat.", "Could not match medicine or scheduled time. Check the medicine list."), Toast.LENGTH_LONG).show()
                                }
                            } else {
                                confirmMedicineIntake(medicine, scheduledTime) {
                                    NotificationHistory.markRead(this@MainActivity, selectedPatientId, item.id)
                                    showNotificationCentre(categoryFilter)
                                }
                            }
                        }
                    }
                })
            }
            panel.addView(TextView(this).apply {
                text = tr("Lihat butiran", "View details")
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(green)
                setPadding(0, dp(10), 0, dp(4))
                setOnClickListener {
                    NotificationHistory.markRead(this@MainActivity, selectedPatientId, item.id)
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(item.title)
                        .setMessage("${item.message}\n\n${NotificationHistory.dateLabel(item.timestamp)}")
                        .setPositiveButton(tr("Tutup", "Close"), null)
                        .show()
                }
            })
            panel.addView(TextView(this).apply {
                text = tr("Padam notifikasi", "Delete notification")
                textSize = 12f
                setTextColor(Color.rgb(170, 65, 65))
                setPadding(0, dp(6), 0, 0)
                setOnClickListener {
                    NotificationHistory.delete(this@MainActivity, selectedPatientId, item.id)
                    showNotificationCentre(categoryFilter)
                }
            })
            body.addView(panel, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        }
    }

    private fun showSettings() {
        base(tr("Tetapan", "Settings"))
        label(tr("MAKLUMAT APLIKASI", "APP INFORMATION"))
        button(tr("Tentang MYMEDIVIA", "About MYMEDIVIA")) { showAboutApp() }
        label(tr("PENGURUSAN PROFIL", "PROFILE MANAGEMENT"))
        button(tr("Urus Profil Pesakit", "Manage Patient Profiles")) { showPatients() }
        label(tr("KESELAMATAN APLIKASI", "APP SECURITY"))
        card(if (securityPrefs.getBoolean("biometric_lock_enabled", false)) "Kunci peranti aktif. Pengesahan diperlukan apabila aplikasi dibuka semula." else "Kunci peranti pilihan. Tiada akaun atau kata laluan MYMEDIVIA diperlukan.")
        configureBiometricLock()
        label(tr("BAHASA APLIKASI", "APP LANGUAGE"))
        card(tr("Pilih bahasa yang hendak digunakan dalam aplikasi.", "Choose the language to use in the app."))
        button(tr("Bahasa Melayu", "Bahasa Melayu") + if (currentLanguage() == "ms") " ✓" else "") {
            getSharedPreferences("medi_reminder", MODE_PRIVATE).edit().putString("app_language", "ms").apply()
            pageHistory.clear()
            currentRootView = null
            ReminderScheduler.scheduleDailyHealthTips(this)
            showSettings()
        }
        button("English (UK)" + if (currentLanguage() == "en") " ✓" else "") {
            getSharedPreferences("medi_reminder", MODE_PRIVATE).edit().putString("app_language", "en").apply()
            pageHistory.clear()
            currentRootView = null
            ReminderScheduler.scheduleDailyHealthTips(this)
            showSettings()
        }
        button("Loghat Perak – Mod Ceria" + if (currentLanguage() == "ms_perak") " ✓" else "") {
            getSharedPreferences("medi_reminder", MODE_PRIVATE).edit().putString("app_language", "ms_perak").apply()
            pageHistory.clear()
            currentRootView = null
            ReminderScheduler.scheduleDailyHealthTips(this)
            showSettings()
        }
        label(tr("NASIHAT & INSPIRASI KESIHATAN", "HEALTH ADVICE & INSPIRATION"))
        val healthTipsEnabled = securityPrefs.getBoolean("health_tips_enabled", false)
        card(if (healthTipsEnabled) tr(
            "Terima empat notifikasi sehari yang menggabungkan nasihat kesihatan umum dan kata-kata inspirasi. Jadual: 7:00 pagi, 12:30 tengah hari, 6:00 petang dan 9:00 malam. Anda boleh hidupkan atau matikan bila-bila masa.",
            "Receive four daily notifications with general health advice and thoughtful encouragement. Schedule: 7:00 AM, 12:30 PM, 6:00 PM and 9:00 PM. You can turn them on or off at any time."
        ) else tr("Peringatan tips kesihatan dimatikan.", "Health-tip reminders are turned off."))
        button(if (healthTipsEnabled) tr("OFF – Matikan Notifikasi Kesihatan", "OFF – Turn Off Health Notifications") else tr("ON – Terima Nasihat & Inspirasi", "ON – Receive Health Advice & Inspiration")) {
            val enabled = !healthTipsEnabled
            securityPrefs.edit().putBoolean("health_tips_enabled", enabled).apply()
            if (enabled) ReminderScheduler.scheduleDailyHealthTips(this) else ReminderScheduler.cancelDailyHealthTips(this)
            showSettings()
        }
        label(tr("UJI ALARM & NOTIFIKASI", "ALARM & NOTIFICATION TEST"))
        card(tr(
            "Tekan butang ini untuk menjadualkan notifikasi ujian dalam kira-kira 10 saat. Pastikan kebenaran notifikasi telefon dibenarkan.",
            "Schedule a test notification in about 10 seconds. Make sure phone notifications are allowed."
        ))
        button(tr("Uji Alarm Sekarang", "Test Alarm Now")) {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    510
                )
                Toast.makeText(this, tr(
                    "Benarkan notifikasi, kemudian tekan Uji Alarm sekali lagi.",
                    "Allow notifications, then tap Test Alarm again."
                ), Toast.LENGTH_LONG).show()
            } else {
                ReminderScheduler.scheduleTestAlarm(this)
                Toast.makeText(this, tr(
                    "Ujian alarm dijadualkan. Tunggu kira-kira 10 saat.",
                    "Test alarm scheduled. Wait about 10 seconds."
                ), Toast.LENGTH_LONG).show()
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            val alarmManager = getSystemService(ALARM_SERVICE) as android.app.AlarmManager
            val exactAllowed = alarmManager.canScheduleExactAlarms()
            label(tr("KETEPATAN PERINGATAN UBAT", "MEDICATION ALARM PRECISION"))
            card(if (exactAllowed)
                tr("Akses alarm tepat dibenarkan.", "Exact-alarm access is allowed.")
            else
                tr("Akses alarm tepat belum dibenarkan. Android mungkin melengahkan peringatan ketika mod jimat bateri.",
                    "Exact-alarm access is not allowed. Android may defer reminders while battery-saving modes are active."))
            if (!exactAllowed) button(tr("Benarkan Alarm Tepat", "Allow Exact Alarms")) {
                runCatching {
                    startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:$packageName")))
                }.onFailure {
                    Toast.makeText(this, tr("Tetapan alarm tepat tidak dapat dibuka.", "Could not open exact-alarm settings."), Toast.LENGTH_LONG).show()
                }
            }
        }
        label(tr("KEKALKAN ALARM SEMASA STANDBY", "KEEP ALARMS ACTIVE IN STANDBY"))
        val powerManager = getSystemService(POWER_SERVICE) as android.os.PowerManager
        val batteryExempt = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M ||
            powerManager.isIgnoringBatteryOptimizations(packageName)
        card(if (batteryExempt)
            tr("MYMEDIVIA dikecualikan daripada pengoptimuman bateri Android. Semak juga tetapan pengurusan bateri/Auto-start HiOS.",
                "MYMEDIVIA is exempt from Android battery optimization. Also check HiOS battery management/Auto-start settings.")
        else
            tr("Pengoptimuman bateri masih boleh mengehadkan kerja latar belakang pada sesetengah telefon. Untuk kebolehpercayaan terbaik, benarkan MYMEDIVIA berjalan tanpa sekatan bateri dan aktifkan Auto-start jika tersedia.",
                "Battery optimization may restrict background work on some phones. For best reliability, allow MYMEDIVIA unrestricted battery use and enable Auto-start if available."))
        button(tr("Buka Tetapan Pengoptimuman Bateri", "Open Battery Optimization Settings")) {
            runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.onFailure {
                Toast.makeText(this, tr("Tetapan bateri tidak dapat dibuka.", "Could not open battery settings."), Toast.LENGTH_LONG).show()
            }
        }
        label(tr("SUARA PERINGATAN", "VOICE REMINDERS"))
        val voiceEnabled = securityPrefs.getBoolean("voice_reminders_enabled", false)
        card(if (voiceEnabled) tr("Suara peringatan diaktifkan. Peringatan akan dibacakan mengikut bahasa pilihan.", "Voice reminders are enabled. Reminders will be spoken in the selected language.") else tr("Suara peringatan dimatikan. Anda masih menerima notifikasi biasa.", "Voice reminders are disabled. You will still receive regular notifications."))
        button(if (voiceEnabled) tr("Matikan Suara Peringatan", "Turn Off Voice Reminders") else tr("Aktifkan Suara Peringatan", "Enable Voice Reminders")) {
            securityPrefs.edit().putBoolean("voice_reminders_enabled", !voiceEnabled).apply()
            showSettings()
        }
        button(tr("Dengar Contoh Suara", "Play Voice Sample")) { playVoicePreview() }
        label(tr("TEMA APLIKASI", "APP THEME"))
        card(tr("Pilih warna paparan MYMEDIVIA. Tema boleh ditukar pada bila-bila masa dan tidak mengubah rekod pesakit.", "Choose the MYMEDIVIA colour style. You can change themes at any time; patient records are not affected."))
        val themes = listOf(
            Triple("malaysia_elegant", tr("Malaysia Elegan", "Malaysia Elegance"), Color.rgb(11, 107, 79)),
            Triple("lavender", tr("Lavender", "Lavender"), Color.rgb(130, 98, 190)),
            Triple("midnight", tr("Biru Malam", "Midnight Blue"), Color.rgb(75, 125, 190))
        )
        themes.forEach { (key, title, swatch) ->
            button((if (themeId == key) "✓  " else "○  ") + "●  " + title) {
                securityPrefs.edit().putString("app_theme", key).apply()
                window.statusBarColor = darkGreen
                window.navigationBarColor = darkGreen
                showSettings()
            }
        }
        button(tr("Kembali", "Back")) { goBack() }
    }

    private fun playVoicePreview() {
        previewTts?.stop()
        previewTts?.shutdown()
        previewTts = TextToSpeech(this) { status ->
            if (status != TextToSpeech.SUCCESS) {
                Toast.makeText(this, tr(
                    "Enjin suara tidak dapat dimulakan. Semak tetapan Text-to-Speech telefon.",
                    "The speech engine could not start. Check the phone's Text-to-Speech settings."
                ), Toast.LENGTH_LONG).show()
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
                Toast.makeText(this, if (languageCode == "en")
                    "English voice data is not available on this phone. Install English (UK) voice data in Text-to-Speech settings."
                else if (currentLanguage() == "ms_perak")
                    "Suara asas Bahasa Melayu digunakan untuk Loghat Perak. Pasang data suara Bahasa Melayu dalam tetapan Text-to-Speech."
                else
                    "Suara Bahasa Melayu belum tersedia pada telefon ini. Pasang data suara Bahasa Melayu dalam tetapan Text-to-Speech.",
                    Toast.LENGTH_LONG).show()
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

    private fun startFirstRunBackupRestore() {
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

    private fun showFirstRunRegistration() {
        base("Pendaftaran Profil Pertama")
        label("PROFIL PEMILIK")
        card("Daftar profil pertama untuk mula menggunakan MYMEDIVIA. Tiada login, ID atau kata laluan diperlukan.")
        card("Sudah ada salinan backup? Pulihkan rekod selepas pemasangan semula sebelum mendaftar profil baharu.")
        button("Pulihkan Backup Terdahulu") { startFirstRunBackupRestore() }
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
                val existing = db.dao().patients(uid).first().firstOrNull { !it.archived }
                val patientId = if (existing != null) {
                    db.dao().updatePatient(existing.copy(name=fullName, phone=phone.text.toString().trim(),
                        clinic=clinic.text.toString().trim(), notes=notes.text.toString().trim(), bloodGroup=(bloodGroup.selectedItem as? String ?: "").takeUnless { it == "Tidak dinyatakan" } ?: ""))
                    existing.id
                } else {
                    db.dao().addPatient(Patient(name=fullName, phone=phone.text.toString().trim(),
                        clinic=clinic.text.toString().trim(), notes=notes.text.toString().trim(), ownerUid=uid, bloodGroup=(bloodGroup.selectedItem as? String ?: "").takeUnless { it == "Tidak dinyatakan" } ?: ""))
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


    // MYMEDIVIA AI provider bridge: local-first, with explicit hand-off to compatible installed apps.
    private data class AiProvider(val id: String, val title: String, val packageName: String = "")

    private fun availableAiProviders(): List<AiProvider> {
        val providers = listOf(
            AiProvider("local", "MYMEDIVIA Smart Parser (luar talian)"),
            AiProvider("copilot", "Microsoft Copilot", "com.microsoft.copilot"),
            AiProvider("claude", "Claude", "com.anthropic.claude"),
            AiProvider("perplexity", "Perplexity", "ai.perplexity.app.android")
        )
        return providers.filter { provider ->
            provider.id == "local" || runCatching {
                if (android.os.Build.VERSION.SDK_INT >= 33) {
                    packageManager.getPackageInfo(provider.packageName, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    packageManager.getPackageInfo(provider.packageName, 0)
                }
            }.isSuccess
        }
    }

    private fun selectedAiProvider(): AiProvider {
        val id = securityPrefs.getString("ai_provider_id", "local") ?: "local"
        return availableAiProviders().firstOrNull { it.id == id } ?: availableAiProviders().first()
    }

    private fun showAiHub() {
        base("MYMEDIVIA AI")
        val installedModel = AiLocalEngine.installedModel(this)
        card("Pembantu AI MYMEDIVIA mengutamakan pemprosesan setempat. Model offline pilihan boleh dipasang melalui Tetapan AI.")
        card(if (installedModel != null) "AI OFFLINE: MODEL TERSEDIA · ${installedModel.length() / (1024L * 1024L)} MB" else "AI OFFLINE: SMART PARSER AKTIF · Model generatif belum dipasang.")
        val provider = selectedAiProvider()
        card("Penyedia luar pilihan: ${provider.title}. Rekod kesihatan tidak dihantar secara automatik.")
        menuButton("💊", "Medical Draft AI", "Susun maklumat ubat sebagai draf untuk semakan") { aiMedicationDraft() }
        menuButton("📈", "AI Health Insights", "Analisis trend rekod kesihatan profil aktif") { showAiHealthInsights() }
        menuButton("📑", "AI Health Report", "Rumusan laporan kesihatan pintar") { showAiHealthReport() }
        menuButton("🧠", "Personal Health Assistant", "Pembantu peribadi berdasarkan rekod profil aktif") { showHealthChat() }
        menuButton("🔎", "Predictive Health Analytics", "Arah perubahan rekod, bukan ramalan penyakit") { showAiPredictiveAnalytics() }
        menuButton("💊", "Medication Intelligence", "Semak kelengkapan dan nama ubat berulang") { showAiMedicationIntelligence() }
        menuButton("📄", "Smart Medical Document AI", "OCR dokumen dan semakan sebelum simpan") { showHealthDocuments() }
        menuButton("🎙️", "Voice Health Assistant", "Tanya soalan menggunakan suara") { startVoiceHealthAssistant() }
        menuButton("🏃", "Lifestyle & Fitness AI", "Ringkasan aktiviti profil aktif") { showAiFitnessInsights() }
        menuButton("📱", "Advanced Offline AI", "Status dan pengurusan model setempat") { showAdvancedOfflineAi() }
        menuButton("💬", "Ask About Health AI", "Tanya soalan kesihatan atau fahami rekod") { showHealthChat() }
        menuButton("⚙️", "Tetapan Penyedia AI", "Pilih penyedia yang tersedia pada telefon") { showAiSettings() }
        button("Kembali ke Utama") { showHome() }
    }


    private var pendingVoiceQuestion: String = ""

    private fun showAiPredictiveAnalytics() {
        if (!requirePatient()) return
        base("Predictive Health Analytics")
        card("Fasa 5 · Analisis arah perubahan rekod berdasarkan tarikh dan unit yang sama. Fungsi ini tidak meramal penyakit, risiko atau hasil rawatan.")
        lifecycleScope.launch {
            val records = db.dao().records(selectedPatientId).first()
            runOnUiThread {
                val summaries = AdvancedAiFeatures.summarizeTrends(records)
                if (summaries.isEmpty()) card("Belum ada rekod untuk dianalisis.")
                summaries.forEach { item ->
                    label(item.category)
                    card("Rekod: ${item.count}\nTerkini: ${item.latestValue}\nArah rekod: ${item.direction}\n\n${item.note}")
                }
                card("Semak ketepatan tarikh, unit dan kaedah pengukuran. Bincang sebarang perubahan yang membimbangkan dengan doktor.")
            }
        }
        button("Kembali ke MYMEDIVIA AI") { showAiHub() }
    }

    private fun showAiMedicationIntelligence() {
        if (!requirePatient()) return
        base("Medication Intelligence")
        card("Fasa 6 · Semakan pentadbiran rekod sahaja. Sistem menyemak nama berulang dan maklumat asas yang kosong. Ia tidak menyemak interaksi bahan aktif atau menentukan dos yang betul.")
        lifecycleScope.launch {
            val medicines = db.dao().medicines(selectedPatientId).first()
            runOnUiThread {
                AdvancedAiFeatures.reviewMedicationList(medicines).forEach { item ->
                    label(item.title)
                    card(item.details + "\n\nSemakan profesional diperlukan.")
                }
                card("Jangan ubah dos atau hentikan ubat berdasarkan semakan automatik ini. Sahkan maklumat dengan label preskripsi, doktor atau ahli farmasi.")
            }
        }
        button("Kembali ke MYMEDIVIA AI") { showAiHub() }
    }

    private fun startVoiceHealthAssistant() {
        if (!requirePatient()) return
        val intent = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, if (displayLocale().language == "en") "en-US" else "ms-MY")
            putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Tanya soalan kesihatan dalam Bahasa Melayu atau English")
        }
        runCatching { startActivityForResult(intent, 8121) }.onFailure {
            Toast.makeText(this, "Pengecaman suara tidak tersedia pada peranti ini. Anda masih boleh menaip soalan.", Toast.LENGTH_LONG).show()
            showHealthChat()
        }
    }

    private fun showAiFitnessInsights() {
        if (!requirePatient()) return
        base("Lifestyle & Fitness AI")
        card("Fasa 9 · Ringkasan aktiviti daripada rekod tempatan profil aktif. Angka ini bukan sasaran senaman atau penilaian perubatan.")
        lifecycleScope.launch {
            val sessions = db.fitnessDao().sessionsForProfile(selectedPatientId).first()
            val metrics = db.fitnessDao().metricsForProfile(selectedPatientId).first()
            runOnUiThread {
                card(AdvancedAiFeatures.summarizeFitness(sessions))
                if (metrics.isNotEmpty()) {
                    label("METRIK AKTIVITI TERKINI")
                    metrics.take(8).forEach { metric ->
                        card("${metric.metricType}: ${metric.value} ${metric.unit} · ${metric.recordedAt}")
                    }
                } else card("Tiada metrik aktiviti tambahan direkodkan.")
                card("Pastikan data sensor dan rekod manual tepat. Dapatkan nasihat profesional sebelum mengubah rutin aktiviti atas sebab kesihatan.")
            }
        }
        button("Kembali ke MYMEDIVIA AI") { showAiHub() }
    }

    private fun showAdvancedOfflineAi() {
        base("Advanced Offline AI")
        val model = AiLocalEngine.installedModel(this)
        card("Fasa 10 · Enjin Smart Parser dan analisis berasaskan peraturan boleh digunakan tanpa model generatif. Model LiteRT-LM disimpan dalam storan peribadi aplikasi.")
        card(AdvancedAiFeatures.offlineModelStatus(model))
        if (model != null) {
            button("Uji Model AI Offline") {
                lifecycleScope.launch {
                    val result = runCatching { AiLocalEngine.generate(this@MainActivity, "Balas ringkas dalam Bahasa Melayu Malaysia: model MYMEDIVIA sedia.") }
                    result.onSuccess { AlertDialog.Builder(this@MainActivity).setTitle("Ujian Model").setMessage(it).setPositiveButton("Tutup", null).show() }
                        .onFailure { Toast.makeText(this@MainActivity, "Model gagal dimuatkan: ${it.message}", Toast.LENGTH_LONG).show() }
                }
            }
            button("Buang Model Offline") {
                AlertDialog.Builder(this).setTitle("Buang model AI?")
                    .setMessage("Fail model setempat akan dipadam. Rekod kesihatan tidak terjejas.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Buang") { _, _ ->
                        AiLocalEngine.close()
                        val removed = model.delete()
                        Toast.makeText(this, if (removed) "Model AI dibuang." else "Model tidak dapat dibuang.", Toast.LENGTH_LONG).show()
                        showAdvancedOfflineAi()
                    }.show()
            }
        } else {
            button("Pasang / Ganti Model AI") { showAiSettings() }
        }
        button("Tetapan AI") { showAiSettings() }
        button("Kembali ke MYMEDIVIA AI") { showAiHub() }
    }

    private fun showAiHealthInsights() {
        if (!requirePatient()) return
        base("AI Health Insights")
        card("Analisis berdasarkan rekod yang dimasukkan untuk profil aktif sahaja. Perubahan bacaan bukan diagnosis dan tidak menentukan perubahan rawatan.")
        lifecycleScope.launch {
            val records = db.dao().records(selectedPatientId).first()
            runOnUiThread {
                if (records.isEmpty()) {
                    card("Belum ada rekod kesihatan untuk dianalisis.")
                } else {
                    val insights = HealthInsightsEngine.analyze(records.map {
                        HealthInsightsEngine.Reading(it.category, it.value, it.unit, it.recordedAt)
                    })
                    insights.forEach { item ->
                        label(item.category)
                        card(item.summary + if (item.caution.isBlank()) "" else "\n\n" + item.caution)
                    }
                    card("Nota: pastikan tarikh, unit dan cara pengukuran betul. Bincang perubahan yang membimbangkan dengan doktor atau ahli farmasi.")
                }
            }
        }
        button("Kembali ke MYMEDIVIA AI") { showAiHub() }
    }

    private fun showAiHealthReport() {
        if (!requirePatient()) return
        base("AI Health Report")
        card("Laporan pintar merumuskan rekod sedia ada. Ia tidak menggantikan laporan atau tafsiran klinikal.")
        lifecycleScope.launch {
            val patient = db.dao().allPatients().firstOrNull { it.id == selectedPatientId }
            val records = db.dao().records(selectedPatientId).first()
            val medicines = db.dao().medicines(selectedPatientId).first()
            val deterministic = HealthInsightsEngine.buildReport(
                patientName = patient?.name ?: "Profil aktif",
                readings = records.map { HealthInsightsEngine.Reading(it.category, it.value, it.unit, it.recordedAt) },
                medicineLines = medicines.map { "${it.name} — ${it.dose}; ${it.instructions}" }
            )
            val report = if (records.isNotEmpty() && AiLocalEngine.installedModel(this@MainActivity) != null) {
                runCatching {
                    AiLocalEngine.generate(
                        this@MainActivity,
                        HealthInsightsEngine.reportPrompt(deterministic)
                    )
                }.getOrElse { deterministic + "\n\nRumusan AI generatif tidak tersedia: ${it.message ?: "ralat model"}." }
            } else deterministic
            runOnUiThread {
                card(report)
                button("Kongsi laporan") {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, report)
                    }
                    startActivity(Intent.createChooser(share, "Kongsi laporan kesihatan"))
                }
                button("Kembali ke MYMEDIVIA AI") { showAiHub() }
            }
        }
    }

    private fun showAiSettings() {
        base("Tetapan Penyedia AI")
        val providers = availableAiProviders()
        val selected = selectedAiProvider()
        card("MYMEDIVIA hanya menyemak aplikasi yang mempunyai integrasi yang diketahui dan disokong. Android tidak menyediakan senarai universal semua aplikasi AI. Aplikasi luar akan dibuka berasingan; ia bukan model yang berjalan di dalam MYMEDIVIA.")
        label("PENYEDIA YANG DIKESAN")
        val providerNames = providers.map { it.title }
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, providerNames)
            setSelection(providers.indexOfFirst { it.id == selected.id }.coerceAtLeast(0))
        }
        body.addView(spinner, LayoutParams(-1, dp(52)))
        button("Simpan Penyedia AI") {
            val chosen = providers.getOrNull(spinner.selectedItemPosition) ?: providers.first()
            securityPrefs.edit().putString("ai_provider_id", chosen.id).apply()
            Toast.makeText(this, "Penyedia AI dipilih: ${chosen.title}", Toast.LENGTH_LONG).show()
            showAiSettings()
        }
        label("MODEL AI OFFLINE · LITERT-LM")
        val installed = AiLocalEngine.installedModel(this)
        card(if (installed != null) "MODEL DIPASANG · ${installed.length() / (1024L * 1024L)} MB\nModel berjalan pada telefon. Penggunaan RAM dan kelajuan bergantung pada model serta peranti." else "MODEL BELUM DIPASANG\nSmart Parser masih tersedia. Untuk sembang generatif offline, pilih fail .litertlm yang serasi.")
        button(if (installed != null) "Ganti Model AI Offline" else "Pasang Model AI Offline") {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(picker, PICK_AI_MODEL)
        }
        if (installed != null) {
            button("Buang Model AI Offline") {
                AlertDialog.Builder(this)
                    .setTitle("Buang model AI?")
                    .setMessage("Fail model sahaja akan dipadam. Rekod kesihatan, ubat dan profil tidak terjejas.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Buang") { _, _ ->
                        AiLocalEngine.close()
                        installed.delete()
                        showAiSettings()
                    }.show()
            }
        }
        card("Privasi: model offline dan konteks profil diproses pada telefon. Penyedia luar hanya menerima teks soalan selepas pengesahan anda; rekod pesakit tidak dilampirkan secara automatik.")
        card("AI memberi maklumat umum sahaja. Ia bukan diagnosis dan tidak boleh mengubah dos atau arahan rawatan.")
        button("Kembali ke MYMEDIVIA AI") { showAiHub() }
    }

    private fun handOffQuestionToSelectedAi(question: String): Boolean {
        val provider = selectedAiProvider()
        if (provider.id == "local") return false
        return runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, question)
                setPackage(provider.packageName)
            }
            startActivity(intent)
            true
        }.getOrElse {
            Toast.makeText(this, "Aplikasi ${provider.title} tidak dapat dibuka. Pilih penyedia lain atau gunakan mod setempat.", Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun showHealthChat() {
        base("Soal Jawab Kesihatan")
        card("Ask About Health AI. Mod setempat memberi panduan asas berdasarkan soalan dan rekod tersimpan pada profil aktif. Penyedia luar hanya menerima soalan yang anda hantar secara jelas; rekod pesakit tidak dilampirkan. Jawapan bukan diagnosis atau pengganti nasihat doktor/farmasi.")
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
        if (pendingVoiceQuestion.isNotBlank()) { question.setText(pendingVoiceQuestion); pendingVoiceQuestion = "" }
        button("Hantar soalan") {
            val q = question.text.toString().trim()
            if (q.isBlank()) {
                question.error = "Taip soalan dahulu"
                return@button
            }
            addMessage("Anda", q, true)
            question.setText("")
            val provider = selectedAiProvider()
            if (provider.id != "local") {
                AlertDialog.Builder(this)
                    .setTitle("Hantar kepada ${provider.title}?")
                    .setMessage("Soalan ini akan dihantar kepada aplikasi luar. Tiada rekod pesakit dilampirkan. Semak polisi privasi penyedia tersebut.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Teruskan") { _, _ ->
                        if (handOffQuestionToSelectedAi(q)) {
                            addMessage("MYMEDIVIA", "Aplikasi ${provider.title} dibuka. Jawapan akan dipaparkan di aplikasi tersebut, bukan di dalam MYMEDIVIA.", false)
                        }
                    }.show()
            } else {
                lifecycleScope.launch {
                    val reply = runCatching {
                        val model = AiLocalEngine.installedModel(this@MainActivity)
                        if (model == null) {
                            answerOfflineHealthQuestion(q)
                        } else {
                            val medicines = if (selectedPatientId > 0L) db.dao().medicines(selectedPatientId).first() else emptyList()
                            val records = if (selectedPatientId > 0L) db.dao().records(selectedPatientId).first() else emptyList()
                            val contextText = buildString {
                                appendLine("Rekod ubat profil aktif (data setempat):")
                                medicines.forEach { appendLine("- ${it.name}; dos direkod: ${it.dose}; masa: ${it.time}; arahan: ${it.instructions}") }
                                appendLine("Rekod kesihatan terkini:")
                                records.take(20).forEach { appendLine("- ${it.category}: ${it.value} ${it.unit}; tarikh: ${it.recordedAt}") }
                            }
                            AiLocalEngine.generate(
                                this@MainActivity,
                                "Anda ialah pembantu maklumat kesihatan MYMEDIVIA. Jawab dalam Bahasa Melayu Malaysia dengan jelas. Gunakan hanya konteks yang diberi; jika maklumat tiada, nyatakan tidak diketahui. Jangan membuat diagnosis, jangan cadangkan mula/henti ubat atau ubah dos. Untuk keputusan rawatan, arahkan pengguna berbincang dengan doktor atau ahli farmasi. Jika kecemasan, minta bantuan orang dewasa dipercayai dan perkhidmatan kecemasan.\n\nKONTEKS PROFIL AKTIF:\n<context>\n${contextText.take(12000)}\n</context>\nSOALAN:\n${q.take(2000)}"
                            )
                        }
                    }.getOrElse { error ->
                        "AI offline tidak dapat dimulakan: ${error.message ?: "ralat tidak diketahui"}. Semak keserasian fail model atau gunakan Smart Parser."
                    }
                    runOnUiThread { addMessage(if (AiLocalEngine.installedModel(this@MainActivity) != null) "MYMEDIVIA AI Offline" else "MYMEDIVIA Smart Parser", reply, false) }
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
            listOf("trend", "perubahan bacaan", "graf bacaan", "analisis bacaan").any { q.contains(it) } -> {
                if (records.isEmpty()) "Belum ada rekod kesihatan untuk membina analisis trend profil aktif."
                else {
                    val insights = HealthInsightsEngine.analyze(records.map {
                        HealthInsightsEngine.Reading(it.category, it.value, it.unit, it.recordedAt)
                    })
                    "Ringkasan trend rekod profil aktif:\n" + insights.joinToString("\n\n") {
                        "• ${it.category}: ${it.summary} ${it.caution}"
                    } + "\n\nIni perbandingan rekod sahaja, bukan diagnosis atau penilaian normal/abnormal."
                }
            }
            listOf("laporan kesihatan", "buat laporan", "ringkasan kesihatan").any { q.contains(it) } -> {
                val patient = db.dao().allPatients().firstOrNull { it.id == selectedPatientId }
                HealthInsightsEngine.buildReport(
                    patientName = patient?.name ?: "Profil aktif",
                    readings = records.map { HealthInsightsEngine.Reading(it.category, it.value, it.unit, it.recordedAt) },
                    medicineLines = medicines.map { "${it.name} — ${it.dose}; ${it.instructions}" }
                )
            }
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
                intArrayOf(themeSoft, Color.WHITE)).apply {
                cornerRadius = 20f
                setStroke(1, themeBorder)
            }
            elevation = 1.5f
        }
        welcome.addView(TextView(this).apply {
            text = "🇲🇾  ${ui("Selamat datang ke MYMEDIVIA")}"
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
        menuButton("💊", "Ubat & Rawatan", "Senarai ubat, waktu pengambilan, stok dan temu janji") { showMedicationHub() }
        menuButton("🗓️", tr("Kalendar & Jam", "Calendar & Clock"), tr("Agenda ubat, temu janji dan tarikh penting", "Medication, appointment and important-date agenda")) { showCalendarClock() }
        menuButton("✨", "MYMEDIVIA AI", "Draf ubat dan bantuan kesihatan pintar") { showAiHub() }
        menuButton("🩺", "Rekod & Pemantauan", "Bacaan kesihatan, trend dan laporan") { showHealthHub() }
        menuButton("🛡️", "Maklumat & Keselamatan Pesakit", "Kad kecemasan, alahan, sejarah dan vaksinasi") { showPatientSafetyHub() }
        menuButton("💡", "Bantuan Kesihatan & Data", "Panduan offline dan backup/pulihkan data") { showSupportHub() }
        menuButton("☾", "MYMEDIVIA IBADAH", "Waktu solat, kiblat, masjid, surau dan doa harian") { startActivity(Intent(this, IbadahActivity::class.java)) }
    }


    private fun showMedicationHub() {
        base("Ubat & Rawatan")
        menuButton("💊", "Senarai Ubat", "Daftar ubat dan tetapkan waktu peringatan") { showMedicines() }
        menuButton("📦", "Stok & Luput Ubat", "Semak kuantiti dan tarikh luput") { showMedicineStock() }
        menuButton("📅", "Temu Janji", "Jadual klinik dan peringatan") { showAppointments() }
        menuButton("📝", "Draf Senarai Ubat", "Susun maklumat ubat untuk disemak") { aiMedicationDraft() }
        button("Kembali ke Utama") { showHome() }
    }

    private fun showCalendarClock(initialDate: java.time.LocalDate = java.time.LocalDate.now()) {
        if (!requirePatient()) return
        MalaysiaCalendarData.loadCached(this)
        base(tr("Kalendar & Jam", "Calendar & Clock"))
        var selectedDate = initialDate
        var visibleMonth = java.time.YearMonth.from(initialDate)
        var weekOnly = false
        var selectedJurisdiction = "Semua Malaysia"
        val dateLabel = TextView(this).apply {
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(darkGreen)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val monthLabel = TextView(this).apply {
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(darkGreen)
            gravity = Gravity.CENTER
        }
        val calendarHost = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(8))
            background = rounded(Color.WHITE, dp(16).toFloat())
        }
        val agendaHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var cachedAppointments: List<Appointment> = emptyList()
        lateinit var renderCalendar: (List<Appointment>) -> Unit
        lateinit var renderAgenda: (List<Appointment>) -> Unit
        val jurisdictionPicker = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, MalaysiaCalendarData.jurisdictions)
            setSelection(0)
            onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    selectedJurisdiction = MalaysiaCalendarData.jurisdictions.getOrElse(position) { "Semua Malaysia" }
                    renderCalendar(cachedAppointments)
                    renderAgenda(cachedAppointments)
                }
            }
        }
        fun refreshLabels() {
            dateLabel.text = selectedDate.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, dd MMMM yyyy", Locale("ms", "MY")))
            monthLabel.text = visibleMonth.format(java.time.format.DateTimeFormatter.ofPattern("MMMM yyyy", Locale("ms", "MY")))
        }
        renderCalendar = { appointments ->
            calendarHost.removeAllViews()
            val weekdays = listOf("Isn", "Sel", "Rab", "Kha", "Jum", "Sab", "Ahd")
            val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            weekdays.forEach { name ->
                header.addView(TextView(this).apply {
                    text = name; gravity = Gravity.CENTER; textSize = 11f
                    typeface = Typeface.DEFAULT_BOLD; setTextColor(muted)
                }, LinearLayout.LayoutParams(0, dp(34), 1f))
            }
            calendarHost.addView(header)
            val first = if (weekOnly) selectedDate.with(java.time.DayOfWeek.MONDAY)
                else visibleMonth.atDay(1).with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
            val count = if (weekOnly) 7 else 42
            var row: LinearLayout? = null
            repeat(count) { index ->
                if (index % 7 == 0) {
                    row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    calendarHost.addView(row, LayoutParams(-1, dp(50)))
                }
                val date = first.plusDays(index.toLong())
                val inMonth = weekOnly || java.time.YearMonth.from(date) == visibleMonth
                val apptCount = appointments.count { it.date == date.toString() }
                val holidayCount = MalaysiaCalendarData.on(date, selectedJurisdiction).size
                val schoolBreakCount = MalaysiaSchoolCalendarData.on(date, selectedJurisdiction).size
                val marker = buildString {
                    if (apptCount > 0) append(" •").append(apptCount)
                    if (holidayCount > 0) append(" ★")
                    if (schoolBreakCount > 0) append(" 🏫")
                }
                val cell = TextView(this).apply {
                    text = if (inMonth) date.dayOfMonth.toString() + marker else ""
                    gravity = Gravity.CENTER
                    textSize = 13f
                    setTextColor(if (date == selectedDate) Color.WHITE else if (inMonth) ink else muted)
                    background = when {
                        date == selectedDate -> rounded(green, dp(10).toFloat())
                        holidayCount > 0 -> rounded(Color.rgb(255, 244, 214), dp(10).toFloat())
                        schoolBreakCount > 0 -> rounded(Color.rgb(225, 240, 255), dp(10).toFloat())
                        date == java.time.LocalDate.now() -> rounded(themeSoft, dp(10).toFloat())
                        else -> null
                    }
                    isClickable = inMonth
                    isFocusable = inMonth
                    setOnClickListener {
                        if (inMonth) {
                            selectedDate = date
                            visibleMonth = java.time.YearMonth.from(date)
                            refreshLabels()
                            renderCalendar(appointments)
                            renderAgenda(appointments)
                        }
                    }
                }
                row?.addView(cell, LinearLayout.LayoutParams(0, -1, 1f).apply {
                    setMargins(dp(2), dp(2), dp(2), dp(2))
                })
            }
        }
        renderAgenda = { appointments ->
            agendaHost.removeAllViews()
            val holidays = MalaysiaCalendarData.on(selectedDate, selectedJurisdiction)
            if (holidays.isNotEmpty()) {
                holidays.forEach { day ->
                    val status = if (day.provisional) "\nTarikh anggaran — tertakluk pengesahan rasmi" else ""
                    agendaHost.addView(TextView(this).apply {
                        text = "🇲🇾 ${day.title}\nKategori: ${day.category}$status"
                        textSize = 14f
                        setTextColor(ink)
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        background = rounded(Color.rgb(255, 248, 228), dp(12).toFloat())
                    }, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
                }
            }
            val schoolBreaks = MalaysiaSchoolCalendarData.on(selectedDate, selectedJurisdiction)
            schoolBreaks.forEach { schoolBreak ->
                agendaHost.addView(TextView(this).apply {
                    text = "🏫 ${schoolBreak.title} (Kumpulan ${schoolBreak.group})"
                    textSize = 14f
                    setTextColor(ink)
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = rounded(Color.rgb(232, 243, 255), dp(12).toFloat())
                }, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
            }
            val dayAppointments = appointments.filter { it.date == selectedDate.toString() }
            dayAppointments.forEach { item ->
                agendaHost.addView(TextView(this).apply {
                    text = "📅 ${item.time} · ${item.title}\n${item.location}\n${item.notes}"
                    setTextColor(ink); setPadding(dp(12), dp(10), dp(12), dp(10))
                    background = rounded(Color.WHITE, dp(12).toFloat())
                }, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
            }
            if (holidays.isEmpty() && schoolBreaks.isEmpty() && dayAppointments.isEmpty()) {
                agendaHost.addView(TextView(this).apply {
                    text = tr("Tiada cuti atau temu janji pada tarikh ini.", "No holiday or appointment on this date.")
                    setTextColor(muted); setPadding(dp(10), dp(8), dp(10), dp(8))
                })
            }
        }
        refreshLabels()
        body.addView(dateLabel, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        label("PILIH NEGERI / WILAYAH")
        body.addView(jurisdictionPicker, LayoutParams(-1, dp(52)))
        val monthControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun monthControl(symbol: String, action: () -> Unit) {
            monthControls.addView(TextView(this).apply {
                text = symbol; textSize = 22f; gravity = Gravity.CENTER; setTextColor(green)
                isClickable = true; setPadding(dp(14), dp(8), dp(14), dp(8)); setOnClickListener { action() }
            }, LinearLayout.LayoutParams(dp(52), dp(44)))
        }
        monthControl("‹") {
            visibleMonth = visibleMonth.minusMonths(1)
            selectedDate = visibleMonth.atDay(minOf(selectedDate.dayOfMonth, visibleMonth.lengthOfMonth()))
            refreshLabels(); renderCalendar(cachedAppointments); renderAgenda(cachedAppointments)
        }
        monthControls.addView(monthLabel, LinearLayout.LayoutParams(0, dp(44), 1f))
        monthControl("›") {
            visibleMonth = visibleMonth.plusMonths(1)
            selectedDate = visibleMonth.atDay(minOf(selectedDate.dayOfMonth, visibleMonth.lengthOfMonth()))
            refreshLabels(); renderCalendar(cachedAppointments); renderAgenda(cachedAppointments)
        }
        body.addView(monthControls)
        val viewControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        fun viewButton(text: String, week: Boolean) {
            viewControls.addView(TextView(this).apply {
                this.text = text; gravity = Gravity.CENTER; textSize = 13f
                setTextColor(if (weekOnly == week) Color.WHITE else green)
                background = rounded(if (weekOnly == week) green else themeSoft, dp(10).toFloat())
                setPadding(dp(18), dp(9), dp(18), dp(9)); isClickable = true
                setOnClickListener { weekOnly = week; renderCalendar(cachedAppointments) }
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(4), dp(2), dp(4), dp(8)) })
        }
        viewButton(tr("Bulan", "Month"), false)
        viewButton(tr("Minggu", "Week"), true)
        body.addView(viewControls)
        body.addView(calendarHost, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) })
        button(tr("Pilih tarikh", "Choose date")) {
            DatePickerDialog(this, { _, year, month, day ->
                selectedDate = java.time.LocalDate.of(year, month + 1, day)
                visibleMonth = java.time.YearMonth.from(selectedDate)
                refreshLabels(); renderCalendar(cachedAppointments); renderAgenda(cachedAppointments)
            }, selectedDate.year, selectedDate.monthValue - 1, selectedDate.dayOfMonth).show()
        }
        button(tr("Hari ini", "Today")) {
            selectedDate = java.time.LocalDate.now(); visibleMonth = java.time.YearMonth.from(selectedDate)
            refreshLabels(); renderCalendar(cachedAppointments); renderAgenda(cachedAppointments)
        }
        label(tr("CUTI UMUM & PERAYAAN MALAYSIA", "MALAYSIA PUBLIC HOLIDAYS & FESTIVALS"))
        body.addView(agendaHost, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        button(tr("⟳ Kemas Kini Kalendar", "⟳ Update Calendar")) {
            val loading = AlertDialog.Builder(this@MainActivity)
                .setTitle(tr("Kemas Kini Kalendar", "Update Calendar"))
                .setMessage(tr("Sedang mendapatkan data kalendar terkini...", "Getting the latest calendar data..."))
                .setCancelable(false)
                .create()
            loading.show()
            lifecycleScope.launch {
                val outcome = runCatching { MalaysiaCalendarData.refresh(this@MainActivity) }
                loading.dismiss()
                outcome.onSuccess { message ->
                    renderCalendar(cachedAppointments)
                    renderAgenda(cachedAppointments)
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(tr("Kalendar Dikemas Kini", "Calendar Updated"))
                        .setMessage(message)
                        .setPositiveButton("OK", null)
                        .show()
                }.onFailure { error ->
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(tr("Kemas Kini Tidak Berjaya", "Update Failed"))
                        .setMessage(tr(
                            "Data kalendar sedia ada masih digunakan. Semak sambungan internet dan cuba lagi.\n\n",
                            "The existing calendar data is still available. Check your internet connection and try again.\n\n"
                        ) + (error.message ?: "Ralat tidak diketahui"))
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
                label(tr("TEMU JANJI PROFIL INI", "THIS PROFILE'S APPOINTMENTS"))
        lifecycleScope.launch {
            cachedAppointments = db.dao().appointments(selectedPatientId).first()
            runOnUiThread {
                renderCalendar(cachedAppointments)
                renderAgenda(cachedAppointments)
                button(tr("Urus temu janji", "Manage appointments")) { showAppointments() }
            }
        }
        button(tr("Kembali", "Back")) { goBack() }
    }


    private fun showHealthHub() {
        base(tr("Rekod & Pemantauan", "Records & Monitoring"))
        menuButton("🩺", tr("Rekod Kesihatan", "Health Records"), tr("Masukkan bacaan kesihatan", "Record your health readings")) { showRecords() }
        menuButton("🧾", tr("Rawatan Susulan NCD", "NCD Follow-up Care"), tr("Rekod lawatan, BMI, ujian dan perubahan ubat", "Track visits, BMI, tests and medication changes")) { showNcdCare() }
        menuButton("📈", tr("Trend Kesihatan", "Health Trends"), tr("Lihat perubahan berdasarkan rekod tersimpan", "Monitor changes in your saved health records")) { showHealthTrends() }
        menuButton("🏃", tr("Kecergasan & Aktiviti", "Fitness & Activity"), tr("Jejak senaman, aktiviti dan sasaran kecergasan", "Track exercise, activity and fitness goals")) { showFitness() }
        menuButton("📊", tr("Laporan Kesihatan", "Health Reports"), tr("Lihat ringkasan rekod kesihatan", "View health record summaries")) { showHealthReport() }
        button(tr("Kembali ke Utama", "Back to Home")) { showHome() }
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
        menuButton("✨", "MYMEDIVIA AI", "Medical Draft AI, bantuan kesihatan dan pilihan penyedia") { showAiHub() }
        menuButton("🌦️", "Cuaca Semasa", "Semak cuaca sekitar lokasi apabila diminta") { showWeather() }
        menuButton("📄", "Dokumen Kesihatan", "Imbas dan simpan dokumen klinik secara setempat") { showHealthDocuments() }
        menuButton("☁️", "Backup / Pulihkan", "Simpan atau pulihkan salinan rekod") { backupInfo() }
        button("Kembali ke Utama") { showHome() }
    }

            override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 742) {
            val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
            if (granted && pendingFitnessActivityType.isNotBlank()) launchFitnessTracking(pendingFitnessActivityType)
            else Toast.makeText(this, "Kebenaran lokasi diperlukan untuk GPS.", Toast.LENGTH_LONG).show()
            pendingFitnessActivityType = ""
        }
        if (requestCode == 745) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) showActivity()
            else Toast.makeText(this, "Kebenaran aktiviti tidak diberi.", Toast.LENGTH_LONG).show()
        }
        if (requestCode == 744) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) showWeather()
            else Toast.makeText(this, "Kebenaran lokasi tidak diberi. Cuaca sekitar tidak dapat disemak.", Toast.LENGTH_LONG).show()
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
        button(tr("Kembali", "Back")) { goBack() }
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
        val search = EditText(this).apply { hint = ui("Cari tajuk, klinik, kategori atau nota"); textSize = 14f }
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
                    text = ui(if (allDocs.isEmpty()) "Belum ada dokumen disimpan." else "Tiada dokumen sepadan dengan carian.")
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
            addView(TextView(this@MainActivity).apply { text = AdvancedAiFeatures.documentPreview(extracted); textSize = 13f; setTextColor(muted); setPadding(0, dp(8), 0, dp(8)) }, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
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
            val profiles = db.dao().patients(uid).first().filter { !it.archived }
            runOnUiThread {
                if (profiles.isEmpty()) {
                    card("Belum ada profil pesakit.")
                } else {
                    profiles.forEach { patient ->
                        val isSelected = patient.id == selectedPatientId
                        menuButton(if (isSelected) "✓" else "👤",
                            if (isSelected) "${patient.name}  ·  PROFIL AKTIF" else patient.name,
                            listOf(patient.phone, patient.clinic).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Profil keluarga" }) {
                            selectPatientProfile(patient)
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
            selectPatientProfile(patient)
            showHome()
        }

        button(tr("Arkibkan profil", "Archive Profile")) {
            lifecycleScope.launch {
                db.dao().archivePatient(patient.id)
                if (selectedPatientId == patient.id) {
                    val uid = activeAccountUid
                    val replacement = uid?.let { db.dao().patients(it).first().firstOrNull() }
                    if (replacement != null) selectPatientProfile(replacement) else {
                        selectedPatientId = 0L
                        getSharedPreferences("medi_reminder", MODE_PRIVATE).edit()
                            .remove("selected_patient_id").remove("selected_patient_id_$uid").apply()
                    }
                }
                runOnUiThread { showPatients() }
            }
        }

        dangerButton(tr("Padam Profil", "Delete Profile")) { confirmDeletePatientProfile(patient) }

        button(tr("Kembali", "Back")) { goBack() }
    }

    private fun confirmDeletePatientProfile(patient: Patient) {
        val uid = activeAccountUid ?: return
        val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
        lifecycleScope.launch {
            val allFamilyProfiles = db.dao().allPatients().filter { it.ownerUid == uid }
            val masterId = prefs.getLong("offline_profile_patient_id_$uid", 0L)
                .takeIf { saved -> saved > 0L && allFamilyProfiles.any { it.id == saved } }
                ?: allFamilyProfiles.minByOrNull { it.id }?.id ?: 0L
            val isMaster = patient.id == masterId
            val targetProfiles = if (isMaster) allFamilyProfiles else listOf(patient)
            val targetIds = targetProfiles.map { it.id }
            val targetMedicines = db.dao().allMedicines().filter { it.patientId in targetIds }
            val targetAppointments = db.dao().allAppointments().filter { it.patientId in targetIds }
            val targetDocuments = db.dao().allHealthDocuments().filter { it.patientId in targetIds }
            runOnUiThread {
                val warning = if (isMaster) {
                    "Anda akan memadam PROFIL UTAMA dan ${targetProfiles.size - 1} Sub-Profile dalam keluarga ini. Semua ubat, jadual peringatan, rekod pengambilan ubat, stok, temu janji, rekod kesihatan, dokumen, kecergasan dan data berkaitan bagi seluruh keluarga akan dipadam. Tindakan ini tidak boleh dibuat asal."
                } else {
                    "Profil ${patient.name} serta semua ubat, jadual peringatan, rekod pengambilan ubat, stok, temu janji, rekod kesihatan, dokumen dan data kecergasan milik profil ini akan dipadam. Profil ahli keluarga lain tidak akan terjejas."
                }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(if (isMaster) "AMARAN: Padam Profil Utama?" else "Padam profil pesakit?")
                    .setMessage(warning)
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Teruskan") { _, _ ->
                        val typedName = EditText(this@MainActivity).apply {
                            hint = "Taip nama tepat: ${patient.name}"
                            textSize = 16f
                            setSingleLine(true)
                        }
                        val inputBox = LinearLayout(this@MainActivity).apply {
                            orientation = LinearLayout.VERTICAL
                            setPadding(dp(20), dp(8), dp(20), 0)
                            addView(TextView(this@MainActivity).apply {
                                text = "Untuk pengesahan, taip nama profil dengan tepat."
                                textSize = 14f
                            })
                            addView(typedName, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
                        }
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Pengesahan nama profil")
                            .setView(inputBox)
                            .setNegativeButton("Batal", null)
                            .setPositiveButton("Sahkan") { _, _ ->
                                if (typedName.text.toString().trim() != patient.name.trim()) {
                                    Toast.makeText(this@MainActivity, "Nama tidak sepadan. Profil tidak dipadam.", Toast.LENGTH_LONG).show()
                                } else {
                                    val finalText = if (isMaster) {
                                        "Pengesahan terakhir: seluruh keluarga dan semua data berkaitan akan dipadam secara kekal. Teruskan?"
                                    } else {
                                        "Pengesahan terakhir: profil ${patient.name} dan data berkaitannya akan dipadam secara kekal. Teruskan?"
                                    }
                                    AlertDialog.Builder(this@MainActivity)
                                        .setTitle("Pengesahan terakhir")
                                        .setMessage(finalText)
                                        .setNegativeButton("Batal", null)
                                        .setPositiveButton("PADAM SEKARANG") { _, _ ->
                                            lifecycleScope.launch {
                                                targetMedicines.forEach { ReminderScheduler.cancelMedicine(this@MainActivity, it.id) }
                                                targetAppointments.forEach { ReminderScheduler.cancelAppointment(this@MainActivity, it.id) }
                                                val stepPrefs = getSharedPreferences(StepTrackingService.PREFS, MODE_PRIVATE)
                                                val trackedProfileId = stepPrefs.getLong(StepTrackingService.KEY_TRACKING_PATIENT_ID, 0L)
                                                if (trackedProfileId in targetIds) {
                                                    stepPrefs.edit().putBoolean(StepTrackingService.KEY_TRACKING_ENABLED, false).apply()
                                                    stopService(Intent(this@MainActivity, StepTrackingService::class.java))
                                                }
                                                if (isMaster) db.dao().deleteFamilyAndRelatedData(uid)
                                                else db.dao().deletePatientAndRelatedData(patient.id)
                                                withContext(Dispatchers.IO) {
                                                    targetDocuments.forEach { doc ->
                                                        runCatching {
                                                            val file = File(doc.filePath).canonicalFile
                                                            val root = filesDir.canonicalFile
                                                            if (file.path.startsWith(root.path + File.separator)) file.delete()
                                                        }
                                                    }
                                                }
                                                val remainingProfiles = if (isMaster) emptyList() else db.dao().patients(uid).first()
                                                runOnUiThread {
                                                    if (isMaster) {
                                                        prefs.edit()
                                                            .remove("owner_uid_lock")
                                                            .remove("local_device_owner_uid")
                                                            .remove("offline_profile_patient_id_$uid")
                                                            .remove("selected_patient_id")
                                                            .apply()
                                                        activeAccountUid = null
                                                        activeAccountName = ""
                                                        selectedPatientId = 0L
                                                        pageHistory.clear()
                                                        currentRootView = null
                                                        Toast.makeText(this@MainActivity, "Profil utama dan semua data keluarga telah dipadam.", Toast.LENGTH_LONG).show()
                                                        showFirstRunRegistration()
                                                    } else {
                                                        val fallback = remainingProfiles.firstOrNull { it.id == masterId } ?: remainingProfiles.firstOrNull()
                                                        if (selectedPatientId == patient.id || fallback == null) {
                                                            selectedPatientId = fallback?.id ?: 0L
                                                            prefs.edit().apply {
                                                                if (fallback != null) {
                                                                    putLong("selected_patient_id", fallback.id)
                                                                    putLong("selected_patient_id_$uid", fallback.id)
                                                                } else {
                                                                    remove("selected_patient_id")
                                                                    remove("selected_patient_id_$uid")
                                                                }
                                                            }.apply()
                                                        }
                                                        Toast.makeText(this@MainActivity, "Profil ${patient.name} telah dipadam.", Toast.LENGTH_LONG).show()
                                                        showPatients()
                                                    }
                                                }
                                            }
                                        }
                                        .show()
                                }
                            }
                            .show()
                    }
                    .show()
            }
        }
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
            val p = db.dao().allPatients().firstOrNull { it.id == selectedPatientId } ?: return@launch
            runOnUiThread {
                card(ui("Nama: ") + p.name + "\n" + ui("Jenis darah: ") + ui(p.bloodGroup.ifBlank { "Belum dinyatakan" }) + ui(" (isytihar pengguna; belum disahkan)") + "\n" + ui("Waris: ") + ui(p.emergencyContactName.ifBlank { "Belum diisi" }) + "\n" + ui("Telefon waris: ") + ui(p.emergencyContactPhone.ifBlank { "Belum diisi" }))
                button(ui("Kemaskini Maklumat Kecemasan")) {
                    val n = EditText(this@MainActivity).apply { hint = ui("Nama waris"); setText(p.emergencyContactName) }
                    val t = EditText(this@MainActivity).apply { hint = ui("Telefon waris"); setText(p.emergencyContactPhone); inputType = android.text.InputType.TYPE_CLASS_PHONE }
                    val box = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(24,8,24,0); addView(n); addView(t) }
                    AlertDialog.Builder(this@MainActivity).setTitle(ui("Maklumat waris")).setView(box).setNegativeButton("Batal",null).setPositiveButton("Simpan") { _,_ ->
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
                if (items.isEmpty()) card(ui("Belum ada alahan direkodkan. Rekodkan alahan yang diketahui; jangan anggap kosong sebagai tiada alahan."))
                items.forEach { a -> card(a.allergen + "\n" + ui("Reaksi: ") + ui(a.reaction.ifBlank { "Tidak dinyatakan" }) + "\n" + ui("Tahap: ") + ui(a.severity.ifBlank { "Tidak dinyatakan" }) + "\n" + a.notes) }
                button(ui("＋ Tambah Alahan")) {
                    val es = listOf("Alahan (ubat/makanan/bahan)","Reaksi","Tahap (ringan/sederhana/teruk/tidak pasti)","Catatan").map { EditText(this@MainActivity).apply { hint=ui(it) } }
                    val box = LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL; setPadding(24,8,24,0); es.forEach { addView(it) } }
                    AlertDialog.Builder(this@MainActivity).setTitle(ui("Tambah alahan")).setView(box).setNegativeButton("Batal",null).setPositiveButton("Simpan") { _,_ ->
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
                items.forEach { a -> card(a.condition + "\n" + ui("Tarikh: ") + a.diagnosedAt.ifBlank { ui("Tidak dinyatakan") } + "\n" + a.notes) }
                button(ui("＋ Tambah Sejarah")) {
                    val es = listOf("Keadaan/penyakit","Tarikh diagnosis (pilihan)","Catatan").map { EditText(this@MainActivity).apply { hint=ui(it) } }
                    val box = LinearLayout(this@MainActivity).apply { orientation=LinearLayout.VERTICAL; setPadding(24,8,24,0); es.forEach { addView(it) } }
                    AlertDialog.Builder(this@MainActivity).setTitle(ui("Tambah sejarah perubatan")).setView(box).setNegativeButton("Batal",null).setPositiveButton("Simpan") { _,_ ->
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
        val medicineImageStatus = TextView(this).apply { text = "Gambar rujukan: belum dipilih"; setTextColor(darkGreen); setPadding(dp(4), dp(8), dp(4), dp(8)) }
        body.addView(medicineImageStatus, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        button("Muat naik gambar ubat / kotak") {
            pendingMedicineImageId = 0L
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/*" }
            startActivityForResult(intent, PICK_MEDICINE_IMAGE)
        }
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
        label("KEKERAPAN PENGAMBILAN")
        val recurrenceOptions = listOf("Setiap hari", "Selang sehari (setiap 2 hari)", "Setiap 3 hari", "Seminggu sekali", "Jadual tersuai (bilangan hari)")
        val recurrenceSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, recurrenceOptions)
            setSelection(0)
        }
        body.addView(recurrenceSpinner, LayoutParams(-1, dp(52)))
        val customInterval = EditText(this).apply {
            hint = "Jarak hari (2 hingga 30) untuk jadual tersuai"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            visibility = View.GONE
        }
        body.addView(customInterval, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        recurrenceSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                customInterval.visibility = if (position == 4) View.VISIBLE else View.GONE
            }
        }

        label("ARAHAN WAKTU MAKAN (PILIHAN)")
        val mealOptions = listOf(
            "Tidak dinyatakan",
            "Sebelum makan",
            "Selepas makan",
            "Bersama makanan",
            "Tidak berkaitan"
        )
        val mealInstruction = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, mealOptions)
            setSelection(0)
        }
        body.addView(mealInstruction, LayoutParams(-1, dp(52)))
        val instructionNotes = field("Catatan tambahan (pilihan). Ikut label ubat atau arahan profesional kesihatan.")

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
                    startDate = startDate,
                    imagePath = selectedMedicineImagePath,
                    instructions = buildString {
                        val selectedMealInstruction = mealInstruction.selectedItem?.toString().orEmpty()
                        if (selectedMealInstruction != "Tidak dinyatakan") append("Arahan makan: ").append(selectedMealInstruction)
                        val notes = instructionNotes.text.toString().trim()
                        if (notes.isNotBlank()) {
                            if (isNotEmpty()) append(" | ")
                            append("Catatan: ").append(notes)
                        }
                        val intervalDays = when (recurrenceSpinner.selectedItemPosition) {
                            1 -> 2
                            2 -> 3
                            3 -> 7
                            4 -> customInterval.text.toString().toIntOrNull()?.coerceIn(2, 30) ?: 0
                            else -> 1
                        }
                        if (intervalDays > 0) {
                            if (isNotEmpty()) append(" | ")
                            append("Jadual pengambilan: setiap ").append(intervalDays).append(" hari")
                        }
                    }
                )
                if (recurrenceSpinner.selectedItemPosition == 4 && customInterval.text.toString().toIntOrNull()?.let { it in 2..30 } != true) {
                    customInterval.error = "Masukkan jarak antara 2 hingga 30 hari"
                    return@launch
                }
                val newId = db.dao().addMedicine(newMedicine)
                ReminderScheduler.scheduleMedicine(this@MainActivity, newMedicine.copy(id = newId))
                selectedMedicineImagePath = ""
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
                    val medicineCard = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(10), dp(12), dp(10)); background = rounded(Color.WHITE, dp(16).toFloat()) }
                    if (medicine.imagePath.isNotBlank()) {
                        val preview = ImageView(this@MainActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; setImageBitmap(BitmapFactory.decodeFile(medicine.imagePath)); contentDescription = "Gambar ${medicine.name}"; isClickable = true; setOnClickListener { showMedicineImage(medicine) } }
                        medicineCard.addView(preview, LinearLayout.LayoutParams(dp(92), dp(112)).apply { rightMargin = dp(12) })
                    }
                    val details = TextView(this@MainActivity).apply { text = "${medicine.name}\n${medicine.dose}\nTarikh mula: ${shownDate}\nWaktu: ${medicine.time}\n${medicine.instructions}"; textSize = 15f; setTextColor(ink); setPadding(dp(4), dp(4), dp(4), dp(4)) }
                    medicineCard.addView(details, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    body.addView(medicineCard, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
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


    private var pendingFitnessActivityType: String = ""

    private fun startFitnessGps(activityType: String) {
        if (!requirePatient()) return
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            pendingFitnessActivityType = activityType
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 742)
            return
        }
        launchFitnessTracking(activityType)
    }

    private fun launchFitnessTracking(activityType: String) {
        val intent = Intent(this, FitnessTrackingService::class.java).apply {
            action = FitnessTrackingService.ACTION_START
            putExtra(FitnessTrackingService.EXTRA_PATIENT_ID, selectedPatientId)
            putExtra(FitnessTrackingService.EXTRA_ACTIVITY_TYPE, activityType)
        }
        try {
            ContextCompat.startForegroundService(this, intent)
            Toast.makeText(this, "GPS $activityType bermula. Hentikan melalui notifikasi.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "GPS tidak dapat dimulakan: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun openWearableApp(packageName: String, missingMessage: String) {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            Toast.makeText(this, missingMessage, Toast.LENGTH_LONG).show()
        }
    }

    private var wearableSyncInProgress = false

    /**
     * Runs a real, read-only Health Connect sync and stores imported metrics under
     * the profile that was active when the user pressed SYNC NOW.
     */
    private fun syncWearableNow() {
        if (!requirePatient()) return
        val profileId = selectedPatientId
        val pageKeyAtStart = currentPageKey

        if (wearableSyncInProgress) {
            Toast.makeText(this, tr("Penyegerakan sedang berjalan.", "A sync is already running."), Toast.LENGTH_SHORT).show()
            return
        }

        when (HealthConnectManager.sdkStatus(this)) {
            androidx.health.connect.client.HealthConnectClient.SDK_UNAVAILABLE -> {
                card(tr("Health Connect tidak tersedia. Pasang atau aktifkan Health Connect dahulu.", "Health Connect is unavailable. Install or enable Health Connect first."))
                return
            }
            androidx.health.connect.client.HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                card(tr("Health Connect perlu dikemas kini melalui Google Play sebelum sync boleh dijalankan.", "Health Connect must be updated through Google Play before syncing."))
                return
            }
        }

        wearableSyncInProgress = true
        card(tr("STATUS SYNC: Sedang menyambung dan membaca data Health Connect untuk profil aktif...", "SYNC STATUS: Connecting and reading Health Connect data for the active profile..."))

        lifecycleScope.launch {
            try {
                val granted = HealthConnectManager.grantedPermissions(this@MainActivity)
                if (granted.intersect(HealthConnectManager.readPermissions).isEmpty()) {
                    withContext(Dispatchers.Main) {
                        wearableSyncInProgress = false
                        if (currentPageKey == pageKeyAtStart) {
                            card(tr("SYNC belum boleh membaca data kerana tiada kebenaran diberikan. Tekan BENARKAN AKSES untuk memilih kategori data.", "SYNC cannot read data because no permissions have been granted. Tap ALLOW ACCESS to select data categories."))
                            healthConnectPermissionLauncher.launch(HealthConnectManager.readPermissions)
                        }
                    }
                    return@launch
                }

                val snapshot = HealthConnectManager.readToday(this@MainActivity)
                val todayKey = java.time.LocalDate.now().toString()
                val recordedAt = java.time.Instant.now().toString()
                val imports = listOfNotNull(
                    if (snapshot.steps > 0L) Triple("Steps", snapshot.steps.toDouble(), "steps") else null,
                    snapshot.caloriesKcal?.takeIf { it > 0.0 }?.let { Triple("Calories", it, "kcal") },
                    snapshot.distanceKm?.takeIf { it > 0.0 }?.let { Triple("Distance", it, "km") },
                    snapshot.latestHeartRateBpm?.takeIf { it > 0L }?.let { Triple("Heart Rate", it.toDouble(), "bpm") },
                    snapshot.latestOxygenPercent?.takeIf { it > 0.0 }?.let { Triple("SpO2", it, "%") },
                    snapshot.latestSystolicMmhg?.takeIf { it > 0.0 }?.let { Triple("Blood Pressure Systolic", it, "mmHg") },
                    snapshot.latestDiastolicMmhg?.takeIf { it > 0.0 }?.let { Triple("Blood Pressure Diastolic", it, "mmHg") },
                    snapshot.lastSleepMinutes?.takeIf { it > 0L }?.let { Triple("Sleep", it.toDouble(), "minutes") }
                )

                var savedCount = 0
                for ((sourcePackage, sourceSteps) in snapshot.stepsBySource) {
                    if (sourceSteps <= 0L) continue
                    val metricType = "Steps ($sourcePackage)"
                    val importKey = "HC_IMPORT:$todayKey:Steps:$sourcePackage"
                    val existing = db.fitnessDao().findHealthConnectMetric(profileId, importKey)
                    if (existing == null) {
                        db.fitnessDao().addMetric(
                            FitnessMetric(
                                patientId = profileId,
                                metricType = metricType,
                                value = sourceSteps.toDouble(),
                                unit = "steps",
                                recordedAt = recordedAt,
                                source = "HEALTH_CONNECT",
                                notes = importKey
                            )
                        )
                    } else {
                        db.fitnessDao().updateMetric(existing.copy(value = sourceSteps.toDouble(), recordedAt = recordedAt))
                    }
                    savedCount++
                }

                for ((metricType, value, unit) in imports) {
                    val importKey = "HC_IMPORT:$todayKey:$metricType"
                    val existing = db.fitnessDao().findHealthConnectMetric(profileId, importKey)
                    if (existing == null) {
                        db.fitnessDao().addMetric(
                            FitnessMetric(
                                patientId = profileId,
                                metricType = metricType,
                                value = value,
                                unit = unit,
                                recordedAt = recordedAt,
                                source = "HEALTH_CONNECT",
                                notes = importKey
                            )
                        )
                    } else {
                        db.fitnessDao().updateMetric(existing.copy(value = value, unit = unit, recordedAt = recordedAt))
                    }
                    savedCount++
                }

                val syncedAt = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault())
                    .format(java.util.Date.from(snapshot.lastSyncedAt))
                val heart = snapshot.latestHeartRateBpm?.toString()?.plus(" bpm") ?: tr("Tiada bacaan nadi", "No heart-rate reading")
                val oxygen = snapshot.latestOxygenPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: tr("Tiada bacaan SpO2", "No SpO2 reading")
                val bloodPressure = if (snapshot.latestSystolicMmhg != null && snapshot.latestDiastolicMmhg != null) {
                    String.format(Locale.US, "%.0f/%.0f mmHg", snapshot.latestSystolicMmhg, snapshot.latestDiastolicMmhg)
                } else tr("Tiada bacaan tekanan darah", "No blood-pressure reading")
                val calories = snapshot.caloriesKcal?.let { String.format(Locale.US, "%.0f kcal", it) } ?: tr("Tiada data kalori", "No calorie data")
                val distance = snapshot.distanceKm?.let { String.format(Locale.US, "%.2f km", it) } ?: tr("Tiada data jarak", "No distance data")
                val sleep = snapshot.lastSleepMinutes?.let { (it / 60).toString() + " jam " + (it % 60) + " minit" } ?: tr("Tiada rekod tidur", "No sleep record")
                val sourceSummary = if (snapshot.stepsBySource.isEmpty()) {
                    tr("Sumber langkah: belum dikenal pasti", "Step source: not identified")
                } else {
                    tr("Sumber langkah: ", "Step sources: ") + snapshot.stepsBySource.entries.joinToString { (source, count) -> "$source ($count)" }
                }

                withContext(Dispatchers.Main) {
                    wearableSyncInProgress = false
                    if (currentPageKey == pageKeyAtStart) {
                        label(tr("KEPUTUSAN SYNC — DATA JAM TANGAN", "SYNC RESULT — WATCH DATA"))
                        card(listOf(
                            "Langkah: " + snapshot.steps,
                            "Denyutan jantung: " + heart,
                            "Oksigen darah: " + oxygen,
                            "Tekanan darah: " + bloodPressure,
                            "Kalori: " + calories,
                            "Jarak: " + distance,
                            "Tidur: " + sleep,
                            sourceSummary
                        ).joinToString("\n"))

                        if (savedCount > 0) {
                            card(tr(
                                "SYNC BERJAYA. $savedCount kategori/rekod dikemas kini untuk Profil Aktif #$profileId. Masa sync: $syncedAt. Sumber: Health Connect.",
                                "SYNC SUCCESSFUL. $savedCount data categories/records updated for Active Profile #$profileId. Sync time: $syncedAt. Source: Health Connect."
                            ))
                        } else {
                            card(tr(
                                "SYNC SELESAI tetapi tiada rekod baharu diterima untuk hari ini. Profil Aktif #$profileId tidak diubah. Masa semakan: $syncedAt. Semak sync FitCloudPro/Google Fit dan kebenaran kategori data.",
                                "SYNC COMPLETED but no new records were received for today. Active Profile #$profileId was not changed. Checked: $syncedAt. Check FitCloudPro/Google Fit sync and data-category permissions."
                            ))
                        }

                        if (snapshot.missingPermissions.isNotEmpty()) {
                            card(tr(
                                "Kebenaran belum lengkap untuk ${snapshot.missingPermissions.size} kategori data. Data bagi kategori yang dibenarkan tetap disegerakkan.",
                                "Permissions are missing for ${snapshot.missingPermissions.size} data categories. Data from permitted categories was still synced."
                            ))
                            button(tr("BENARKAN SEMULA KEBENARAN", "GRANT MISSING PERMISSIONS")) {
                                healthConnectPermissionLauncher.launch(snapshot.missingPermissions)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    wearableSyncInProgress = false
                    if (currentPageKey == pageKeyAtStart) {
                        card(tr("SYNC GAGAL: " + (e.message ?: "Ralat tidak diketahui"), "SYNC FAILED: " + (e.message ?: "Unknown error")))
                        Toast.makeText(this@MainActivity, tr("Penyegerakan Health Connect gagal.", "Health Connect sync failed."), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun showWearableIntegration() {
        if (!requirePatient()) return
        base(tr("Sambungan Jam Pintar", "Smart Watch Connection"))
        card(tr("MYMEDIVIA menggunakan Health Connect sebagai pusat data. FitCloudPro dan Google Fit boleh menjadi sumber data; aktifkan penyegerakan dalam setiap aplikasi dahulu, kemudian benarkan akses MYMEDIVIA.", "MYMEDIVIA uses Health Connect as the data hub. FitCloudPro and Google Fit can both provide data; enable sync in each app first, then grant MYMEDIVIA access."))
        card(tr("LANGKAH 1 — FITCLOUDPRO: Buka FitCloudPro, pastikan jam dipautkan dan penyegerakan data kesihatan dihidupkan. LANGKAH 2 — GOOGLE FIT: Buka Google Fit > Profil > Tetapan > Sync Fit with Health Connect, kemudian hidupkan. LANGKAH 3 — HEALTH CONNECT: Buka App permissions dan benarkan FitCloudPro, Google Fit serta MYMEDIVIA untuk kategori data yang diperlukan.", "STEP 1 — FITCLOUDPRO: Open FitCloudPro, make sure the watch is paired and health data sync is enabled. STEP 2 — GOOGLE FIT: Open Google Fit > Profile > Settings > Sync Fit with Health Connect, then turn it on. STEP 3 — HEALTH CONNECT: Open App permissions and allow FitCloudPro, Google Fit and MYMEDIVIA for the required data categories."))
        button(tr("BUKA FITCLOUDPRO", "OPEN FITCLOUDPRO")) { openWearableApp("com.topstep.fitcloudpro", tr("FitCloudPro belum dipasang.", "FitCloudPro is not installed.")) }
        button(tr("BUKA GOOGLE FIT", "OPEN GOOGLE FIT")) { openWearableApp("com.google.android.apps.fitness", tr("Google Fit belum dipasang atau tidak dapat dibuka.", "Google Fit is not installed or cannot be opened.")) }
        button(tr("BUKA TETAPAN HEALTH CONNECT", "OPEN HEALTH CONNECT SETTINGS")) {
            try {
                startActivity(Intent(androidx.health.connect.client.HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
            } catch (e: Exception) {
                Toast.makeText(this, tr("Tidak dapat membuka Health Connect. Buka melalui Tetapan telefon.", "Unable to open Health Connect. Open it from phone Settings."), Toast.LENGTH_LONG).show()
            }
        }

        // Keep manual sync visible even when only some Health Connect categories are granted.
        button(tr("SYNC NOW", "SYNC NOW")) { syncWearableNow() }

        when (HealthConnectManager.sdkStatus(this)) {
            androidx.health.connect.client.HealthConnectClient.SDK_UNAVAILABLE -> {
                card(tr("Health Connect tidak tersedia. Pasang atau aktifkan Health Connect dahulu.", "Health Connect is unavailable. Install or enable Health Connect first."))
            }
            androidx.health.connect.client.HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> {
                card(tr("Health Connect perlu dikemas kini melalui Google Play.", "Health Connect needs an update through Google Play."))
            }
        }

        if (HealthConnectManager.sdkStatus(this) != androidx.health.connect.client.HealthConnectClient.SDK_UNAVAILABLE &&
            HealthConnectManager.sdkStatus(this) != androidx.health.connect.client.HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED) {
            lifecycleScope.launch {
                try {
                    val granted = HealthConnectManager.grantedPermissions(this@MainActivity)
                    val missing = HealthConnectManager.readPermissions - granted
                    withContext(Dispatchers.Main) {
                        card(tr(
                            "STATUS KEBENARAN HEALTH CONNECT: ${granted.size}/${HealthConnectManager.readPermissions.size} kategori dibenarkan.",
                            "HEALTH CONNECT PERMISSION STATUS: ${granted.size}/${HealthConnectManager.readPermissions.size} categories granted."
                        ))
                        if (missing.isNotEmpty()) {
                            card(tr(
                                "Benarkan kategori data yang diperlukan. SYNC NOW masih boleh ditekan dan akan menyegerakkan kategori yang telah dibenarkan.",
                                "Grant the data categories you need. SYNC NOW remains available and will sync categories that are already permitted."
                            ))
                        }
                        button(tr("SAMBUNG / BENARKAN AKSES", "CONNECT / ALLOW ACCESS")) {
                            try {
                                healthConnectPermissionLauncher.launch(missing.ifEmpty { HealthConnectManager.readPermissions })
                            } catch (e: Exception) {
                                Toast.makeText(this@MainActivity, tr("Tidak dapat membuka kebenaran Health Connect: " + e.message, "Could not open Health Connect permissions: " + e.message), Toast.LENGTH_LONG).show()
                                try {
                                    startActivity(Intent(androidx.health.connect.client.HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
                                } catch (_: Exception) {
                                    Toast.makeText(this@MainActivity, tr("Sila buka Tetapan telefon > Health Connect secara manual.", "Please open Phone Settings > Health Connect manually."), Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        card(tr("Tidak dapat membaca status Health Connect: " + (e.message ?: "Ralat tidak diketahui"), "Unable to read Health Connect status: " + (e.message ?: "Unknown error")))
                    }
                }
            }
        }

        card(tr("Nota: Bacaan jam tangan ialah anggaran peranti, bukan pengganti alat perubatan atau penilaian doktor. Penyegerakan latar belakang belum diaktifkan; gunakan SYNC NOW untuk mengambil bacaan terkini.", "Note: Watch readings are device estimates, not a substitute for medical devices or clinical assessment. Background sync is not enabled; use SYNC NOW to fetch the latest readings."))
        button(tr("Kembali ke Kecergasan", "Back to Fitness")) { showFitness() }
    }

    private fun showFitness() {
        if (!requirePatient()) return
        base(tr("Fitness & Aktiviti", "Fitness & Activity"))
        card(tr("Rekod kecergasan disimpan mengikut profil keluarga yang dipilih. Kiraan langkah dibaca daripada sensor telefon; GPS memerlukan kebenaran lokasi dan boleh menggunakan bateri tambahan.", "Fitness records are saved under the selected family profile. Step counts come from the phone sensor; GPS requires location permission and may use additional battery."))
        menuButton("⌚", tr("Sambungan Jam Pintar", "Smart Watch Connection"), tr("FitCloudPro melalui Health Connect", "FitCloudPro through Health Connect")) { showWearableIntegration() }

        lifecycleScope.launch {
            val sessions = db.fitnessDao().sessionsForProfile(selectedPatientId).first()
            val metrics = db.fitnessDao().metricsForProfile(selectedPatientId).first()
            val goals = db.fitnessDao().activeGoalsForProfile(selectedPatientId).first()
            val stepPrefs = getSharedPreferences("medi_reminder_steps", MODE_PRIVATE)
            runOnUiThread {
                val today = java.time.LocalDate.now()
                val weekStart = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                val monthStart = today.withDayOfMonth(1)
                fun fitnessDate(value: String): java.time.LocalDate? =
                    runCatching { java.time.Instant.parse(value).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }.getOrNull()
                        ?: runCatching { java.time.LocalDateTime.parse(value).toLocalDate() }.getOrNull()
                        ?: runCatching { java.time.LocalDate.parse(value.take(10)) }.getOrNull()
                fun phoneStepsOn(date: java.time.LocalDate): Long =
                    stepPrefs.getLong(StepTrackingService.stepsKey(selectedPatientId, date.toString()), 0L).coerceAtLeast(0L)
                // Health Connect imports one daily aggregate per profile/date. Prefer that
                // total for a date when present; otherwise fall back to the phone sensor.
                // This keeps daily, weekly, monthly and chart totals on the same basis.
                fun watchStepsOn(date: java.time.LocalDate): Long? = metrics
                    .asSequence()
                    .filter { it.metricType.equals("Steps", ignoreCase = true) && it.source == "HEALTH_CONNECT" }
                    .filter { fitnessDate(it.recordedAt) == date }
                    .maxByOrNull { it.recordedAt }
                    ?.value?.toLong()?.coerceAtLeast(0L)
                fun stepsOn(date: java.time.LocalDate): Long =
                    watchStepsOn(date)?.takeIf { it > 0L } ?: phoneStepsOn(date)
                val watchStepsToday = watchStepsOn(today)
                val stepsToday = stepsOn(today)
                val stepsTodaySource = if (watchStepsToday != null && watchStepsToday > 0L) {
                    tr("Sumber: Jam / Health Connect", "Source: Watch / Health Connect")
                } else {
                    tr("Sumber: Sensor telefon", "Source: Phone sensor")
                }
                val stepsWeek = (0L..java.time.temporal.ChronoUnit.DAYS.between(weekStart, today))
                    .sumOf { offset -> stepsOn(weekStart.plusDays(offset)) }
                val stepsMonth = (0L..java.time.temporal.ChronoUnit.DAYS.between(monthStart, today))
                    .sumOf { offset -> stepsOn(monthStart.plusDays(offset)) }
                val stepSeries = (6L downTo 0L).map { offset ->
                    val date = today.minusDays(offset)
                    date to stepsOn(date)
                }

                val km = sessions.sumOf { it.distanceMeters } / 1000.0
                val mins = sessions.sumOf { it.durationSeconds } / 60
                card(tr("RINGKASAN AKTIVITI\nAktiviti direkodkan: ${sessions.size}\nMasa aktiviti: ${mins} minit\nJarak GPS: ${"%.2f".format(Locale.US, km)} km\nSasaran aktif: ${goals.size}", "ACTIVITY SUMMARY\nRecorded activities: ${sessions.size}\nActivity time: ${mins} min\nGPS distance: ${"%.2f".format(Locale.US, km)} km\nActive goals: ${goals.size}"))

                fun addFitnessGauge(
                    title: String,
                    value: Double,
                    maximum: Double,
                    valueUnit: String,
                    detail: String,
                    accent: Int,
                    emptyLabel: String = "Belum ada data"
                ) {
                    val gauge = object : View(this@MainActivity) {
                        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.rgb(225, 233, 244)
                            style = Paint.Style.STROKE
                            strokeWidth = dp(13).toFloat()
                            strokeCap = Paint.Cap.ROUND
                        }
                        private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = ink
                            textAlign = Paint.Align.CENTER
                            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                        }
                        private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = muted
                            textAlign = Paint.Align.CENTER
                        }
                        private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = accent
                            style = Paint.Style.STROKE
                            strokeWidth = dp(13).toFloat()
                            strokeCap = Paint.Cap.ROUND
                        }
                        override fun onDraw(canvas: android.graphics.Canvas) {
                            super.onDraw(canvas)
                            val cx = width / 2f
                            val cy = dp(91).toFloat()
                            val radius = dp( sixtyFive() ).toFloat()
                            val bounds = android.graphics.RectF(cx - radius, cy - radius, cx + radius, cy + radius)
                            canvas.drawArc(bounds, 135f, 270f, false, trackPaint)
                            val fraction = if (maximum > 0.0) (value / maximum).coerceIn(0.0, 1.0).toFloat() else 0f
                            if (fraction > 0f) canvas.drawArc(bounds, 135f, 270f * fraction, false, arcPaint)
                            valuePaint.textSize = dp(25).toFloat()
                            val displayValue = if (value > 0.0) String.format(Locale.US, "%.1f", value).removeSuffix(".0") else "—"
                            canvas.drawText(displayValue, cx, cy + dp(7), valuePaint)
                            unitPaint.textSize = dp(11).toFloat()
                            canvas.drawText(if (value > 0.0) valueUnit else emptyLabel, cx, cy + dp(27), unitPaint)
                            unitPaint.textSize = dp(12).toFloat()
                            canvas.drawText(title, cx, dp(174).toFloat(), unitPaint)
                        }
                        private fun sixtyFive() = 65
                    }.apply {
                        contentDescription = "$title: $value $valueUnit. $detail"
                        minimumHeight = dp(190)
                    }
                    body.addView(gauge, LayoutParams(-1, dp(190)))
                    card(detail)
                }

                label(tr("STATISTIK LANGKAH", "STEP STATISTICS"))
                addFitnessGauge(
                    tr("LANGKAH HARI INI", "TODAY'S STEPS"),
                    stepsToday.toDouble(),
                    8000.0,
                    tr("langkah", "steps"),
                    stepsTodaySource + "\n" + tr("Minggu ini: ${stepsWeek} langkah  ·  Bulan ini: ${stepsMonth} langkah", "This week: ${stepsWeek} steps  ·  This month: ${stepsMonth} steps"),
                    green
                )
                label(tr("GRAFIK LANGKAH · 7 HARI", "STEP GRAPH · 7 DAYS"))
                val chart = object : View(this@MainActivity) {
                    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = green; style = Paint.Style.FILL }
                    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(220, 229, 224); strokeWidth = dp(1).toFloat() }
                    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = dp(10).toFloat(); textAlign = Paint.Align.RIGHT }
                    private val dayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = dp(10).toFloat(); textAlign = Paint.Align.CENTER }
                    override fun onDraw(canvas: android.graphics.Canvas) {
                        super.onDraw(canvas)
                        val left = dp(48).toFloat()
                        val right = width - dp(12).toFloat()
                        val top = dp(16).toFloat()
                        val bottom = height - dp(32).toFloat()
                        if (right <= left || bottom <= top) return
                        val maxSteps = maxOf(1000L, stepSeries.maxOfOrNull { it.second } ?: 0L)
                        for (i in 0..4) {
                            val fraction = i / 4f
                            val y = bottom - (bottom - top) * fraction
                            canvas.drawLine(left, y, right, y, gridPaint)
                            val value = (maxSteps * i / 4L)
                            canvas.drawText(String.format(Locale.US, "%,d", value), left - dp(7), y + dp(4), axisPaint)
                        }
                        val slot = (right - left) / 7f
                        val barWidth = (slot * 0.56f).coerceAtLeast(dp(8).toFloat())
                        stepSeries.forEachIndexed { index, entry ->
                            val barHeight = (bottom - top) * (entry.second.toFloat() / maxSteps.toFloat())
                            val x = left + slot * index + (slot - barWidth) / 2f
                            canvas.drawRoundRect(x, bottom - barHeight, x + barWidth, bottom, dp(4).toFloat(), dp(4).toFloat(), barPaint)
                            val dayLabel = entry.first.dayOfMonth.toString()
                            canvas.drawText(dayLabel, x + barWidth / 2f, height - dp(10).toFloat(), dayPaint)
                        }
                    }
                }.apply {
                    minimumHeight = dp(190)
                    setBackgroundColor(Color.WHITE)
                }
                body.addView(chart, LayoutParams(-1, dp(205)))
                card(tr("Nombor di bawah graf ialah tarikh bulan. Data menggabungkan jumlah harian Health Connect (jika tersedia) atau sensor telefon bagi setiap tarikh, tanpa menjumlahkan kedua-dua sumber untuk hari yang sama.", "Numbers below the graph are calendar dates. Data uses the daily Health Connect total when available, otherwise the phone sensor, without adding both sources for the same date."))

                val thisWeek = sessions.filter { fitnessDate(it.startedAt)?.let { d -> !d.isBefore(weekStart) && !d.isAfter(today) } == true }
                val thisMonth = sessions.filter { fitnessDate(it.startedAt)?.let { d -> !d.isBefore(monthStart) && !d.isAfter(today) } == true }
                val weekKm = thisWeek.sumOf { it.distanceMeters } / 1000.0
                val monthKm = thisMonth.sumOf { it.distanceMeters } / 1000.0
                card(tr("KEMAJUAN MINGGU INI\nAktiviti: ${thisWeek.size} · Masa: ${thisWeek.sumOf { it.durationSeconds } / 60} minit · Jarak: ${"%.2f".format(Locale.US, weekKm)} km\nLangkah: ${stepsWeek}", "THIS WEEK\nActivities: ${thisWeek.size} · Time: ${thisWeek.sumOf { it.durationSeconds } / 60} min · Distance: ${"%.2f".format(Locale.US, weekKm)} km\nSteps: ${stepsWeek}"))
                card(tr("KEMAJUAN BULAN INI\nAktiviti: ${thisMonth.size} · Masa: ${thisMonth.sumOf { it.durationSeconds } / 60} minit · Jarak: ${"%.2f".format(Locale.US, monthKm)} km\nLangkah: ${stepsMonth}", "THIS MONTH\nActivities: ${thisMonth.size} · Time: ${thisMonth.sumOf { it.durationSeconds } / 60} min · Distance: ${"%.2f".format(Locale.US, monthKm)} km\nSteps: ${stepsMonth}"))
                label(tr("FITNESS ANALYTICS · PILIH TEMPOH & TARIKH", "FITNESS ANALYTICS · SELECT DATE RANGE"))
                var rangeStart = today
                var rangeEnd = today
                val rangeSummary = TextView(this@MainActivity).apply {
                    textSize = 14f
                    setTextColor(ink)
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    setBackgroundColor(Color.WHITE)
                }
                fun updateRangeSummary() {
                    val end = if (rangeEnd.isBefore(rangeStart)) rangeStart else rangeEnd
                    fun selectedDate(value: String): java.time.LocalDate? =
                        runCatching { java.time.Instant.parse(value).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }.getOrNull()
                            ?: runCatching { java.time.LocalDateTime.parse(value).toLocalDate() }.getOrNull()
                            ?: runCatching { java.time.LocalDate.parse(value.take(10)) }.getOrNull()
                    val selectedSessions = sessions.filter { session ->
                        selectedDate(session.startedAt)?.let { date -> !date.isBefore(rangeStart) && !date.isAfter(end) } == true
                    }
                    val selectedSteps = (0L..java.time.temporal.ChronoUnit.DAYS.between(rangeStart, end))
                        .sumOf { offset -> stepsOn(rangeStart.plusDays(offset)) }
                    val selectedKm = selectedSessions.sumOf { it.distanceMeters } / 1000.0
                    val selectedMinutes = selectedSessions.sumOf { it.durationSeconds } / 60
                    val heading = "${rangeStart} — ${end}"
                    rangeSummary.text = if (selectedSessions.isEmpty() && selectedSteps == 0L) {
                        "${heading}\n" + tr("Tiada rekod aktiviti untuk tempoh dipilih.", "No activity records for the selected period.")
                    } else {
                        "${heading}\n" + tr("Aktiviti: ${selectedSessions.size}\nMasa: ${selectedMinutes} minit\nJarak GPS: ${"%.2f".format(Locale.US, selectedKm)} km\nLangkah: ${selectedSteps}", "Activities: ${selectedSessions.size}\nTime: ${selectedMinutes} min\nGPS distance: ${"%.2f".format(Locale.US, selectedKm)} km\nSteps: ${selectedSteps}")
                    }
                }
                body.addView(rangeSummary, LayoutParams(-1, -2))
                fun applyRange(start: java.time.LocalDate, end: java.time.LocalDate) {
                    rangeStart = if (start.isBefore(end)) start else end
                    rangeEnd = if (start.isBefore(end)) end else start
                    updateRangeSummary()
                }
                button(tr("Hari ini", "Today")) { applyRange(today, today) }
                button(tr("Semalam", "Yesterday")) { val d = today.minusDays(1); applyRange(d, d) }
                button(tr("3 hari", "3 days")) { applyRange(today.minusDays(2), today) }
                button(tr("7 hari", "7 days")) { applyRange(today.minusDays(6), today) }
                button(tr("Minggu ini", "This week")) { applyRange(weekStart, today) }
                button(tr("Bulan ini", "This month")) { applyRange(monthStart, today) }
                button(tr("Pilih tarikh mula & akhir", "Choose start & end dates")) {
                    val startPicker = android.app.DatePickerDialog(this@MainActivity, { _, y, m, d ->
                        val start = java.time.LocalDate.of(y, m + 1, d)
                        android.app.DatePickerDialog(this@MainActivity, { _, ey, em, ed ->
                            applyRange(start, java.time.LocalDate.of(ey, em + 1, ed))
                        }, today.year, today.monthValue - 1, today.dayOfMonth).show()
                    }, today.year, today.monthValue - 1, today.dayOfMonth)
                    startPicker.setTitle(tr("Pilih tarikh mula", "Choose start date"))
                    startPicker.show()
                }
                updateRangeSummary()


                fun metFor(session: FitnessSession): Double {
                    val saved = runCatching {
                        if (session.notes.startsWith(FitnessTrackingService.META_PREFIX)) {
                            org.json.JSONObject(session.notes.removePrefix(FitnessTrackingService.META_PREFIX)).optDouble("metValue", 0.0)
                        } else 0.0
                    }.getOrDefault(0.0)
                    if (saved > 0.0) return saved
                    return when (session.activityType.lowercase(Locale.ROOT)) {
                        "walking", "berjalan" -> 3.5
                        "running", "jogging", "larian" -> 8.0
                        "cycling", "berbasikal" -> 6.8
                        else -> 0.0
                    }
                }
                val metSessions = sessions.filter { session ->
                    fitnessDate(session.startedAt)?.let { date -> !date.isBefore(rangeStart) && !date.isAfter(rangeEnd) } == true
                }.mapNotNull { session ->
                    val met = metFor(session)
                    if (met > 0.0 && session.durationSeconds > 0L) met to session.durationSeconds / 60.0 else null
                }
                val totalMetMinutes = metSessions.sumOf { it.first * it.second }
                val metDuration = metSessions.sumOf { it.second }
                val averageMet = if (metDuration > 0.0) totalMetMinutes / metDuration else 0.0
                label(tr("INTENSITI AKTIVITI · MET", "ACTIVITY INTENSITY · MET"))
                addFitnessGauge(
                    tr("PURATA INTENSITI", "AVERAGE INTENSITY"),
                    averageMet,
                    10.0,
                    "MET",
                    tr("MET-minit terkumpul: ${"%.1f".format(Locale.US, totalMetMinutes)}. Anggaran berdasarkan jenis dan tempoh aktiviti yang direkodkan; bukan bacaan sensor langsung.", "Accumulated MET-minutes: ${"%.1f".format(Locale.US, totalMetMinutes)}. Estimated from recorded activity type and duration; not a direct sensor reading."),
                    Color.rgb(20, 132, 112),
                    tr("Tiada rekod aktiviti", "No activity records")
                )

                label(tr("PECAHAN MENGIKUT JENIS", "BREAKDOWN BY TYPE"))
                val activityGroups = sessions.groupBy { it.activityType }.toList().sortedByDescending { it.second.size }
                if (activityGroups.isEmpty()) card(tr("Belum ada sesi GPS atau aktiviti manual. Kiraan langkah dipaparkan secara berasingan di atas.", "No GPS or manual activity sessions yet. Step counts are shown separately above."))
                activityGroups.forEach { (activity, items) ->
                    val groupMinutes = items.sumOf { it.durationSeconds } / 60
                    val groupKm = items.sumOf { it.distanceMeters } / 1000.0
                    card("$activity\n${items.size} sesi · $groupMinutes minit · ${"%.2f".format(Locale.US, groupKm)} km")
                }
                label(tr("LANGKAH HARI INI", "TODAY’S STEPS"))
                button(tr("👟 Lihat kiraan langkah", "👟 View step count")) { showActivity() }
                label(tr("MULA AKTIVITI GPS", "START GPS ACTIVITY"))
                button(tr("🚶 Berjalan", "🚶 Walking")) { startFitnessGps("Walking") }
                button(tr("🏃 Jogging / Larian", "🏃 Jogging / Running")) { startFitnessGps("Running") }
                button(tr("🚴 Berbasikal", "🚴 Cycling")) { startFitnessGps("Cycling") }
                label(tr("REKOD MANUAL", "MANUAL LOG"))
                button(tr("💪 Senaman / Aktiviti lain", "💪 Exercise / Other activity")) { addFitnessSession() }
                button(tr("🏊 Rekod berenang", "🏊 Log swimming")) { addFitnessSession("Swimming") }
                button(tr("💧 Pengambilan air", "💧 Water intake")) { addFitnessMetric("Hydration", "ml") }
                button(tr("😴 Rekod tidur", "😴 Log sleep")) { addFitnessMetric("Sleep", "jam") }
                button(tr("❤️ Kadar denyutan jantung", "❤️ Heart rate")) { addFitnessMetric("Heart Rate", "bpm") }
                button(tr("🎯 Tambah sasaran", "🎯 Add goal")) { addFitnessGoal() }
                label(tr("SEJARAH AKTIVITI", "ACTIVITY HISTORY"))
                button(tr("🖨 Cetak / Eksport semua rekod PDF", "🖨 Print / Export all records as PDF")) { exportFitnessReport() }
                label(tr("LAPORAN BERKALA", "PERIODIC REPORTS"))
                button(tr("📅 Laporan minggu ini (PDF)", "📅 This week’s report (PDF)")) { exportFitnessReport(period = "WEEK") }
                button(tr("🗓 Laporan bulan ini (PDF)", "🗓 This month’s report (PDF)")) { exportFitnessReport(period = "MONTH") }
                if (sessions.isEmpty()) card(tr("Belum ada sesi aktiviti direkodkan.", "No activity sessions recorded yet."))
                sessions.forEach { session ->
                    val distanceKm = session.distanceMeters / 1000.0
                    val averageSpeed = if (session.durationSeconds > 0 && session.distanceMeters > 0) session.distanceMeters / session.durationSeconds * 3.6 else 0.0
                    card("${session.activityType} · ${session.startedAt}\nTempoh: ${session.durationSeconds / 60} minit · Jarak: ${"%.2f".format(Locale.US, distanceKm)} km\nKelajuan purata: ${"%.2f".format(Locale.US, averageSpeed)} km/j")
                    button(tr("📋 Buka halaman aktiviti", "📋 Open activity details")) { showFitnessRouteDetails(session) }
                    button(tr("🖨 Cetak rekod aktiviti", "🖨 Print activity record")) { exportFitnessReport(session) }
                }
                label(tr("METRIK TERKINI", "LATEST METRICS"))
                metrics.take(12).forEach { metric -> card("${metric.metricType}: ${metric.value} ${metric.unit} · ${metric.recordedAt}") }
                label(tr("SASARAN", "GOALS"))
                if (goals.isEmpty()) card(tr("Belum ada sasaran aktif.", "No active goals."))
                goals.forEach { goal -> card("${goal.goalType}: ${goal.targetValue} ${goal.unit} · ${goal.period}") }
            }
        }
        button("Kembali") { goBack() }
    }

    private fun showFitnessRouteDetails(session: FitnessSession) {
        val meta = runCatching {
            if (session.notes.startsWith(FitnessTrackingService.META_PREFIX)) {
                org.json.JSONObject(session.notes.removePrefix(FitnessTrackingService.META_PREFIX))
            } else org.json.JSONObject()
        }.getOrDefault(org.json.JSONObject())
        val weather = runCatching { meta.optJSONObject("weather") ?: org.json.JSONObject() }.getOrDefault(org.json.JSONObject())
        val startPlace = meta.optString("startPlace").takeIf { it.isNotBlank() } ?: "Tidak dikenal pasti"
        val endPlace = meta.optString("endPlace").takeIf { it.isNotBlank() } ?: "Tidak dikenal pasti"
        val distanceKm = session.distanceMeters / 1000.0
        val averageSpeed = if (session.durationSeconds > 0) session.distanceMeters / session.durationSeconds * 3.6 else 0.0
        val pace = if (distanceKm > 0.0 && session.durationSeconds > 0) session.durationSeconds / 60.0 / distanceKm else 0.0
        val maxSpeed = meta.optDouble("maxSpeedKmh", 0.0)
        val dateFormatter = java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.getDefault())
            .withZone(java.time.ZoneId.systemDefault())
        val startTime = runCatching { dateFormatter.format(java.time.Instant.parse(session.startedAt)) }.getOrDefault(session.startedAt)
        val endTime = runCatching { dateFormatter.format(java.time.Instant.parse(session.endedAt)) }.getOrDefault(session.endedAt)
        val weatherText = if (weather.has("temperatureC")) {
            val code = weather.optInt("weatherCode", -1)
            val condition = when (code) {
                0 -> "Cerah"
                1, 2 -> "Sebahagian berawan"
                3 -> "Mendung"
                45, 48 -> "Berkabus"
                in 51..67 -> "Hujan renyai / hujan"
                in 71..77 -> "Salji"
                in 80..82 -> "Hujan"
                in 95..99 -> "Ribut petir"
                else -> "Keadaan cuaca direkodkan"
            }
            "$condition · ${weather.optDouble("temperatureC", 0.0)}°C\nKelembapan: ${weather.optInt("humidityPercent", -1).takeIf { it >= 0 }?.let { "$it%" } ?: "Tiada data"} · Hujan: ${weather.optDouble("precipitationMm", 0.0)} mm · Angin: ${weather.optDouble("windKmh", 0.0)} km/j"
        } else "Tiada data cuaca (internet/lokasi mungkin tidak tersedia ketika aktiviti tamat)."
        val calorieText = if (session.calories > 0.0 && meta.optBoolean("caloriesEstimated", false)) {
            "${"%.0f".format(Locale.US, session.calories)} kcal (anggaran berdasarkan rekod berat terkini)"
        } else "Belum tersedia — rekod berat badan diperlukan untuk anggaran lebih sesuai."
        val hasRoute = runCatching {
            val points = org.json.JSONArray(session.routePointsJson)
            (0 until points.length()).count { index ->
                val point = points.optJSONObject(index)
                point != null && point.optDouble("lat", Double.NaN).isFinite() &&
                    point.optDouble("lon", Double.NaN).isFinite()
            } >= 2
        }.getOrDefault(false)

        base("Butiran Aktiviti · ${session.activityType}")
        label("RINGKASAN AKTIVITI")
        card("Aktiviti: ${session.activityType}\nTarikh & masa mula: $startTime\nTarikh & masa tamat: $endTime\nTempoh: ${session.durationSeconds / 60} minit\nJarak: ${"%.2f".format(Locale.US, distanceKm)} km\nKelajuan purata: ${"%.2f".format(Locale.US, averageSpeed)} km/j\nKelajuan maksimum: ${"%.2f".format(Locale.US, maxSpeed)} km/j\nPace purata: ${if (pace > 0) "${"%.1f".format(Locale.US, pace)} min/km" else "Tidak tersedia"}\nKalori: $calorieText")
        label("LOKASI & LALUAN")
        card("Mula: $startPlace\nTamat: $endPlace")
        if (hasRoute) {
            button("🗺 BUKA PETA LALUAN") { showFitnessRouteMap(session) }
        } else {
            card("Peta laluan tidak tersedia untuk rekod ini. Aktiviti manual atau rekod GPS tanpa titik lokasi tidak mempunyai laluan untuk dipaparkan.")
        }
        label("KEADAAN CUACA")
        card("$weatherText\n\nNota: Cuaca ialah snapshot ketika aktiviti tamat, bukan bacaan sepanjang keseluruhan laluan. Kalori ialah anggaran, bukan ukuran perubatan.")
        button("Cetak / Simpan PDF") { exportFitnessReport(session) }
        button("Kembali ke Sejarah Aktiviti") { showFitness() }
    }

    private fun showFitnessRouteMap(session: FitnessSession) {
        val points = runCatching { org.json.JSONArray(session.routePointsJson) }.getOrNull()
        val validCount = points?.let { array ->
            (0 until array.length()).count { index ->
                val point = array.optJSONObject(index)
                point != null && point.optDouble("lat", Double.NaN).isFinite() &&
                    point.optDouble("lon", Double.NaN).isFinite()
            }
        } ?: 0
        base("Peta Laluan · ${session.activityType}")
        card("${session.activityType} · ${"%.2f".format(Locale.US, session.distanceMeters / 1000.0)} km · ${session.durationSeconds / 60} minit")
        if (validCount < 2) {
            card("Data GPS tidak mencukupi untuk melukis laluan. Butiran aktiviti masih boleh dilihat.")
        } else {
            val mapView = WebView(this).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                setBackgroundColor(Color.rgb(239, 245, 241))
                val pointsLiteral = org.json.JSONObject.quote(session.routePointsJson)
                val html = """
                    <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1.0">
                    <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css"/>
                    <style>html,body,#map{height:100%;margin:0;background:#edf4ef;font-family:Arial}#msg{padding:16px;color:#234}</style>
                    </head><body><div id="map"></div><script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
                    <script>
                    try {
                      const points = JSON.parse($pointsLiteral);
                      const valid = points.filter(p => Number.isFinite(p.lat) && Number.isFinite(p.lon));
                      if (!valid.length) { document.getElementById('map').innerHTML='<div id="msg">Tiada titik GPS untuk dipaparkan.</div>'; }
                      else {
                        const map = L.map('map');
                        L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'© OpenStreetMap'}).addTo(map);
                        const line = valid.map(p => [p.lat,p.lon]);
                        const route = L.polyline(line,{color:'#087f5b',weight:5,opacity:0.9}).addTo(map);
                        L.marker(line[0]).addTo(map).bindPopup('Mula');
                        L.marker(line[line.length-1]).addTo(map).bindPopup('Tamat');
                        map.fitBounds(route.getBounds(),{padding:[24,24]});
                      }
                    } catch(e) { document.getElementById('map').innerHTML='<div id="msg">Peta tidak dapat dipaparkan. Data laluan masih disimpan.</div>'; }
                    </script></body></html>
                """.trimIndent()
                loadDataWithBaseURL("https://unpkg.com", html, "text/html", "UTF-8", null)
            }
            body.addView(mapView, LayoutParams(-1, dp(420)))
            card("Peta memerlukan sambungan internet untuk memuatkan peta asas. Titik laluan GPS disimpan secara setempat pada telefon.")
        }
        button("Kembali ke Butiran Aktiviti") { showFitnessRouteDetails(session) }
    }

    private fun exportFitnessReport(session: FitnessSession? = null, period: String? = null) {
        if (!requirePatient()) return
        lifecycleScope.launch {
            val reportPatientId = selectedPatientId
            val allRecords = if (session == null) db.fitnessDao().sessionsForProfile(reportPatientId).first()
                else listOf(session).filter { it.patientId == reportPatientId }
            val today = java.time.LocalDate.now()
            val periodStart = when (period) {
                "WEEK" -> today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                "MONTH" -> today.withDayOfMonth(1)
                else -> null
            }
            fun recordDate(value: String): java.time.LocalDate? {
                return runCatching { java.time.Instant.parse(value).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }.getOrNull()
                    ?: runCatching { java.time.LocalDateTime.parse(value).toLocalDate() }.getOrNull()
                    ?: runCatching { java.time.LocalDate.parse(value.take(10)) }.getOrNull()
            }
            val records = if (periodStart == null) allRecords else allRecords.filter { item ->
                recordDate(item.startedAt)?.let { !it.isBefore(periodStart) && !it.isAfter(today) } == true
            }
            val metrics = if (session == null) db.fitnessDao().metricsForProfile(reportPatientId).first()
                .filter { metric -> periodStart == null || recordDate(metric.recordedAt)?.let { !it.isBefore(periodStart) && !it.isAfter(today) } == true }
                else emptyList()
            val goals = if (session == null) db.fitnessDao().activeGoalsForProfile(reportPatientId).first() else emptyList()
            val profileName = db.dao().allPatients().firstOrNull { it.id == reportPatientId }?.name ?: "Profil keluarga"
            val periodLabel = when (period) {
                "WEEK" -> "Minggu ini (${periodStart} hingga ${today})"
                "MONTH" -> "Bulan ini (${periodStart} hingga ${today})"
                else -> "Semua rekod"
            }
            val report = StringBuilder()
            report.append("MYMEDIVIA - LAPORAN FITNESS & AKTIVITI\n")
            report.append("Profil: ").append(profileName).append("\n")
            report.append("ID profil: ").append(reportPatientId).append("\n")
            report.append("Tempoh laporan: ").append(periodLabel).append("\n")
            report.append("Tarikh laporan: ").append(java.time.LocalDateTime.now()).append("\n")
            report.append("Jumlah rekod aktiviti: ").append(records.size).append("\n")
            report.append("Jumlah metrik: ").append(metrics.size).append("\n")
            report.append("=".repeat(54)).append("\n\n")
            records.forEachIndexed { index, item ->
                val averageSpeed = if (item.durationSeconds > 0 && item.distanceMeters > 0) item.distanceMeters / item.durationSeconds * 3.6 else 0.0
                report.append("REKOD ").append(index + 1).append("\n")
                report.append("Aktiviti: ").append(item.activityType).append("\n")
                report.append("Mula: ").append(item.startedAt).append("\n")
                report.append("Tamat: ").append(item.endedAt.ifBlank { "Tidak direkodkan" }).append("\n")
                report.append("Tempoh: ").append(item.durationSeconds / 60).append(" minit\n")
                report.append("Jarak: ").append(String.format(Locale.US, "%.2f km", item.distanceMeters / 1000.0)).append("\n")
                report.append("Kelajuan purata anggaran: ").append(String.format(Locale.US, "%.2f km/j", averageSpeed)).append("\n")
                report.append("Langkah: ").append(if (item.steps > 0) item.steps.toString() else "Tidak direkodkan").append("\n")
                report.append("Kelajuan maksimum GPS: ").append(String.format(Locale.US, "%.2f km/j", runCatching { org.json.JSONArray(item.routePointsJson) }.getOrNull()?.let { points -> (0 until points.length()).mapNotNull { points.optJSONObject(it)?.optDouble("speedKmh")?.takeIf { v -> v > 0 } }.maxOrNull() } ?: 0.0)).append("\n")
                report.append("Kalori: ").append(if (item.calories > 0) String.format(Locale.US, "%.0f kcal (anggaran)", item.calories) else "Tidak tersedia").append("\n")
                report.append("Purata denyutan jantung: ").append(item.averageHeartRateBpm?.let { "$it bpm" } ?: "Tidak direkodkan").append("\n")
                val meta = runCatching { if (item.notes.startsWith(FitnessTrackingService.META_PREFIX)) org.json.JSONObject(item.notes.removePrefix(FitnessTrackingService.META_PREFIX)) else org.json.JSONObject() }.getOrDefault(org.json.JSONObject())
                report.append("Lokasi mula: ").append(meta.optString("startPlace", "Tidak dikenal pasti")).append("\n")
                report.append("Lokasi tamat: ").append(meta.optString("endPlace", "Tidak dikenal pasti")).append("\n")
                val weather = meta.optJSONObject("weather")
                if (weather != null && weather.has("temperatureC")) {
                    report.append("Cuaca ketika aktiviti tamat: ").append(weather.optDouble("temperatureC")).append("°C, hujan ").append(weather.optDouble("precipitationMm")).append(" mm, angin ").append(weather.optDouble("windKmh")).append(" km/j\n")
                } else report.append("Cuaca: Tidak tersedia\n")
                report.append("Nota: ").append(if (item.notes.startsWith(FitnessTrackingService.META_PREFIX)) "Maklumat lokasi/cuaca disimpan secara automatik." else item.notes.ifBlank { "Tiada" }).append("\n")
                val routePoints = runCatching { org.json.JSONArray(item.routePointsJson) }.getOrNull()
                if (routePoints != null && routePoints.length() > 0) {
                    report.append("Titik laluan GPS: ").append(routePoints.length()).append("\n")
                    for (pointIndex in 0 until routePoints.length()) {
                        val point = routePoints.optJSONObject(pointIndex) ?: continue
                        report.append("  ").append(point.optDouble("lat")).append(", ").append(point.optDouble("lon")).append("\n")
                    }
                } else report.append("Laluan GPS: Tiada data laluan\n")
                report.append("-".repeat(54)).append("\n\n")
            }
            if (metrics.isNotEmpty()) {
                report.append("METRIK KECERGASAN\n")
                metrics.forEach { metric ->
                    report.append(metric.metricType).append(": ")
                        .append(metric.value).append(" ").append(metric.unit)
                        .append(" · ").append(metric.recordedAt)
                        .append(" · Sumber: ").append(metric.source).append("\n")
                }
                report.append("\n")
            }
            if (session == null) {
                val stepPrefs = getSharedPreferences("medi_reminder_steps", MODE_PRIVATE)
                report.append("STATISTIK LANGKAH HARIAN\\n")
                var reportStepTotal = 0L
                val firstDate = periodStart ?: today
                var date = firstDate
                while (!date.isAfter(today)) {
                    val dayKey = date.toString()
                    val watchMetric = metrics.lastOrNull { metric ->
                        metric.metricType.equals("Steps", true) &&
                            metric.source == "HEALTH_CONNECT" &&
                            metric.notes == "HC_IMPORT:$dayKey:Steps"
                    }
                    val dailySteps = watchMetric?.value?.toLong()?.coerceAtLeast(0L)
                        ?: stepPrefs.getLong(StepTrackingService.stepsKey(reportPatientId, dayKey), 0L).coerceAtLeast(0L)
                    if (dailySteps > 0L) {
                        report.append(dayKey).append(": ").append(dailySteps).append(" langkah\\n")
                        reportStepTotal += dailySteps
                    }
                    date = date.plusDays(1)
                }
                report.append("Jumlah langkah (tempoh): ").append(reportStepTotal).append("\\n\\n")
            }
            if (goals.isNotEmpty()) {
                report.append("SASARAN AKTIF\n")
                goals.forEach { goal ->
                    report.append(goal.goalType).append(": ")
                        .append(goal.targetValue).append(" ").append(goal.unit)
                        .append(" · ").append(goal.period).append("\n")
                }
            }
            pendingReportText = report.toString()
            val fileName = when (period) {
                "WEEK" -> "MYMEDIVIA-Fitness-Mingguan-${today}.pdf"
                "MONTH" -> "MYMEDIVIA-Fitness-Bulanan-${today}.pdf"
                else -> if (session == null) "MYMEDIVIA-Fitness-${today}.pdf" else "MYMEDIVIA-Aktiviti-${session.id}.pdf"
            }
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/pdf"
                putExtra(Intent.EXTRA_TITLE, fileName)
            }
            startActivityForResult(intent, CREATE_REPORT_PDF)
        }
    }

    private fun addFitnessSession(presetType: String = "") {
        val type = EditText(this).apply { hint = "Jenis aktiviti (Yoga, Workout, Swimming dan lain-lain)"; setText(presetType) }
        val duration = EditText(this).apply { hint = "Tempoh dalam minit"; inputType = 2 }
        val notes = EditText(this).apply { hint = "Nota (pilihan)" }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0); addView(type); addView(duration); addView(notes) }
        AlertDialog.Builder(this).setTitle("Rekod senaman").setView(layout).setNegativeButton("Batal", null).setPositiveButton("Simpan") { _, _ ->
            val minutes = duration.text.toString().toLongOrNull() ?: 0L
            if (type.text.isBlank() || minutes !in 1L..1440L) {
                Toast.makeText(this, "Masukkan jenis aktiviti dan tempoh antara 1 hingga 1440 minit.", Toast.LENGTH_LONG).show()
                return@setPositiveButton
            }
            if (selectedPatientId <= 0L) return@setPositiveButton
            lifecycleScope.launch {
                db.fitnessDao().addSession(FitnessSession(patientId=selectedPatientId, activityType=type.text.toString().trim(), startedAt=java.time.Instant.now().toString(), durationSeconds=minutes*60, notes=notes.text.toString()))
                runOnUiThread { showFitness() }
            }
        }.show()
    }

    private fun addFitnessMetric(metricType: String, unit: String) {
        val value = EditText(this).apply { hint = "Nilai ($unit)"; inputType = 8194 }
        AlertDialog.Builder(this).setTitle("Rekod $metricType").setView(value).setNegativeButton("Batal", null).setPositiveButton("Simpan") { _, _ ->
            val number = value.text.toString().replace(',', '.').toDoubleOrNull()
            if (number == null || !number.isFinite() || number <= 0.0 || number > 100000.0) {
                Toast.makeText(this, "Masukkan bacaan nombor yang sah dan lebih besar daripada sifar.", Toast.LENGTH_LONG).show()
                return@setPositiveButton
            }
            if (selectedPatientId <= 0L) return@setPositiveButton
            lifecycleScope.launch {
                db.fitnessDao().addMetric(FitnessMetric(patientId=selectedPatientId, metricType=metricType, value=number, unit=unit, recordedAt=java.time.Instant.now().toString()))
                runOnUiThread { showFitness() }
            }
        }.show()
    }

    private fun addFitnessGoal() {
        val type = EditText(this).apply { hint = "Jenis sasaran (Langkah, Jarak dan lain-lain)" }
        val target = EditText(this).apply { hint = "Nilai sasaran"; inputType = 8194 }
        val unit = EditText(this).apply { hint = "Unit (langkah, km dan lain-lain)" }
        val period = EditText(this).apply { hint = "Tempoh (Harian / Mingguan)" }
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0); addView(type); addView(target); addView(unit); addView(period) }
        AlertDialog.Builder(this).setTitle("Sasaran kecergasan").setView(layout).setNegativeButton("Batal", null).setPositiveButton("Simpan") { _, _ ->
            val amount = target.text.toString().replace(',', '.').toDoubleOrNull()
            val periodValue = period.text.toString().trim().ifBlank { "Harian" }
            if (type.text.isBlank() || amount == null || !amount.isFinite() || amount <= 0.0 ||
                amount > 100000000.0 || unit.text.isBlank() ||
                periodValue.lowercase(Locale.ROOT) !in setOf("harian", "mingguan", "bulanan", "daily", "weekly", "monthly")) {
                Toast.makeText(this, "Semak jenis, nilai sasaran, unit dan tempoh (Harian/Mingguan/Bulanan).", Toast.LENGTH_LONG).show()
                return@setPositiveButton
            }
            if (selectedPatientId <= 0L) return@setPositiveButton
            lifecycleScope.launch {
                db.fitnessDao().addGoal(FitnessGoal(patientId=selectedPatientId, goalType=type.text.toString().trim(), targetValue=amount, unit=unit.text.toString().trim(), period=periodValue, startDate=java.time.LocalDate.now().toString()))
                runOnUiThread { showFitness() }
            }
        }.show()
    }

    private fun showActivity() {
        if (!requirePatient()) return
        stepUiHandler.removeCallbacks(stepUiTicker)
        base("Aktiviti & Langkah")
        card("Pemantauan langkah menggunakan sensor telefon melalui servis latar hadapan. Meter dikemas kini daripada bacaan sensor sebenar, bukan animasi simulasi.")
        stepCounterView = TextView(this).apply {
            text = ui("Sedang menunggu sensor langkah…")
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(darkGreen)
            setPadding(dp(16), dp(22), dp(16), dp(18))
            background = rounded(Color.WHITE, dp(16).toFloat())
        }
        body.addView(stepCounterView, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        stepMeterStatusView = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(muted)
            setPadding(dp(12), dp(10), dp(12), dp(4))
        }
        body.addView(stepMeterStatusView, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        stepMeterView = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 10_000
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(green)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(225, 231, 228))
            scaleY = 2.2f
        }
        body.addView(stepMeterView, LayoutParams(-1, dp(18)).apply { setMargins(dp(24), dp(8), dp(24), dp(14)) })
        button(tr("HANTAR LANGKAH KE HEALTH CONNECT", "SHARE STEPS TO HEALTH CONNECT")) {
            lifecycleScope.launch {
                try {
                    val granted = HealthConnectManager.grantedPermissions(this@MainActivity)
                    if (HealthConnectManager.writeStepsPermission !in granted) {
                        healthConnectPermissionLauncher.launch(setOf(HealthConnectManager.writeStepsPermission))
                        return@launch
                    }
                    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
                    val steps = getSharedPreferences("medi_reminder_steps", MODE_PRIVATE)
                        .getLong(StepTrackingService.stepsKey(selectedPatientId, today), 0L)
                    if (steps <= 0L) {
                        Toast.makeText(this@MainActivity, tr("Tiada langkah untuk dihantar hari ini.", "There are no steps to share today."), Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val written = HealthConnectManager.writeTodaySteps(this@MainActivity, selectedPatientId.toString(), steps)
                    Toast.makeText(
                        this@MainActivity,
                        tr("$steps langkah MYMEDIVIA dihantar ke Health Connect.", "$steps MYMEDIVIA steps shared to Health Connect."),
                        Toast.LENGTH_LONG
                    ).show()
                    stepMeterStatusView?.text = tr("$steps langkah dikongsi ke Health Connect.", "$steps steps shared to Health Connect.")
                } catch (e: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        tr("Gagal berkongsi langkah: " + (e.message ?: "Ralat"), "Could not share steps: " + (e.message ?: "Error")),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        val activityPermissionGranted = android.os.Build.VERSION.SDK_INT < 29 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
        val trackingEnabled = getSharedPreferences("medi_reminder_steps", MODE_PRIVATE)
            .getBoolean(StepTrackingService.KEY_TRACKING_ENABLED, false)
        if (!activityPermissionGranted) {
            button("Benarkan akses aktiviti") {
                ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), 745)
            }
        } else if (trackingEnabled) {
            card("Pemantauan langkah sedang aktif. Meter akan bergerak apabila sensor mengesan langkah baharu.")
        } else {
            button(tr("Mula Pemantauan Langkah", "Start Step Tracking")) { startStepTracking() }
        }
        button("Hentikan pemantauan langkah") {
            stopStepTracking()
            refreshStepCountDisplay()
            showActivity()
        }
        button("Kembali") {
            stepUiHandler.removeCallbacks(stepUiTicker)
            stepCounterView = null
            stepMeterView = null
            stepMeterStatusView = null
            goBack()
        }
        refreshStepCountDisplay()
        if (trackingEnabled) stepUiHandler.post(stepUiTicker)
    }

    private fun startStepTracking() {
        val manager = getSystemService(SENSOR_SERVICE) as SensorManager
        if (manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) == null) {
            stepCounterView?.text = ui("Telefon ini tidak mempunyai sensor kiraan langkah.")
            return
        }
        stepTrackingActive = true
        getSharedPreferences("medi_reminder_steps", MODE_PRIVATE).edit()
            .putBoolean(StepTrackingService.KEY_TRACKING_ENABLED, true)
            .putLong(StepTrackingService.KEY_TRACKING_PATIENT_ID, selectedPatientId).apply()
        val serviceIntent = Intent(this, StepTrackingService::class.java).apply {
            action = StepTrackingService.ACTION_START
            putExtra(StepTrackingService.EXTRA_PATIENT_ID, selectedPatientId)
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) ContextCompat.startForegroundService(this, serviceIntent)
            else startService(serviceIntent)
            stepCounterView?.text = ui("Pemantauan langkah latar belakang diaktifkan. Menunggu bacaan sensor…")
            stepUiHandler.removeCallbacks(stepUiTicker)
            stepUiHandler.post(stepUiTicker)
        } catch (error: Exception) {
            stepTrackingActive = false
            stepCounterView?.text = ui("Tidak dapat memulakan pemantauan. Semak kebenaran dan tetapan bateri.")
        }
        refreshStepCountDisplay()
    }

    private fun stopStepTracking() {
        stepTrackingActive = false
        getSharedPreferences("medi_reminder_steps", MODE_PRIVATE).edit().putBoolean(StepTrackingService.KEY_TRACKING_ENABLED, false).apply()
        stopService(Intent(this, StepTrackingService::class.java))
        stepUiHandler.removeCallbacks(stepUiTicker)
        stepCounterView = null
        stepMeterView = null
        stepMeterStatusView = null
    }

    private fun refreshStepCountDisplay() {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        val steps = getSharedPreferences("medi_reminder_steps", MODE_PRIVATE).getLong(StepTrackingService.stepsKey(selectedPatientId, today), 0L)
        stepCounterView?.text = "👟  $steps " + tr("langkah hari ini", "steps today")
        val goal = 10_000L
        val progress = ((steps.toDouble() / goal.toDouble()) * 10_000.0).toInt().coerceIn(0, 10_000)
        stepMeterView?.setProgress(progress, true)
        val percent = (steps.toDouble() / goal.toDouble() * 100.0).coerceAtMost(100.0)
        val remaining = (goal - steps).coerceAtLeast(0L)
        stepMeterStatusView?.text = String.format(
            Locale.getDefault(),
            "%.1f%%  ·  %s",
            percent,
            if (remaining > 0L) tr("$remaining langkah lagi ke sasaran 10,000", "$remaining steps to the 10,000 goal")
            else tr("Sasaran 10,000 langkah dicapai!", "10,000-step goal reached!")
        )
        headerStepsView?.text = "👟  $steps " + tr("langkah hari ini", "steps today")
    }

    override fun onSensorChanged(event: SensorEvent?) {}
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
                    val chronological = values.sortedBy { it.recordedAt }
                    val numeric = chronological.mapNotNull { it.value.replace(',', '.').toDoubleOrNull() }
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

    private fun parsePrescribedQuantity(dose: String): Double {
        val value = dose.trim().lowercase(Locale.ROOT)
        val mixed = Regex("""^(\\d+)\\s+(\\d+)\\s*/\\s*(\\d+)""").find(value)
        if (mixed != null) {
            val whole = mixed.groupValues[1].toDouble()
            val numerator = mixed.groupValues[2].toDouble()
            val denominator = mixed.groupValues[3].toDouble()
            if (denominator > 0.0) return whole + numerator / denominator
        }
        val fraction = Regex("""^(\\d+)\\s*/\\s*(\\d+)""").find(value)
        if (fraction != null) {
            val numerator = fraction.groupValues[1].toDouble()
            val denominator = fraction.groupValues[2].toDouble()
            if (denominator > 0.0) return numerator / denominator
        }
        when {
            value.startsWith("½") -> return 0.5
            value.startsWith("¼") -> return 0.25
            value.startsWith("¾") -> return 0.75
        }
        return Regex("""^\\s*(\\d+(?:[.,]\\d+)?)""").find(value)
            ?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull() ?: 1.0
    }

    private fun confirmMedicineIntake(medicine: Medicine, scheduledTime: String, onSaved: () -> Unit) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        val key = "${medicine.id}_${today}_${scheduledTime}"
        lifecycleScope.launch {
            val exists = db.dao().intakeLogs(medicine.id).any { it.occurrenceKey == key }
            if (exists) {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, tr("Pengambilan waktu ini telah direkodkan.", "This dose has already been recorded."), Toast.LENGTH_LONG).show()
                }
                return@launch
            }
            val prescribedQuantity = parsePrescribedQuantity(medicine.dose)
            val now = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date())
            runCatching {
                db.dao().addIntakeLog(MedicationIntakeLog(
                    medicineId = medicine.id,
                    occurrenceKey = key,
                    scheduledAt = "$today $scheduledTime",
                    confirmedAt = now,
                    status = "CONFIRMED",
                    quantity = prescribedQuantity
                ))
            }.onSuccess {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, tr("Pengambilan ubat direkodkan.", "Medicine intake recorded."), Toast.LENGTH_SHORT).show()
                    onSaved()
                }
            }.onFailure {
                runOnUiThread {
                    Toast.makeText(this@MainActivity, tr("Rekod tidak dapat disimpan. Mungkin sudah direkodkan.", "Could not save intake. It may already be recorded."), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showMedicineIntake(medicine: Medicine) {
        base("Pengambilan Ubat")
        card("${medicine.name}\nDos: ${medicine.dose}\nWaktu berjadual: ${medicine.time}")
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        val times = medicine.time.split(',', ';').map { it.trim() }.filter { it.matches(Regex("""(?:[01]\d|2[0-3]):[0-5]\d""")) }
        label("PILIH WAKTU YANG TELAH DIAMBIL")
        times.forEach { timeValue ->
            button("Saya telah mengambil ubat · $timeValue") {
                confirmMedicineIntake(medicine, timeValue) { showMedicineIntake(medicine) }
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
            val parsedDateTime = runCatching {
                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }
                    .parse("${date.text.toString().trim()} ${time.text.toString().trim()}")?.time
            }.getOrNull()
            if (title.text.isBlank()) {
                title.error = "Isi tujuan temu janji"
                return@button
            }
            if (parsedDateTime == null || parsedDateTime <= System.currentTimeMillis()) {
                date.error = "Masukkan tarikh (YYYY-MM-DD) dan masa (HH:MM) yang sah serta belum berlalu"
                time.error = "Masa temu janji mesti sah dan belum berlalu"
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


    private fun showNcdCare() {
        if (!requirePatient()) return
        base(tr("Rawatan Susulan NCD", "NCD Follow-up Care"))
        card(tr("Rekod khas lawatan klinik untuk diabetes, tekanan darah dan pemantauan NCD. Setiap rekod disimpan mengikut profil pesakit.", "Dedicated clinic-visit records for diabetes, blood pressure and NCD monitoring. Each record is stored under the selected patient profile."))
        label(tr("Tambah lawatan akan datang", "Add a future visit"))
        val visitDate = field("Tarikh lawatan")
        val clinic = field("Nama klinik / hospital")
        val weight = field("Berat (kg)").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL }
        val height = field("Tinggi (cm)").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL }
        val systolic = field("Tekanan sistolik (mmHg)").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val diastolic = field("Tekanan diastolik (mmHg)").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val pulse = field("Nadi (bpm)").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val glucose = field("Glukosa (mmol/L)").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL }
        val glucoseType = field("Jenis glukosa: rawak / puasa / sebelum / selepas makan")
        val hba1c = field("HbA1c (%)").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL }
        val hba1cDate = field("Tarikh ujian HbA1c")
        val waist = field("Lilitan pinggang (cm)").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL }
        val medication = field("Perubahan ubat / arahan doktor")
        val notes = field("Catatan klinik / keputusan ujian")
        val followUp = field("Tarikh susulan")
        val bmiPreview = TextView(this).apply {
            text = tr("BMI akan dikira selepas berat dan tinggi diisi.", "BMI will be calculated after weight and height are entered.")
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(darkGreen)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(Color.WHITE)
        }
        body.addView(bmiPreview, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { bottomMargin=dp(10) })
        fun refreshBmi() {
            val w=weight.text.toString().toDoubleOrNull()
            val h=height.text.toString().toDoubleOrNull()?.div(100.0)
            val bmi=if(w!=null && h!=null && w>0 && h>0) w/(h*h) else null
            bmiPreview.text=if(bmi==null) tr("BMI belum dikira — masukkan berat dan tinggi.", "BMI not calculated — enter weight and height.")
                else tr("BMI: %.1f kg/m²".format(Locale.US,bmi), "BMI: %.1f kg/m²".format(Locale.US,bmi))
        }
        weight.addTextChangedListener { refreshBmi() }
        height.addTextChangedListener { refreshBmi() }
        button(tr("Simpan lawatan NCD", "Save NCD visit")) {
            val dateValue=visitDate.text.toString().trim()
            if(dateValue.isBlank()) { visitDate.error=tr("Masukkan tarikh lawatan","Enter visit date"); return@button }
            val w=weight.text.toString().toDoubleOrNull()
            val h=height.text.toString().toDoubleOrNull()
            if(w!=null && w<=0 || h!=null && h<=0) { Toast.makeText(this,tr("Berat dan tinggi mesti lebih daripada sifar.","Weight and height must be greater than zero."),Toast.LENGTH_SHORT).show(); return@button }
            val bmi=if(w!=null && h!=null) w/((h/100.0)*(h/100.0)) else null
            val sys=systolic.text.toString().toIntOrNull()
            val dia=diastolic.text.toString().toIntOrNull()
            if((sys==null) != (dia==null)) { Toast.makeText(this,tr("Isi kedua-dua bacaan tekanan darah.","Enter both blood pressure values."),Toast.LENGTH_SHORT).show(); return@button }
            lifecycleScope.launch {
                db.dao().addNcdVisit(NcdVisit(patientId=selectedPatientId,visitDate=dateValue,clinic=clinic.text.toString().trim(),weightKg=w,heightCm=h,bmi=bmi,systolic=sys,diastolic=dia,pulseBpm=pulse.text.toString().toIntOrNull(),glucoseMmol=glucose.text.toString().toDoubleOrNull(),glucoseType=glucoseType.text.toString().trim(),hba1cPercent=hba1c.text.toString().toDoubleOrNull(),hba1cDate=hba1cDate.text.toString().trim(),waistCm=waist.text.toString().toDoubleOrNull(),medicationChanges=medication.text.toString().trim(),clinicalNotes=notes.text.toString().trim(),followUpDate=followUp.text.toString().trim()))
                runOnUiThread { Toast.makeText(this@MainActivity,tr("Rekod lawatan NCD disimpan.","NCD visit saved."),Toast.LENGTH_SHORT).show(); showNcdCare() }
            }
        }
        label(tr("Sejarah lawatan NCD", "NCD visit history"))
        lifecycleScope.launch {
            val visits=db.dao().ncdVisits(selectedPatientId).first()
            runOnUiThread {
                if(visits.isEmpty()) card(tr("Belum ada rekod lawatan NCD. Tambah lawatan baharu untuk mula menyimpan rekod.","No NCD visits yet. Add a new visit to start saving records."))
                visits.forEach { visit ->
                    val bp=if(visit.systolic!=null && visit.diastolic!=null) "${visit.systolic}/${visit.diastolic} mmHg" else "—"
                    val bmi=visit.bmi?.let { "%.1f".format(Locale.US,it) } ?: "—"
                    val summary="${visit.visitDate}\nBerat: ${visit.weightKg ?: "—"} kg  ·  BMI: $bmi\nTekanan darah: $bp  ·  Nadi: ${visit.pulseBpm ?: "—"} bpm\nGlukosa: ${visit.glucoseMmol ?: "—"} mmol/L  ·  HbA1c: ${visit.hba1cPercent ?: "—"}%\nLilitan pinggang: ${visit.waistCm ?: "—"} cm\n${visit.clinic}\n${visit.medicationChanges}\n${visit.clinicalNotes}"
                    card(summary)
                    if(visit.followUpDate.isNotBlank()) card(tr("Tarikh susulan: ","Follow-up date: ")+visit.followUpDate)
                    button(tr("Edit rekod lawatan","Edit visit record")) { editNcdVisitDialog(visit) }
                    button(tr("Padam rekod lawatan","Delete visit record")) {
                        AlertDialog.Builder(this@MainActivity).setTitle(tr("Padam rekod lawatan?","Delete visit record?"))
                            .setNegativeButton(tr("Batal","Cancel"),null)
                            .setPositiveButton(tr("Padam","Delete")) { _, _ ->
                                lifecycleScope.launch { db.dao().deleteNcdVisit(visit); runOnUiThread { showNcdCare() } }
                            }.show()
                    }
                }
            }
        }
        button(tr("Kembali", "Back")) { goBack() }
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
        button("Kembali") { goBack() }
    }

    @Deprecated("Use of Activity Result API can be added in a later UI refactor")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 8121) {
            val spoken = if (resultCode == RESULT_OK) data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty() else ""
            if (spoken.isNotBlank()) { pendingVoiceQuestion = spoken; showHealthChat() } else { Toast.makeText(this, "Soalan suara tidak diterima. Cuba sekali lagi atau taip soalan.", Toast.LENGTH_LONG).show(); showHealthChat() }
            return
        }
        if (requestCode == PICK_AI_MODEL) {
            if (resultCode == RESULT_OK) {
                val picked = data?.data
                if (picked != null) lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            val displayName = contentResolver.query(picked, null, null, null, null)?.use { cursor ->
                                val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                            }.orEmpty()
                            val input = contentResolver.openInputStream(picked)
                                ?: error("Fail model tidak dapat dibaca.")
                            input.use {
                                AiModelInstaller.install(
                                    displayName = displayName,
                                    input = it,
                                    directory = File(filesDir, "ai_models")
                                ).bytesCopied
                            }
                        }.onFailure { File(filesDir, "ai_models/mymedivia-model.litertlm.part").delete() }
                    }
                    result.onSuccess { size ->
                        AiLocalEngine.close()
                        Toast.makeText(this@MainActivity, "Model AI disimpan (${size / (1024L * 1024L)} MB).", Toast.LENGTH_LONG).show()
                        showAiSettings()
                    }.onFailure { error ->
                        Toast.makeText(this@MainActivity, "Gagal memasang model: ${error.message}", Toast.LENGTH_LONG).show()
                        showAiSettings()
                    }
                }
            }
            return
        }
        if (requestCode == PICK_MEDICINE_IMAGE) {
            if (resultCode == RESULT_OK) {
                val picked = data?.data
                if (picked != null) lifecycleScope.launch {
                    val savedPath = withContext(Dispatchers.IO) { runCatching {
                        val folder = File(filesDir, "medicine_images").apply { mkdirs() }
                        val target = File(folder, "medicine_${pendingMedicineImageId.takeIf { it > 0 } ?: System.currentTimeMillis()}_${System.currentTimeMillis()}.img")
                        contentResolver.openInputStream(picked)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } } ?: error("Gagal membaca gambar")
                        target.absolutePath
                    }.getOrNull() }
                    if (savedPath == null) { Toast.makeText(this@MainActivity, "Gambar ubat gagal disimpan.", Toast.LENGTH_LONG).show(); return@launch }
                    if (pendingMedicineImageId > 0L) {
                        val existing = db.dao().allMedicines().firstOrNull { it.id == pendingMedicineImageId }
                        if (existing != null) db.dao().updateMedicine(existing.copy(imagePath = savedPath))
                        pendingMedicineImageId = 0L
                        runOnUiThread { Toast.makeText(this@MainActivity, "Gambar ubat dikemas kini.", Toast.LENGTH_SHORT).show(); showMedicines() }
                    } else {
                        selectedMedicineImagePath = savedPath
                        runOnUiThread { Toast.makeText(this@MainActivity, "Gambar rujukan dipilih. Tekan Simpan ubat untuk merekodkannya.", Toast.LENGTH_SHORT).show() }
                    }
                }
            }
            return
        }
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
        if (requestCode == CREATE_BACKUP || requestCode == RESTORE_BACKUP) {
            if (resultCode != RESULT_OK || data?.data == null) {
                pendingBackupPassword?.fill(0.toChar())
                pendingBackupPassword = null
                return
            }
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
                    val password = pendingBackupPassword ?: error("Kata laluan backup tiada.")
                    try {
                        withContext(Dispatchers.IO) {
                            BackupRestore.export(this@MainActivity, safeUri, db, password)
                        }
                    } finally {
                        password.fill(0.toChar())
                        pendingBackupPassword = null
                    }
                    runOnUiThread { Toast.makeText(this@MainActivity, "Backup tersulit berjaya disimpan.", Toast.LENGTH_LONG).show() }
                } else if (requestCode == RESTORE_BACKUP) {
                    val password = pendingBackupPassword ?: error("Kata laluan backup tiada.")
                    try {
                        withContext(Dispatchers.IO) {
                            BackupRestore.restore(this@MainActivity, safeUri, db, password)
                        }
                    } finally {
                        password.fill(0.toChar())
                        pendingBackupPassword = null
                    }
                    db.dao().allMedicines().forEach { ReminderScheduler.scheduleMedicine(this@MainActivity, it) }
                    db.dao().allAppointments().forEach { ReminderScheduler.scheduleAppointment(this@MainActivity, it) }
                    val restoredProfiles = db.dao().allPatients().filter { !it.archived }
                    if (restoredProfiles.isNotEmpty()) {
                        val restoredOwner = restoredProfiles.firstOrNull { it.ownerUid.isNotBlank() } ?: restoredProfiles.first()
                        val restoredUid = restoredOwner.ownerUid.ifBlank { "local_" + UUID.randomUUID().toString() }
                        if (restoredOwner.ownerUid.isBlank()) db.dao().updatePatient(restoredOwner.copy(ownerUid = restoredUid))
                        getSharedPreferences("medi_reminder", MODE_PRIVATE).edit()
                            .putString("owner_uid_lock", restoredUid)
                            .putString("local_device_owner_uid", restoredUid)
                            .putLong("selected_patient_id", restoredOwner.id)
                            .putLong("offline_profile_patient_id_$restoredUid", restoredOwner.id).apply()
                        activeAccountUid = restoredUid
                        activeAccountName = restoredOwner.name
                        selectedPatientId = restoredOwner.id
                    }
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, "Data backup berjaya dipulihkan. Profil dan rekod telah dimuatkan.", Toast.LENGTH_LONG).show()
                        if (restoredProfiles.isNotEmpty()) showHome() else showFirstRunRegistration()
                    }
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
            EditText(this).apply {
                this.hint = ui(hint)
                setText(value)
                textSize = 16f
                layout.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 })
            }
        }
        val dialog = AlertDialog.Builder(this).setTitle(ui("Edit profil pesakit")).setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton(ui("Batal"), null)
            .setPositiveButton(ui("Simpan"), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val v = inputs.map { it.text.toString().trim() }
                if (v[0].isBlank()) {
                    inputs[0].error = ui("Nama diperlukan")
                    inputs[0].requestFocus()
                    return@setOnClickListener
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                lifecycleScope.launch {
                    val result = runCatching {
                        db.dao().updatePatient(item.copy(
                            name = v[0],
                            phone = v[1],
                            clinic = v[2],
                            notes = v[3],
                            bloodGroup = v.getOrElse(4) { "" }.takeUnless { it == "Tidak dinyatakan" } ?: ""
                        ))
                    }
                    runOnUiThread {
                        dialog.dismiss()
                        result.onSuccess {
                            Toast.makeText(this@MainActivity, ui("Profil berjaya dikemaskini."), Toast.LENGTH_SHORT).show()
                            showPatients()
                        }.onFailure {
                            Toast.makeText(this@MainActivity, ui("Profil gagal disimpan. Sila cuba lagi."), Toast.LENGTH_LONG).show()
                            showPatientMenu(item)
                        }
                    }
                }
            }
        }
        dialog.show()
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

    private fun showMedicineImage(item: Medicine) {
        val bitmap = runCatching { BitmapFactory.decodeFile(item.imagePath) }.getOrNull() ?: return
        val image = ImageView(this).apply { setImageBitmap(bitmap); adjustViewBounds = true; scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(8), dp(8), dp(8), dp(8)) }
        AlertDialog.Builder(this).setTitle(item.name).setView(image).setPositiveButton("Tutup", null).show()
    }

    private fun editMedicineDialog(item: Medicine) {
        val mealOptions = listOf(
            "Tidak dinyatakan", "Sebelum makan", "Selepas makan",
            "Bersama makanan", "Tidak berkaitan"
        )
        val instruction = item.instructions.trim()
        val mealMatch = Regex("""(?:^|\s*\|\s*)Arahan makan:\s*(Tidak dinyatakan|Sebelum makan|Selepas makan|Bersama makanan|Tidak berkaitan)""", RegexOption.IGNORE_CASE).find(instruction)
        val legacyNotes = (if (mealMatch == null) instruction else instruction.replace(mealMatch.value, ""))
            .replace(Regex("""(?:^|\s*\|\s*)Jadual pengambilan: setiap \d+ hari""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""(?:^|\s*\|\s*)Catatan:\s*"""), "")
            .trim()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }
        fun editField(hintText: String, value: String): EditText = EditText(this).apply {
            hint = ui(hintText)
            setText(value)
            textSize = 16f
            layout.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
        }
        val nameInput = editField("Nama ubat", item.name)
        val doseInput = editField("Dos pada label/preskripsi", item.dose)
        val timeInput = editField("Waktu peringatan (HH:MM; berbilang waktu dipisahkan koma)", item.time)
        val imageStatus = TextView(this).apply { text = if (item.imagePath.isBlank()) "Gambar rujukan: belum dipilih" else "Gambar rujukan tersedia"; setTextColor(darkGreen); setPadding(0, dp(8), 0, dp(4)) }
        layout.addView(imageStatus)
        val changeImageButton = Button(this).apply { text = ui("Tukar / muat naik gambar ubat"); setOnClickListener { pendingMedicineImageId = item.id; val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/*" }; startActivityForResult(pick, PICK_MEDICINE_IMAGE) } }
        layout.addView(changeImageButton, LinearLayout.LayoutParams(-1, -2))
        val dateInput = editField("Tarikh mula (YYYY-MM-DD)", item.startDate)
        val currentInterval = Regex("""Jadual pengambilan: setiap (\d+) hari""", RegexOption.IGNORE_CASE)
            .find(item.instructions)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
        val editRecurrenceOptions = listOf("Setiap hari", "Selang sehari (setiap 2 hari)", "Setiap 3 hari", "Seminggu sekali", "Jadual tersuai (bilangan hari)")
        layout.addView(TextView(this).apply { text = ui("Kekerapan pengambilan"); textSize = 14f })
        val editRecurrence = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, editRecurrenceOptions)
            setSelection(when (currentInterval) { 2 -> 1; 3 -> 2; 7 -> 3; 1 -> 0; else -> 4 })
        }
        layout.addView(editRecurrence, LinearLayout.LayoutParams(-1, dp(52)))
        val editCustomInterval = EditText(this).apply {
            hint = ui("Jarak hari (2 hingga 30)")
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(if (currentInterval !in listOf(1, 2, 3, 7)) currentInterval.toString() else "")
            visibility = if (editRecurrence.selectedItemPosition == 4) View.VISIBLE else View.GONE
        }
        layout.addView(editCustomInterval, LinearLayout.LayoutParams(-1, -2))
        editRecurrence.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                editCustomInterval.visibility = if (position == 4) View.VISIBLE else View.GONE
            }
        }
        layout.addView(TextView(this).apply {
            text = ui("Arahan waktu makan")
            textSize = 14f
            setPadding(0, dp(8), 0, dp(4))
        })
        val mealSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, mealOptions)
            val selected = mealOptions.indexOfFirst { it.equals(mealMatch?.groupValues?.getOrNull(1), true) }
            setSelection(if (selected >= 0) selected else 0)
        }
        layout.addView(mealSpinner, LinearLayout.LayoutParams(-1, dp(52)))
        val notesInput = editField("Catatan tambahan (pilihan)", legacyNotes)
        AlertDialog.Builder(this)
            .setTitle(ui("Edit ubat"))
            .setView(layout)
            .setNegativeButton(ui("Batal"), null)
            .setPositiveButton(ui("Simpan")) { _, _ ->
                val name = nameInput.text.toString().trim()
                val dose = doseInput.text.toString().trim()
                val time = timeInput.text.toString().trim()
                val startDate = dateInput.text.toString().trim()
                val reminderTimes = time.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
                if (name.isBlank() || reminderTimes.isEmpty() || reminderTimes.size > 8 ||
                    reminderTimes.any { !it.matches(Regex("""(?:[01]\d|2[0-3]):[0-5]\d""")) }) {
                    Toast.makeText(this, ui("Semak nama ubat dan format waktu HH:MM (maksimum 8 waktu)."), Toast.LENGTH_LONG).show()
                    editMedicineDialog(item)
                    return@setPositiveButton
                }
                val selectedMeal = mealSpinner.selectedItem?.toString().orEmpty()
                val notes = notesInput.text.toString().trim()
                val intervalDays = when (editRecurrence.selectedItemPosition) {
                    1 -> 2
                    2 -> 3
                    3 -> 7
                    4 -> editCustomInterval.text.toString().toIntOrNull()?.coerceIn(2, 30) ?: 0
                    else -> 1
                }
                if (intervalDays !in 1..30) {
                    editCustomInterval.error = ui("Masukkan jarak antara 2 hingga 30 hari")
                    return@setPositiveButton
                }
                val instructions = buildString {
                    if (selectedMeal != "Tidak dinyatakan") append("Arahan makan: ").append(selectedMeal)
                    if (notes.isNotBlank()) {
                        if (isNotEmpty()) append(" | ")
                        append("Catatan: ").append(notes)
                    }
                    if (intervalDays > 1) {
                        if (isNotEmpty()) append(" | ")
                        append("Jadual pengambilan: setiap ").append(intervalDays).append(" hari")
                    }
                }
                lifecycleScope.launch {
                    val latestMedicine = db.dao().allMedicines().firstOrNull { it.id == item.id }
                    val updated = item.copy(
                        name = name, dose = dose, time = reminderTimes.joinToString(","),
                        startDate = startDate, instructions = instructions,
                        imagePath = latestMedicine?.imagePath ?: item.imagePath
                    )
                    db.dao().updateMedicine(updated)
                    ReminderScheduler.cancelMedicine(this@MainActivity, item.id)
                    ReminderScheduler.scheduleMedicine(this@MainActivity, updated)
                    runOnUiThread { showMedicines() }
                }
            }
            .show()
    }


    private fun editAppointmentDialog(item: Appointment) = editFields("Edit temu janji", listOf(
        "Tujuan/klinik" to item.title, "Tarikh YYYY-MM-DD" to item.date,
        "Masa HH:MM" to item.time, "Lokasi" to item.location, "Catatan" to item.notes
    )) { v ->
        val parsedDateTime = runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { isLenient = false }
                .parse("${v[1].trim()} ${v[2].trim()}")?.time
        }.getOrNull()
        if (v[0].isNotBlank() && parsedDateTime != null && parsedDateTime > System.currentTimeMillis()) lifecycleScope.launch {
            val updated = item.copy(title=v[0], date=v[1].trim(), time=v[2].trim(), location=v[3], notes=v[4])
            db.dao().updateAppointment(updated)
            ReminderScheduler.cancelAppointment(this@MainActivity, item.id)
            ReminderScheduler.scheduleAppointment(this@MainActivity, updated)
            runOnUiThread { showAppointments() }
        } else {
            Toast.makeText(this, "Semak tujuan, tarikh dan masa temu janji. Tarikh dan masa mestilah sah serta belum berlalu.", Toast.LENGTH_LONG).show()
        }
    }

    private fun editNcdVisitDialog(item: NcdVisit) {
        if (item.patientId != selectedPatientId) {
            Toast.makeText(this, tr("Rekod ini bukan milik profil aktif.", "This record does not belong to the active profile."), Toast.LENGTH_LONG).show()
            return
        }
        val fields = listOf(
            tr("Tarikh lawatan (YYYY-MM-DD)", "Visit date (YYYY-MM-DD)") to item.visitDate,
            tr("Klinik / hospital", "Clinic / hospital") to item.clinic,
            tr("Nama doktor / pegawai", "Doctor / clinician") to item.clinician,
            tr("Berat (kg)", "Weight (kg)") to (item.weightKg?.toString() ?: ""),
            tr("Tinggi (cm)", "Height (cm)") to (item.heightCm?.toString() ?: ""),
            tr("Tekanan sistolik (mmHg)", "Systolic pressure (mmHg)") to (item.systolic?.toString() ?: ""),
            tr("Tekanan diastolik (mmHg)", "Diastolic pressure (mmHg)") to (item.diastolic?.toString() ?: ""),
            tr("Nadi (bpm)", "Pulse (bpm)") to (item.pulseBpm?.toString() ?: ""),
            tr("Glukosa (mmol/L)", "Glucose (mmol/L)") to (item.glucoseMmol?.toString() ?: ""),
            tr("Jenis glukosa", "Glucose type") to item.glucoseType,
            tr("HbA1c (%)", "HbA1c (%)") to (item.hba1cPercent?.toString() ?: ""),
            tr("Tarikh ujian HbA1c (YYYY-MM-DD)", "HbA1c test date (YYYY-MM-DD)") to item.hba1cDate,
            tr("Lilitan pinggang (cm)", "Waist circumference (cm)") to (item.waistCm?.toString() ?: ""),
            tr("Perubahan ubat / arahan doktor", "Medication changes / clinician instructions") to item.medicationChanges,
            tr("Catatan klinik / keputusan ujian", "Clinic notes / test results") to item.clinicalNotes,
            tr("Tarikh susulan (YYYY-MM-DD)", "Follow-up date (YYYY-MM-DD)") to item.followUpDate
        )
        editFields(tr("Edit rekod lawatan NCD", "Edit NCD visit record"), fields) { values ->
            fun validDate(value: String, required: Boolean): Boolean {
                if (value.isBlank()) return !required
                if (!value.matches(Regex("""\d{4}-\d{2}-\d{2}"""))) return false
                val formatter = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
                return runCatching {
                    val parsed = formatter.parse(value) ?: return@runCatching false
                    formatter.format(parsed) == value
                }.getOrDefault(false)
            }
            fun number(index: Int): Double? = values[index].takeIf { it.isNotBlank() }?.toDoubleOrNull()
            fun integer(index: Int): Int? = values[index].takeIf { it.isNotBlank() }?.toIntOrNull()
            val numericIndexes = listOf(3, 4, 8, 10, 12)
            val integerIndexes = listOf(5, 6, 7)
            val invalidNumeric = numericIndexes.any { values[it].isNotBlank() && number(it) == null } ||
                integerIndexes.any { values[it].isNotBlank() && integer(it) == null }
            if (!validDate(values[0], true) || !validDate(values[11], false) || !validDate(values[15], false)) {
                Toast.makeText(this, tr("Gunakan tarikh sah dalam format YYYY-MM-DD.", "Enter valid dates in YYYY-MM-DD format."), Toast.LENGTH_LONG).show()
                window.decorView.post { editNcdVisitDialog(item) }
                return@editFields
            }
            if (invalidNumeric) {
                Toast.makeText(this, tr("Semak semula semua medan nombor.", "Check all numeric fields."), Toast.LENGTH_LONG).show()
                window.decorView.post { editNcdVisitDialog(item) }
                return@editFields
            }
            val weight = number(3)
            val height = number(4)
            val systolic = integer(5)
            val diastolic = integer(6)
            val pulse = integer(7)
            val positiveValues = listOfNotNull(weight, height, number(8), number(10), number(12))
            if (positiveValues.any { it <= 0.0 } || (pulse != null && pulse <= 0) ||
                (systolic != null && systolic <= 0) || (diastolic != null && diastolic <= 0) ||
                ((systolic == null) != (diastolic == null))) {
                Toast.makeText(this, tr("Bacaan mesti positif dan tekanan darah perlu diisi berpasangan.", "Values must be positive and both blood pressure fields must be entered together."), Toast.LENGTH_LONG).show()
                window.decorView.post { editNcdVisitDialog(item) }
                return@editFields
            }
            val bmi = if (weight != null && height != null) weight / ((height / 100.0) * (height / 100.0)) else null
            val updated = item.copy(
                visitDate = values[0], clinic = values[1], clinician = values[2],
                weightKg = weight, heightCm = height, bmi = bmi,
                systolic = systolic, diastolic = diastolic, pulseBpm = pulse,
                glucoseMmol = number(8), glucoseType = values[9],
                hba1cPercent = number(10), hba1cDate = values[11], waistCm = number(12),
                medicationChanges = values[13], clinicalNotes = values[14], followUpDate = values[15]
            )
            lifecycleScope.launch {
                db.dao().updateNcdVisit(updated)
                runOnUiThread {
                    Toast.makeText(this@MainActivity, tr("Rekod NCD dikemas kini.", "NCD record updated."), Toast.LENGTH_SHORT).show()
                    showNcdCare()
                }
            }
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
        headerClockHandler.removeCallbacks(headerClockTicker)
        headerClockView = null
        previewTts?.stop()
        previewTts?.shutdown()
        previewTts = null
        super.onDestroy()
    }
}
