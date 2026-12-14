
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
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.WindowInsets
import android.widget.LinearLayout.LayoutParams
import android.view.Gravity
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.room.Room
import com.medireminder.app.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.SecretKey
import javax.crypto.KeyGenerator
import javax.crypto.Cipher
import java.security.KeyStore
import android.util.Base64

class MainActivity : ComponentActivity() {

    private lateinit var db: AppDatabase
    private lateinit var body: LinearLayout
    private var selectedPatientId: Long = 0
    private val CREATE_BACKUP = 8101
    private val RESTORE_BACKUP = 8102
    private val DEFAULT_API_BASE_URL = "https://medi-reminder-ai-connect.onrender.com"
    private fun apiBaseUrl(): String = getSharedPreferences("medi_reminder", MODE_PRIVATE)
        .getString("api_base_url", DEFAULT_API_BASE_URL) ?: DEFAULT_API_BASE_URL
    private val GEMINI_API_URL: String get() = apiBaseUrl().trimEnd('/') + "/api/assistant/chat"
    private val GEMINI_PARSE_MEDICATIONS_URL: String get() = apiBaseUrl().trimEnd('/') + "/api/assistant/parse-medications"
    private var chatApiToken: String = ""
    private fun selectedAiProvider(): String = getSharedPreferences("medi_reminder", MODE_PRIVATE)
        .getString("ai_provider", "gemini") ?: "gemini"
    private fun aiProviderLabel(): String = if (selectedAiProvider() == "openai") "ChatGPT" else "Gemini"

    private fun showAiProviderDialog() {
        val options = arrayOf("Gemini", "ChatGPT (OpenAI)")
        val current = if (selectedAiProvider() == "openai") 1 else 0
        AlertDialog.Builder(this)
            .setTitle("Pilih Pembantu AI")
            .setSingleChoiceItems(options, current) { dialog, which ->
                val provider = if (which == 1) "openai" else "gemini"
                getSharedPreferences("medi_reminder", MODE_PRIVATE).edit().putString("ai_provider", provider).apply()
                dialog.dismiss()
                Toast.makeText(this, "Pilihan disimpan: ${options[which]}. Backend perlu menyokong penyedia ini.", Toast.LENGTH_LONG).show()
                showGemini()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private val green = Color.rgb(13, 112, 95)
    private val darkGreen = Color.rgb(8, 72, 64)
    private val ink = Color.rgb(31, 48, 45)
    private val muted = Color.rgb(104, 122, 117)
    private val canvas = Color.rgb(243, 247, 245)
    private val accent = Color.rgb(225, 244, 237)

    private fun rounded(color: Int, radius: Float = 18f): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius; setStroke(1, Color.rgb(226, 235, 231)) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep app content below Android status bar; prevent title overlapping system clock/icons.
        WindowCompat.setDecorFitsSystemWindows(window, true)

        db = Room.databaseBuilder(
            applicationContext,
            AppDatabase::class.java,
            "medi-reminder-v2.db"
        ).build()

        selectedPatientId = getSharedPreferences("medi_reminder", MODE_PRIVATE).getLong("selected_patient_id", 0L)
        chatApiToken = loadEncryptedApiToken()
        if (android.os.Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 701)
        }
        lifecycleScope.launch {
            db.dao().allMedicines().forEach { ReminderScheduler.scheduleMedicine(this@MainActivity, it) }
            db.dao().allAppointments().forEach { ReminderScheduler.scheduleAppointment(this@MainActivity, it) }
        }
        showHome()
    }


    private fun tokenPreferences() = getSharedPreferences("medi_reminder_secure", MODE_PRIVATE)
    private val tokenKeyAlias = "medi_reminder_render_api_token_v1"

    private fun getOrCreateTokenKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(tokenKeyAlias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        val spec = android.security.keystore.KeyGenParameterSpec.Builder(
            tokenKeyAlias,
            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun saveEncryptedApiToken(token: String) {
        if (token.isBlank()) return
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateTokenKey())
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val packed = cipher.iv + encrypted
        tokenPreferences().edit().putString("render_api_token", Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
    }

    private fun loadEncryptedApiToken(): String {
        return try {
            val packedText = tokenPreferences().getString("render_api_token", null) ?: return ""
            val packed = Base64.decode(packedText, Base64.NO_WRAP)
            if (packed.size <= 12) return ""
            val iv = packed.copyOfRange(0, 12)
            val encrypted = packed.copyOfRange(12, packed.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateTokenKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (_: Exception) {
            tokenPreferences().edit().remove("render_api_token").apply()
            ""
        }
    }

    private fun showApiAddressDialog() {
        val input = EditText(this).apply {
            hint = "https://nama-server.onrender.com"
            setSingleLine(true)
            setText(apiBaseUrl())
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        AlertDialog.Builder(this)
            .setTitle("Tetapan Sambungan API")
            .setMessage("Masukkan alamat asas server sahaja. Jangan masukkan laluan /api/... atau token di sini.")
            .setView(input)
            .setNegativeButton("Batal", null)
            .setNeutralButton("Uji server") { _, _ -> testApiServer(input.text.toString().trim()) }
            .setPositiveButton("Simpan") { _, _ ->
                val value = input.text.toString().trim().trimEnd('/')
                if (!value.startsWith("https://")) {
                    Toast.makeText(this, "Alamat mesti bermula dengan https://", Toast.LENGTH_LONG).show()
                } else {
                    getSharedPreferences("medi_reminder", MODE_PRIVATE).edit().putString("api_base_url", value).apply()
                    Toast.makeText(this, "Alamat API disimpan pada telefon ini.", Toast.LENGTH_LONG).show()
                    showGemini()
                }
            }.show()
    }

    private fun testApiServer(address: String) {
        val value = address.trim().trimEnd('/')
        if (!value.startsWith("https://")) {
            Toast.makeText(this, "Masukkan alamat https:// yang sah.", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Sedang menguji alamat server…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val connection = (URL(value).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 15000
                        readTimeout = 15000
                        instanceFollowRedirects = true
                    }
                    try {
                        val code = connection.responseCode
                        if (code in 200..499) "Server boleh dicapai (HTTP $code). Laluan API dan token belum disahkan."
                        else "Server memberi respons HTTP $code."
                    } finally { connection.disconnect() }
                } catch (e: Exception) {
                    "Tidak dapat mencapai server: ${e.localizedMessage ?: "Ralat rangkaian"}"
                }
            }
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Keputusan ujian server")
                .setMessage(result)
                .setPositiveButton("OK", null)
                .show()
        }
    }

    private fun clearEncryptedApiToken() {
        tokenPreferences().edit().remove("render_api_token").apply()
        chatApiToken = ""
    }

    private fun base(titleText: String) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(222, 243, 234), Color.rgb(245, 250, 247), Color.rgb(232, 245, 239)))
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
                intArrayOf(Color.rgb(5, 65, 58), Color.rgb(13, 132, 105))).apply {
                cornerRadii = floatArrayOf(0f,0f,0f,0f,30f,30f,30f,30f)
            }
            elevation = 5f
        }
        header.addView(TextView(this).apply {
            text = "MEDI-REMINDER AI"
            textSize = 23f
            letterSpacing = 0.015f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        header.addView(TextView(this).apply {
            text = "V2.0  ·  $titleText"
            textSize = 14f
            setTextColor(Color.rgb(220, 250, 239))
            setPadding(0, dp(5), 0, 0)
        })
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
                intArrayOf(Color.rgb(239, 248, 243), Color.rgb(249, 251, 249)))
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
                setColor(Color.rgb(220, 241, 231))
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
                intArrayOf(Color.rgb(7, 83, 70), Color.rgb(18, 137, 105))).apply {
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.rgb(8, 103, 83))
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
                setStroke(dp(1), Color.rgb(204, 229, 218))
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
                setColor(Color.rgb(226, 245, 237))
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
                setStroke(dp(1), Color.rgb(203, 224, 214))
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
                setStroke(dp(1), Color.rgb(218, 233, 225))
            }
            elevation = dp(1).toFloat()
        }, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(11)
        })
    }

    private fun showHome() {
        base("Pembantu Kesihatan Peribadi")
        val welcome = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(17), dp(18), dp(17))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(225, 245, 236), Color.WHITE)).apply {
                cornerRadius = 20f
                setStroke(1, Color.rgb(197, 226, 213))
            }
            elevation = 1.5f
        }
        welcome.addView(TextView(this).apply {
            text = "💚  Selamat datang ke MEDI-REMINDER"
            textSize = 17f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(darkGreen)
        })
        welcome.addView(TextView(this).apply {
            text = "Urus ubat, jadual rawatan, temu janji dan rekod kesihatan keluarga dalam satu aplikasi."
            textSize = 14f
            setTextColor(ink)
            setLineSpacing(4f, 1f)
            setPadding(0, 7, 0, 0)
        })
        body.addView(welcome, LayoutParams(-1, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(16)
        })
        label("PENGURUSAN KESIHATAN")
        menuButton("👤", "Profil Pesakit", "Maklumat dan profil ahli keluarga") { showPatients() }
        menuButton("💊", "Senarai Ubat", "Ubat, dos pada label dan peringatan") { showMedicines() }
        menuButton("📅", "Temu Janji", "Jadual klinik dan peringatan lawatan") { showAppointments() }
        menuButton("🩺", "Rekod Kesihatan", "Gula, tekanan darah, nadi dan bacaan lain") { showRecords() }
        label("SOKONGAN & BACKUP")
        menuButton("☁️", "Backup / Pulihkan", "Simpan atau pulihkan salinan rekod") { backupInfo() }
        menuButton("🤖", "Gemini AI", "Pembantu AI kesihatan") { aiInfo() }
        menuButton("📋", "Draf Senarai Ubat AI", "Bantu susun maklumat untuk disemak") { aiMedicationDraft() }
    }

    private fun showPatients() {
        base("Profil Pesakit")

        val name = field("Nama pesakit")
        val phone = field("Nombor telefon (pilihan)")
        val clinic = field("Klinik (pilihan)")
        val notes = field("Catatan (pilihan)")

        button("Simpan profil") {
            if (name.text.isBlank()) {
                name.error = "Masukkan nama"
                return@button
            }

            lifecycleScope.launch {
                db.dao().addPatient(
                    Patient(
                        name = name.text.toString(),
                        phone = phone.text.toString(),
                        clinic = clinic.text.toString(),
                        notes = notes.text.toString()
                    )
                )

                runOnUiThread {
                    Toast.makeText(
                        this@MainActivity,
                        "Profil disimpan",
                        Toast.LENGTH_SHORT
                    ).show()
                    showPatients()
                }
            }
        }

        label("Senarai pesakit")

        lifecycleScope.launch {
            val list = db.dao().patients().first()

            runOnUiThread {
                if (list.isEmpty()) card("Belum ada profil pesakit.")

                list.forEach { patient ->
                    button(
                        "${patient.name} · " +
                        patient.clinic.ifBlank { "Tiada klinik" }
                    ) {
                        selectedPatientId = patient.id
                        getSharedPreferences("medi_reminder", MODE_PRIVATE).edit().putLong("selected_patient_id", patient.id).apply()
                        showPatientMenu(patient)
                    }
                }
            }
        }

        button("Kembali ke Utama") { showHome() }
    }

    private fun showPatientMenu(patient: Patient) {
        base("Profil Pesakit")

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

        button("Padam profil") {
            lifecycleScope.launch {
                db.dao().deletePatient(patient)
                runOnUiThread { showPatients() }
            }
        }

        button("Kembali") { showPatients() }
    }

    private fun requirePatient(): Boolean {
        if (selectedPatientId == 0L) {
            Toast.makeText(
                this,
                "Sila tambah dan pilih profil pesakit dahulu.",
                Toast.LENGTH_LONG
            ).show()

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
                    button("Padam: ${medicine.name}") {
                        lifecycleScope.launch {
                            db.dao().deleteMedicine(medicine)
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

        val category = field(
            "Kategori: Gula darah / Tekanan darah / Nadi / Kolesterol / Asid urik"
        )
        val value = field("Bacaan")
        val unit = field("Unit")
        val date = field("Tarikh dan masa")
        val notes = field("Catatan")

        button("Simpan rekod") {
            if (category.text.isBlank() || value.text.isBlank()) {
                category.error = "Isi kategori dan bacaan"
                return@button
            }

            lifecycleScope.launch {
                db.dao().addRecord(
                    HealthRecord(
                        patientId = selectedPatientId,
                        category = category.text.toString(),
                        value = value.text.toString(),
                        unit = unit.text.toString(),
                        recordedAt = date.text.toString(),
                        notes = notes.text.toString()
                    )
                )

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
                        "${record.recordedAt}\n" +
                        record.notes
                    )
                    button("Edit rekod") { editRecordDialog(record) }
                    button("Padam rekod") { AlertDialog.Builder(this@MainActivity).setTitle("Padam rekod?").setNegativeButton("Batal", null).setPositiveButton("Padam") { _, _ -> lifecycleScope.launch { db.dao().deleteRecord(record); runOnUiThread { showRecords() } } }.show() }
                }
            }
        }

        button("Kembali") { showHome() }
    }

    private fun backupInfo() {
        base("Backup & Pulihkan Data")
        card("Simpan salinan semua profil pesakit, ubat, temu janji dan rekod kesihatan ke fail JSON. Simpan fail itu di Google Drive atau storan telefon.")
        button("Eksport / Simpan Backup") {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "medi-reminder-backup.json")
            }
            startActivityForResult(intent, CREATE_BACKUP)
        }
        button("Pulihkan daripada Backup") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
            }
            startActivityForResult(intent, RESTORE_BACKUP)
        }
        button("Kembali") { showHome() }
    }

    @Deprecated("Use of Activity Result API can be added in a later UI refactor")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        lifecycleScope.launch {
            try {
                if (requestCode == CREATE_BACKUP) {
                    BackupRestore.export(this@MainActivity, uri, db)
                    runOnUiThread { Toast.makeText(this@MainActivity, "Backup berjaya disimpan.", Toast.LENGTH_LONG).show() }
                } else if (requestCode == RESTORE_BACKUP) {
                    BackupRestore.restore(this@MainActivity, uri, db)
                    db.dao().allMedicines().forEach { ReminderScheduler.scheduleMedicine(this@MainActivity, it) }
                    db.dao().allAppointments().forEach { ReminderScheduler.scheduleAppointment(this@MainActivity, it) }
                    runOnUiThread { Toast.makeText(this@MainActivity, "Data berjaya dipulihkan.", Toast.LENGTH_LONG).show() }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this@MainActivity, "Gagal: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }


    // AI only prepares a draft. The user must confirm each item before it is saved.
    private fun aiMedicationDraft() {
        if (!requirePatient()) return
        base("AI · Draf Senarai Ubat")
        card("Tampal teks senarai ubat daripada label atau arahan klinik. Gemini hanya menyediakan draf; semak setiap nama, dos dan waktu dengan label/preskripsi sebelum menyimpan.")
        val tokenField = field("API_TOKEN Render (rahsia)")
        tokenField.setText(chatApiToken)
        tokenField.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        val sourceField = field("Tampal senarai ubat di sini")
        sourceField.minLines = 5
        button("Analisis sebagai draf") {
            val token = tokenField.text.toString().trim().ifBlank { chatApiToken }
            val sourceText = sourceField.text.toString().trim()
            if (token.isBlank()) {
                tokenField.error = "Masukkan API_TOKEN Render"
                return@button
            }
            if (sourceText.isBlank()) {
                sourceField.error = "Masukkan teks senarai ubat"
                return@button
            }
            chatApiToken = token
            saveEncryptedApiToken(token)
            Toast.makeText(this@MainActivity, "Sedang menyediakan draf…", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val responseText = withContext(Dispatchers.IO) {
                    try {
                        val connection = (URL(GEMINI_PARSE_MEDICATIONS_URL).openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            connectTimeout = 30000
                            readTimeout = 120000
                            doOutput = true
                            setRequestProperty("Content-Type", "application/json; charset=utf-8")
                            setRequestProperty("Authorization", "Bearer $token")
                        }
                        try {
                            val payload = JSONObject().put("message", sourceText).toString()
                            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                            val code = connection.responseCode
                            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                            if (code !in 200..299) {
                                val error = runCatching { JSONObject(text).optString("error", text) }.getOrDefault(text)
                                JSONObject().put("error", "Ralat pelayan ($code): $error").toString()
                            } else text
                        } finally {
                            connection.disconnect()
                        }
                    } catch (e: Exception) {
                        JSONObject().put("error", "Tidak dapat menghubungi API: ${e.localizedMessage ?: "Ralat rangkaian"}").toString()
                    }
                }
                try {
                    val json = JSONObject(responseText)
                    if (json.has("error")) {
                        card(json.optString("error"))
                    } else {
                        val drafts = json.optJSONArray("medications")
                        if (drafts == null || drafts.length() == 0) {
                            card("Tiada draf ubat dikenal pasti. Cuba teks yang lebih jelas.")
                        } else {
                            label("Semak dan sahkan setiap draf")
                            for (i in 0 until drafts.length()) {
                                val item = drafts.optJSONObject(i) ?: continue
                                val medName = item.optString("name").trim()
                                val medDose = item.optString("dose").trim()
                                val medTime = item.optString("time").trim()
                                val medNote = item.optString("note").trim()
                                if (medName.isBlank()) continue
                                card("Nama: $medName\nDos/kekerapan: $medDose\nWaktu: ${medTime.ifBlank { "Tidak dinyatakan" }}\nCatatan: $medNote")
                                button("Sahkan & simpan: $medName") {
                                    lifecycleScope.launch {
                                        val medicine = Medicine(
                                            patientId = selectedPatientId,
                                            name = medName,
                                            dose = medDose,
                                            time = medTime,
                                            instructions = medNote
                                        )
                                        val newId = db.dao().addMedicine(medicine)
                                        ReminderScheduler.scheduleMedicine(this@MainActivity, medicine.copy(id = newId))
                                        Toast.makeText(this@MainActivity, "Draf disahkan dan disimpan", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            card("Penting: draf AI tidak disimpan secara automatik. Jangan sahkan jika maklumat tidak sepadan dengan label atau arahan profesional kesihatan.")
                        }
                    }
                } catch (_: Exception) {
                    card("Respons API tidak dapat dibaca. Sila cuba lagi.")
                }
            }
        }
        button("Kembali") { showHome() }
    }

    private fun showGeminiTokenDialog() {
        val edit = EditText(this).apply {
            hint = "API_TOKEN Render"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(chatApiToken)
        }
        AlertDialog.Builder(this).setTitle("Sambungan Gemini")
            .setMessage("Token disimpan secara terenkripsi pada telefon ini.")
            .setView(edit)
            .setNegativeButton("Tutup", null)
            .setNeutralButton("Padam token") { _, _ ->
                clearEncryptedApiToken()
                aiInfo()
            }
            .setPositiveButton("Simpan") { _, _ ->
                val value = edit.text.toString().trim()
                if (value.isNotBlank()) {
                    chatApiToken = value
                    saveEncryptedApiToken(value)
                }
                aiInfo()
            }.show()
    }

    private fun addChatBubble(container: LinearLayout, message: String, fromUser: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (fromUser) Gravity.END else Gravity.START
            setPadding(dp(2), dp(4), dp(2), dp(4))
        }
        val bubble = TextView(this).apply {
            text = message
            textSize = 15f
            setTextColor(if (fromUser) Color.WHITE else ink)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            maxWidth = (resources.displayMetrics.widthPixels * 0.78f).toInt()
            setLineSpacing(dp(3).toFloat(), 1.02f)
            background = GradientDrawable().apply {
                setColor(if (fromUser) Color.rgb(9, 112, 88) else Color.WHITE)
                cornerRadius = dp(18).toFloat()
                if (!fromUser) setStroke(dp(1), Color.rgb(211, 231, 220))
            }
        }
        row.addView(bubble, LinearLayout.LayoutParams(-2, -2))
        container.addView(row, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
    }

    private fun aiInfo() {
        base("Pembantu AI")
        val intro = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(222, 244, 234), Color.WHITE)).apply {
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.rgb(199, 227, 213))
            }
        }
        intro.addView(TextView(this).apply {
            text = "🤖  Pembantu Kesihatan AI"
            textSize = 17f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(darkGreen)
        })
        intro.addView(TextView(this).apply {
            text = "Tanya soalan umum tentang kesihatan, ubat dan persediaan temu janji. Untuk keputusan rawatan, rujuk doktor atau ahli farmasi."
            textSize = 13f
            setTextColor(muted)
            setPadding(0, dp(5), 0, 0)
        })
        body.addView(intro, LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val providerSettings = TextView(this).apply {
            text = "🤖 Penyedia AI: ${aiProviderLabel()}  ·  Tukar"
            textSize = 13f
            setTextColor(darkGreen)
            gravity = Gravity.END
            setPadding(dp(4), dp(3), dp(4), dp(5))
            setOnClickListener { showAiProviderDialog() }
        }
        body.addView(providerSettings, LayoutParams(-1, -2))
        val apiSettings = TextView(this).apply {
            text = "⚙ Tetapan API Address  ·  Uji server"
            textSize = 13f
            setTextColor(darkGreen)
            gravity = Gravity.END
            setPadding(dp(4), dp(3), dp(4), dp(9))
            setOnClickListener { showApiAddressDialog() }
        }
        body.addView(apiSettings, LayoutParams(-1, -2))

        if (chatApiToken.isBlank()) {
            val tokenSetup = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(16).toFloat()
                    setStroke(dp(1), Color.rgb(204, 229, 218))
                }
            }
            tokenSetup.addView(TextView(this).apply {
                text = "Sediakan sambungan MEDI-REMINDER"
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(darkGreen)
            })
            tokenSetup.addView(TextView(this).apply {
                text = "Masukkan API_TOKEN Render sekali sahaja. Token akan disimpan secara terenkripsi pada telefon ini."
                textSize = 12f
                setTextColor(muted)
                setPadding(0, dp(4), 0, dp(8))
            })
            val setupButton = TextView(this).apply {
                text = "Tetapkan token"
                textSize = 14f
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setPadding(dp(14), dp(11), dp(14), dp(11))
                background = rounded(green, dp(12).toFloat())
                setOnClickListener { showGeminiTokenDialog() }
            }
            tokenSetup.addView(setupButton, LayoutParams(-1, -2))
            body.addView(tokenSetup, LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        } else {
            val manageToken = TextView(this).apply {
                text = "✓ Sambungan disimpan     ·     Urus token"
                textSize = 12f
                setTextColor(darkGreen)
                gravity = Gravity.END
                setPadding(dp(4), dp(2), dp(4), dp(8))
                setOnClickListener { showGeminiTokenDialog() }
            }
            body.addView(manageToken, LayoutParams(-1, -2))
        }

        val transcriptCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.rgb(232, 243, 237))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.rgb(211, 229, 218))
            }
        }
        val transcriptScroll = ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
        }
        val transcript = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        transcriptScroll.addView(transcript, LayoutParams(-1, LayoutParams.WRAP_CONTENT))
        transcriptCard.addView(transcriptScroll, LayoutParams(-1, dp(300)))
        addChatBubble(transcript, "Assalamualaikum! Saya pembantu AI MEDI-REMINDER. Apa yang ingin anda tanyakan?", false)
        body.addView(transcriptCard, LayoutParams(-1, -2).apply { bottomMargin = dp(12) })

        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(dp(8), dp(7), dp(7), dp(7))
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.rgb(195, 222, 208))
            }
            elevation = dp(2).toFloat()
        }
        val messageField = EditText(this).apply {
            hint = "Tulis mesej anda..."
            textSize = 15f
            minLines = 1
            maxLines = 4
            gravity = Gravity.CENTER_VERTICAL
            background = null
            setPadding(dp(9), dp(7), dp(7), dp(7))
            setTextColor(ink)
        }
        composer.addView(messageField, LinearLayout.LayoutParams(0, -2, 1f))
        val sendButton = TextView(this).apply {
            text = "➤"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.rgb(8, 112, 88))
                cornerRadius = dp(15).toFloat()
            }
            contentDescription = "Hantar mesej kepada ${aiProviderLabel()}"
            setOnClickListener {
                val message = messageField.text.toString().trim()
                if (message.isBlank()) {
                    messageField.error = "Tulis soalan dahulu"
                    return@setOnClickListener
                }
                val token = chatApiToken
                if (token.isBlank()) {
                    Toast.makeText(this@MainActivity, "Tetapkan token sambungan dahulu.", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                addChatBubble(transcript, message, true)
                messageField.setText("")
                val waiting = TextView(this@MainActivity).apply {
                    text = "${aiProviderLabel()} sedang menyediakan jawapan…"
                    textSize = 13f
                    setTextColor(muted)
                    setPadding(dp(12), dp(9), dp(12), dp(9))
                }
                transcript.addView(waiting)
                transcriptScroll.post { transcriptScroll.fullScroll(View.FOCUS_DOWN) }
                isEnabled = false
                alpha = 0.55f
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        try {
                            val connection = (URL(GEMINI_API_URL).openConnection() as HttpURLConnection).apply {
                                requestMethod = "POST"
                                connectTimeout = 30000
                                readTimeout = 120000
                                doOutput = true
                                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                                setRequestProperty("Authorization", "Bearer $token")
                            }
                            try {
                                val payload = JSONObject().put("message", message).put("provider", selectedAiProvider()).toString()
                                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                                val code = connection.responseCode
                                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                                val responseText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                                if (code !in 200..299) {
                                    "Ralat pelayan ($code): " + runCatching {
                                        JSONObject(responseText).optString("error", responseText)
                                    }.getOrDefault(responseText).take(500)
                                } else {
                                    val json = JSONObject(responseText)
                                    if (json.optBoolean("success", false)) json.optString("answer", "Gemini tidak memberikan jawapan.")
                                    else json.optString("error", "Respons API tidak lengkap.")
                                }
                            } finally {
                                connection.disconnect()
                            }
                        } catch (e: Exception) {
                            "Tidak dapat menghubungi pelayan: ${e.localizedMessage ?: "Ralat rangkaian"}"
                        }
                    }
                    transcript.removeView(waiting)
                    addChatBubble(transcript, result, false)
                    isEnabled = true
                    alpha = 1f
                    transcriptScroll.post { transcriptScroll.fullScroll(View.FOCUS_DOWN) }
                }
            }
        }
        composer.addView(sendButton, LinearLayout.LayoutParams(dp(48), dp(48)).apply { leftMargin = dp(4) })
        body.addView(composer, LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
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
