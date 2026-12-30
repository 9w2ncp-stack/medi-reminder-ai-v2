package com.medireminder.app.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import android.util.Base64

/**
 * Portable, password-free additive backups. Restore never clears the live database:
 * rows are merged by primary key so an imported file cannot erase newer local data.
 * Legacy v1 JSON backups remain importable for backwards compatibility.
 */
object BackupRestore {
    private const val PAYLOAD_FORMAT = "MEDI-REMINDER-BACKUP"
    private const val PAYLOAD_VERSION = 2

    suspend fun export(context: Context, uri: Uri, db: AppDatabase) {
        val dao = db.dao()
        val root = JSONObject()
            .put("format", PAYLOAD_FORMAT)
            .put("version", PAYLOAD_VERSION)
            .put("patients", JSONArray().apply {
                dao.allPatients().forEach { put(JSONObject()
                    .put("id", it.id).put("name", it.name).put("phone", it.phone)
                    .put("clinic", it.clinic).put("notes", it.notes).put("archived", it.archived).put("ownerUid", it.ownerUid).put("bloodGroup", it.bloodGroup).put("emergencyContactName", it.emergencyContactName).put("emergencyContactPhone", it.emergencyContactPhone)) }
            })
            .put("medicines", JSONArray().apply {
                dao.allMedicines().forEach { medicine ->
                    val imageFile = medicine.imagePath.takeIf { it.isNotBlank() }?.let(::File)
                    val imageBase64 = if (imageFile != null && imageFile.isFile && imageFile.canRead())
                        Base64.encodeToString(imageFile.readBytes(), Base64.NO_WRAP) else ""
                    put(JSONObject()
                        .put("id", medicine.id).put("patientId", medicine.patientId).put("name", medicine.name)
                        .put("dose", medicine.dose).put("time", medicine.time).put("instructions", medicine.instructions)
                        .put("active", medicine.active).put("startDate", medicine.startDate)
                        .put("imageBase64", imageBase64))
                }
            })
            .put("appointments", JSONArray().apply {
                dao.allAppointments().forEach { put(JSONObject()
                    .put("id", it.id).put("patientId", it.patientId).put("title", it.title)
                    .put("date", it.date).put("time", it.time).put("location", it.location)
                    .put("notes", it.notes)) }
            })
            .put("records", JSONArray().apply {
                dao.allRecords().forEach { put(JSONObject()
                    .put("id", it.id).put("patientId", it.patientId).put("category", it.category)
                    .put("value", it.value).put("unit", it.unit).put("recordedAt", it.recordedAt)
                    .put("notes", it.notes)) }
            })
            .put("ncdVisits", JSONArray().apply {
                dao.allNcdVisits().forEach { v -> put(JSONObject()
                    .put("id",v.id).put("patientId",v.patientId).put("visitDate",v.visitDate)
                    .put("clinic",v.clinic).put("clinician",v.clinician)
                    .put("weightKg",v.weightKg ?: JSONObject.NULL).put("heightCm",v.heightCm ?: JSONObject.NULL)
                    .put("bmi",v.bmi ?: JSONObject.NULL).put("systolic",v.systolic ?: JSONObject.NULL)
                    .put("diastolic",v.diastolic ?: JSONObject.NULL).put("pulseBpm",v.pulseBpm ?: JSONObject.NULL)
                    .put("glucoseMmol",v.glucoseMmol ?: JSONObject.NULL).put("glucoseType",v.glucoseType)
                    .put("hba1cPercent",v.hba1cPercent ?: JSONObject.NULL).put("hba1cDate",v.hba1cDate)
                    .put("waistCm",v.waistCm ?: JSONObject.NULL).put("medicationChanges",v.medicationChanges)
                    .put("clinicalNotes",v.clinicalNotes).put("followUpDate",v.followUpDate).put("source",v.source)) }
            })
            .put("schedules", JSONArray().apply {
                dao.allSchedules().forEach { put(JSONObject()
                    .put("id", it.id).put("medicineId", it.medicineId).put("time", it.time)
                    .put("repeatDays", it.repeatDays).put("enabled", it.enabled).put("source", it.source)) }
            })
            .put("stockBatches", JSONArray().apply {
                dao.allStockBatches().forEach { put(JSONObject()
                    .put("id", it.id).put("medicineId", it.medicineId).put("batchNumber", it.batchNumber)
                    .put("expiryDate", it.expiryDate).put("quantityRemaining", it.quantityRemaining)
                    .put("unit", it.unit).put("receivedAt", it.receivedAt)) }
            })
            .put("intakeLogs", JSONArray().apply {
                dao.allIntakeLogs().forEach { put(JSONObject()
                    .put("id", it.id).put("medicineId", it.medicineId)
                    .put("scheduleId", it.scheduleId ?: JSONObject.NULL)
                    .put("occurrenceKey", it.occurrenceKey).put("scheduledAt", it.scheduledAt)
                    .put("confirmedAt", it.confirmedAt).put("status", it.status)
                    .put("quantity", it.quantity).put("note", it.note)) }
            })
            .put("stockMovements", JSONArray().apply {
                dao.allStockMovements().forEach { put(JSONObject()
                    .put("id", it.id).put("batchId", it.batchId).put("medicineId", it.medicineId)
                    .put("movementType", it.movementType).put("quantity", it.quantity)
                    .put("occurredAt", it.occurredAt).put("note", it.note)
                    .put("intakeLogId", it.intakeLogId ?: JSONObject.NULL)) }
            })
            .put("caregiverPermissions", JSONArray().apply {
                dao.allCaregiverPermissions().forEach { put(JSONObject()
                    .put("id", it.id).put("patientId", it.patientId).put("caregiverUid", it.caregiverUid)
                    .put("canView", it.canView).put("canConfirmIntake", it.canConfirmIntake)
                    .put("createdAt", it.createdAt)) }
            })
            .put("allergies", JSONArray().apply { dao.allAllergies().forEach { put(JSONObject().put("id",it.id).put("patientId",it.patientId).put("allergen",it.allergen).put("reaction",it.reaction).put("severity",it.severity).put("notes",it.notes)) } })
            .put("medicalHistory", JSONArray().apply { dao.allMedicalHistory().forEach { put(JSONObject().put("id",it.id).put("patientId",it.patientId).put("condition",it.condition).put("diagnosedAt",it.diagnosedAt).put("notes",it.notes)) } })
            .put("vaccinations", JSONArray().apply { dao.allVaccinations().forEach { put(JSONObject().put("id",it.id).put("patientId",it.patientId).put("vaccineName",it.vaccineName).put("dateGiven",it.dateGiven).put("dose",it.dose).put("nextDue",it.nextDue).put("notes",it.notes)) } })
            .put("healthDocuments", JSONArray().apply {
                dao.allHealthDocuments().forEach { doc ->
                    val file = File(doc.filePath)
                    val imageData = if (file.exists() && file.isFile)
                        Base64.encodeToString(file.readBytes(), Base64.NO_WRAP) else ""
                    put(JSONObject().put("id", doc.id).put("patientId", doc.patientId)
                        .put("category", doc.category).put("title", doc.title)
                        .put("extractedText", doc.extractedText).put("createdAt", doc.createdAt)
                        .put("visitDate", doc.visitDate).put("visitTime", doc.visitTime)
                        .put("facility", doc.facility).put("clinician", doc.clinician)
                        .put("importantTime", doc.importantTime).put("followUpDate", doc.followUpDate)
                        .put("notes", doc.notes).put("imageBase64", imageData))
                }
            })
            .put("fitnessSessions", JSONArray().apply {
                db.fitnessDao().allSessions().forEach { put(JSONObject()
                    .put("id", it.id).put("patientId", it.patientId).put("activityType", it.activityType)
                    .put("startedAt", it.startedAt).put("endedAt", it.endedAt)
                    .put("durationSeconds", it.durationSeconds).put("distanceMeters", it.distanceMeters)
                    .put("steps", it.steps).put("calories", it.calories)
                    .put("averageHeartRateBpm", it.averageHeartRateBpm ?: JSONObject.NULL)
                    .put("routePointsJson", it.routePointsJson).put("notes", it.notes)) }
            })
            .put("fitnessMetrics", JSONArray().apply {
                db.fitnessDao().allMetrics().forEach { put(JSONObject()
                    .put("id", it.id).put("patientId", it.patientId).put("metricType", it.metricType)
                    .put("value", it.value).put("unit", it.unit).put("recordedAt", it.recordedAt)
                    .put("source", it.source).put("notes", it.notes)) }
            })
            .put("fitnessGoals", JSONArray().apply {
                db.fitnessDao().allGoals().forEach { put(JSONObject()
                    .put("id", it.id).put("patientId", it.patientId).put("goalType", it.goalType)
                    .put("targetValue", it.targetValue).put("unit", it.unit).put("period", it.period)
                    .put("startDate", it.startDate).put("endDate", it.endDate).put("active", it.active)) }
            })
            .put("auditLogs", JSONArray().apply {
                dao.allAuditLogs().forEach { put(JSONObject()
                    .put("id", it.id).put("entityType", it.entityType).put("entityId", it.entityId)
                    .put("action", it.action).put("oldValue", it.oldValue).put("newValue", it.newValue)
                    .put("reason", it.reason).put("changedAt", it.changedAt)) }
            })

        // Plain JSON keeps backups portable across devices without a password or device-bound key.
        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(root.toString(2)) }
            ?: error("Tidak dapat membuka fail untuk simpanan")
    }

    suspend fun restore(context: Context, uri: Uri, db: AppDatabase, targetOwnerUid: String) {
        require(targetOwnerUid.isNotBlank()) { "Profil pemilik peranti tidak sah." }
        val fileText = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            ?: error("Tidak dapat membaca fail backup")

        // Password-free portable JSON backups. Older encrypted exports are rejected clearly
        // rather than prompting for a password or silently corrupting the restore operation.
        val payload = fileText.takeIf {
            it.trimStart().startsWith("{") &&
                runCatching { JSONObject(it).optString("format") == "MEDI-REMINDER-BACKUP" }.getOrDefault(false)
        } ?: error("Fail backup lama yang disulitkan tidak disokong oleh pemulihan tanpa kata laluan. Gunakan backup JSON baharu.")
        val root = JSONObject(payload)
        require(root.optString("format") == PAYLOAD_FORMAT) { "Format fail bukan backup MEDI-REMINDER." }
        val version = root.optInt("version")
        require(version == 1 || version == PAYLOAD_VERSION) { "Versi backup tidak disokong." }

        val stagedDocumentFiles = mutableListOf<File>()
        val stagedMedicineImageFiles = mutableListOf<File>()
        try {
        fun arr(name: String) = root.optJSONArray(name) ?: JSONArray()
        fun nullableLong(o: JSONObject, key: String): Long? =
            if (o.isNull(key) || !o.has(key)) null else o.getLong(key)

        val patients = (0 until arr("patients").length()).map { i ->
            val o = arr("patients").getJSONObject(i)
            Patient(o.getLong("id"), o.getString("name"), o.optString("phone"),
                o.optString("clinic"), o.optString("notes"), o.optBoolean("archived", false), targetOwnerUid, o.optString("bloodGroup", ""), o.optString("emergencyContactName", ""), o.optString("emergencyContactPhone", ""))
        }

        // Refuse ambiguous profile-ID collisions before writing files or database rows.
        val dao = db.dao()
        val existingPatientsById = dao.allPatients().associateBy { it.id }
        patients.forEach { incoming ->
            val existing = existingPatientsById[incoming.id]
            if (existing != null) {
                val sameIdentity = existing.name.trim().equals(incoming.name.trim(), ignoreCase = true) &&
                    existing.phone.trim() == incoming.phone.trim() &&
                    existing.clinic.trim().equals(incoming.clinic.trim(), ignoreCase = true) &&
                    existing.ownerUid == incoming.ownerUid
                require(sameIdentity) {
                    "Restore dihentikan: ID profil ${incoming.id} sudah digunakan oleh profil lain. Tiada data dipulihkan. Sila gunakan peranti/pangkalan data kosong atau dapatkan bantuan untuk pemindahan profil."
                }
            }
        }
        val existingDocumentsById = dao.allHealthDocuments().associateBy { it.id }

        val medicines = (0 until arr("medicines").length()).map { i ->
            val o = arr("medicines").getJSONObject(i)
            val imageBase64 = o.optString("imageBase64", "")
            val imagePath = if (imageBase64.isNotBlank()) {
                val bytes = runCatching { Base64.decode(imageBase64, Base64.DEFAULT) }
                    .getOrElse { throw IllegalArgumentException("Data gambar ubat dalam backup tidak sah.") }
                require(bytes.isNotEmpty()) { "Fail gambar ubat dalam backup kosong." }
                val folder = File(context.filesDir, "medicine_images").apply { mkdirs() }
                val file = File(folder, "restored_medicine_" + o.getLong("id") + "_" + System.currentTimeMillis() + "_" + System.nanoTime() + ".img")
                file.writeBytes(bytes)
                stagedMedicineImageFiles.add(file)
                file.absolutePath
            } else ""
            Medicine(o.getLong("id"), o.getLong("patientId"), o.getString("name"),
                o.optString("dose"), o.optString("time"), o.optString("instructions"),
                o.optBoolean("active", true), o.optString("startDate", ""), imagePath)
        }
        val appointments = (0 until arr("appointments").length()).map { i ->
            val o = arr("appointments").getJSONObject(i)
            Appointment(o.getLong("id"), o.getLong("patientId"), o.getString("title"),
                o.getString("date"), o.optString("time"), o.optString("location"), o.optString("notes"))
        }
        val records = (0 until arr("records").length()).map { i ->
            val o = arr("records").getJSONObject(i)
            HealthRecord(o.getLong("id"), o.getLong("patientId"), o.getString("category"),
                o.getString("value"), o.optString("unit"), o.optString("recordedAt"), o.optString("notes"))
        }
        fun nullableDouble(o: JSONObject, key: String): Double? = if (o.isNull(key) || !o.has(key)) null else o.getDouble(key)
        fun nullableInt(o: JSONObject, key: String): Int? = if (o.isNull(key) || !o.has(key)) null else o.getInt(key)
        val ncdVisits = (0 until arr("ncdVisits").length()).map { i ->
            val o=arr("ncdVisits").getJSONObject(i)
            NcdVisit(o.getLong("id"),o.getLong("patientId"),o.getString("visitDate"),o.optString("clinic"),o.optString("clinician"),
                nullableDouble(o,"weightKg"),nullableDouble(o,"heightCm"),nullableDouble(o,"bmi"),
                nullableInt(o,"systolic"),nullableInt(o,"diastolic"),nullableInt(o,"pulseBpm"),
                nullableDouble(o,"glucoseMmol"),o.optString("glucoseType"),nullableDouble(o,"hba1cPercent"),
                o.optString("hba1cDate"),nullableDouble(o,"waistCm"),o.optString("medicationChanges"),
                o.optString("clinicalNotes"),o.optString("followUpDate"),o.optString("source","MANUAL"))
        }
        val schedules = (0 until arr("schedules").length()).map { i ->
            val o = arr("schedules").getJSONObject(i)
            MedicationSchedule(o.getLong("id"), o.getLong("medicineId"), o.getString("time"),
                o.optString("repeatDays", "DAILY"), o.optBoolean("enabled", true), o.optString("source", "USER"))
        }
        val batches = (0 until arr("stockBatches").length()).map { i ->
            val o = arr("stockBatches").getJSONObject(i)
            MedicineStockBatch(o.getLong("id"), o.getLong("medicineId"), o.optString("batchNumber"),
                o.optString("expiryDate"), o.optDouble("quantityRemaining"), o.optString("unit"), o.optString("receivedAt"))
        }
        val intakeLogs = (0 until arr("intakeLogs").length()).map { i ->
            val o = arr("intakeLogs").getJSONObject(i)
            MedicationIntakeLog(o.getLong("id"), o.getLong("medicineId"), nullableLong(o, "scheduleId"),
                o.getString("occurrenceKey"), o.getString("scheduledAt"), o.getString("confirmedAt"),
                o.optString("status", "CONFIRMED"), o.optDouble("quantity", 1.0), o.optString("note"))
        }
        val movements = (0 until arr("stockMovements").length()).map { i ->
            val o = arr("stockMovements").getJSONObject(i)
            StockMovement(o.getLong("id"), o.getLong("batchId"), o.getLong("medicineId"),
                o.getString("movementType"), o.optDouble("quantity"), o.optString("occurredAt"),
                o.optString("note"), nullableLong(o, "intakeLogId"))
        }
        val permissions = (0 until arr("caregiverPermissions").length()).map { i ->
            val o = arr("caregiverPermissions").getJSONObject(i)
            CaregiverPermission(o.getLong("id"), o.getLong("patientId"), o.getString("caregiverUid"),
                o.optBoolean("canView"), o.optBoolean("canConfirmIntake"), o.optString("createdAt"))
        }
        val allergies = (0 until arr("allergies").length()).map { i -> val o=arr("allergies").getJSONObject(i); AllergyRecord(o.getLong("id"),o.getLong("patientId"),o.getString("allergen"),o.optString("reaction"),o.optString("severity"),o.optString("notes")) }
        val medicalHistory = (0 until arr("medicalHistory").length()).map { i -> val o=arr("medicalHistory").getJSONObject(i); MedicalHistoryRecord(o.getLong("id"),o.getLong("patientId"),o.getString("condition"),o.optString("diagnosedAt"),o.optString("notes")) }
        val vaccinations = (0 until arr("vaccinations").length()).map { i -> val o=arr("vaccinations").getJSONObject(i); VaccinationRecord(o.getLong("id"),o.getLong("patientId"),o.getString("vaccineName"),o.getString("dateGiven"),o.optString("dose"),o.optString("nextDue"),o.optString("notes")) }
        val healthDocuments = (0 until arr("healthDocuments").length()).mapNotNull { i ->
            val o = arr("healthDocuments").getJSONObject(i)
            val documentId = o.getLong("id")
            val existingDocument = existingDocumentsById[documentId]
            if (existingDocument != null) {
                require(existingDocument.patientId == o.getLong("patientId")) {
                    "Restore dihentikan: rekod dokumen bertindih dengan profil lain. Tiada data dipulihkan."
                }
                return@mapNotNull null
            }
            val bytes = runCatching { Base64.decode(o.optString("imageBase64"), Base64.DEFAULT) }
                .getOrElse { throw IllegalArgumentException("Data imej dokumen dalam backup tidak sah.") }
            val folder = File(context.filesDir, "health_documents").apply { mkdirs() }
            val file = File(folder, "restored_${documentId}_${System.currentTimeMillis()}_${System.nanoTime()}.jpg")
            if (bytes.isNotEmpty()) {
                file.writeBytes(bytes)
                stagedDocumentFiles.add(file)
            }
            HealthDocument(documentId, o.getLong("patientId"), o.optString("category"),
                o.optString("title"), if (bytes.isNotEmpty()) file.absolutePath else "",
                o.optString("extractedText"), o.optString("createdAt"), o.optString("visitDate"), o.optString("visitTime"),
                o.optString("facility"), o.optString("clinician"), o.optString("importantTime"), o.optString("followUpDate"), o.optString("notes"))
        }
        val fitnessSessions = (0 until arr("fitnessSessions").length()).map { i ->
            val o = arr("fitnessSessions").getJSONObject(i)
            FitnessSession(o.getLong("id"), o.getLong("patientId"), o.getString("activityType"),
                o.getString("startedAt"), o.optString("endedAt"), o.optLong("durationSeconds"),
                o.optDouble("distanceMeters"), o.optLong("steps"), o.optDouble("calories"),
                if (o.isNull("averageHeartRateBpm") || !o.has("averageHeartRateBpm")) null else o.getInt("averageHeartRateBpm"),
                o.optString("routePointsJson"), o.optString("notes"))
        }
        val fitnessMetrics = (0 until arr("fitnessMetrics").length()).map { i ->
            val o = arr("fitnessMetrics").getJSONObject(i)
            FitnessMetric(o.getLong("id"), o.getLong("patientId"), o.getString("metricType"),
                o.getDouble("value"), o.getString("unit"), o.getString("recordedAt"),
                o.optString("source", "MANUAL"), o.optString("notes"))
        }
        val fitnessGoals = (0 until arr("fitnessGoals").length()).map { i ->
            val o = arr("fitnessGoals").getJSONObject(i)
            FitnessGoal(o.getLong("id"), o.getLong("patientId"), o.getString("goalType"),
                o.getDouble("targetValue"), o.getString("unit"), o.getString("period"),
                o.getString("startDate"), o.optString("endDate"), o.optBoolean("active", true))
        }
        val auditLogs = (0 until arr("auditLogs").length()).map { i ->
            val o = arr("auditLogs").getJSONObject(i)
            AuditLog(o.getLong("id"), o.getString("entityType"), o.getLong("entityId"),
                o.getString("action"), o.optString("oldValue"), o.optString("newValue"),
                o.optString("reason"), o.optString("changedAt"))
        }

        // Validate the complete incoming graph before writing database rows.
        // Restore is additive: identical existing rows are safe to skip; different rows with the
        // same primary key are rejected rather than silently discarded by INSERT IGNORE.
        fun <T> rejectDifferentIdCollisions(label: String, incoming: List<T>, existing: List<T>, idOf: (T) -> Long) {
            val existingById = existing.associateBy(idOf)
            incoming.forEach { row ->
                val prior = existingById[idOf(row)]
                require(prior == null || prior == row) {
                    "Restore dihentikan: ID $label ${idOf(row)} sudah digunakan oleh rekod berbeza. Tiada perubahan dibuat."
                }
            }
        }
        fun requireReferences(label: String, references: Collection<Long>, validIds: Set<Long>) {
            val missing = references.firstOrNull { it !in validIds }
            require(missing == null) {
                "Restore dihentikan: rujukan $label tidak sah (ID $missing). Tiada perubahan dibuat."
            }
        }

        val existingMedicines = dao.allMedicines()
        val existingAppointments = dao.allAppointments()
        val existingRecords = dao.allRecords()
        val existingNcdVisits = dao.allNcdVisits()
        val existingSchedules = dao.allSchedules()
        val existingBatches = dao.allStockBatches()
        val existingIntakeLogs = dao.allIntakeLogs()
        val existingMovements = dao.allStockMovements()
        val existingPermissions = dao.allCaregiverPermissions()
        val existingAllergies = dao.allAllergies()
        val existingMedicalHistory = dao.allMedicalHistory()
        val existingVaccinations = dao.allVaccinations()
        val existingFitnessSessions = db.fitnessDao().allSessions()
        val existingFitnessMetrics = db.fitnessDao().allMetrics()
        val existingFitnessGoals = db.fitnessDao().allGoals()
        val existingAuditLogs = dao.allAuditLogs()

        rejectDifferentIdCollisions("ubat", medicines, existingMedicines) { it.id }
        rejectDifferentIdCollisions("janji temu", appointments, existingAppointments) { it.id }
        rejectDifferentIdCollisions("rekod kesihatan", records, existingRecords) { it.id }
        rejectDifferentIdCollisions("rekod lawatan NCD", ncdVisits, existingNcdVisits) { it.id }
        rejectDifferentIdCollisions("jadual ubat", schedules, existingSchedules) { it.id }
        rejectDifferentIdCollisions("stok ubat", batches, existingBatches) { it.id }
        rejectDifferentIdCollisions("log pengambilan", intakeLogs, existingIntakeLogs) { it.id }
        rejectDifferentIdCollisions("pergerakan stok", movements, existingMovements) { it.id }
        rejectDifferentIdCollisions("kebenaran penjaga", permissions, existingPermissions) { it.id }
        rejectDifferentIdCollisions("alahan", allergies, existingAllergies) { it.id }
        rejectDifferentIdCollisions("sejarah perubatan", medicalHistory, existingMedicalHistory) { it.id }
        rejectDifferentIdCollisions("vaksinasi", vaccinations, existingVaccinations) { it.id }
        rejectDifferentIdCollisions("aktiviti Fitness", fitnessSessions, existingFitnessSessions) { it.id }
        rejectDifferentIdCollisions("metrik Fitness", fitnessMetrics, existingFitnessMetrics) { it.id }
        rejectDifferentIdCollisions("sasaran Fitness", fitnessGoals, existingFitnessGoals) { it.id }
        rejectDifferentIdCollisions("log audit", auditLogs, existingAuditLogs) { it.id }

        val validPatientIds = (patients.map { it.id } + existingPatientsById.keys).toSet()
        requireReferences("profil pesakit", medicines.map { it.patientId } +
            appointments.map { it.patientId } + records.map { it.patientId } + ncdVisits.map { it.patientId } +
            allergies.map { it.patientId } + medicalHistory.map { it.patientId } +
            vaccinations.map { it.patientId } + healthDocuments.map { it.patientId } +
            permissions.map { it.patientId } + fitnessSessions.map { it.patientId } +
            fitnessMetrics.map { it.patientId } + fitnessGoals.map { it.patientId }, validPatientIds)

        val validMedicineIds = (medicines.map { it.id } + existingMedicines.map { it.id }).toSet()
        requireReferences("ubat", schedules.map { it.medicineId } + batches.map { it.medicineId } +
            intakeLogs.map { it.medicineId } + movements.map { it.medicineId }, validMedicineIds)

        val validScheduleIds = (schedules.map { it.id } + existingSchedules.map { it.id }).toSet()
        requireReferences("jadual pengambilan", intakeLogs.mapNotNull { it.scheduleId }, validScheduleIds)

        val validBatchIds = (batches.map { it.id } + existingBatches.map { it.id }).toSet()
        requireReferences("batch stok", movements.map { it.batchId }, validBatchIds)

        val validIntakeLogIds = (intakeLogs.map { it.id } + existingIntakeLogs.map { it.id }).toSet()
        requireReferences("log pengambilan stok", movements.mapNotNull { it.intakeLogId }, validIntakeLogIds)

        // Parent rows are merged before child rows to satisfy foreign-key constraints.
        db.withTransaction {
            if (patients.isNotEmpty()) dao.mergePatients(patients)
            if (medicines.isNotEmpty()) dao.mergeMedicines(medicines)
            if (schedules.isNotEmpty()) dao.mergeSchedules(schedules)
            if (batches.isNotEmpty()) dao.mergeStockBatches(batches)
            if (appointments.isNotEmpty()) dao.mergeAppointments(appointments)
            if (records.isNotEmpty()) dao.mergeRecords(records)
            if (ncdVisits.isNotEmpty()) dao.mergeNcdVisits(ncdVisits)
            if (allergies.isNotEmpty()) dao.mergeAllergies(allergies)
            if (medicalHistory.isNotEmpty()) dao.mergeMedicalHistory(medicalHistory)
            if (vaccinations.isNotEmpty()) dao.mergeVaccinations(vaccinations)
            if (healthDocuments.isNotEmpty()) dao.mergeHealthDocuments(healthDocuments)
            if (intakeLogs.isNotEmpty()) dao.mergeIntakeLogs(intakeLogs)
            if (movements.isNotEmpty()) dao.mergeStockMovements(movements)
            if (permissions.isNotEmpty()) dao.mergeCaregiverPermissions(permissions)
            val fitnessDao = db.fitnessDao()
            if (fitnessSessions.isNotEmpty()) fitnessDao.mergeSessions(fitnessSessions)
            if (fitnessMetrics.isNotEmpty()) fitnessDao.mergeMetrics(fitnessMetrics)
            if (fitnessGoals.isNotEmpty()) fitnessDao.mergeGoals(fitnessGoals)
            if (auditLogs.isNotEmpty()) dao.mergeAuditLogs(auditLogs)
        }
        } catch (failure: Throwable) {
            stagedDocumentFiles.forEach { runCatching { it.delete() } }
            stagedMedicineImageFiles.forEach { runCatching { it.delete() } }
            throw failure
        }
    }
}
