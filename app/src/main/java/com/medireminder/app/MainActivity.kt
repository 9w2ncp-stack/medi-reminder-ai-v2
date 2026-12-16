
package com.medireminder.app

import android.os.Bundle
import android.content.Intent
import android.app.AlertDialog
import android.net.Uri
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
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
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import androidx.room.Room
import com.medireminder.app.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import android.util.Base64
import java.util.UUID
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException

class MainActivity : ComponentActivity() {

    private lateinit var db: AppDatabase
    private lateinit var body: LinearLayout
    private var selectedPatientId: Long = 0
    private var currentPageTitle: String = "Utama"
    private val CREATE_BACKUP = 8101
    private val RESTORE_BACKUP = 8102
    private val CREATE_REPORT_PDF = 8103
    private val GOOGLE_SIGN_IN = 8104
    private lateinit var firebaseAuth: FirebaseAuth
    private var googleLinkMode = false
    private var pendingReportText: String = ""
    private var pendingBackupPassword: CharArray? = null
    

    private val green = Color.rgb(0, 159, 164)
    private val darkGreen = Color.rgb(13, 35, 73)
    private val ink = Color.rgb(20, 39, 76)
    private val muted = Color.rgb(103, 122, 145)
    private val canvas = Color.rgb(242, 247, 252)
    private val accent = Color.rgb(220, 246, 245)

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

        firebaseAuth = FirebaseAuth.getInstance()


        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (currentPageTitle) {
                    "Profil Pesakit" -> showHome()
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
        header.addView(TextView(this).apply {
            text = "MYMEDIVIA"
            textSize = 23f
            letterSpacing = 0.015f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        header.addView(TextView(this).apply {
            text = "SMART HEALTHCARE  ·  $titleText"
            textSize = 14f
            setTextColor(Color.rgb(220, 246, 247))
            setPadding(0, dp(5), 0, 0)
        })

        val activeProfileLabel = TextView(this).apply {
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
                    activeProfileLabel.text = "👤  PROFIL AKTIF: ${activePatient.name}"
                } else {
                    selectedPatientId = 0L
                    getSharedPreferences("medi_reminder", MODE_PRIVATE)
                        .edit().remove("selected_patient_id").apply()
                    activeProfileLabel.text = "👤  PROFIL AKTIF: BELUM DIPILIH  ·  Tekan untuk pilih"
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
            this.text = text.uppercase()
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
            this.text = text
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
            text = title
            textSize = 17f
            maxLines = 2
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(darkGreen)
        })
        textColumn.addView(TextView(this).apply {
            text = subtitle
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
            this.hint = hint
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
            this.text = text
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

    private suspend fun bindLocalOwner(uid: String): Boolean {
        val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
        val lockedUid = prefs.getString("owner_uid_lock", null)
        if (!lockedUid.isNullOrBlank() && lockedUid != uid) return false
        if (lockedUid.isNullOrBlank()) {
            db.dao().claimUnownedPatients(uid)
            prefs.edit().putString("owner_uid_lock", uid).apply()
        }
        return true
    }

    private var activeAccountUid: String? = null
    private var activeAccountName: String = ""

    private fun passwordHash(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, 120000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    private fun showCreateOfflineAccount() {
        base("Cipta Akaun MYMEDI")
        label("DAFTAR AKAUN LUAR TALIAN")
        card("Akaun disimpan pada telefon ini. ID pengguna dijana secara automatik. Simpan ID tersebut untuk log masuk semula.")
        val name = field("Nama penuh")
        val password = field("Kata laluan (minimum 8 aksara)").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val confirm = field("Sahkan kata laluan").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        button("Cipta Akaun") {
            val n = name.text.toString().trim()
            val pass = password.text.toString().toCharArray()
            if (n.isBlank()) { name.error = "Nama diperlukan"; pass.fill('\u0000'); return@button }
            if (pass.size < 8) { password.error = "Minimum 8 aksara"; pass.fill('\u0000'); return@button }
            if (password.text.toString() != confirm.text.toString()) {
                confirm.error = "Kata laluan tidak sepadan"; pass.fill('\u0000'); return@button
            }
            val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
            if (!prefs.getString("offline_account_id", null).isNullOrBlank()) {
                Toast.makeText(this, "Akaun MYMEDI sudah wujud pada telefon ini.", Toast.LENGTH_LONG).show()
                pass.fill('\u0000'); showHome(); return@button
            }
            val oldOwner = prefs.getString("owner_uid_lock", null)
            val uid = oldOwner?.takeIf { it.isNotBlank() } ?: "offline_" + UUID.randomUUID().toString()
            val id = "MYM-" + (100000..999999).random().toString()
            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val hash = passwordHash(pass, salt)
            pass.fill('\u0000')
            prefs.edit()
                .putString("offline_account_id", id).putString("offline_account_uid", uid)
                .putString("offline_account_name", n)
                .putString("offline_password_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                .putString("offline_password_hash", Base64.encodeToString(hash, Base64.NO_WRAP))
                .putString("owner_uid_lock", uid).putString("offline_active_uid", uid)
                .putString("offline_active_name", n).apply()
            activeAccountUid = uid
            activeAccountName = n
            lifecycleScope.launch {
                if (oldOwner.isNullOrBlank()) db.dao().claimUnownedPatients(uid)
                ensureOfflineProfile(uid, n)
                runOnUiThread {
                    AlertDialog.Builder(this@MainActivity).setTitle("Akaun berjaya dicipta")
                        .setMessage("ID MYMEDI anda: $id\nSimpan ID ini untuk log masuk semula pada telefon ini.")
                        .setCancelable(false).setPositiveButton("Teruskan") { _, _ -> showHome() }.show()
                }
            }
        }
        button("Kembali") { showHome() }
    }

    private fun showOfflineLogin() {
        base("Log Masuk MYMEDI")
        label("AKAUN LUAR TALIAN")
        val id = field("ID pengguna MYMEDI")
        val password = field("Kata laluan").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        button("Log Masuk") {
            val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
            val savedId = prefs.getString("offline_account_id", null)
            val uid = prefs.getString("offline_account_uid", null)
            val saltText = prefs.getString("offline_password_salt", null)
            val hashText = prefs.getString("offline_password_hash", null)
            val pass = password.text.toString().toCharArray()
            var valid = false
            if (!savedId.isNullOrBlank() && !uid.isNullOrBlank() && !saltText.isNullOrBlank() && !hashText.isNullOrBlank() &&
                savedId.equals(id.text.toString().trim(), ignoreCase = true)) {
                val salt = Base64.decode(saltText, Base64.NO_WRAP)
                valid = java.security.MessageDigest.isEqual(passwordHash(pass, salt), Base64.decode(hashText, Base64.NO_WRAP))
            }
            pass.fill('\u0000')
            if (!valid) {
                Toast.makeText(this, "ID pengguna atau kata laluan tidak tepat.", Toast.LENGTH_LONG).show()
                return@button
            }
            val locked = prefs.getString("owner_uid_lock", null)
            if (!locked.isNullOrBlank() && locked != uid) {
                Toast.makeText(this, "Akaun tidak sepadan dengan pemilik data pada telefon ini.", Toast.LENGTH_LONG).show()
                return@button
            }
            val accountName = prefs.getString("offline_account_name", "Pengguna MYMEDI") ?: "Pengguna MYMEDI"
            prefs.edit().putString("owner_uid_lock", uid).putString("offline_active_uid", uid)
                .putString("offline_active_name", accountName).apply()
            activeAccountUid = uid
            activeAccountName = accountName
            lifecycleScope.launch {
                ensureOfflineProfile(uid ?: "", accountName)
                runOnUiThread { Toast.makeText(this@MainActivity, "Log masuk berjaya.", Toast.LENGTH_SHORT).show(); showHome() }
            }
        }
        button("Kembali") { showHome() }
    }

    private fun startGoogleSignIn(linkExisting: Boolean) {
        googleLinkMode = linkExisting
        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(getString(com.medireminder.app.R.string.default_web_client_id))
            .requestEmail()
            .build()
        val client = GoogleSignIn.getClient(this, options)
        startActivityForResult(client.signInIntent, GOOGLE_SIGN_IN)
    }

    private fun completeGoogleSignIn(data: Intent?) {
        try {
            val task = GoogleSignIn.getSignedInAccountFromIntent(data)
            val account = task.getResult(ApiException::class.java)
            val idToken = account.idToken ?: error("Google tidak memberikan ID token. Semak OAuth Web Client ID.")
            val credential = GoogleAuthProvider.getCredential(idToken, null)
            firebaseAuth.signInWithCredential(credential)
                .addOnSuccessListener { result ->
                    val googleUid = result.user?.uid ?: run {
                        Toast.makeText(this, "ID Google tidak dapat disahkan.", Toast.LENGTH_LONG).show()
                        return@addOnSuccessListener
                    }
                    val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
                    val lockedUid = prefs.getString("owner_uid_lock", null)
                    val activeUid = activeAccountUid
                    if (googleLinkMode) {
                        if (activeUid.isNullOrBlank() || lockedUid != activeUid) {
                            Toast.makeText(this, "Log masuk MYMEDI ID dahulu sebelum pautkan Google.", Toast.LENGTH_LONG).show()
                            return@addOnSuccessListener
                        }
                        val existingGoogleUid = prefs.getString("linked_google_uid", null)
                        if (!existingGoogleUid.isNullOrBlank() && existingGoogleUid != googleUid) {
                            Toast.makeText(this, "Akaun MYMEDI ini sudah dipautkan kepada Google ID lain.", Toast.LENGTH_LONG).show()
                            return@addOnSuccessListener
                        }
                        prefs.edit()
                            .putString("linked_google_uid", googleUid)
                            .putString("linked_google_local_uid", activeUid)
                            .apply()
                        Toast.makeText(this, "Google ID berjaya dipautkan kepada akaun MYMEDI ini.", Toast.LENGTH_LONG).show()
                        showHome()
                        return@addOnSuccessListener
                    }

                    val linkedGoogleUid = prefs.getString("linked_google_uid", null)
                    val localUid = prefs.getString("linked_google_local_uid", null)
                    if (linkedGoogleUid != googleUid || localUid.isNullOrBlank()) {
                        Toast.makeText(this, "Google ID belum dipautkan. Log masuk menggunakan MYMEDI ID, kemudian pilih Pautkan Google ID.", Toast.LENGTH_LONG).show()
                        return@addOnSuccessListener
                    }
                    if (!lockedUid.isNullOrBlank() && lockedUid != localUid) {
                        Toast.makeText(this, "Data telefon ini dipautkan kepada akaun MYMEDI lain. Data tidak diubah.", Toast.LENGTH_LONG).show()
                        return@addOnSuccessListener
                    }
                    val name = prefs.getString("offline_account_name", account.displayName ?: "Pengguna MYMEDI") ?: "Pengguna MYMEDI"
                    prefs.edit().putString("owner_uid_lock", localUid)
                        .putString("offline_active_uid", localUid)
                        .putString("offline_active_name", name).apply()
                    activeAccountUid = localUid
                    activeAccountName = name
                    lifecycleScope.launch {
                        ensureOfflineProfile(localUid, name)
                        runOnUiThread {
                            Toast.makeText(this@MainActivity, "Log masuk Google berjaya.", Toast.LENGTH_SHORT).show()
                            showHome()
                        }
                    }
                }
                .addOnFailureListener { error ->
                    Toast.makeText(this, "Log masuk Google gagal: ${error.localizedMessage ?: "Ralat pengesahan"}", Toast.LENGTH_LONG).show()
                }
        } catch (error: Exception) {
            Toast.makeText(this, "Log masuk Google dibatalkan atau gagal: ${error.localizedMessage ?: "Ralat"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun logoutOffline() {
        getSharedPreferences("medi_reminder", MODE_PRIVATE).edit()
            .remove("offline_active_uid").remove("offline_active_name").remove("selected_patient_id").apply()
        activeAccountUid = null
        activeAccountName = ""
        selectedPatientId = 0L
        showHome()
    }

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

    private fun showSettings() {
        base(tr("Tetapan", "Settings"))
        label(tr("BAHASA APLIKASI", "APP LANGUAGE"))
        card(tr("Pilih bahasa yang hendak digunakan dalam aplikasi.", "Choose the language to use in the app."))
        button(tr("Bahasa Melayu", "Bahasa Melayu") + if (currentLanguage() == "ms") " ✓" else "") {
            getSharedPreferences("medi_reminder", MODE_PRIVATE).edit().putString("app_language", "ms").apply()
            showSettings()
        }
        button("English (UK)" + if (currentLanguage() == "en") " ✓" else "") {
            getSharedPreferences("medi_reminder", MODE_PRIVATE).edit().putString("app_language", "en").apply()
            showSettings()
        }
        button(tr("Kembali", "Back")) { showHome() }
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
                    existing.id
                } else {
                    db.dao().addPatient(Patient(name=fullName, phone=phone.text.toString().trim(),
                        clinic=clinic.text.toString().trim(), notes=notes.text.toString().trim(), ownerUid=uid))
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
        body.addView(welcome, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(16) })
        label("PROFIL KELUARGA")
        menuButton("👥", "Urus Profil Pesakit", "Tambah atau pilih profil ahli keluarga") { showPatients() }
        menuButton("⚙️", "Tetapan", "Bahasa aplikasi dan keselamatan peranti") { showSettings() }
        label("PENGURUSAN KESIHATAN")
        menuButton("💊", "Senarai Ubat", "Ubat dan peringatan") { showMedicines() }
        menuButton("📅", "Temu Janji", "Jadual klinik dan peringatan") { showAppointments() }
        menuButton("🩺", "Rekod Kesihatan", "Bacaan kesihatan dan sejarah") { showRecords() }
        menuButton("📊", "Laporan Kesihatan", "Ringkasan rekod kesihatan") { showHealthReport() }
        label("SOKONGAN & BACKUP")
        menuButton("☁️", "Backup / Pulihkan", "Simpan atau pulihkan salinan rekod") { backupInfo() }
        menuButton("📝", "Draf Senarai Ubat", "Susun maklumat ubat untuk disemak") { aiMedicationDraft() }
    }


    private fun renderOfflineAccountSection() {
        card("Mod luar talian aktif. Profil dan rekod disimpan pada peranti ini. Tiada akaun, ID pengguna atau kata laluan aplikasi diperlukan.")
    }

    private suspend fun ensureSingleGoogleProfile(uid: String): Patient? = ensureOfflineProfile(uid, activeAccountName)

    private fun renderSingleProfileSection(uid: String) {
        lifecycleScope.launch {
            val profile = ensureSingleGoogleProfile(uid) ?: return@launch
            runOnUiThread {
                if (currentPageTitle != "Pembantu Kesihatan Peribadi") return@runOnUiThread
                label(tr("PROFIL PESAKIT", "PATIENT PROFILE"))
                card("${profile.name}\n${profile.phone.ifBlank { "Telefon belum diisi" }}\n${profile.clinic.ifBlank { "Klinik belum diisi" }}")
                button(tr("Edit maklumat profil", "Edit profile details")) {
                    editPatientDialog(profile)
                }
            }
        }
    }

    private fun showPatients() {
        val uid = activeAccountUid
        if (uid.isNullOrBlank()) {
            Toast.makeText(this, "Sila log masuk ke MYMEDI dahulu.", Toast.LENGTH_LONG).show()
            showHome()
            return
        }
        val lockedUid = getSharedPreferences("medi_reminder", MODE_PRIVATE).getString("owner_uid_lock", null)
        if (lockedUid != uid) {
            Toast.makeText(this, "Data peranti ini dipautkan kepada akaun lain.", Toast.LENGTH_LONG).show()
            showHome()
            return
        }

        base("Profil Akaun")
        lifecycleScope.launch {
            val prefs = getSharedPreferences("medi_reminder", MODE_PRIVATE)
            val profileKey = "offline_profile_patient_id_$uid"
            var profileId = prefs.getLong(profileKey, 0L)
            var profile = db.dao().patients(uid).first().firstOrNull { it.id == profileId }
            if (profile == null) {
                val existing = db.dao().patients(uid).first().firstOrNull()
                if (existing != null) {
                    profile = existing
                    profileId = existing.id
                } else {
                    val defaultName = activeAccountName.ifBlank { "Profil Saya" }
                    profileId = db.dao().addPatient(Patient(name = defaultName, ownerUid = uid))
                    profile = db.dao().allPatients().firstOrNull { it.id == profileId }
                }
                prefs.edit().putLong(profileKey, profileId).apply()
            }
            runOnUiThread {
                profile?.let { item ->
                    card("AKAUN MYMEDI\n$activeAccountName\nID: ${getSharedPreferences("medi_reminder", MODE_PRIVATE).getString("offline_account_id", "")}")
                    label("PROFIL ANDA")
                    card("${item.name}\n${item.phone.ifBlank { "Telefon belum diisi" }}\n${item.clinic.ifBlank { "Klinik belum diisi" }}\n${item.notes}")
                    button("Edit maklumat profil") { editGoogleProfileDialog(item) }
                    button("Gunakan profil ini") {
                        selectedPatientId = item.id
                        prefs.edit().putLong("selected_patient_id", item.id).apply()
                        showHome()
                    }
                }
            }
        }
        button("Kembali ke Utama") { showHome() }
    }
    private fun editGoogleProfileDialog(item: Patient) {
        val fields = listOf("Nombor telefon" to item.phone, "Klinik" to item.clinic, "Catatan" to item.notes)
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 8, 24, 0) }
        val inputs = fields.map { (hint, value) ->
            EditText(this).apply { this.hint = hint; setText(value); textSize = 16f; layout.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8 }) }
        }
        AlertDialog.Builder(this).setTitle("Edit maklumat tambahan").setView(layout)
            .setNegativeButton("Batal", null).setPositiveButton("Simpan") { _, _ ->
                val values = inputs.map { it.text.toString().trim() }
                lifecycleScope.launch {
                    db.dao().updatePatient(item.copy(phone = values[0], clinic = values[1], notes = values[2]))
                    runOnUiThread { showPatients() }
                }
            }.show()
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
        val time = field("Waktu peringatan, contoh 08:00")
        val instructions = field("Arahan / catatan")

        button("Simpan ubat") {
            if (name.text.isBlank()) {
                name.error = "Masukkan nama ubat"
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
        button("Kembali") { showHome() }
    }

    @Deprecated("Use of Activity Result API can be added in a later UI refactor")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == GOOGLE_SIGN_IN) {
            if (resultCode == RESULT_OK) completeGoogleSignIn(data)
            return
        }
        if (resultCode != RESULT_OK) return
        val uri: Uri? = data?.data
        val safeUri = uri ?: return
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
                card("UBAT \${index + 1} DARIPADA \${drafts.size}")
                val nameEdit = field("Nama ubat").apply { setText(draft.name) }
                val doseEdit = field("Dos & kekerapan seperti sumber").apply { setText(draft.dose) }
                val mealEdit = field("Waktu makan (contoh: selepas makan)").apply { setText(draft.meal) }
                val useEdit = field("Kegunaan seperti dinyatakan").apply { setText(draft.use) }
                val reminderEdit = field("Waktu peringatan tepat HH:MM (pilihan; bukan waktu makan)").apply { setText(draft.reminderTime) }
                val noteEdit = field("Catatan tambahan").apply { setText(draft.note) }
                button("Sahkan & simpan ubat \${index + 1}") {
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
                            Toast.makeText(this@MainActivity, "Ubat \${index + 1} disimpan. Semak rekod ubat.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            card("Waktu makan seperti 'sebelum makan' atau 'selepas makan' disimpan sebagai arahan, bukan dianggap waktu jam. Peringatan hanya dijadualkan jika anda mengisi waktu tepat HH:MM secara berasingan. Semak semua butiran berdasarkan label/preskripsi.")
        }
        button("Kembali ke Utama") { showHome() }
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
        "Waktu HH:MM" to item.time, "Arahan/catatan" to item.instructions
    )) { v ->
        if (v[0].isNotBlank()) lifecycleScope.launch {
            val updated = item.copy(name=v[0], dose=v[1], time=v[2], instructions=v[3])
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


}
