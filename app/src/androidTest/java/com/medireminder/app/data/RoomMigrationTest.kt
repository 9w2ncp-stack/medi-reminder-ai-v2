package com.medireminder.app.data

import android.database.Cursor
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java
    )

    @Test
    fun migration2To3AddsOwnerUidWithoutChangingExistingPatientRows() {
        helper.createDatabase(TEST_DB, 2).apply {
            execSQL("INSERT INTO patients (id,name,phone,clinic,notes,archived) VALUES (7,'Legacy Patient','0123','Clinic','Keep me',0)")
            close()
        }
        val db = helper.createDatabase(TEST_DB, 2)
        db.execSQL("INSERT INTO patients (id,name,phone,clinic,notes,archived) VALUES (7,'Legacy Patient','0123','Clinic','Keep me',0)")
        MIGRATION_2_3.migrate(db)

        db.query("SELECT id,name,ownerUid FROM patients WHERE id=7").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(7L, cursor.getLong(0))
            assertEquals("Legacy Patient", cursor.getString(1))
            assertEquals("", cursor.getString(2))
        }
        db.query("PRAGMA index_list('patients')").use { cursor ->
            var ownerUidIndexFound = false
            val nameColumn = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameColumn >= 0 && cursor.getString(nameColumn) == "index_patients_ownerUid") {
                    ownerUidIndexFound = true
                }
            }
            assertTrue(ownerUidIndexFound)
        }
        db.close()
    }

    @Test
    fun migration1To2PreservesLegacyDataAndCreatesOnlyValidDailySchedules() {
        helper.createDatabase(TEST_DB, 1).apply {
            execSQL("INSERT INTO patients (id,name,phone,clinic,notes) VALUES (1,'Test Patient','0123','Clinic','')")
            execSQL("INSERT INTO medicines (id,patientId,name,dose,time,instructions,active) VALUES (10,1,'Medicine A','1 tablet','08:30','After meal',1)")
            execSQL("INSERT INTO medicines (id,patientId,name,dose,time,instructions,active) VALUES (11,1,'Medicine B','1 tablet','25:99','',1)")
            execSQL("INSERT INTO appointments (id,patientId,title,date,time,location,notes) VALUES (20,1,'Clinic','2026-12-20','09:00','Clinic','')")
            execSQL("INSERT INTO health_records (id,patientId,category,value,unit,recordedAt,notes) VALUES (30,1,'Blood pressure','120/80','mmHg','2026-12-14','')")
            close()
        }

        val db = helper.runMigrationsAndValidate(TEST_DB, 2, true, MIGRATION_1_2)

        db.query("SELECT id, name, archived FROM patients WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1L, cursor.getLong(0))
            assertEquals("Test Patient", cursor.getString(1))
            assertEquals(0, cursor.getInt(2))
        }
        db.query("SELECT id, time FROM medicines ORDER BY id").use { cursor ->
            assertEquals(2, cursor.count)
        }
        db.query("SELECT id, medicineId, time, repeatDays FROM medication_schedules").use { cursor ->
            assertEquals(1, cursor.count)
            assertTrue(cursor.moveToFirst())
            assertEquals(10L, cursor.getLong(1))
            assertEquals("08:30", cursor.getString(2))
            assertEquals("DAILY", cursor.getString(3))
        }
        db.query("SELECT id FROM appointments WHERE id = 20").use { assertEquals(1, it.count) }
        db.query("SELECT id FROM health_records WHERE id = 30").use { assertEquals(1, it.count) }

        val expectedTables = listOf(
            "medication_schedules", "medication_intake_logs", "medicine_stock_batches",
            "stock_movements", "caregiver_permissions", "audit_logs"
        )
        expectedTables.forEach { table ->
            db.query("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)).use {
                assertEquals("Missing table: $table", 1, it.count)
            }
        }
        db.close()
    }


    @Test
    fun fullMigrationChainCreatesNcdVisitsWithoutChangingExistingRecords() {
        val db = helper.createDatabase(TEST_DB, 2)
        db.execSQL("INSERT INTO patients (id,name,phone,clinic,notes,archived) VALUES (77,'NCD Patient','','','','0')")
        db.execSQL("INSERT INTO health_records (id,patientId,category,value,unit,recordedAt,notes) VALUES (88,77,'HbA1c','7.4','%','2026-07-24','Existing record')")

        MIGRATION_2_3.migrate(db)
        MIGRATION_3_4.migrate(db)
        MIGRATION_4_5.migrate(db)
        MIGRATION_5_6.migrate(db)
        MIGRATION_6_7.migrate(db)
        MIGRATION_7_8.migrate(db)
        MIGRATION_8_9.migrate(db)
        MIGRATION_9_10.migrate(db)
        MIGRATION_10_11.migrate(db)

        db.query("SELECT imagePath FROM medicines WHERE id = 0").use {
            assertEquals(0, it.count)
        }
        db.query("PRAGMA table_info('medicines')").use { cursor ->
            var imagePathColumnFound = false
            while (cursor.moveToNext()) {
                if (cursor.getString(cursor.getColumnIndexOrThrow("name")) == "imagePath") {
                    imagePathColumnFound = true
                    assertEquals("", cursor.getString(cursor.getColumnIndexOrThrow("dflt_value")).trim('\''))
                }
            }
            assertTrue(imagePathColumnFound)
        }

        db.query("SELECT patientId,visitDate,weightKg,bmi FROM ncd_visits").use {
            assertEquals(0, it.count)
        }
        db.query("SELECT id,value FROM health_records WHERE id=88").use {
            assertTrue(it.moveToFirst())
            assertEquals(88L,it.getLong(0))
            assertEquals("7.4",it.getString(1))
        }
        db.close()
    }

    companion object {
        private const val TEST_DB = "room-migration-test"
    }
}
