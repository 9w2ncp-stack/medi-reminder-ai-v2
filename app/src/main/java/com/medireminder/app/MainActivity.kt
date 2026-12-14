
package com.medireminder.app

import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.room.Room
import com.medireminder.app.data.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var db: AppDatabase
    private lateinit var body: LinearLayout
    private var selectedPatientId: Long = 0

    private val green = Color.rgb(8, 122, 104)
    private val ink = Color.rgb(28, 54, 49)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        db = Room.databaseBuilder(
            applicationContext,
            AppDatabase::class.java,
            "medi-reminder-v2.db"
        ).build()

        showHome()
    }

    private fun base(titleText: String) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(245, 248, 247))
        }

        val header = TextView(this).apply {
            text = "♥  MEDI-REMINDER AI\n      V2.0 · $titleText"
            textSize = 21f
            setTextColor(Color.WHITE)
            setPadding(20, 24, 16, 24)
            setBackgroundColor(green)
        }

        val scroll = ScrollView(this)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 24)
        }

        scroll.addView(body)
        root.addView(header)
        root.addView(scroll)
        setContentView(root)
    }

    private fun label(text: String) {
        body.addView(TextView(this).apply {
            this.text = text
            textSize = 18f
            setTextColor(ink)
            setPadding(4, 14, 4, 8)
        })
    }

    private fun button(text: String, action: () -> Unit) {
        body.addView(Button(this).apply {
            this.text = text
            setOnClickListener { action() }
        })
    }

    private fun field(hint: String): EditText {
        val edit = EditText(this).apply {
            this.hint = hint
            textSize = 16f
        }
        body.addView(edit)
        return edit
    }

    private fun card(text: String) {
        body.addView(TextView(this).apply {
            this.text = text
            textSize = 16f
            setTextColor(ink)
            setPadding(16, 16, 16, 16)
            setBackgroundColor(Color.WHITE)
        })
    }

    private fun showHome() {
        base("Pembantu Kesihatan Peribadi")

        card(
            "Selamat datang!\n" +
            "Urus profil pesakit, ubat, temu janji dan rekod kesihatan secara offline."
        )

        button("Profil Pesakit") { showPatients() }
        button("Senarai Ubat") { showMedicines() }
        button("Temu Janji") { showAppointments() }
        button("Rekod Kesihatan") { showRecords() }
        button("Backup / Pulihkan") { backupInfo() }
        button("Gemini AI") { aiInfo() }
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

        button("Pilih pesakit ini") {
            selectedPatientId = patient.id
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
                db.dao().addMedicine(
                    Medicine(
                        patientId = selectedPatientId,
                        name = name.text.toString(),
                        dose = dose.text.toString(),
                        time = time.text.toString(),
                        instructions = instructions.text.toString()
                    )
                )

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

                    button("Padam: ${medicine.name}") {
                        lifecycleScope.launch {
                            db.dao().deleteMedicine(medicine)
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
                db.dao().addAppointment(
                    Appointment(
                        patientId = selectedPatientId,
                        title = title.text.toString(),
                        date = date.text.toString(),
                        time = time.text.toString(),
                        location = location.text.toString(),
                        notes = notes.text.toString()
                    )
                )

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
                }
            }
        }

        button("Kembali") { showHome() }
    }

    private fun backupInfo() {
        base("Backup")
        card(
            "Modul eksport dan pemulihan fail backup akan ditambah " +
            "dalam kemas kini seterusnya. Buat masa ini data disimpan " +
            "dalam pangkalan data setempat telefon."
        )
        button("Kembali") { showHome() }
    }

    private fun aiInfo() {
        base("Gemini AI")
        card(
            "Gemini AI memerlukan sambungan internet dan konfigurasi " +
            "pelayan yang selamat. Muat naik gambar/PDF belum diaktifkan " +
            "dalam binaan asas ini."
        )
        button("Kembali") { showHome() }
    }
}
