package com.medireminder.app.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject

object BackupRestore {
    suspend fun export(context: Context, uri: Uri, db: AppDatabase) {
        val dao = db.dao()
        val root = JSONObject().put("format", "MEDI-REMINDER-BACKUP")
            .put("version", 1)
        val patients = JSONArray()
        dao.allPatients().forEach { patients.put(JSONObject()
            .put("id", it.id).put("name", it.name).put("phone", it.phone)
            .put("clinic", it.clinic).put("notes", it.notes)) }
        val medicines = JSONArray()
        dao.allMedicines().forEach { medicines.put(JSONObject()
            .put("id", it.id).put("patientId", it.patientId).put("name", it.name)
            .put("dose", it.dose).put("time", it.time).put("instructions", it.instructions)
            .put("active", it.active)) }
        val appointments = JSONArray()
        dao.allAppointments().forEach { appointments.put(JSONObject()
            .put("id", it.id).put("patientId", it.patientId).put("title", it.title)
            .put("date", it.date).put("time", it.time).put("location", it.location)
            .put("notes", it.notes)) }
        val records = JSONArray()
        dao.allRecords().forEach { records.put(JSONObject()
            .put("id", it.id).put("patientId", it.patientId).put("category", it.category)
            .put("value", it.value).put("unit", it.unit).put("recordedAt", it.recordedAt)
            .put("notes", it.notes)) }
        root.put("patients", patients).put("medicines", medicines)
            .put("appointments", appointments).put("records", records)
        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(root.toString(2)) }
            ?: error("Tidak dapat membuka fail untuk simpanan")
    }

    suspend fun restore(context: Context, uri: Uri, db: AppDatabase) {
        val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("Tidak dapat membaca fail backup")
        val root = JSONObject(json)
        require(root.optString("format") == "MEDI-REMINDER-BACKUP") { "Format fail bukan backup MEDI-REMINDER" }
        require(root.optInt("version") == 1) { "Versi backup tidak disokong" }

        fun arr(name: String) = root.optJSONArray(name) ?: JSONArray()
        val patients = mutableListOf<Patient>()
        for (i in 0 until arr("patients").length()) {
            val o = arr("patients").getJSONObject(i)
            patients.add(Patient(o.getLong("id"), o.getString("name"), o.optString("phone"), o.optString("clinic"), o.optString("notes")))
        }
        val medicines = mutableListOf<Medicine>()
        for (i in 0 until arr("medicines").length()) {
            val o = arr("medicines").getJSONObject(i)
            medicines.add(Medicine(o.getLong("id"), o.getLong("patientId"), o.getString("name"), o.optString("dose"), o.optString("time"), o.optString("instructions"), o.optBoolean("active", true)))
        }
        val appointments = mutableListOf<Appointment>()
        for (i in 0 until arr("appointments").length()) {
            val o = arr("appointments").getJSONObject(i)
            appointments.add(Appointment(o.getLong("id"), o.getLong("patientId"), o.getString("title"), o.getString("date"), o.optString("time"), o.optString("location"), o.optString("notes")))
        }
        val records = mutableListOf<HealthRecord>()
        for (i in 0 until arr("records").length()) {
            val o = arr("records").getJSONObject(i)
            records.add(HealthRecord(o.getLong("id"), o.getLong("patientId"), o.getString("category"), o.getString("value"), o.optString("unit"), o.optString("recordedAt"), o.optString("notes")))
        }
        val dao = db.dao()
        // Clear and restore all tables atomically: a failed import cannot leave partial data.
        db.withTransaction {
            dao.clearRecords()
            dao.clearAppointments()
            dao.clearMedicines()
            dao.clearPatients()
            if (patients.isNotEmpty()) dao.insertPatients(patients)
            if (medicines.isNotEmpty()) dao.insertMedicines(medicines)
            if (appointments.isNotEmpty()) dao.insertAppointments(appointments)
            if (records.isNotEmpty()) dao.insertRecords(records)
        }
    }
}
